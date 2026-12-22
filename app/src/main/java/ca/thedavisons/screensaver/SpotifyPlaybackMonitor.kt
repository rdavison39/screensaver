package ca.thedavisons.screensaver

/**
 * Playback-monitor orchestration for one screensaver session (R6-R13, Correction R1).
 *
 * This is the production recovery orchestration path: the Android session (`SpotifyMusicSession`)
 * only adapts its Handler, volatile session state and `SpotifyAudio` calls to the ports below, so
 * JVM tests can drive the real orchestration with mocked Spotify responses and controlled
 * scheduling.
 *
 * Correction R1 (independent review findings 1-3):
 *  - immediately before any automatic recovery command, revalidate the active session, its
 *    lifecycle generation, the account, music-enabled and playback-requested states; obtain fresh
 *    playback evidence (and a fresh device list before a context restart); verify the intended TV
 *    and playlist context; ambiguous or conflicting evidence suppresses the command without
 *    consuming an attempt;
 *  - a recovery attempt stays pending until bounded follow-up reads show owned playback with
 *    advancing progress or a valid track transition; expiry or conflicting playback records the
 *    attempt as unconfirmed and disables further automatic recovery while monitoring continues;
 *  - previous-ownership evidence for a no-player restart is valid for at most 120 seconds and is
 *    invalidated by conflicting playback, owner pause, music off, account change or session end.
 *
 * Residual race (documented limitation, not solvable with the Spotify Web API): Spotify has no
 * atomic compare-and-set on playback ownership. Another Spotify client can change playback between
 * the fresh revalidation read and Spotify accepting the command; this application only serializes
 * its own requests and revalidates as late as possible; it does not claim atomic ownership
 * verification.
 */

/** Session state as seen by the monitor. Every field is read fresh at each revalidation point. */
internal data class SpotifyMonitorState(
    val closed: Boolean = false,
    val lifecycle: Long = 0L,
    val musicEnabled: Boolean = false,
    val wantsPlayback: Boolean = false,
    val sessionAccount: String? = null,
    val savedAccountId: String? = null,
    val deviceId: String? = null,
    val ownedUri: String? = null,
    val renewalInProgress: Boolean = false
) {
    val accountMatches: Boolean get() = sessionAccount == savedAccountId
    val deviceEstablished: Boolean get() = deviceId != null && ownedUri != null
    val canRead: Boolean get() = !closed && musicEnabled && accountMatches && deviceEstablished && !renewalInProgress
    val canRecover: Boolean get() = canRead && wantsPlayback
}

/** Verdict of revalidating fresh Spotify evidence immediately before an automatic recovery command. */
internal enum class SpotifyRecoveryVerdict {
    ELIGIBLE,          // owned TV + playlist still paused or stalled: resume may proceed
    ELIGIBLE_RESTART,  // no active player, intended TV available: context restart may proceed
    ALREADY_PLAYING,   // owned playback is already active/progressing: no command needed
    OTHER_DEVICE,      // another device is playing: no command, ownership invalidated
    OTHER_CONTEXT,     // a different playlist is playing: no command, ownership invalidated
    NO_PLAYER,         // the TV player disappeared (or a paused player appeared): no command
    TV_UNAVAILABLE,    // intended TV missing from the device list: no command
    AMBIGUOUS          // evidence insufficient or conflicting: no command
}

/** Pure fresh-evidence revalidation rules used immediately before a recovery command. */
internal object SpotifyRecoveryRevalidation {
    /** Verdict for a resume command after a confirmed PAUSED or STALLED interruption. */
    fun forResume(fresh: SpotifyPlayback?, reference: SpotifyPlayback?, interruptedAs: SpotifyWatchClass,
                  deviceId: String, contextUri: String): SpotifyRecoveryVerdict {
        if (fresh == null) return SpotifyRecoveryVerdict.NO_PLAYER
        if (fresh.deviceId != deviceId) return SpotifyRecoveryVerdict.OTHER_DEVICE
        if (fresh.contextUri != contextUri) return SpotifyRecoveryVerdict.OTHER_CONTEXT
        if (!fresh.playing) return SpotifyRecoveryVerdict.ELIGIBLE
        if (interruptedAs != SpotifyWatchClass.STALLED) return SpotifyRecoveryVerdict.ALREADY_PLAYING
        val base = reference ?: return SpotifyRecoveryVerdict.AMBIGUOUS
        return when (stillStalled(base, fresh)) {
            true -> SpotifyRecoveryVerdict.ELIGIBLE
            false -> SpotifyRecoveryVerdict.ALREADY_PLAYING
            null -> SpotifyRecoveryVerdict.AMBIGUOUS
        }
    }

    /** Verdict for a fresh playback read before a no-player context restart. */
    fun forRestart(fresh: SpotifyPlayback?, deviceId: String, contextUri: String): SpotifyRecoveryVerdict {
        if (fresh == null) return SpotifyRecoveryVerdict.ELIGIBLE_RESTART
        if (fresh.deviceId != deviceId) return SpotifyRecoveryVerdict.OTHER_DEVICE
        if (fresh.contextUri != contextUri) return SpotifyRecoveryVerdict.OTHER_CONTEXT
        return if (fresh.playing) SpotifyRecoveryVerdict.ALREADY_PLAYING else SpotifyRecoveryVerdict.NO_PLAYER
    }

    /** Verdict for the fresh `/me/player/devices` response before a context restart. */
    fun forDevices(devices: List<SpotifyDevice>, configuredName: String, deviceId: String): SpotifyRecoveryVerdict {
        if (devices.any { it.active && it.id != deviceId }) return SpotifyRecoveryVerdict.OTHER_DEVICE
        val target = SpotifyRules.target(devices, configuredName) ?: return SpotifyRecoveryVerdict.TV_UNAVAILABLE
        if (target.id != deviceId) return SpotifyRecoveryVerdict.AMBIGUOUS
        return SpotifyRecoveryVerdict.ELIGIBLE_RESTART
    }

    /** true = still frozen on the same track; false = progressed or track changed; null = progress unavailable. */
    fun stillStalled(reference: SpotifyPlayback, fresh: SpotifyPlayback): Boolean? {
        if (fresh.track != reference.track) return false
        val from = reference.progressMs ?: return null
        val to = fresh.progressMs ?: return null
        val delta = to - from
        return delta in -SpotifyWatchdog.PROGRESS_RESET_MS..SpotifyWatchdog.PROGRESS_TOLERANCE_MS
    }
}

/** Spotify operations the monitor needs; the session implements them with `SpotifyAudio` and the operation report. */
internal interface SpotifyMonitorActions {
    /** Fresh playback read (GET /me/player); returns null when Spotify reports no active player. */
    fun readPlayback(report: SpotifyOperationReport): SpotifyPlayback?
    /** Fresh device list (GET /me/player/devices). */
    fun devices(report: SpotifyOperationReport): List<SpotifyDevice>
    /** Issues one resume command to the owned device. */
    fun resumePlay(report: SpotifyOperationReport, deviceId: String)
    /** Issues one playlist context restart to the owned device. */
    fun restartContext(report: SpotifyOperationReport, deviceId: String, playlistUri: String)
    /** Configured TV device name used for the device-list check. */
    fun configuredDeviceName(): String
    /** Maps an exception to the classified Spotify issue (AUTH when renewal is required). */
    fun issue(error: Exception): SpotifyIssue
}

/** Diagnostics sink; the session adapts the existing startup recorder and monitor status text. */
internal interface SpotifyMonitorSink {
    fun status(state: SpotifyWatchStatus, detail: String?, at: Long, event: String? = null)
    fun monitor(update: MonitorUpdate)
    fun exception(where: String, t: Throwable)
    fun recoveryAttempt(at: Long, detail: String)
    fun recoveryResult(at: Long, confirmed: Boolean, detail: String?)
    fun observation(playing: Boolean?, at: Long, reads: Int = 0)
    fun overlayStatus(text: String)
}

internal class SpotifyPlaybackMonitor(
    private val actions: SpotifyMonitorActions,
    private val state: () -> SpotifyMonitorState,
    private val sink: SpotifyMonitorSink,
    private val busy: () -> Boolean = { false },
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val watchdog: SpotifyWatchdog = SpotifyWatchdog(),
    private val normalIntervalMs: Long = SpotifyWatchdog.NORMAL_INTERVAL_MS,
    private val confirmDelayMs: Long = SpotifyWatchdog.CONFIRM_DELAY_MS,
    private val verifyIntervalMs: Long = SpotifyWatchdog.RECOVERY_CONFIRM_INTERVAL_MS,
    private val retryDelayMs: Long = RETRY_DELAY_MS,
    private val scheduleTick: (MonitorTickKind, Long) -> Unit = { _, _ -> },
    private val cancelTick: (MonitorTickKind) -> Unit = {},
    private val onPlaying: (SpotifyOperationReport) -> Unit = {}
) {
    companion object { const val RETRY_DELAY_MS = 5_000L }

    private val loop = MonitorLoop(normalIntervalMs, schedule = { kind, delay -> scheduleTick(kind, delay) },
        cancel = { kind -> cancelTick(kind) }, onError = { where, t -> recordException(where, t) })

    /**
     * Local lifecycle / command-dispatch boundary (Correction R2, finding 1 remainder).
     *
     * The worker holds this gate only for the final eligibility check, the attempt commit and the
     * attempt diagnostic record — never across a Spotify request — so the main UI thread can never
     * block on network I/O. Local lifecycle transitions (session end, account change, intentional
     * pause, music off, manual play, playlist change, renewal start) run inside [lifecycle], so a
     * transition either happens before the commit (the command is suppressed) or after it (the
     * command was already dispatched). Spotify's external ownership race remains separate and
     * unavoidable.
     */
    private val dispatchGate = Any()

    /**
     * Runs one local lifecycle transition (the session's volatile state mutation together with the
     * matching monitor notification) atomically with respect to the automatic recovery command
     * boundary. Never used for network I/O.
     */
    fun <T> lifecycle(block: () -> T): T = synchronized(dispatchGate) { block() }

    fun start() { loop.start() }
    fun stop() { loop.stop() }
    fun isStopped(): Boolean = loop.isStopped()
    fun runTick(kind: MonitorTickKind, body: () -> Long) = loop.runTick(kind, body)
    fun schedule(kind: MonitorTickKind, delayMs: Long) = scheduleTick(kind, delayMs)
    fun cancel(kind: MonitorTickKind) = cancelTick(kind)
    fun snapshot(): SpotifyWatchSnapshot = watchdog.snapshot()
    fun ownershipValidAt(now: Long): Boolean = watchdog.ownershipValidAt(now)

    private fun recordException(where: String, t: Throwable) {
        runCatching { sink.exception(where, t) }
        runCatching { sink.overlayStatus("Playback monitor recovered from an internal error.") }
    }

    private fun overlayText(): String {
        val s = watchdog.snapshot()
        return s.status.label + (s.detail?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
    }

    /** Starts monitoring: records the pending status and schedules the 60 s cadence. */
    fun begin() {
        sink.status(SpotifyWatchStatus.PENDING, "Waiting for the first playback check.", clock())
        sink.overlayStatus(SpotifyWatchStatus.PENDING.label)
        loop.start()
    }

    /** Main-thread tick entry. Returns the delay for the next normal tick. */
    fun onTick(kind: MonitorTickKind, submit: (MonitorTickKind) -> Unit): Long {
        val s = state()
        if (s.closed) return normalIntervalMs
        if (!s.canRead) { statusOnly(); return normalIntervalMs }
        if (busy()) {
            // Serialized Spotify access: never overlap requests; retry this tick shortly.
            if (kind != MonitorTickKind.NORMAL) scheduleTick(kind, retryDelayMs)
            return retryDelayMs
        }
        submit(kind)
        return normalIntervalMs
    }

    /** Records the current non-monitoring state without any Spotify request. */
    fun statusOnly() {
        val s = state()
        if (s.closed) return
        val now = clock()
        cancelTick(MonitorTickKind.CONFIRMATION)
        cancelTick(MonitorTickKind.RECOVERY_VERIFY)
        val status: SpotifyWatchStatus
        val detail: String
        when {
            !s.accountMatches -> {
                watchdog.invalidateOwnership()
                status = SpotifyWatchStatus.SUSPENDED_ACCOUNT
                detail = "The Spotify account changed; monitoring waits for the saved account."
            }
            !s.musicEnabled -> {
                watchdog.invalidateOwnership()
                status = SpotifyWatchStatus.SUSPENDED_MUSIC_OFF
                detail = "Music is switched off for this screensaver session."
            }
            s.renewalInProgress -> {
                watchdog.invalidatePending()
                status = SpotifyWatchStatus.WAITING_AUTH
                detail = "Spotify authorization renewal is in progress; recovery waits."
            }
            else -> {
                watchdog.invalidatePending()
                status = SpotifyWatchStatus.PENDING
                detail = "Waiting for the TV device and playlist context to be established."
            }
        }
        watchdog.suspend(status, detail)
        sink.status(status, detail, now)
        sink.overlayStatus(overlayText())
    }

    /** Worker-side tick: one fresh playback read, decision, bounded verification and (when allowed) recovery. */
    fun tick(kind: MonitorTickKind, report: SpotifyOperationReport) {
        val before = state()
        if (!before.canRead) { statusOnly(); return }
        var observed: SpotifyPlayback? = null
        var failure: Exception? = null
        try { observed = actions.readPlayback(report) } catch (e: Exception) { failure = e }
        val now = clock()
        val after = state()
        // Stale asynchronous response: the session ended or its lifecycle changed while the read was in flight.
        if (after.closed) return
        if (after.lifecycle != before.lifecycle) return
        if (!after.canRead) { statusOnly(); return }
        val issue = failure?.let { actions.issue(it) }
        val playback = if (failure == null) observed else null
        val pendingBefore = watchdog.snapshot().recoveryPending
        val decision = watchdog.record(SpotifyWatchInput(now, playback, issue, after.deviceId, after.ownedUri,
            after.musicEnabled, after.wantsPlayback, kind == MonitorTickKind.CONFIRMATION))
        val events = decision.events.toMutableList()
        if (playback != null && decision.classification == SpotifyWatchClass.PLAYING && issue == null) {
            sink.observation(true, now, 0)
            runCatching { onPlaying(report) }.onFailure { recordException("playing", it) }
        }
        resolveDiagnostics(pendingBefore, now)
        // Interruption confirmation scheduling (unchanged 15 s policy).
        if (decision.scheduleConfirmation) scheduleTick(MonitorTickKind.CONFIRMATION, confirmDelayMs)
        else if (decision.classification == SpotifyWatchClass.PLAYING || decision.classification == SpotifyWatchClass.OTHER_DEVICE ||
            decision.classification == SpotifyWatchClass.OTHER_CONTEXT) cancelTick(MonitorTickKind.CONFIRMATION)
        if (decision.action != SpotifyRecoveryAction.NONE) events += performRecovery(report, decision, playback, before.lifecycle)
        if (watchdog.snapshot().recoveryPending) scheduleTick(MonitorTickKind.RECOVERY_VERIFY, verifyIntervalMs)
        else cancelTick(MonitorTickKind.RECOVERY_VERIFY)
        persist(now, events)
    }

    /** Records the one-time result when a pending recovery resolved during this observation. */
    private fun resolveDiagnostics(pendingBefore: Boolean, now: Long) {
        if (!pendingBefore) return
        val s = watchdog.snapshot()
        if (s.recoveryPending) return
        if (s.lastRecoveryResult == "recovered") sink.recoveryResult(now, true, "Playback confirmed progressing on the TV")
        else sink.recoveryResult(now, false, "Recovery was not confirmed")
    }

    private fun persist(now: Long, events: List<String>) {
        // The snapshot and its diagnostic write are ordered with the local lifecycle transitions
        // under the dispatch gate (DEF-032): a record taken before a pause/music-off/account change/
        // session end can no longer be submitted after that transition's own status write and
        // overwrite it with a stale "recovering" state. The sink only enqueues; no I/O is held.
        synchronized(dispatchGate) {
            val s = watchdog.snapshot()
            sink.monitor(MonitorUpdate(
                at = now, state = s.status.code, detail = s.detail, classification = s.lastObserved?.code,
                checks = s.checks, lastCheckAt = s.lastCheckAt, lastSuccessAt = s.lastSuccessAt,
                interruptions = s.interruptions, lastInterruptionAt = s.lastInterruptionAt, lastInterruptionKind = s.lastInterruptionKind,
                recoveryAttempts = s.recoveryAttempts, lastRecoveryAt = s.lastRecoveryAt, lastRecoveryResult = s.lastRecoveryResult,
                events = events.distinct()))
            sink.overlayStatus(overlayText())
        }
    }

    /**
     * Revalidates fresh evidence and, only when the same owned TV and playlist remain eligible,
     * consumes one attempt and issues one command. Returns diagnostic events.
     */
    private fun performRecovery(report: SpotifyOperationReport, decision: SpotifyWatchDecision,
                                reference: SpotifyPlayback?, tickLifecycle: Long): List<String> {
        val s0 = state()
        val id = s0.deviceId
        val uri = s0.ownedUri
        if (id == null || uri == null)
            return abort("ambiguous", SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, "The intended TV or playlist is not established; no recovery command was sent.")
        if (!eligible(s0, tickLifecycle, id, uri)) return staleAbort(s0)

        // Fresh playback evidence immediately before any command (Finding 1).
        var fresh: SpotifyPlayback? = null
        val freshError: Exception? = try { fresh = actions.readPlayback(report); null } catch (e: Exception) { e }
        val s1 = state()
        if (s1.closed) return emptyList()
        if (!eligible(s1, tickLifecycle, id, uri)) return staleAbort(s1)
        if (freshError != null) {
            return if (actions.issue(freshError) == SpotifyIssue.AUTH)
                abort("auth", SpotifyWatchStatus.WAITING_AUTH, "Spotify authorization was rejected before recovery; no command was sent.")
            else abort("api_unavailable", SpotifyWatchStatus.WAITING_API, "Spotify could not be read before recovery; no command was sent.")
        }

        var baselineTrack: String? = null
        var baselineProgress: Long? = null
        when (decision.action) {
            SpotifyRecoveryAction.RESUME_PLAY -> {
                when (SpotifyRecoveryRevalidation.forResume(fresh, reference, decision.classification, id, uri)) {
                    SpotifyRecoveryVerdict.ELIGIBLE -> {
                        baselineTrack = fresh?.track
                        baselineProgress = fresh?.progressMs
                    }
                    SpotifyRecoveryVerdict.ALREADY_PLAYING ->
                        return abort("already_playing", SpotifyWatchStatus.MONITORING, "Playback is already active or progressing on the TV; no command was sent.")
                    SpotifyRecoveryVerdict.OTHER_DEVICE -> {
                        watchdog.invalidateOwnership()
                        return abort("other_device", SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE, "Another device became active before recovery; no command was sent.")
                    }
                    SpotifyRecoveryVerdict.OTHER_CONTEXT -> {
                        watchdog.invalidateOwnership()
                        return abort("other_context", SpotifyWatchStatus.SUSPENDED_OTHER_CONTEXT, "A different playlist became active before recovery; no command was sent.")
                    }
                    SpotifyRecoveryVerdict.NO_PLAYER ->
                        return abort("ambiguous", SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, "The TV player disappeared before recovery; no command was sent.")
                    else ->
                        return abort("ambiguous", SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, "Playback ownership could not be confirmed before recovery; no command was sent.")
                }
            }
            SpotifyRecoveryAction.RESTART_CONTEXT -> {
                if (!uri.startsWith("spotify:playlist:"))
                    return abort("ambiguous", SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, "The owned context is not a playlist; no playlist restart was sent.")
                when (SpotifyRecoveryRevalidation.forRestart(fresh, id, uri)) {
                    SpotifyRecoveryVerdict.ELIGIBLE_RESTART -> {}
                    SpotifyRecoveryVerdict.ALREADY_PLAYING ->
                        return abort("already_playing", SpotifyWatchStatus.MONITORING, "Playback is already active on the TV; no playlist restart was sent.")
                    SpotifyRecoveryVerdict.OTHER_DEVICE -> {
                        watchdog.invalidateOwnership()
                        return abort("other_device", SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE, "Another device became active before recovery; no playlist restart was sent.")
                    }
                    SpotifyRecoveryVerdict.OTHER_CONTEXT -> {
                        watchdog.invalidateOwnership()
                        return abort("other_context", SpotifyWatchStatus.SUSPENDED_OTHER_CONTEXT, "A different playlist became active before recovery; no playlist restart was sent.")
                    }
                    else ->
                        return abort("ambiguous", SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, "A Spotify player appeared before recovery; no playlist restart was sent.")
                }
            }
            SpotifyRecoveryAction.NONE -> return emptyList()
        }

        if (decision.action == SpotifyRecoveryAction.RESTART_CONTEXT) {
            // Fresh device availability check; another active device or a missing/changed TV suppresses the restart.
            val devices = try { actions.devices(report) } catch (e: Exception) {
                return if (actions.issue(e) == SpotifyIssue.AUTH)
                    abort("auth", SpotifyWatchStatus.WAITING_AUTH, "Spotify authorization was rejected while checking the TV; no playlist restart was sent.")
                else abort("api_unavailable", SpotifyWatchStatus.WAITING_API, "Spotify devices could not be checked before recovery; no playlist restart was sent.")
            }
            when (SpotifyRecoveryRevalidation.forDevices(devices, actions.configuredDeviceName(), id)) {
                SpotifyRecoveryVerdict.ELIGIBLE_RESTART -> {}
                SpotifyRecoveryVerdict.OTHER_DEVICE -> {
                    watchdog.invalidateOwnership()
                    return abort("other_device", SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE, "Another Spotify device became active before recovery; no playlist restart was sent.")
                }
                SpotifyRecoveryVerdict.TV_UNAVAILABLE ->
                    return abort("tv_unavailable", SpotifyWatchStatus.SUSPENDED_TV_UNAVAILABLE, "Recovery suspended — the TV is not available to Spotify.")
                else ->
                    return abort("device_changed", SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, "The TV Spotify device changed; no playlist restart was sent.")
            }
            // Fresh playback read confirming that no active player has appeared (last evidence before the restart).
            var finalRead: SpotifyPlayback? = null
            val finalError: Exception? = try { finalRead = actions.readPlayback(report); null } catch (e: Exception) { e }
            val s2 = state()
            if (s2.closed) return emptyList()
            if (!eligible(s2, tickLifecycle, id, uri)) return staleAbort(s2)
            if (finalError != null)
                return abort("api_unavailable", SpotifyWatchStatus.WAITING_API, "Spotify could not be read before recovery; no playlist restart was sent.")
            when (SpotifyRecoveryRevalidation.forRestart(finalRead, id, uri)) {
                SpotifyRecoveryVerdict.ELIGIBLE_RESTART -> {}
                SpotifyRecoveryVerdict.ALREADY_PLAYING ->
                    return abort("already_playing", SpotifyWatchStatus.MONITORING, "Playback is already active on the TV; no playlist restart was sent.")
                SpotifyRecoveryVerdict.OTHER_DEVICE -> {
                    watchdog.invalidateOwnership()
                    return abort("other_device", SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE, "Another device became active before recovery; no playlist restart was sent.")
                }
                SpotifyRecoveryVerdict.OTHER_CONTEXT -> {
                    watchdog.invalidateOwnership()
                    return abort("other_context", SpotifyWatchStatus.SUSPENDED_OTHER_CONTEXT, "A different playlist became active before recovery; no playlist restart was sent.")
                }
                else ->
                    return abort("ambiguous", SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, "A Spotify player appeared before recovery; no playlist restart was sent.")
            }
            // Previous-ownership evidence must be at most 120 seconds old immediately before the restart.
            if (!watchdog.ownershipValidAt(clock()))
                return abort("ambiguous", SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, "Recent playback on the TV was not established within 120 seconds; no playlist restart was sent.")
        }

        // Command-dispatch boundary (Correction R2, Finding 1 remainder): the final local eligibility
        // revalidation, the attempt commit and the committed diagnostic records are one critical
        // section against the local lifecycle transitions, which run inside lifecycle { ... }.
        // No network call is made while the gate is held, so the main UI thread never waits for
        // Spotify I/O. A lifecycle transition that wins the gate suppresses the command without
        // consuming an attempt; a transition that arrives after this commit is a command that was
        // already dispatched (it cannot be recalled) and is recorded as such.
        val attemptAt = clock()
        var dispatched = false
        var abortEvents: List<String>? = null
        synchronized(dispatchGate) {
            val finalState = state()
            when {
                finalState.closed -> {}
                !eligible(finalState, tickLifecycle, id, uri) -> abortEvents = staleAbort(finalState)
                watchdog.beginRecoveryAttempt(decision.action, attemptAt, baselineTrack, baselineProgress) -> {
                    // The attempt diagnostic and the monitor record of the commit are persisted before
                    // the gate is released, so a later local lifecycle change cannot discard or
                    // rewrite the evidence of a dispatched command.
                    val commitEvents = listOf("recovery:${decision.action.code}")
                    sink.recoveryAttempt(attemptAt, if (decision.action == SpotifyRecoveryAction.RESUME_PLAY)
                        "Requested playback resume after a confirmed unexpected interruption"
                    else "Requested playlist restart after a confirmed unexpected interruption")
                    persist(attemptAt, commitEvents)
                    dispatched = true
                }
                else -> {}
            }
        }
        abortEvents?.let { return it }
        if (!dispatched) return emptyList()
        val events = mutableListOf<String>()
        try {
            when (decision.action) {
                SpotifyRecoveryAction.RESUME_PLAY -> actions.resumePlay(report, id)
                SpotifyRecoveryAction.RESTART_CONTEXT -> actions.restartContext(report, id, uri)
                SpotifyRecoveryAction.NONE -> {}
            }
        } catch (e: Exception) {
            sink.recoveryResult(clock(), false, "Recovery request rejected")
            events += watchdog.finalizeRecoveryFailure().events
            return events
        }
        // Bounded follow-up reads confirm the recovery; the attempt stays pending until then.
        scheduleTick(MonitorTickKind.RECOVERY_VERIFY, verifyIntervalMs)
        return events
    }

    private fun eligible(s: SpotifyMonitorState, lifecycle: Long, deviceId: String, contextUri: String): Boolean =
        !s.closed && s.lifecycle == lifecycle && s.musicEnabled && s.wantsPlayback && s.accountMatches &&
            !s.renewalInProgress && s.deviceId == deviceId && s.ownedUri == contextUri

    /** Records why a recovery was suppressed because the local session state changed; no attempt is consumed. */
    private fun staleAbort(s: SpotifyMonitorState): List<String> = when {
        !s.accountMatches -> {
            watchdog.invalidateOwnership()
            abort("account_changed", SpotifyWatchStatus.SUSPENDED_ACCOUNT, "The Spotify account changed before recovery; no command was sent.")
        }
        !s.musicEnabled -> {
            watchdog.invalidateOwnership()
            abort("music_off", SpotifyWatchStatus.SUSPENDED_MUSIC_OFF, "Music was switched off before recovery; no command was sent.")
        }
        s.renewalInProgress ->
            abort("auth", SpotifyWatchStatus.WAITING_AUTH, "Spotify authorization renewal started before recovery; no command was sent.")
        !s.wantsPlayback -> {
            watchdog.invalidateOwnership()
            abort("owner_paused", SpotifyWatchStatus.SUSPENDED_PAUSED, "Music was paused in the ScreenSaver overlay; no recovery command was sent.")
        }
        else ->
            abort("stale", SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, "The screensaver session changed before recovery; no command was sent.")
    }

    private fun abort(code: String, status: SpotifyWatchStatus, text: String): List<String> =
        watchdog.abortAttempt(code, status, text).events

    /** Records a confirmed good start (owned playback observed) for later no-player ownership evidence. */
    fun notePlaying(at: Long = clock()) { synchronized(dispatchGate) { watchdog.notePlaying(at) } }

    /** Owner paused playback in the ScreenSaver overlay: suppress recovery, invalidate pending verification and ownership. */
    fun ownerPaused(at: Long = clock()) {
        synchronized(dispatchGate) {
            cancelTick(MonitorTickKind.CONFIRMATION)
            cancelTick(MonitorTickKind.RECOVERY_VERIFY)
            watchdog.invalidateOwnership()
            val detail = "Music was paused in the ScreenSaver overlay; automatic recovery stays off."
            watchdog.suspend(SpotifyWatchStatus.SUSPENDED_PAUSED, detail)
            sink.status(SpotifyWatchStatus.SUSPENDED_PAUSED, detail, at, "suppressed:owner_paused")
            sink.overlayStatus(overlayText())
        }
    }

    /** Music was switched off in the overlay: invalidate ownership and pending verification. */
    fun musicSwitchedOff(at: Long = clock()) {
        synchronized(dispatchGate) {
            cancelTick(MonitorTickKind.CONFIRMATION)
            cancelTick(MonitorTickKind.RECOVERY_VERIFY)
            watchdog.invalidateOwnership()
            val detail = "Music is switched off for this screensaver session."
            watchdog.suspend(SpotifyWatchStatus.SUSPENDED_MUSIC_OFF, detail)
            sink.status(SpotifyWatchStatus.SUSPENDED_MUSIC_OFF, detail, at, "suppressed:music_off")
            sink.overlayStatus(overlayText())
        }
    }

    /** The Spotify account changed: invalidate ownership and pending verification. */
    fun accountChanged(at: Long = clock()) {
        synchronized(dispatchGate) {
            cancelTick(MonitorTickKind.CONFIRMATION)
            cancelTick(MonitorTickKind.RECOVERY_VERIFY)
            watchdog.invalidateOwnership()
            val detail = "The Spotify account changed; monitoring waits for the new account."
            watchdog.suspend(SpotifyWatchStatus.SUSPENDED_ACCOUNT, detail)
            sink.status(SpotifyWatchStatus.SUSPENDED_ACCOUNT, detail, at, "suppressed:account_changed")
            sink.overlayStatus(overlayText())
        }
    }

    /** The owner started or resumed playback manually or changed the owned playlist: pending verification is stale. */
    fun invalidatePending() {
        synchronized(dispatchGate) {
            watchdog.invalidatePending()
            cancelTick(MonitorTickKind.CONFIRMATION)
            cancelTick(MonitorTickKind.RECOVERY_VERIFY)
        }
    }

    /** Session end: stop timers and record the terminal monitoring status. */
    fun ended(at: Long = clock()) {
        synchronized(dispatchGate) {
            loop.stop()
            watchdog.markStopped()
            sink.status(SpotifyWatchStatus.STOPPED, null, at, "monitor_stopped")
            sink.overlayStatus(SpotifyWatchStatus.STOPPED.label)
        }
    }
}
