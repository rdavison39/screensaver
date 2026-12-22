package ca.thedavisons.screensaver

/**
 * Pure, JVM-testable playback monitoring and bounded recovery policy for one screensaver session.
 * No Android or Spotify network calls occur here; the monitor supplies each observation and
 * performs any command this policy allows. All public methods are synchronized because the
 * session invokes them from the main thread and from the serialized Spotify worker.
 *
 * Correction R1 (independent review findings 1-3): recovery attempts are only consumed when a
 * command is actually issued (`beginRecoveryAttempt`, called by the recovery orchestration after
 * fresh ownership revalidation); a pending attempt stays pending until bounded follow-up
 * observations show owned playback with advancing progress or a valid track transition; and the
 * previous-ownership validity window for a no-player context restart is 120 seconds, invalidated
 * immediately by conflicting playback, owner pause, music off, account change or session end.
 */
internal enum class SpotifyWatchClass(val code: String, val label: String) {
    PLAYING("playing", "Playing"),
    STALLED("stalled", "Playback progress frozen"),
    PAUSED("paused", "Paused on the TV"),
    NO_PLAYER("no_player", "No active Spotify player"),
    OTHER_DEVICE("other_device", "Playing on another device"),
    OTHER_CONTEXT("other_context", "Playing a different playlist"),
    AUTH("auth", "Authorization needs renewal"),
    RATE_LIMIT("rate_limit", "Spotify rate limit"),
    UNREACHABLE("unreachable", "Spotify could not be reached"),
    API_ERROR("api_error", "Spotify API error");

    companion object {
        fun from(code: String?): SpotifyWatchClass? = entries.firstOrNull { it.code == code }
    }
}

/** Owner-friendly playback-monitor status codes (persisted as sanitized text). */
internal enum class SpotifyWatchStatus(val code: String, val label: String) {
    PENDING("pending", "Waiting for first playback check"),
    MONITORING("monitoring", "Monitoring normally"),
    CONFIRMING("confirming", "Confirming playback interruption"),
    RECOVERING("recovering", "Attempting playback recovery"),
    RECOVERED("recovered", "Playback successfully recovered"),
    RECOVERY_FAILED("recovery_failed", "Recovery unsuccessful"),
    SUSPENDED_OTHER_DEVICE("suspended_other_device", "Recovery suspended — another device is playing"),
    SUSPENDED_OTHER_CONTEXT("suspended_other_context", "Recovery suspended — another playlist is playing"),
    SUSPENDED_PAUSED("suspended_paused", "Recovery suspended — music intentionally paused"),
    SUSPENDED_MUSIC_OFF("suspended_music_off", "Recovery suspended — music is switched off"),
    SUSPENDED_ACCOUNT("suspended_account", "Recovery suspended — the Spotify account changed"),
    SUSPENDED_TV_UNAVAILABLE("suspended_tv_unavailable", "Recovery suspended — the TV is not available to Spotify"),
    SUSPENDED_AMBIGUOUS("suspended_ambiguous", "Recovery suspended — playback ownership is ambiguous"),
    SUSPENDED_SPACING("suspended_spacing", "Recovery suspended — waiting before the next attempt"),
    LIMIT_REACHED("limit_reached", "Recovery limit reached"),
    WAITING_API("waiting_api", "Waiting for Spotify API availability"),
    WAITING_AUTH("waiting_auth", "Waiting for Spotify authorization renewal"),
    STOPPED("stopped", "Monitoring stopped — screensaver ended"),
    UNKNOWN("unknown", "Not recorded");

    fun suspendsRecovery(): Boolean = this in setOf(
        SUSPENDED_OTHER_DEVICE, SUSPENDED_OTHER_CONTEXT, SUSPENDED_PAUSED, SUSPENDED_MUSIC_OFF,
        SUSPENDED_ACCOUNT, SUSPENDED_TV_UNAVAILABLE, SUSPENDED_AMBIGUOUS, SUSPENDED_SPACING,
        LIMIT_REACHED, RECOVERY_FAILED, WAITING_API, WAITING_AUTH)

    companion object {
        fun from(code: String?): SpotifyWatchStatus = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

internal enum class SpotifyRecoveryAction(val code: String) {
    NONE("none"), RESUME_PLAY("resume_play"), RESTART_CONTEXT("restart_context")
}

internal data class SpotifyWatchInput(
    val now: Long,
    val playback: SpotifyPlayback?,
    val failure: SpotifyIssue? = null,
    val deviceId: String?,
    val contextUri: String?,
    val musicEnabled: Boolean,
    val wantsPlayback: Boolean,
    val confirmation: Boolean = false
)

internal data class SpotifyWatchDecision(
    val classification: SpotifyWatchClass,
    val confirmedInterruption: Boolean,
    val scheduleConfirmation: Boolean,
    val action: SpotifyRecoveryAction,
    val status: SpotifyWatchStatus,
    val detail: String?,
    val events: List<String> = emptyList()
)

internal data class SpotifyWatchSnapshot(
    val checks: Int, val lastCheckAt: Long?, val lastSuccessAt: Long?, val lastObserved: SpotifyWatchClass?,
    val lastClassification: SpotifyWatchClass?, val lastPlayingAt: Long?, val interruptions: Int,
    val lastInterruptionAt: Long?, val lastInterruptionKind: String?, val recoveryAttempts: Int,
    val lastRecoveryAt: Long?, val recoveryPending: Boolean, val recoveryDisabled: Boolean,
    val recoveryDisabledReason: String?, val lastRecoveryResult: String?, val status: SpotifyWatchStatus,
    val detail: String?, val suspendReason: String?
)

/** Which monitor tick is running: the 60 s cadence, the 15 s interruption confirmation, or a bounded recovery follow-up read. */
internal enum class MonitorTickKind { NORMAL, CONFIRMATION, RECOVERY_VERIFY }

internal class SpotifyWatchdog(
    private val minRecoverySpacingMs: Long = MIN_RECOVERY_SPACING_MS,
    private val maxRecoveryAttempts: Int = MAX_RECOVERY_ATTEMPTS,
    private val ownershipWindowMs: Long = OWNERSHIP_WINDOW_MS,
    private val verifyWindowMs: Long = RECOVERY_CONFIRM_WINDOW_MS
) {
    companion object {
        const val NORMAL_INTERVAL_MS = 60_000L
        const val CONFIRM_DELAY_MS = 15_000L
        const val MIN_RECOVERY_SPACING_MS = 300_000L
        const val MAX_RECOVERY_ATTEMPTS = 2
        /** Previous-ownership evidence (verified owned playback) is valid for at most 120 seconds. */
        const val OWNERSHIP_WINDOW_MS = 120_000L
        /** Interval between bounded follow-up observations that verify a recovery command. */
        const val RECOVERY_CONFIRM_INTERVAL_MS = 15_000L
        /** Bounded confirmation period for one recovery attempt (about six follow-up observations). */
        const val RECOVERY_CONFIRM_WINDOW_MS = 90_000L
        const val PROGRESS_TOLERANCE_MS = 1_000L
        const val PROGRESS_RESET_MS = 2_000L
        const val MIN_STALL_ELAPSED_MS = 5_000L
    }

    private val successClasses = setOf(
        SpotifyWatchClass.PLAYING, SpotifyWatchClass.STALLED, SpotifyWatchClass.PAUSED,
        SpotifyWatchClass.NO_PLAYER, SpotifyWatchClass.OTHER_DEVICE, SpotifyWatchClass.OTHER_CONTEXT)

    private var checks = 0
    private var lastCheckAt: Long? = null
    private var lastSuccessAt: Long? = null
    private var lastObserved: SpotifyWatchClass? = null
    private var lastClassification: SpotifyWatchClass? = null
    private var lastPlayingAt: Long? = null
    private var interruptions = 0
    private var lastInterruptionAt: Long? = null
    private var lastInterruptionKind: String? = null
    private var recoveryAttempts = 0
    private var lastRecoveryAt: Long? = null
    private var recoveryPending = false
    private var recoveryPendingAt: Long? = null
    private var recoveryBaselineTrack: String? = null
    private var recoveryBaselineProgress: Long? = null
    private var recoveryDisabled = false
    private var recoveryDisabledReason: String? = null
    private var lastRecoveryResult: String? = null
    private var status = SpotifyWatchStatus.PENDING
    private var detail: String? = null
    private var suspendReason: String? = null
    // Internal episode and progress tracking.
    private var activeInterruption: SpotifyWatchClass? = null
    private var lastSampleTrack: String? = null
    private var lastSampleProgress: Long? = null
    private var lastSampleAt: Long? = null
    private var lastSampleOwnedPlaying = false
    private var lastEmittedStatus: SpotifyWatchStatus? = null

    @Synchronized
    fun snapshot(): SpotifyWatchSnapshot = SpotifyWatchSnapshot(
        checks, lastCheckAt, lastSuccessAt, lastObserved, lastClassification, lastPlayingAt,
        interruptions, lastInterruptionAt, lastInterruptionKind, recoveryAttempts, lastRecoveryAt,
        recoveryPending, recoveryDisabled, recoveryDisabledReason, lastRecoveryResult, status, detail, suspendReason)

    /** Records a confirmed good start so a later "no active player" has recent ownership evidence. */
    @Synchronized
    fun notePlaying(at: Long) {
        lastPlayingAt = at
        lastObserved = SpotifyWatchClass.PLAYING
    }

    /** True when verified owned playback was observed within the ownership validity window. */
    @Synchronized
    fun ownershipValidAt(now: Long): Boolean {
        val at = lastPlayingAt ?: return false
        return now - at in 0..ownershipWindowMs
    }

    private fun resetProgressSample() {
        lastSampleTrack = null
        lastSampleProgress = null
        lastSampleAt = null
        lastSampleOwnedPlaying = false
    }

    private fun clearPending() {
        recoveryPending = false
        recoveryPendingAt = null
        recoveryBaselineTrack = null
        recoveryBaselineProgress = null
    }

    private fun observe(p: SpotifyPlayback?, deviceId: String?, contextUri: String?, now: Long): SpotifyWatchClass {
        if (p == null) { resetProgressSample(); return SpotifyWatchClass.NO_PLAYER }
        if (deviceId == null || contextUri == null || p.deviceId != deviceId) { resetProgressSample(); return SpotifyWatchClass.OTHER_DEVICE }
        if (p.contextUri != contextUri) { resetProgressSample(); return SpotifyWatchClass.OTHER_CONTEXT }
        if (!p.playing) { resetProgressSample(); return SpotifyWatchClass.PAUSED }
        // Owned and reporting playing: detect frozen progress only for the same track on consecutive samples.
        val prevTrack = lastSampleTrack; val prevProgress = lastSampleProgress; val prevAt = lastSampleAt
        var stalled = false
        if (lastSampleOwnedPlaying && prevTrack == p.track && prevProgress != null && p.progressMs != null && prevAt != null) {
            val elapsed = now - prevAt
            val advanced = p.progressMs - prevProgress
            if (elapsed >= MIN_STALL_ELAPSED_MS && advanced > -PROGRESS_RESET_MS && advanced <= PROGRESS_TOLERANCE_MS) stalled = true
        }
        lastSampleTrack = p.track; lastSampleProgress = p.progressMs; lastSampleAt = now; lastSampleOwnedPlaying = true
        return if (stalled) SpotifyWatchClass.STALLED else SpotifyWatchClass.PLAYING
    }

    @Synchronized
    fun record(input: SpotifyWatchInput): SpotifyWatchDecision {
        val now = input.now
        checks += 1
        lastCheckAt = now
        val failure = input.failure
        if (failure != null) {
            val events = mutableListOf<String>()
            if (finalizeExpiredPending(now)) events += "recovery_unconfirmed"
            val decision = recordFailure(failure)
            return if (events.isEmpty()) decision else decision.copy(events = events + decision.events)
        }
        val cls = observe(input.playback, input.deviceId, input.contextUri, now)
        val previousClass = lastClassification
        lastClassification = cls
        lastSuccessAt = now
        if (cls in successClasses) lastObserved = cls

        val events = mutableListOf<String>()

        // A pending recovery that is still unconfirmed when the bounded period expires fails once.
        val expiredNow = recoveryPending && finalizeExpiredPending(now)
        if (expiredNow) events += "recovery_unconfirmed"

        // Resolve a pending recovery attempt against this observation (Finding 2): owned playback must
        // show advancing progress or a valid track transition; a single is_playing=true is not enough.
        var recoveredNow = false
        if (recoveryPending) {
            when (cls) {
                SpotifyWatchClass.PLAYING -> {
                    val playback = input.playback
                    lastPlayingAt = now
                    if (playback != null && verificationConfirms(playback)) {
                        clearPending()
                        lastRecoveryResult = "recovered"
                        recoveredNow = true
                    }
                }
                SpotifyWatchClass.OTHER_DEVICE, SpotifyWatchClass.OTHER_CONTEXT -> {
                    failPending("another device or playlist became active after the recovery request")
                    events += "recovery_unconfirmed"
                }
                else -> { /* paused, no player or stalled while pending: keep waiting inside the bounded period */ }
            }
        }
        // Owner-controlled states are never interruptions; they invalidate pending verification and
        // previous ownership evidence without recording a failure.
        if (cls in setOf(SpotifyWatchClass.PAUSED, SpotifyWatchClass.NO_PLAYER, SpotifyWatchClass.STALLED) &&
            (!input.musicEnabled || !input.wantsPlayback)) {
            clearPending()
            activeInterruption = null
            lastPlayingAt = null
        }
        // Conflicting playback invalidates previous ownership evidence immediately (Finding 3).
        if (cls == SpotifyWatchClass.OTHER_DEVICE || cls == SpotifyWatchClass.OTHER_CONTEXT) lastPlayingAt = null

        return when (cls) {
            SpotifyWatchClass.PLAYING -> {
                if (recoveryPending) {
                    // Still confirming: owned playback is reported, but progress has not advanced yet.
                    activeInterruption = null
                    suspendReason = null
                    status = SpotifyWatchStatus.RECOVERING
                    detail = "Playback is active on the TV; confirming playback progress before completing recovery."
                    lastEmittedStatus = status
                    return SpotifyWatchDecision(cls, false, false, SpotifyRecoveryAction.NONE, status, detail, events)
                }
                lastPlayingAt = now
                activeInterruption = null
                detail = when {
                    recoveredNow -> "Playback resumed and is progressing."
                    expiredNow -> "Recovery was not confirmed within the confirmation period; further automatic recovery is disabled for this session."
                    else -> null
                }
                suspendReason = if (expiredNow) detail else null
                status = when {
                    recoveredNow -> SpotifyWatchStatus.RECOVERED
                    expiredNow -> SpotifyWatchStatus.RECOVERY_FAILED
                    else -> SpotifyWatchStatus.MONITORING
                }
                val previousEmitted = lastEmittedStatus
                lastEmittedStatus = status
                val event = when {
                    recoveredNow -> "recovered"
                    expiredNow -> null
                    previousClass == SpotifyWatchClass.PLAYING && previousEmitted == status -> null
                    else -> "playing"
                }
                if (event != null) events += event
                SpotifyWatchDecision(cls, false, false, SpotifyRecoveryAction.NONE, status, detail, events)
            }
            SpotifyWatchClass.OTHER_DEVICE, SpotifyWatchClass.OTHER_CONTEXT -> {
                activeInterruption = null
                val st = if (cls == SpotifyWatchClass.OTHER_DEVICE) SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE else SpotifyWatchStatus.SUSPENDED_OTHER_CONTEXT
                val text = if (cls == SpotifyWatchClass.OTHER_DEVICE)
                    "Another Spotify device is playing; passive monitoring continues and playback is not reclaimed."
                else "A different playlist is playing on the TV; passive monitoring continues and playback is not reclaimed."
                suspendReason = text
                status = st
                detail = text
                val previousEmitted = lastEmittedStatus
                lastEmittedStatus = st
                if (previousEmitted != st) events += "suspended:${cls.code}"
                SpotifyWatchDecision(cls, false, false, SpotifyRecoveryAction.NONE, st, text, events)
            }
            SpotifyWatchClass.PAUSED, SpotifyWatchClass.NO_PLAYER, SpotifyWatchClass.STALLED -> {
                if (!input.musicEnabled || !input.wantsPlayback) {
                    activeInterruption = null
                    val st = if (!input.musicEnabled) SpotifyWatchStatus.SUSPENDED_MUSIC_OFF else SpotifyWatchStatus.SUSPENDED_PAUSED
                    val text = if (!input.musicEnabled) "Music is switched off for this screensaver session."
                        else "Music was paused in the ScreenSaver overlay; automatic recovery stays off."
                    status = st
                    detail = text
                    suspendReason = text
                    val previousEmitted = lastEmittedStatus
                    lastEmittedStatus = st
                    val code = if (!input.musicEnabled) "music_off" else "owner_paused"
                    if (previousEmitted != st) events += "suppressed:$code"
                    SpotifyWatchDecision(cls, false, false, SpotifyRecoveryAction.NONE, st, text, events)
                } else handleInterruption(input, cls, now, events)
            }
            else -> SpotifyWatchDecision(cls, false, false, SpotifyRecoveryAction.NONE, status, detail, events)
        }
    }

    /** Confirms a pending recovery from one owned playing observation (advancing progress or track change). */
    private fun verificationConfirms(p: SpotifyPlayback): Boolean {
        val baseTrack = recoveryBaselineTrack
        if (baseTrack == null) {
            // No reference yet (for example after a context restart): adopt this observation as the reference.
            recoveryBaselineTrack = p.track
            recoveryBaselineProgress = p.progressMs
            return false
        }
        if (p.track != baseTrack) return true
        val from = recoveryBaselineProgress
        val to = p.progressMs
        if (from == null) {
            if (to != null) recoveryBaselineProgress = to
            return false
        }
        if (to == null) return false
        val delta = to - from
        return delta > PROGRESS_TOLERANCE_MS || delta < -PROGRESS_RESET_MS
    }

    private fun failPending(reason: String) {
        clearPending()
        lastRecoveryResult = "unconfirmed"
        recoveryDisabled = true
        recoveryDisabledReason = reason
    }

    private fun finalizeExpiredPending(now: Long): Boolean {
        val at = recoveryPendingAt
        if (!recoveryPending || at == null || now - at <= verifyWindowMs) return false
        failPending("the recovery request was not confirmed within the confirmation period")
        return true
    }

    private fun recordFailure(failure: SpotifyIssue): SpotifyWatchDecision {
        val cls = when (failure) {
            SpotifyIssue.AUTH -> SpotifyWatchClass.AUTH
            SpotifyIssue.RATE_LIMIT -> SpotifyWatchClass.RATE_LIMIT
            SpotifyIssue.TIMEOUT, SpotifyIssue.NETWORK, SpotifyIssue.TLS -> SpotifyWatchClass.UNREACHABLE
            else -> SpotifyWatchClass.API_ERROR
        }
        val changed = lastClassification != cls
        lastClassification = cls
        resetProgressSample()
        val st = if (cls == SpotifyWatchClass.AUTH) SpotifyWatchStatus.WAITING_AUTH else SpotifyWatchStatus.WAITING_API
        val text = when (cls) {
            SpotifyWatchClass.AUTH -> "Spotify authorization was rejected; recovery waits for renewal."
            SpotifyWatchClass.RATE_LIMIT -> "Spotify asked to wait before retrying; recovery is paused."
            SpotifyWatchClass.UNREACHABLE -> "Spotify could not be reached; monitoring will retry."
            else -> "Spotify returned an unexpected response; monitoring will retry."
        }
        val previous = status
        status = st
        detail = text
        suspendReason = text
        lastEmittedStatus = st
        // Failed checks never confirm an interruption and never consume a recovery attempt.
        val events = if (changed || previous != st) listOf("api_failure:${cls.code}") else emptyList()
        return SpotifyWatchDecision(cls, false, false, SpotifyRecoveryAction.NONE, st, text, events)
    }

    private fun handleInterruption(input: SpotifyWatchInput, cls: SpotifyWatchClass, now: Long, carried: List<String>): SpotifyWatchDecision {
        val events = carried.toMutableList()
        if (recoveryPending) {
            // A recovery attempt is already pending verification: never start a second attempt.
            status = SpotifyWatchStatus.RECOVERING
            detail = "Recovery requested; confirming playback progress."
            lastEmittedStatus = status
            return SpotifyWatchDecision(cls, false, false, SpotifyRecoveryAction.NONE, status, detail, events)
        }
        val continuing = activeInterruption != null
        if (!continuing && !input.confirmation) {
            // First suspicion: a confirmation check runs about 15 seconds later.
            val previousEmitted = lastEmittedStatus
            status = SpotifyWatchStatus.CONFIRMING
            detail = "Playback interruption suspected (${cls.label.lowercase()}); confirming in about 15 seconds."
            lastEmittedStatus = SpotifyWatchStatus.CONFIRMING
            if (previousEmitted != SpotifyWatchStatus.CONFIRMING) events += "confirmation:${cls.code}"
            return SpotifyWatchDecision(cls, false, true, SpotifyRecoveryAction.NONE, status, detail, events)
        }
        var newEpisode = false
        if (!continuing) {
            activeInterruption = cls
            interruptions += 1
            lastInterruptionAt = now
            lastInterruptionKind = cls.code
            newEpisode = true
        }
        if (newEpisode) events += "interruption:${cls.code}"
        val previousEmitted = lastEmittedStatus
        var action = SpotifyRecoveryAction.NONE
        var suppressionCode: String? = null
        var suppressionText: String? = null
        val nextStatus: SpotifyWatchStatus
        val text: String
        when {
            !input.musicEnabled -> {
                suppressionCode = "music_off"
                text = "Music is switched off for this screensaver session."
                suppressionText = text
                nextStatus = SpotifyWatchStatus.SUSPENDED_MUSIC_OFF
            }
            !input.wantsPlayback -> {
                suppressionCode = "owner_paused"
                text = "Music was paused in the ScreenSaver overlay; automatic recovery stays off."
                suppressionText = text
                nextStatus = SpotifyWatchStatus.SUSPENDED_PAUSED
            }
            recoveryDisabled -> {
                if (recoveryDisabledReason == "limit") {
                    suppressionCode = "limit_reached"
                    text = "The limit of two automatic recovery attempts for this session was reached."
                    nextStatus = SpotifyWatchStatus.LIMIT_REACHED
                } else {
                    suppressionCode = "recovery_disabled"
                    text = "A previous recovery was not confirmed; further automatic recovery is disabled for this session."
                    nextStatus = SpotifyWatchStatus.RECOVERY_FAILED
                }
                suppressionText = text
            }
            recoveryAttempts >= maxRecoveryAttempts -> {
                recoveryDisabled = true
                recoveryDisabledReason = "limit"
                suppressionCode = "limit_reached"
                text = "The limit of two automatic recovery attempts for this session was reached."
                suppressionText = text
                nextStatus = SpotifyWatchStatus.LIMIT_REACHED
            }
            input.deviceId == null || input.contextUri == null -> {
                suppressionCode = "ambiguous"
                text = "The intended TV or playlist is not established; no recovery command was sent."
                suppressionText = text
                nextStatus = SpotifyWatchStatus.SUSPENDED_AMBIGUOUS
            }
            cls == SpotifyWatchClass.NO_PLAYER && (lastPlayingAt == null || now - (lastPlayingAt ?: 0L) > ownershipWindowMs) -> {
                suppressionCode = "ambiguous"
                text = "Recent playback on the TV was not established within 120 seconds; no playlist restart was sent."
                suppressionText = text
                nextStatus = SpotifyWatchStatus.SUSPENDED_AMBIGUOUS
            }
            lastRecoveryAt != null && now - (lastRecoveryAt ?: 0L) < minRecoverySpacingMs -> {
                suppressionCode = "spacing"
                text = "At least five minutes are required between recovery attempts; waiting before the next attempt."
                suppressionText = text
                nextStatus = SpotifyWatchStatus.SUSPENDED_SPACING
            }
            else -> {
                action = if (cls == SpotifyWatchClass.NO_PLAYER) SpotifyRecoveryAction.RESTART_CONTEXT else SpotifyRecoveryAction.RESUME_PLAY
                nextStatus = SpotifyWatchStatus.RECOVERING
                text = if (action == SpotifyRecoveryAction.RESUME_PLAY)
                    "Playback interruption confirmed; revalidating playback ownership before resuming."
                else "Playback interruption confirmed; revalidating the TV and playback state before a playlist restart."
            }
        }
        status = nextStatus
        detail = text
        suspendReason = suppressionText
        lastEmittedStatus = nextStatus
        if (action == SpotifyRecoveryAction.NONE && suppressionCode != null && (newEpisode || previousEmitted != nextStatus))
            events += "suppressed:$suppressionCode"
        return SpotifyWatchDecision(cls, newEpisode, false, action, nextStatus, text, events)
    }

    /**
     * Consumes one recovery attempt and marks the verification pending. Called by the monitor only
     * after the fresh revalidation succeeded and immediately before the command is issued.
     */
    @Synchronized
    fun beginRecoveryAttempt(action: SpotifyRecoveryAction, at: Long, baselineTrack: String?, baselineProgress: Long?): Boolean {
        if (action == SpotifyRecoveryAction.NONE) return false
        if (recoveryPending || recoveryDisabled) return false
        if (recoveryAttempts >= maxRecoveryAttempts) return false
        val last = lastRecoveryAt
        if (last != null && at - last < minRecoverySpacingMs) return false
        recoveryAttempts += 1
        lastRecoveryAt = at
        recoveryPending = true
        recoveryPendingAt = at
        recoveryBaselineTrack = baselineTrack
        recoveryBaselineProgress = baselineProgress
        lastRecoveryResult = "requested"
        status = SpotifyWatchStatus.RECOVERING
        detail = if (action == SpotifyRecoveryAction.RESUME_PLAY)
            "Requested playback resume from the TV; confirming playback progress."
        else "Requested playlist restart on the TV; confirming playback progress."
        suspendReason = null
        lastEmittedStatus = status
        return true
    }

    /** The recovery command itself was rejected; the attempt is consumed and automatic recovery stops. */
    @Synchronized
    fun finalizeRecoveryFailure(): SpotifyWatchDecision {
        clearPending()
        recoveryDisabled = true
        recoveryDisabledReason = "request failed"
        lastRecoveryResult = "failed"
        status = SpotifyWatchStatus.RECOVERY_FAILED
        detail = "The recovery request failed; further automatic recovery is disabled for this session."
        suspendReason = detail
        lastEmittedStatus = status
        return SpotifyWatchDecision(lastClassification ?: SpotifyWatchClass.PAUSED, false, false,
            SpotifyRecoveryAction.NONE, status, detail, listOf("recovery_failed"))
    }

    /** A safety check refused the recovery before any command was sent; no attempt is consumed. */
    @Synchronized
    fun abortAttempt(code: String, newStatus: SpotifyWatchStatus, text: String): SpotifyWatchDecision {
        clearPending()
        if (newStatus == SpotifyWatchStatus.MONITORING) activeInterruption = null
        suspendReason = text
        status = newStatus
        detail = text
        lastEmittedStatus = newStatus
        return SpotifyWatchDecision(lastClassification ?: SpotifyWatchClass.PAUSED, false, false,
            SpotifyRecoveryAction.NONE, newStatus, text, listOf("suppressed:$code"))
    }

    /** Clears any pending confirmation/recovery state, e.g. after an account change. */
    @Synchronized
    fun invalidatePending() {
        clearPending()
        activeInterruption = null
        resetProgressSample()
        suspendReason = null
    }

    /** Invalidates previous ownership evidence (conflicting playback, owner pause, music off, account change). */
    @Synchronized
    fun invalidateOwnership() {
        lastPlayingAt = null
        clearPending()
        activeInterruption = null
        resetProgressSample()
        suspendReason = null
    }

    /** Records a non-recovery monitoring state without a Spotify request (music off, account change, waiting). */
    @Synchronized
    fun suspend(newStatus: SpotifyWatchStatus, text: String) {
        clearPending()
        activeInterruption = null
        resetProgressSample()
        status = newStatus
        detail = text
        suspendReason = text
        lastEmittedStatus = newStatus
    }

    @Synchronized
    fun markStopped() {
        clearPending()
        activeInterruption = null
        lastPlayingAt = null
        resetProgressSample()
        suspendReason = null
        status = SpotifyWatchStatus.STOPPED
        detail = "Monitoring stopped — screensaver ended."
        lastEmittedStatus = SpotifyWatchStatus.STOPPED
    }
}

/**
 * Pure scheduling wrapper for the playback monitor ticks. Guarantees that recoverable exceptions
 * never terminate monitoring, that ticks never overlap or re-enter, that duplicate timers are
 * replaced (the caller's schedule callback removes any pending timer for the same kind), and
 * that a stopped loop cannot restart from a late callback. Recovery verification ticks never move
 * the normal 60 s cadence.
 */
internal class MonitorLoop(
    private val normalIntervalMs: Long = SpotifyWatchdog.NORMAL_INTERVAL_MS,
    private val schedule: (kind: MonitorTickKind, delayMs: Long) -> Unit,
    private val cancel: (kind: MonitorTickKind) -> Unit = {},
    private val onError: (String, Throwable) -> Unit = { _, _ -> }
) {
    private var stopped = true
    private var running = false

    fun start() {
        stopped = false
        schedule(MonitorTickKind.NORMAL, normalIntervalMs)
    }

    fun stop() {
        stopped = true
        MonitorTickKind.entries.forEach(cancel)
    }

    fun isStopped(): Boolean = stopped

    /**
     * Runs one tick. [body] returns the delay for the next normal tick (normally [normalIntervalMs]);
     * it may also schedule a confirmation or verification tick itself. Exceptions are reported and
     * the normal loop is still rescheduled unless the loop was stopped. A recovery verification tick
     * leaves the already-scheduled normal tick untouched.
     */
    fun runTick(kind: MonitorTickKind, body: () -> Long) {
        if (stopped) return
        if (running) return
        running = true
        var nextDelay = normalIntervalMs
        try {
            nextDelay = body()
        } catch (t: Throwable) {
            onError(kind.name.lowercase(), t)
            nextDelay = normalIntervalMs
        } finally {
            running = false
            if (stopped) MonitorTickKind.entries.forEach(cancel)
            else if (kind != MonitorTickKind.RECOVERY_VERIFY) schedule(MonitorTickKind.NORMAL, nextDelay.coerceAtLeast(0L))
        }
    }
}

