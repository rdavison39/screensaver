package ca.thedavisons.screensaver

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** One dream session. All network operations run on the independent serial Spotify worker. */
internal class SpotifyMusicSession(context: Context, root: FrameLayout) {
    private val c=context.applicationContext
    private val handler=Handler(Looper.getMainLooper())
    private val overlay=SpotifyMusicOverlay(context,root)
    @Volatile private var closed=false
    @Volatile private var device: String?=null
    @Volatile private var ownedUri: String?=null
    @Volatile private var state: SpotifyPlayback?=null
    @Volatile private var playlists=emptyList<SpotifyPlaylist>()
    @Volatile private var selected=SpotifyAudio.selected(c)
    @Volatile private var enabled=SpotifyAudio.enabled(c)
    private var focus=2
    private var picking=false
    @Volatile private var playlistFocus=0
    private var busy=false
    private var message=""
    @Volatile private var wantsPlayback=false
    private var pausedChecks=0
    private var recoveryAttempted=false
    private var repeatAttempted=false
    private var lastRecovery=0L
    private val monitor=object:Runnable {
        override fun run() {
            if(closed) return
            if(enabled && wantsPlayback && !busy && device!=null && ownedUri!=null) monitorPlayback()
            handler.postDelayed(this,60_000)
        }
    }
    var isOpen=false; private set
    private val hide=Runnable { closePanel() }
    private val poll=Runnable { if (isOpen && !busy && !picking && !message.contains("rate limiting")) refresh(); schedulePoll() }
    private fun schedulePoll() { handler.removeCallbacks(poll); if(isOpen && !closed) handler.postDelayed(poll,10_000) }
    fun begin() {
        if(enabled && selected!=null && SpotifyAudio.connected(c)) start(selected!!,true)
        handler.postDelayed(monitor,60_000)
    }
    private fun monitorPlayback() {
        work("Checking music…", preserveMessage=true) {
            val now=SpotifyAudio.playback(c); state=now
            val id=device; val uri=ownedUri
            if(!SpotifyRules.owns(now,id,uri)) {
                // Never reclaim playback transferred elsewhere, including when Spotify returns no current player.
                pausedChecks=0
                if(now!=null) {
                    wantsPlayback=false
                    SpotifyAudio.monitorStatus("Playback transferred or context changed; automatic recovery stopped. Use Play to restart.")
                } else SpotifyAudio.monitorStatus("No current player returned; monitoring continues without issuing playback commands.")
            } else if(now?.playing==true) {
                pausedChecks=0; recoveryAttempted=false
                SpotifyAudio.monitorStatus("Music playing; repeat=${now.repeatState}")
                if(!closed && !repeatAttempted && now.repeatState!="context" && id!=null) {
                    repeatAttempted=true; SpotifyAudio.repeat(c,id)
                    SpotifyAudio.monitorStatus("Requested playlist repeat; verification on next check.")
                }
            } else {
                pausedChecks++
                SpotifyAudio.monitorStatus("Same TV and playlist paused ($pausedChecks check(s)).")
                val elapsed=android.os.SystemClock.elapsedRealtime()
                if(!closed && id!=null && SpotifyRules.canRecover(now,id,uri,wantsPlayback,pausedChecks,recoveryAttempted) && (lastRecovery==0L || elapsed-lastRecovery>=300_000L)) {
                    recoveryAttempted=true; lastRecovery=elapsed
                    // Recheck ownership immediately before attempting recovery.
                    val latest=SpotifyAudio.playback(c)
                    if(!closed && wantsPlayback && SpotifyRules.owns(latest,id,uri) && latest?.playing==false) {
                        SpotifyAudio.command(c,id,"play"); state=SpotifyAudio.playback(c)
                        SpotifyAudio.monitorStatus("Requested resume after two unexpected paused checks; playing=${state?.playing==true}.")
                    }
                }
            }
        }
    }
    private fun work(label: String, preserveMessage:Boolean=false, action: ()->Unit) {
        if(busy || closed) return
        busy=true; if(!preserveMessage) message=label; render()
        SpotifyAudio.submit({ if(!closed) action() }) { error ->
            if(closed) return@submit
            busy=false; if(error!=null || !preserveMessage) message=error.orEmpty(); if(error!=null && preserveMessage) SpotifyAudio.monitorStatus(error); render()
        }
    }
    private fun start(p: SpotifyPlaylist, validate:Boolean=true) {
        wantsPlayback=true; pausedChecks=0; recoveryAttempted=false; repeatAttempted=false
        work("Starting playlist…") {
            if(validate) {
                SpotifyAudio.profile(c)
                val available=SpotifyAudio.playlists(c); SpotifyAudio.validateSelection(c,available)
                if(SpotifyAudio.selected(c)?.id!=p.id) { wantsPlayback=false; selected=SpotifyAudio.selected(c); enabled=SpotifyAudio.enabled(c); SpotifyAudio.requireSelected(c,p) }
            }
            val target=SpotifyAudio.resolveTarget(c)
            if(closed) return@work
            SpotifyAudio.start(c,target.id,p)
            device=target.id; ownedUri=p.uri
            // Stop is queued behind this operation; avoid any further start-related requests after exit.
            if(!closed) {
                // Spotify player changes can be eventually consistent. Verify before applying preferences.
                for (attempt in 0..2) {
                    if (closed) break
                    if (attempt > 0) Thread.sleep(500)
                    state=SpotifyAudio.playback(c)
                    if (SpotifyRules.owns(state,device,ownedUri)) break
                }
                if(!closed && SpotifyRules.owns(state,device,ownedUri)) {
                    SpotifyAudio.shuffle(c,target.id,SpotifyAudio.shuffle(c))
                    if(!closed && SpotifyRules.owns(SpotifyAudio.playback(c),device,ownedUri)) SpotifyAudio.repeat(c,target.id)
                }
            }
        }
    }
    private fun refresh() { if(SpotifyAudio.connected(c)) work("Checking playback…",preserveMessage=true) { state=SpotifyAudio.playback(c) } }
    private fun pauseOwned() {
        val now=SpotifyAudio.playback(c); val id=device
        if(id!=null && SpotifyRules.owns(now,id,ownedUri) && now?.playing==true) {
            SpotifyAudio.command(c,id,"pause"); state=now.copy(playing=false)
        } else state=now
    }
    fun end() {
        if(closed) return
        closed=true; wantsPlayback=false; handler.removeCallbacks(monitor); closePanel()
        // Independent of DreamService coroutine cancellation. Never pause another device/context.
        SpotifyAudio.submit({ if(device!=null && ownedUri!=null) pauseOwned(); device=null; ownedUri=null })
    }
    fun open() { if(closed) return; isOpen=true; picking=false; focus=2; if(!SpotifyAudio.connected(c)) message="Connect Spotify in Background Music settings first."; touch(); render(); refresh(); schedulePoll() }
    fun closePanel() { isOpen=false; picking=false; overlay.hide(); handler.removeCallbacks(hide); handler.removeCallbacks(poll) }
    private fun touch() { handler.removeCallbacks(hide); handler.postDelayed(hide,20_000) }
    fun key(code:Int) {
        if(!isOpen) return
        touch()
        if(code==KeyEvent.KEYCODE_BACK) { if(picking) { picking=false; render() } else closePanel(); return }
        if(picking) {
            when(code) {
                KeyEvent.KEYCODE_DPAD_UP -> playlistFocus=(playlistFocus-1).coerceAtLeast(0)
                KeyEvent.KEYCODE_DPAD_DOWN -> playlistFocus=(playlistFocus+1).coerceAtMost((playlists.size-1).coerceAtLeast(0))
                KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER -> if(!busy) playlists.getOrNull(playlistFocus)?.let { p -> selected=p; SpotifyAudio.select(c,p); picking=false; if(enabled) start(p) }
            }; render(); return
        }
        when(code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if(focus<4) focus=(focus-1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if(focus<4) focus=(focus+1).coerceAtMost(3)
            KeyEvent.KEYCODE_DPAD_UP -> if(focus==4) focus=2
            KeyEvent.KEYCODE_DPAD_DOWN -> focus=4
            KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER -> if(!busy) activate()
        }; render()
    }
    private fun activate() {
        if(!SpotifyAudio.connected(c)) { message="Connect Spotify in Background Music settings first."; return }
        when(focus) {
            4 -> { picking=true; playlists=emptyList(); playlistFocus=0; work("Loading all playlists…") { SpotifyAudio.profile(c); playlists=SpotifyAudio.playlists(c); playlistFocus=playlists.indexOfFirst { it.id==selected?.id }.coerceAtLeast(0) } }
            3 -> {
                enabled=!enabled; SpotifyAudio.setEnabled(c,enabled)
                if(!enabled) { wantsPlayback=false; work("Turning music off…") { if(device!=null && ownedUri!=null) pauseOwned() } }
                else selected?.let { start(it) } ?: run { message="Choose a playlist first." }
            }
            1 -> {
                val p=selected ?: run { message="Choose a playlist first."; return }
                if(!enabled) { enabled=true; SpotifyAudio.setEnabled(c,true); start(p) }
                else if(state?.playing==true && SpotifyRules.owns(state,device,ownedUri)) { wantsPlayback=false; work("Pausing…") { pauseOwned() } }
                else if(SpotifyRules.owns(state,device,ownedUri)) { wantsPlayback=true; pausedChecks=0; recoveryAttempted=false; work("Resuming…") {
                    val id=device; val now=SpotifyAudio.playback(c)
                    if(id!=null && SpotifyRules.owns(now,id,ownedUri)) { SpotifyAudio.command(c,id,"play"); state=SpotifyAudio.playback(c) }
                    else { state=now }
                } } else start(p)
            }
            0,2 -> {
                val action=if(focus==0) "previous" else "next"
                if(!enabled || device==null) { message="Start music before skipping songs."; return }
                work("Changing song…") { val now=SpotifyAudio.playback(c); val id=device; if(id!=null && SpotifyRules.owns(now,id,ownedUri)) SpotifyAudio.command(c,id,action); state=SpotifyAudio.playback(c) }
            }
        }
    }
    private fun render() {
        if(!isOpen || closed) return
        val mine=SpotifyRules.owns(state,device,ownedUri)
        val current=state?.takeIf { mine }
        if(picking) overlay.playlists(playlists,playlistFocus,selected?.id,message)
        else overlay.controls(selected?.name ?: "Choose a playlist",current?.track.orEmpty(),current?.artist.orEmpty(),current?.playing==true,enabled,focus,message)
    }
}

private class SpotifyMusicOverlay(private val c: Context,root:FrameLayout) {
    private fun dp(n:Int)=(n*c.resources.displayMetrics.density+.5f).toInt()
    private val panel=LinearLayout(c).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(18),dp(10),dp(18),dp(10)); background=shape(0xf2172331.toInt()); visibility=View.GONE }
    init { root.addView(panel,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply { setMargins(dp(12),dp(8),dp(12),dp(12)) }) }
    private fun shape(fill:Int,focused:Boolean=false)=GradientDrawable().apply { setColor(fill); cornerRadius=dp(8).toFloat(); if(focused) setStroke(dp(3),0xffa5f3c6.toInt()) }
    private fun label(value:String,size:Float=15f,color:Int=Color.WHITE,bold:Boolean=false)=TextView(c).apply { text=value; textSize=size; setTextColor(color); if(bold) setTypeface(null,Typeface.BOLD); maxLines=2; ellipsize=android.text.TextUtils.TruncateAt.END }
    private fun choice(value:String,focused:Boolean)=label(value,16f,Color.WHITE,focused).apply { gravity=Gravity.CENTER; setPadding(dp(8),dp(8),dp(8),dp(8)); background=shape(if(focused) 0xff245740.toInt() else 0xff293b50.toInt(),focused) }
    fun hide(){ panel.visibility=View.GONE }
    fun controls(playlist:String,track:String,artist:String,playing:Boolean,enabled:Boolean,focus:Int,message:String) {
        panel.removeAllViews(); panel.visibility=View.VISIBLE
        panel.addView(label("♫  Spotify · $playlist",16f,0xff9ce3ba.toInt(),true))
        panel.addView(label(if(track.isNotBlank()) "$track${if(artist.isNotBlank()) " · $artist" else ""}" else if(enabled) "Music ready" else "Music off",20f,bold=true))
        val row=LinearLayout(c).apply { orientation=LinearLayout.HORIZONTAL }
        listOf("⏮  Previous",if(playing) "Ⅱ  Pause" else "▶  Play","Next  ⏭",if(enabled) "Music off" else "Music on").forEachIndexed { i,text -> row.addView(choice(text,i==focus),LinearLayout.LayoutParams(0,-2,1f).apply { setMargins(dp(3),dp(5),dp(3),dp(5)) }) }
        panel.addView(row); panel.addView(choice("Change playlist  ›",focus==4))
        footer(message,"Arrows to navigate · OK to select · Back to close")
    }
    fun playlists(items:List<SpotifyPlaylist>,focus:Int,selected:String?,message:String) {
        panel.removeAllViews(); panel.visibility=View.VISIBLE; panel.addView(label("♫  Choose a Spotify playlist · ${items.size}",20f,0xff9ce3ba.toInt(),true))
        if(items.isEmpty()) panel.addView(label("No playlists loaded."))
        val start=SpotifyRules.pageStart(focus,items.size,5)
        for(i in start until minOf(start+5,items.size)) panel.addView(choice("${if(items[i].id==selected) "✓  " else ""}${items[i].name}",i==focus),LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(3) })
        footer(message,"${if(items.isNotEmpty()) "${focus+1} of ${items.size} · " else ""}↑ ↓ Browse · OK to select · Back")
    }
    private fun footer(message:String,hint:String) { if(message.isNotBlank()) panel.addView(label(message,14f,0xffffdf9a.toInt())); panel.addView(label(hint,13f,0xffb9c8da.toInt())) }
}
