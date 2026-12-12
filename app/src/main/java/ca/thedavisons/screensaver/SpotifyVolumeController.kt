package ca.thedavisons.screensaver

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log

internal object StartupVolumeSettings {
    private fun prefs(c: Context) = c.getSharedPreferences("spotify_startup_volume", Context.MODE_PRIVATE)
    fun read(c: Context): StartupVolumePolicy = prefs(c).let { p ->
        StartupVolumePolicy(runCatching { StartupVolumeMode.valueOf(p.getString("mode", "RELATIVE")!!) }.getOrDefault(StartupVolumeMode.RELATIVE),
            p.getInt("relative",75).coerceIn(10,100), p.getInt("fixed",15).coerceIn(0,100),
            p.getInt("maximum",25).coerceIn(5,100), p.getBoolean("fade",true), p.getBoolean("respectMute",true))
    }
    fun save(c: Context, p: StartupVolumePolicy) { prefs(c).edit().putString("mode",p.mode.name).putInt("relative",p.relative)
        .putInt("fixed",p.fixed).putInt("maximum",p.maximum).putBoolean("fade",p.fade).putBoolean("respectMute",p.respectMute).apply() }
    fun last(c: Context): Int? = prefs(c).getInt("last",-1).takeIf { it in 0..100 }
    fun remember(c: Context, value: Int) { prefs(c).edit().putInt("last",value.coerceIn(0,100)).apply() }
}

/** Session-scoped system media volume. Never controls a remote Spotify device directly. */
internal class SpotifyVolumeController(private val c: Context) {
    companion object { private val lock = Any(); private var owner: SpotifyVolumeController? = null }
    private val audio = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val stream = AudioManager.STREAM_MUSIC
    private var original: Int? = null
    private var originalMuted = false
    private var changed = false
    private var target = 0
    private var expected = 0
    private var fade = false
    private var stopped = false
    private var interrupted = false
    private var started = false
    private var step = 0
    private fun current() = audio.getStreamVolume(stream)
    private fun muted() = audio.isStreamMute(stream)
    private fun set(value: Int) {
        if(current() != value) { audio.setStreamVolume(stream,value,0); changed = true }
        expected = current()
    }
    private fun report(msg: String) { Log.i("ScreenSaverVolume",msg) }
    private val tick = object : Runnable {
        override fun run() { synchronized(lock) {
            if(owner !== this@SpotifyVolumeController || stopped || interrupted || !fade) return
            try {
                if(muted() || current()!=expected) { interrupted=true; report("Fade cancelled: external volume or mute change"); return }
                step++
                set((target * step + 9)/10)
                if(step<10) handler.postDelayed(this,500) else report("Fade finished at $expected (target $target)")
            } catch(e: Exception) { interrupted=true; report("Fade stopped: ${e.javaClass.simpleName}") }
        } }
    }
    /** Called on the serial Spotify worker immediately before requesting playback. */
    fun prepare(): Boolean = synchronized(lock) {
        if(stopped) return false
        if(original!=null) return true // playlist changes must not reapply startup volume
        try {
            if(audio.isVolumeFixed) { report("Fixed volume; startup control unavailable"); return false }
            if(owner!=null && owner!==this) { report("Previous volume session still active"); return false }
            val p=StartupVolumeSettings.read(c)
            val max=audio.getStreamMaxVolume(stream)
            val min=if(android.os.Build.VERSION.SDK_INT>=28) audio.getStreamMinVolume(stream) else 0
            original=current(); originalMuted=muted(); owner=this
            target=p.target(original!!,max,StartupVolumeSettings.last(c),min)
            fade=p.fade && !originalMuted && target>min
            expected=original!!
            if(originalMuted) {
                // Avoid accidentally unmuting an ARC system. Explicit opt-out permits playback at the configured level.
                if(!p.respectMute) { audio.adjustStreamVolume(stream,AudioManager.ADJUST_UNMUTE,0); changed=true; set(target) }
            } else set(if(fade) min.coerceAtLeast(1).coerceAtMost(target) else target)
            if(!originalMuted && current() > (if(fade) min.coerceAtLeast(1).coerceAtMost(target) else target)) {
                // ARC volume changes can be asynchronous; allow the receiver to settle.
                repeat(5) { if(current() > (if(fade) min.coerceAtLeast(1).coerceAtMost(target) else target)) Thread.sleep(100) }
                expected=current()
                if(expected > (if(fade) min.coerceAtLeast(1).coerceAtMost(target) else target)) { report("Volume reduction not confirmed"); return false }
            }
            report("Prepared: original=${original}, target=$target, actual=$expected, muted=$originalMuted")
            true
        } catch(e: Exception) { report("Preparation failed: ${e.javaClass.simpleName}"); false }
    }
    fun playbackStarted() = synchronized(lock) {
        if(owner!==this || stopped || started) return@synchronized
        started=true
        if(fade && !interrupted) { step=0; handler.postDelayed(tick,500) }
    }
    fun userVolume() = synchronized(lock) { interrupted=true; handler.removeCallbacks(tick) }
    fun stopFade() = synchronized(lock) { stopped=true; handler.removeCallbacks(tick) }
    /** Restore only after owned playback has stopped, never raise volume on an uncertain stop. */
    fun restore(safe: Boolean, remember: Boolean = true) = synchronized(lock) {
        handler.removeCallbacks(tick)
        if(owner!==this) return@synchronized
        try {
            val max=audio.getStreamMaxVolume(stream)
            if(remember && started && max>0) StartupVolumeSettings.remember(c,(current()*100+max/2)/max)
            if(safe && changed) {
                val before=original
                // Preserve a mute applied by the user, and restore original mute if we explicitly removed it.
                if(originalMuted && !muted()) audio.adjustStreamVolume(stream,AudioManager.ADJUST_MUTE,0)
                if(before!=null && !muted()) set(before)
                report("Restored volume where safe: ${current()}")
            } else if(!safe) report("Playback stop uncertain; leaving volume unchanged")
        } catch(e: Exception) { report("Restore failed: ${e.javaClass.simpleName}") }
        finally { original=null; owner=null; changed=false; started=false; interrupted=false; fade=false }
    }
}
