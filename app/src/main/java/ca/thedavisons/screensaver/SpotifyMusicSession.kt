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
internal class SpotifyMusicSession(context: Context, root: FrameLayout, private val openSettings: (Boolean)->Unit, private val otherPanelOpen: ()->Boolean = { false }, private val volume: SpotifyVolumeController = SpotifyVolumeController(context.applicationContext), private val startup: StartupMusicRecorder? = null) {
    private val c=context.applicationContext
    private val handler=Handler(Looper.getMainLooper())
    private val overlay=SpotifyMusicOverlay(context,root)
    fun userVolume() = volume.userVolume()
    @Volatile private var closed=false
    @Volatile private var device: String?=null
    @Volatile private var ownedUri: String?=null
    @Volatile private var state: SpotifyPlayback?=null
    @Volatile private var playlists=emptyList<SpotifyPlaylist>()
    @Volatile private var selected=SpotifyAudio.selected(c)
    @Volatile private var enabled=SpotifyAudio.enabled(c)
    private var focus=2
    private var picking=false
    private var accountPicking=false
    private var accountFocus=0
    private val warnedAccounts=mutableSetOf<String>()
    private val renewalShown=mutableSetOf<String>()
    @Volatile private var renewalGeneration=0
    private var renewing=false
    private var renewalUrl:String?=null
    private var renewalAccount:String?=null
    private var renewalDeadline=0L
    private val renewalTimeout=Runnable { closePanel() }
    private val renewalPoll=Runnable { pollRenewal() }
    @Volatile private var playlistFocus=0
    private var busy=false
    private var pendingPlaylist=false
    private var message=""
    private val operationStatus=SpotifySessionStatus()
    @Volatile private var sessionAccount=SpotifyAudio.savedAccount(c)?.id
    @Volatile private var wantsPlayback=false
    @Volatile private var lifecycle=0L
    private var repeatAttempted=false
    private val monitorRunnable=object:Runnable { override fun run() { monitorTick(MonitorTickKind.NORMAL) } }
    private val confirmRunnable=object:Runnable { override fun run() { monitorTick(MonitorTickKind.CONFIRMATION) } }
    private val verifyRunnable=object:Runnable { override fun run() { monitorTick(MonitorTickKind.RECOVERY_VERIFY) } }
    private val monitor=SpotifyPlaybackMonitor(
        actions=object:SpotifyMonitorActions {
            override fun readPlayback(report:SpotifyOperationReport):SpotifyPlayback? = this@SpotifyMusicSession.readPlayback(report)
            override fun devices(report:SpotifyOperationReport):List<SpotifyDevice> = report.step(SpotifyOperation.TARGET) { SpotifyAudio.devices(c) }
            override fun resumePlay(report:SpotifyOperationReport, deviceId:String) { report.step(SpotifyOperation.CONTROL) { SpotifyAudio.command(c,deviceId,"play") } }
            override fun restartContext(report:SpotifyOperationReport, deviceId:String, playlistUri:String) {
                report.step(SpotifyOperation.START) { SpotifyAudio.start(c,deviceId,SpotifyPlaylist(playlistUri.removePrefix("spotify:playlist:"),selected?.name.orEmpty())) }
            }
            override fun configuredDeviceName():String = SpotifyAudio.deviceName(c)
            override fun issue(error:Exception):SpotifyIssue = if(SpotifyAudio.needsRenewal(c)) SpotifyIssue.AUTH else spotifyIssue(error)
        },
        state={ SpotifyMonitorState(closed,lifecycle,enabled,wantsPlayback,sessionAccount,SpotifyAudio.savedAccount(c)?.id,device,ownedUri,renewing) },
        sink=object:SpotifyMonitorSink {
            override fun status(state:SpotifyWatchStatus, detail:String?, at:Long, event:String?) {
                if(closed && state!=SpotifyWatchStatus.STOPPED) return
                SpotifyAudio.monitorStatus(state.label + (detail?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""))
                startup?.recordWatchStatus(state.code, detail, at, event)
            }
            override fun monitor(update:MonitorUpdate) { startup?.recordMonitor(update) }
            override fun exception(where:String, t:Throwable) { recordMonitorException(where,t) }
            override fun recoveryAttempt(at:Long, detail:String) { startup?.recordRecoveryAttempt(at, detail) }
            override fun recoveryResult(at:Long, confirmed:Boolean, detail:String?) { startup?.recordRecoveryResult(at, confirmed, detail) }
            override fun observation(playing:Boolean?, at:Long, reads:Int) { startup?.recordObservation(playing, at, reads) }
            override fun overlayStatus(text:String) { SpotifyAudio.monitorStatus(text) }
        },
        busy={ busy },
        scheduleTick={ kind,delay -> scheduleTick(kind,delay) },
        cancelTick={ kind -> cancelTick(kind) },
        onPlaying={ report -> requestRepeatPreference(report) })
    var isOpen=false; private set
    private val hide=Runnable { closePanel() }
    private val poll=Runnable { if (isOpen && !busy && !picking && !accountPicking && !renewing && !SpotifyAudio.waitingForRateLimit()) refresh(); schedulePoll() }
    private fun schedulePoll() { handler.removeCallbacks(poll); if(isOpen && !closed) handler.postDelayed(poll,10_000) }
    private fun showRenewalWarning() {
        if(closed || isOpen || busy || otherPanelOpen() || !enabled) return
        val account=SpotifyAudio.savedAccount(c) ?: return
        if(SpotifyAudio.needsRenewal(c)) {
            if(renewalShown.add(account.id)) openRenewal()
            return
        }
        val warning=SpotifyAudio.warning(c) ?: return
        if(!warnedAccounts.add(account.id)) return
        isOpen=true; picking=false; accountPicking=false; focus=6; message=warning
        handler.removeCallbacks(hide); handler.postDelayed(hide,60_000); render()
    }
    private fun openRenewal() {
        val a=SpotifyAudio.savedAccount(c) ?: run { message="No saved Spotify account. Open Settings to add one."; render(); return }
        if(!SpotifyAudio.relayProvisioned(c)) {
            isOpen=true; message="Phone authorization is not configured. Provision the relay key or renew from Settings."; focus=7; touch(); render(); return
        }
        val generation=++renewalGeneration
        monitor.lifecycle { renewalShown.add(a.id); renewing=true; isOpen=true; picking=false; accountPicking=false; monitor.invalidatePending() }
        renewalAccount=a.id; renewalUrl=null; message="Preparing secure phone authorization for ${a.name}…"
        handler.removeCallbacks(hide); handler.removeCallbacks(poll); handler.removeCallbacks(renewalTimeout)
        renewalDeadline=android.os.SystemClock.elapsedRealtime()+60_000L
        handler.postDelayed(renewalTimeout,60_000L); render()
        var url:String?=null
        SpotifyAudio.submit({ if(generation==renewalGeneration) url=SpotifyAudio.preparePhone(c) }) { error ->
            if(closed || generation!=renewalGeneration) return@submit
            if(error!=null || url==null) { renewalFailed(error ?: "Could not prepare authorization."); return@submit }
            renewalUrl=url; message="Sign in as ${a.name}. Photos continue while you authorize."; render(); handler.post(renewalPoll)
        }
    }
    private fun pollRenewal() {
        if(closed || !renewing) return
        if(android.os.SystemClock.elapsedRealtime()>=renewalDeadline) { closePanel(); return }
        val generation=renewalGeneration; val expected=renewalAccount ?: return
        var completed=false
        SpotifyAudio.submit({
            if(generation==renewalGeneration) {
                val account=SpotifyAudio.pollPhone(c)
                if(account!=null && generation==renewalGeneration && android.os.SystemClock.elapsedRealtime()<renewalDeadline) {
                    SpotifyAudio.confirmRenewal(c,expected,account); completed=true
                }
            }
        }) { error ->
            if(closed || generation!=renewalGeneration) return@submit
            if(error!=null) { renewalFailed(error); return@submit }
            if(completed) {
                renewalShown.remove(expected); warnedAccounts.remove(expected)
                finishRenewal(); operationStatus.authorizationRenewed(expected); message="Spotify authorization renewed."; focus=1; touch(); render()
                if(enabled) selected?.let { start(it) }
            } else handler.postDelayed(renewalPoll,2000)
        }
    }
    private fun finishRenewal() {
        if(!renewing) return
        renewalGeneration++; renewing=false; renewalUrl=null; renewalAccount=null
        handler.removeCallbacks(renewalPoll); handler.removeCallbacks(renewalTimeout)
        SpotifyAudio.submit({ SpotifyAudio.cancelPhone(c); SpotifyAudio.cancelPair(c) })
    }
    private fun renewalFailed(error:String) { finishRenewal(); message=if(error.startsWith("Spotify unavailable.")) "Spotify authorization could not be renewed. Open Settings to retry." else error; focus=6; touch(); render() }
    private fun bumpLifecycle() { lifecycle++ }
    private fun scheduleTick(kind:MonitorTickKind, delayMs:Long) {
        val runnable=runnable(kind)
        handler.removeCallbacks(runnable)
        if(!closed) handler.postDelayed(runnable,delayMs)
    }
    private fun cancelTick(kind:MonitorTickKind) { handler.removeCallbacks(runnable(kind)) }
    private fun runnable(kind:MonitorTickKind) = when(kind) {
        MonitorTickKind.NORMAL -> monitorRunnable
        MonitorTickKind.CONFIRMATION -> confirmRunnable
        MonitorTickKind.RECOVERY_VERIFY -> verifyRunnable
    }
    fun begin() {
        if(enabled && selected!=null && SpotifyAudio.connected(c)) start(selected!!,true)
        monitor.begin()
    }

    private fun recordMonitorException(where:String, t:Throwable) {
        val name = t.javaClass.simpleName.takeIf { it.isNotBlank() } ?: "Throwable"
        runCatching { startup?.recordMonitorException("$where:$name", System.currentTimeMillis()) }
    }

    private fun monitorTick(kind:MonitorTickKind) {
        monitor.runTick(kind) { monitorBody(kind) }
    }

    private fun monitorBody(kind:MonitorTickKind): Long {
        if(closed) return SpotifyWatchdog.NORMAL_INTERVAL_MS
        try { showRenewalWarning() } catch(t:Throwable) { recordMonitorException("warning",t) }
        return monitor.onTick(kind) { tick ->
            work("Checking music…", SpotifyOperation.READ, preserveMessage=true) { report -> monitor.tick(tick, report) }
        }
    }

    private fun requestRepeatPreference(report:SpotifyOperationReport) {
        val id=device
        if(repeatAttempted || id==null || state?.repeatState=="context") return
        repeatAttempted=true
        if(report.optional(SpotifyOperation.REPEAT) { SpotifyAudio.repeat(c,id) })
            SpotifyAudio.monitorStatus("Monitoring normally · requested playlist repeat; verification on next check.")
    }



    private fun work(label: String, operation: SpotifyOperation, preserveMessage:Boolean=false, action: (SpotifyOperationReport)->Unit) {
        if(busy || closed) return
        val account=SpotifyAudio.savedAccount(c)?.id
        if(account!=sessionAccount) { message="Spotify account changed. Reopen the slideshow to use the new account."; render(); return }
        val report=SpotifyOperationReport(operationStatus.begin(account),account,
            { op,error -> SpotifyAudio.operationProblem(c,op,error) },SpotifyAudio::operationDiagnostic)
        busy=true; if(!preserveMessage) message=label; render()
        SpotifyAudio.submit({
            if(!closed && SpotifyAudio.savedAccount(c)?.id==account) {
                try { action(report) } catch(error: Exception) {
                    if(!report.recorded(error)) report.failed(operation,error)
                    throw error
                }
            }
        }) { error ->
            if(closed) return@submit
            busy=false
            val accepted=operationStatus.accept(report,SpotifyAudio.savedAccount(c)?.id)
            if(!preserveMessage && message==label) {
                message=if(accepted && picking) report.results().firstOrNull { it.problem!=null }?.problem?.text.orEmpty() else ""
            }
            if(pendingPlaylist) { pendingPlaylist=false; if(isOpen && !renewing) { loadPlaylists(); return@submit } }
            if(accepted && preserveMessage && error!=null) report.results().firstOrNull { it.problem!=null }?.problem?.text?.let(SpotifyAudio::monitorStatus)
            if(accepted && (error!=null || report.hasFailure()) && SpotifyAudio.needsRenewal(c)) showRenewalWarning()
            render()
        }
    }
    private fun readPlayback(report: SpotifyOperationReport): SpotifyPlayback? =
        report.step(SpotifyOperation.READ) {
            SpotifyAudio.playback(c).also { now ->
                state=now
                if(SpotifyRules.owns(now,device,ownedUri) && now!=null) {
                    if(now.repeatState=="context") report.confirm(SpotifyOperation.REPEAT)
                    if(now.shuffleState==SpotifyAudio.shuffle(c)) report.confirm(SpotifyOperation.SHUFFLE)
                }
            }
        }
    private fun advisoryRead(report: SpotifyOperationReport): Boolean =
        try { readPlayback(report); true } catch (_: Exception) { false }
    private fun verifyOwned(report: SpotifyOperationReport): SpotifyPlayback? {
        val now=readPlayback(report)
        if(!closed && SpotifyRules.owns(now,device,ownedUri)) return now
        if(!closed) report.failed(SpotifyOperation.CONTROL,SpotifyOwnershipFailure())
        return null
    }
    private fun verifyProfile(report: SpotifyOperationReport) {
        val profile=SpotifyAudio.profile(c)
        // Legacy saved authorization may not yet have a stored account identity.
        if(sessionAccount==null && SpotifyAudio.savedAccount(c)?.id==profile.id) {
            sessionAccount=profile.id; report.adoptAccount(profile.id)
        }
    }
    private fun loadPlaylists() {
        if(busy) { pendingPlaylist=true; message="Waiting for current request, then loading playlists…"; render(); return }
        picking=true; playlists=emptyList(); playlistFocus=0
        work("Loading all playlists…",SpotifyOperation.PLAYLISTS) { report ->
            report.step(SpotifyOperation.PLAYLISTS) { verifyProfile(report); playlists=SpotifyAudio.playlists(c); playlistFocus=playlists.indexOfFirst { it.id==selected?.id }.coerceAtLeast(0) }
        }
    }
    private fun start(p: SpotifyPlaylist, validate:Boolean=true) {
        monitor.lifecycle { wantsPlayback=true; repeatAttempted=false; bumpLifecycle(); monitor.invalidatePending() }
        work("Starting playlist…",SpotifyOperation.START) { report ->
            var recordedFailure=false
            fun failPhase(phase: String, error: Exception, deviceName: String?=null, deviceAvailable: Boolean?=null) {
                if(recordedFailure || error is kotlinx.coroutines.CancellationException) return
                recordedFailure=true
                val problem=runCatching { SpotifyAudio.operationProblem(c,SpotifyOperation.START,error) }.getOrNull()
                startup?.recordAttempt(StartupMusicRecorder.Attempt(false,phase,problem?.issue?.name ?: spotifyIssue(error).name,
                    problem?.text ?: error.message,deviceName,deviceAvailable,false,System.currentTimeMillis()))
            }
            if(validate) {
                try { verifyProfile(report) } catch(e: Exception) { failPhase("profile",e); throw e }
                try {
                    val available=SpotifyAudio.playlists(c); SpotifyAudio.validateSelection(c,available)
                    if(SpotifyAudio.selected(c)?.id!=p.id) { wantsPlayback=false; selected=SpotifyAudio.selected(c); enabled=SpotifyAudio.enabled(c); SpotifyAudio.requireSelected(c,p) }
                } catch(e: Exception) { failPhase("playlists",e); throw e }
            }
            val target=try { report.step(SpotifyOperation.TARGET) { SpotifyAudio.resolveTarget(c) } }
                catch(e: Exception) { startup?.device(SpotifyAudio.deviceName(c),false); failPhase("target",e,SpotifyAudio.deviceName(c),false); throw e }
            startup?.device(target.name,true)
            if(closed) return@work
            try {
                report.step(SpotifyOperation.START) { SpotifyAudio.start(c,target.id,p) }
                device=target.id; ownedUri=p.uri; state=null
            } catch(e: Exception) {
                wantsPlayback=false
                // A failed request may still have started playback. Stop only our owned context.
                runCatching {
                    val now=SpotifyAudio.playback(c)
                    if(SpotifyRules.owns(now,target.id,p.uri) && now?.playing==true)
                        SpotifyAudio.command(c,target.id,"pause")
                }
                failPhase("play",e,target.name,true)
                throw e
            }
            startup?.recordAttempt(StartupMusicRecorder.Attempt(true,"play",null,null,target.name,true,true,System.currentTimeMillis()))
            // Stop is queued behind this operation; avoid any further start-related requests after exit.
            if(!closed) {
                // Spotify player changes can be eventually consistent. Verify before applying preferences.
                var reads=0
                for (attempt in 0..2) {
                    if (closed) break
                    if (attempt > 0) Thread.sleep(500)
                    reads++
                    if (advisoryRead(report) && SpotifyRules.owns(state,device,ownedUri)) break
                }
                val observed = if (SpotifyRules.owns(state,device,ownedUri)) state?.playing else null
                if (!closed) startup?.recordObservation(observed, System.currentTimeMillis(), reads, initialVerification = true)
                if (!closed && observed == true) monitor.notePlaying(System.currentTimeMillis())
                if(!closed && SpotifyRules.owns(state,device,ownedUri)) {
                    val shuffled=report.optional(SpotifyOperation.SHUFFLE) { SpotifyAudio.shuffle(c,target.id,SpotifyAudio.shuffle(c)) }
                    // Do not add follow-up traffic after a failed preference request. The existing monitor
                    // can verify/recover repeat at its normal cadence.
                    if(shuffled && !closed && advisoryRead(report) && SpotifyRules.owns(state,device,ownedUri))
                        report.optional(SpotifyOperation.REPEAT) { SpotifyAudio.repeat(c,target.id) }
                }
            }
        }
    }
    private fun refresh() { if(SpotifyAudio.connected(c)) work("Checking playback…",SpotifyOperation.READ,preserveMessage=true) { report -> readPlayback(report) } }
    private fun pauseOwned(report: SpotifyOperationReport?=null) {
        if(report!=null) {
            val now=verifyOwned(report) ?: return
            val id=device ?: return
            if(now.playing && !closed) {
                report.step(SpotifyOperation.CONTROL) { SpotifyAudio.command(c,id,"pause") }
                state=now.copy(playing=false)
            }
            return
        }
        val now=SpotifyAudio.playback(c); val id=device
        if(id!=null && SpotifyRules.owns(now,id,ownedUri) && now?.playing==true) {
            SpotifyAudio.command(c,id,"pause"); state=now.copy(playing=false)
        } else state=now
    }
    private fun confirmedStopped(report: SpotifyOperationReport): Boolean {
        if(device==null || ownedUri==null) return true
        val after=readPlayback(report) ?: return false
        return !SpotifyRules.owns(after,device,ownedUri) || !after.playing
    }
    fun end() {
        if(closed) return
        val endedAt=System.currentTimeMillis()
        // Terminal local transition inside the dispatch boundary: either the end is ordered before a
        // recovery command commit (no command is dispatched) or the command was already committed.
        monitor.lifecycle {
            closed=true; bumpLifecycle(); operationStatus.close(); wantsPlayback=false; volume.stopSession()
            monitor.ended(endedAt)
        }
        closePanel()
        // Independent of DreamService coroutine cancellation. Never pause another device/context.
        SpotifyAudio.submit({
            var safe=false
            try {
                if(device!=null && ownedUri!=null && SpotifyAudio.savedAccount(c)?.id==sessionAccount) {
                    pauseOwned()
                    val after=SpotifyAudio.playback(c)
                    safe=after!=null && (!SpotifyRules.owns(after,device,ownedUri) || !after.playing)
                } else safe=device==null || ownedUri==null
            } finally { volume.restore(safe); device=null; ownedUri=null }
        })
    }
    fun open() { if(closed) return; isOpen=true; picking=false; accountPicking=false; focus=2; if(!SpotifyAudio.connected(c)) message="Connect Spotify in Background Music settings first."; touch(); render(); refresh(); schedulePoll() }
    fun closePanel() { finishRenewal(); isOpen=false; picking=false; accountPicking=false; pendingPlaylist=false; overlay.hide(); handler.removeCallbacks(hide); handler.removeCallbacks(poll) }
    private fun touch() { handler.removeCallbacks(hide); handler.postDelayed(hide,20_000) }
    fun key(code:Int) {
        if(!isOpen) return
        if(renewing) { if(code==KeyEvent.KEYCODE_BACK) closePanel(); return }
        touch()
        if(code==KeyEvent.KEYCODE_BACK) { if(picking || accountPicking) { picking=false; accountPicking=false; render() } else closePanel(); return }
        if(accountPicking) {
            val accounts=SpotifyAudio.accounts(c)
            when(code) {
                KeyEvent.KEYCODE_DPAD_UP -> accountFocus=(accountFocus-1).coerceAtLeast(0)
                KeyEvent.KEYCODE_DPAD_DOWN -> accountFocus=(accountFocus+1).coerceAtMost(accounts.size)
                KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER -> if(accountFocus==accounts.size) { closePanel(); openSettings(true) } else if(!busy) accounts.getOrNull(accountFocus)?.let { a ->
                    accountPicking=false; work("Switching account…",SpotifyOperation.ACCOUNT) { report ->
                        if(a.id!=SpotifyAudio.savedAccount(c)?.id) {
                            if(device!=null && ownedUri!=null) pauseOwned(report)
                            if(closed) return@work
                            monitor.lifecycle {
                                wantsPlayback=false; device=null; ownedUri=null; state=null
                                bumpLifecycle(); monitor.accountChanged()
                            }
                            report.step(SpotifyOperation.ACCOUNT) { SpotifyAudio.switchAccount(c,a.id) }
                            sessionAccount=SpotifyAudio.savedAccount(c)?.id; report.adoptAccount(sessionAccount)
                            selected=SpotifyAudio.selected(c); enabled=SpotifyAudio.enabled(c); playlists=emptyList()
                            report.step(SpotifyOperation.TARGET) { SpotifyAudio.resolveTarget(c) }
                        }
                    }
                }
            }; render(); return
        }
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
            KeyEvent.KEYCODE_DPAD_UP -> if(focus>=4) focus=if(focus==4) 2 else focus-1
            KeyEvent.KEYCODE_DPAD_DOWN -> focus=if(focus<4) 4 else (focus+1).coerceAtMost(7)
            KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER -> if(!busy || focus==4 || focus==7) activate()
        }; render()
    }
    private fun activate() {
        if(focus==6) { openRenewal(); return }
        if(focus==7) { closePanel(); openSettings(false); return }
        if(focus==5) { accountPicking=true; accountFocus=0; return }
        if(!SpotifyAudio.connected(c)) { message="Connect Spotify in Background Music settings first."; return }
        when(focus) {
            4 -> loadPlaylists()
            3 -> {
                val next=!enabled
                monitor.lifecycle { enabled=next; if(!next) { wantsPlayback=false; bumpLifecycle(); monitor.musicSwitchedOff() } }
                SpotifyAudio.setEnabled(c,next)
                if(!enabled) { work("Turning music off…",SpotifyOperation.CONTROL) { report -> if(device!=null && ownedUri!=null) pauseOwned(report) } }
                else selected?.let { start(it) } ?: run { message="Choose a playlist first." }
            }
            1 -> {
                val p=selected ?: run { message="Choose a playlist first."; return }
                if(!enabled) { monitor.lifecycle { enabled=true }; SpotifyAudio.setEnabled(c,true); start(p) }
                else if(state?.playing==true && SpotifyRules.owns(state,device,ownedUri)) { monitor.lifecycle { wantsPlayback=false; bumpLifecycle(); monitor.ownerPaused() }; work("Pausing…",SpotifyOperation.CONTROL) { report -> pauseOwned(report) } }
                else if(SpotifyRules.owns(state,device,ownedUri)) { monitor.lifecycle { wantsPlayback=true; bumpLifecycle(); monitor.invalidatePending() }; startup?.recordRecoveryAttempt(System.currentTimeMillis(),"Manual play selected"); work("Resuming…",SpotifyOperation.CONTROL) { report ->
                    val now=verifyOwned(report); val id=device
                    if(now!=null && id!=null && !closed) {
                        report.step(SpotifyOperation.CONTROL) { SpotifyAudio.command(c,id,"play") }
                        state=now.copy(playing=true)
                        val confirmed=advisoryRead(report) && SpotifyRules.owns(state,device,ownedUri) && state?.playing==true
                        startup?.recordRecoveryResult(System.currentTimeMillis(),confirmed,if(confirmed) "Manual play confirmed" else "Manual play requested; confirmation pending")
                        if(confirmed) startup?.recordObservation(true,System.currentTimeMillis(),0)
                    }
                } } else start(p)
            }
            0,2 -> {
                val action=if(focus==0) "previous" else "next"
                if(!enabled || device==null) { message="Start music before skipping songs."; return }
                work("Changing song…",SpotifyOperation.CONTROL) { report ->
                    val now=verifyOwned(report); val id=device
                    if(now!=null && id!=null && !closed) {
                        report.step(SpotifyOperation.CONTROL) { SpotifyAudio.command(c,id,action) }
                        advisoryRead(report)
                    }
                }
            }
        }
    }
    private fun render() {
        if(!isOpen || closed) return
        val account=SpotifyAudio.savedAccount(c)?.id
        val mine=account==sessionAccount && SpotifyRules.owns(state,device,ownedUri)
        val current=state?.takeIf { mine }
        if(renewing) overlay.renewal(renewalUrl,message)
        else if(accountPicking) overlay.playlists(SpotifyAudio.accounts(c).map { SpotifyPlaylist(it.id,it.name) } + SpotifyPlaylist("__add_account__","Add another Spotify account"),accountFocus,SpotifyAudio.savedAccount(c)?.id,"Choose account · Press Play after switching. TV Spotify login must match.","Switch Spotify account")
        else if(picking) overlay.playlists(playlists,playlistFocus,selected?.id,message)
        else {
            val status=operationStatus.overlay(account,message,mine,SpotifyAudio.needsRenewal(c))
            overlay.controls(SpotifyAudio.savedAccount(c)?.name ?: "Not connected",selected?.name ?: "Choose a playlist",current?.track.orEmpty(),current?.artist.orEmpty(),current?.playing==true,enabled,focus,status)
        }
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
    fun controls(account:String,playlist:String,track:String,artist:String,playing:Boolean,enabled:Boolean,focus:Int,message:String) {
        panel.removeAllViews(); panel.visibility=View.VISIBLE
        panel.addView(label("♫  Spotify · $account · $playlist",16f,0xff9ce3ba.toInt(),true))
        panel.addView(label(if(track.isNotBlank()) "$track${if(artist.isNotBlank()) " · $artist" else ""}" else if(enabled) "Music ready" else "Music off",20f,bold=true))
        val row=LinearLayout(c).apply { orientation=LinearLayout.HORIZONTAL }
        listOf("⏮  Previous",if(playing) "Ⅱ  Pause" else "▶  Play","Next  ⏭",if(enabled) "Music off" else "Music on").forEachIndexed { i,text -> row.addView(choice(text,i==focus),LinearLayout.LayoutParams(0,-2,1f).apply { setMargins(dp(3),dp(5),dp(3),dp(5)) }) }
        panel.addView(row); panel.addView(choice("Change playlist  ›",focus==4)); panel.addView(choice("Switch Spotify account  ›",focus==5)); panel.addView(choice("Renew Spotify authorization  ›",focus==6)); panel.addView(choice("Open settings  ›",focus==7))
        footer(message,"Arrows to navigate · OK to select · Back to close")
    }
    fun renewal(url:String?,message:String) {
        panel.removeAllViews(); panel.visibility=View.VISIBLE
        panel.addView(label("♫  Renew Spotify authorization",20f,0xff9ce3ba.toInt(),true))
        if(url!=null) {
            val bitmap=runCatching {
                val size=360
                val matrix=com.google.zxing.qrcode.QRCodeWriter().encode(url,com.google.zxing.BarcodeFormat.QR_CODE,size,size)
                val pixels=IntArray(size*size) { i -> if(matrix[i%size,i/size]) Color.BLACK else Color.WHITE }
                android.graphics.Bitmap.createBitmap(pixels,size,size,android.graphics.Bitmap.Config.ARGB_8888)
            }.getOrNull()
            if(bitmap!=null) {
                val image=android.widget.ImageView(c).apply { setImageBitmap(bitmap); contentDescription="Scan Spotify authorization code with phone"; scaleType=android.widget.ImageView.ScaleType.FIT_CENTER }
                panel.addView(image,LinearLayout.LayoutParams(dp(220),dp(220)).apply { gravity=Gravity.CENTER_HORIZONTAL })
            } else panel.addView(label("Unable to display QR code. Press Back and try Settings."))
        }
        footer(message,"Scan with phone · completes automatically · Back to dismiss · closes after 60 seconds")
    }
    fun playlists(items:List<SpotifyPlaylist>,focus:Int,selected:String?,message:String,title:String="Choose a Spotify playlist") {
        panel.removeAllViews(); panel.visibility=View.VISIBLE; panel.addView(label("♫  $title · ${items.size}",20f,0xff9ce3ba.toInt(),true))
        if(items.isEmpty()) panel.addView(label("No playlists loaded."))
        val start=SpotifyRules.pageStart(focus,items.size,5)
        for(i in start until minOf(start+5,items.size)) panel.addView(choice("${if(items[i].id==selected) "✓  " else ""}${items[i].name}",i==focus),LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(3) })
        footer(message,"${if(items.isNotEmpty()) "${focus+1} of ${items.size} · " else ""}↑ ↓ Browse · OK to select · Back")
    }
    private fun footer(message:String,hint:String) { if(message.isNotBlank()) panel.addView(label(message,14f,0xffffdf9a.toInt())); panel.addView(label(hint,13f,0xffb9c8da.toInt())) }
}
