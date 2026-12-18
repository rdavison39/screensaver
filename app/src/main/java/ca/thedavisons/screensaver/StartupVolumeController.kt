package ca.thedavisons.screensaver

import android.content.Context

/** Session-scoped system media volume with bounded HDMI-CEC receiver override handling. */
internal class SpotifyVolumeController internal constructor(
    private val port: StartupVolumePort,
    private val ownership: StartupVolumeOwnership,
    private val scheduler: StartupVolumeScheduler
) {
    constructor(c: Context) : this(AndroidStartupVolumePort(c.applicationContext), sharedOwnership, AndroidStartupVolumeScheduler())

    companion object {
        private val lock = Any()
        private val sharedOwnership = StartupVolumeOwnership()
        internal const val INITIAL_SETTLE_MS = 700L
        internal const val STEP_INTERVAL_MS = 600L
        internal const val FINAL_VERIFY_MS = 700L
        internal const val MAX_STEPS = 20
        internal const val DEADLINE_MS = 12_000L
        internal const val MAX_RESTORE_STEPS = 20
        internal const val RESTORE_DEADLINE_MS = 12_000L
    }

    private var original: Int? = null
    private var originalMuted = false
    private var changed = false
    private var expected = 0
    private var stopped = false
    private var superseded = false
    private val guard = StartupVolumeGuard()

    private var configuredMaximum = StartupVolumeSettings.DEFAULT_MAXIMUM
    private var allowedMaximum = StartupVolumeSettings.DEFAULT_MAXIMUM
    private var targetValue = 0
    private var startedAtMs = 0L
    private var stepsIssued = 0
    private var receiverOverride = false
    private var adjustmentActive = false
    private var adjustmentToken = 0L
    private var pendingTask: StartupVolumeTask? = null
    private var startupListener: ((StartupVolumeResult) -> Unit)? = null
    private var completionResult: StartupVolumeResult? = null
    private var notifiedResult: StartupVolumeResult? = null
    private var currentExpected = 0
    private var lastStepTarget = 0
    private var stepRetryUsed = false

    private var restoreActive = false
    private var restoreToken = 0L
    private var restoreTask: StartupVolumeTask? = null
    private var restoreGoal = 0
    private var restoreExpected = 0
    private var restoreStartedAt = 0L
    private var restoreStepsIssued = 0

    private fun current(): Int = port.current()
    private fun muted(): Boolean = port.muted()
    private fun report(message: String) { port.report(message) }

    private fun markManualLocked() {
        val first = !guard.isManual()
        guard.userVolume()
        if (first) report("Manual volume change observed; restoration disabled for this session")
    }

    private fun notifyLocked(result: StartupVolumeResult) {
        val listener = startupListener ?: return
        scheduler.postDelayed(0L) {
            val should = synchronized(lock) {
                if (stopped || superseded || completionResult !== result || notifiedResult === result) false
                else { notifiedResult = result; true }
            }
            if (should) listener(result)
        }
    }

    private fun scheduleAdjustmentLocked(delayMs: Long, action: () -> Unit) {
        pendingTask?.cancel()
        pendingTask = scheduler.postDelayed(delayMs.coerceAtLeast(0L)) { action() }
    }

    /** Called at dream start to apply the configured startup volume limit asynchronously. */
    fun prepare(listener: ((StartupVolumeResult) -> Unit)? = null): Boolean {
        synchronized(lock) {
            if (stopped) return false
            startupListener = listener
            if (!guard.claim()) {
                completionResult?.let { notifyLocked(it) }
                return original != null || port.isVolumeFixed()
            }
            try {
                if (port.isVolumeFixed()) {
                    report("Fixed volume; startup control unavailable")
                    val actual = runCatching { current() }.getOrDefault(-1)
                    val res = StartupVolumeResult(StartupVolumeOutcome.FIXED, actual, configuredMaximum,
                        actual, actual, 0, 0L, false, true, "")
                    completionResult = res
                    notifyLocked(res)
                    return true
                }
                val previous = ownership.acquire(this)
                if (previous != null) {
                    previous.supersede()
                    report("Superseded previous volume session")
                }
                superseded = false
                changed = false
                completionResult = null
                notifiedResult = null
                stepsIssued = 0
                receiverOverride = false
                stepRetryUsed = false
                val policy = port.readPolicy()
                val max = port.max()
                val min = port.min()
                val floor = min.coerceAtLeast(0)
                val ceiling = max.coerceAtLeast(floor)
                configuredMaximum = policy.maximum.coerceAtLeast(0)
                allowedMaximum = configuredMaximum.coerceIn(floor, ceiling)
                original = current()
                originalMuted = muted()
                targetValue = policy.target(original!!, max, min)
                expected = original!!
                startedAtMs = scheduler.now()
                val route = runCatching { port.route() }.getOrDefault("")
                if (route.isNotBlank()) report("Route: $route")
                report("Prepare: configuredMaximum=${policy.maximum} current=$original muted=$originalMuted min=$min max=$max target=$targetValue")
                if (originalMuted) {
                    report("Mute preserved: startup limit not applied")
                    report("Prepared: original=$original, target=$targetValue, actual=$original, changed=false, muted=true")
                    val res = StartupVolumeResult(StartupVolumeOutcome.MUTED, original!!, configuredMaximum,
                        targetValue, original!!, 0, 0L, false, true, "")
                    completionResult = res
                    notifyLocked(res)
                    return true
                }
                if (original!! > targetValue) {
                    port.setVolume(targetValue)
                    changed = true
                    expected = current()
                    report("InitialAdjustment: original=$original target=$targetValue immediate=$expected changed=true")
                } else {
                    report("No reduction required: current=$original configuredMaximum=${policy.maximum} target=$targetValue")
                }
                adjustmentActive = true
                val token = ++adjustmentToken
                scheduleAdjustmentLocked(INITIAL_SETTLE_MS) { onInitialSettled(token) }
                return true
            } catch (e: Exception) {
                cancelAdjustmentLocked()
                if (ownership.isOwner(this)) { ownership.release(this); original = null; changed = false }
                report("Preparation failed: ${e.javaClass.simpleName}: ${e.message ?: "no message"}")
                val actual = runCatching { current() }.getOrDefault(-1)
                val res = StartupVolumeResult(StartupVolumeOutcome.FAILED, actual, configuredMaximum,
                    targetValue, actual, stepsIssued, 0L, false, false,
                    "Startup volume could not be confirmed; automatic music and video playback skipped.")
                completionResult = res
                notifyLocked(res)
                return false
            }
        }
    }

    private fun activeAdjustmentLocked(token: Long): Boolean {
        if (!adjustmentActive || token != adjustmentToken || stopped || superseded) return false
        if (!ownership.isOwner(this)) {
            adjustmentActive = false
            adjustmentToken++
            pendingTask = null
            report("Aborted: reason=ownership_lost target=$targetValue steps=$stepsIssued")
            return false
        }
        return true
    }

    private fun onInitialSettled(token: Long) {
        synchronized(lock) {
            if (!activeAdjustmentLocked(token)) return
            pendingTask = null
            try {
                if (muted()) { markManualLocked(); abortLocked(StartupVolumeOutcome.ABORTED_MUTE, "mute_observed", currentOr()); return }
                val actual = current()
                val orig = original ?: actual
                val immediateExpected = if (orig > targetValue) targetValue else orig
                val singleCecStep = (orig - 1).coerceAtLeast(allowedMaximum)
                when {
                    actual == immediateExpected -> completeLocked(token, actual)
                    orig > allowedMaximum && actual == singleCecStep && actual > allowedMaximum -> {
                        receiverOverride = true
                        report("ReceiverOverrideDetected: original=$orig target=$targetValue settled=$actual")
                        currentExpected = actual
                        stepRetryUsed = false
                        issueNextStepLocked(token)
                    }
                    else -> {
                        markManualLocked()
                        val reason = when {
                            actual > orig -> "unexpected_increase"
                            actual == orig -> "ambiguous_unchanged"
                            actual < immediateExpected -> "unexpected_decrease"
                            else -> "ambiguous_decrease"
                        }
                        abortLocked(StartupVolumeOutcome.ABORTED_UNEXPECTED, reason, actual)
                    }
                }
            } catch (e: Exception) { abortFailureLocked(e) }
        }
    }

    private fun issueNextStepLocked(token: Long, retry: Boolean = false) {
        if (!activeAdjustmentLocked(token)) return
        pendingTask = null
        val actualNow = currentOr()
        if (stepsIssued >= MAX_STEPS) { abortLocked(StartupVolumeOutcome.ABORTED_LIMIT, "attempt_cap", actualNow); return }
        val now = scheduler.now()
        if (now + STEP_INTERVAL_MS + FINAL_VERIFY_MS > startedAtMs + DEADLINE_MS) {
            abortLocked(StartupVolumeOutcome.ABORTED_TIMEOUT, "timeout", actualNow)
            return
        }
        val next: Int
        if (retry) next = lastStepTarget else {
            next = maxOf(allowedMaximum, currentExpected - 1)
            if (next >= currentExpected) {
                abortLocked(StartupVolumeOutcome.ABORTED_NO_PROGRESS, "no_progress", actualNow)
                return
            }
            stepRetryUsed = false
        }
        stepsIssued++
        try {
            port.setVolume(next)
            changed = true
            expected = next
        } catch (e: Exception) { abortFailureLocked(e); return }
        lastStepTarget = next
        if (retry) report("StepRetry: index=$stepsIssued target=$next expectedBefore=$currentExpected")
        else report("Step: index=$stepsIssued target=$next expectedBefore=$currentExpected")
        scheduleAdjustmentLocked(STEP_INTERVAL_MS) { onStepSettled(token, next) }
    }

    private fun onStepSettled(token: Long, expectedStep: Int) {
        synchronized(lock) {
            if (!activeAdjustmentLocked(token)) return
            pendingTask = null
            try {
                if (muted()) { markManualLocked(); abortLocked(StartupVolumeOutcome.ABORTED_MUTE, "mute_observed", currentOr()); return }
                val actual = current()
                when {
                    actual == expectedStep -> {
                        currentExpected = actual
                        stepRetryUsed = false
                        if (actual <= allowedMaximum) scheduleFinalVerificationLocked(token)
                        else issueNextStepLocked(token)
                    }
                    actual < expectedStep -> {
                        markManualLocked()
                        abortLocked(StartupVolumeOutcome.ABORTED_UNEXPECTED, "unexpected_decrease", actual)
                    }
                    actual > currentExpected -> abortLocked(StartupVolumeOutcome.ABORTED_UNEXPECTED, "unexpected_increase", actual)
                    !stepRetryUsed -> { stepRetryUsed = true; issueNextStepLocked(token, retry = true) }
                    else -> abortLocked(StartupVolumeOutcome.ABORTED_NO_PROGRESS, "no_progress", actual)
                }
            } catch (e: Exception) { abortFailureLocked(e) }
        }
    }

    private fun scheduleFinalVerificationLocked(token: Long) {
        pendingTask = null
        val now = scheduler.now()
        val remaining = startedAtMs + DEADLINE_MS - now
        if (remaining <= 0L) {
            abortLocked(StartupVolumeOutcome.ABORTED_TIMEOUT, "timeout", currentOr())
            return
        }
        val wait = minOf(FINAL_VERIFY_MS, remaining)
        report("FinalVerification: waitMs=$wait steps=$stepsIssued")
        scheduleAdjustmentLocked(wait) { onFinalSettled(token) }
    }

    private fun onFinalSettled(token: Long) {
        synchronized(lock) {
            if (!activeAdjustmentLocked(token)) return
            pendingTask = null
            try {
                if (muted()) { markManualLocked(); abortLocked(StartupVolumeOutcome.ABORTED_MUTE, "mute_observed", currentOr()); return }
                val actual = current()
                when {
                    actual == allowedMaximum -> completeLocked(token, actual)
                    actual > allowedMaximum -> abortLocked(StartupVolumeOutcome.ABORTED_UNEXPECTED, "settled_verification_failed", actual)
                    else -> { markManualLocked(); abortLocked(StartupVolumeOutcome.ABORTED_UNEXPECTED, "unexpected_decrease", actual) }
                }
            } catch (e: Exception) { abortFailureLocked(e) }
        }
    }

    private fun currentOr(): Int = runCatching { current() }.getOrDefault(-1)

    private fun completeLocked(token: Long, actual: Int) {
        if (!activeAdjustmentLocked(token)) return
        val duration = (scheduler.now() - startedAtMs).coerceAtLeast(0L)
        adjustmentActive = false
        adjustmentToken++
        pendingTask = null
        report("Settled: configuredMaximum=$configuredMaximum target=$targetValue actual=$actual steps=$stepsIssued receiverOverride=$receiverOverride durationMs=$duration")
        report("Prepared: original=$original, target=$targetValue, actual=$actual, changed=$changed, muted=false")
        val res = StartupVolumeResult(StartupVolumeOutcome.COMPLETE, original ?: actual, configuredMaximum,
            targetValue, actual, stepsIssued, duration, receiverOverride, true, "")
        completionResult = res
        notifyLocked(res)
    }

    private fun abortLocked(outcome: StartupVolumeOutcome, reason: String, actual: Int) {
        val duration = (scheduler.now() - startedAtMs).coerceAtLeast(0L)
        adjustmentActive = false
        adjustmentToken++
        pendingTask?.cancel()
        pendingTask = null
        val isMuted = runCatching { muted() }.getOrDefault(false)
        val safe = isMuted || (actual >= 0 && actual <= allowedMaximum)
        val diagnostic = when {
            safe -> ""
            actual >= 0 -> "Startup volume remains above the configured maximum $configuredMaximum (current $actual); automatic music and video playback skipped."
            else -> "Startup volume could not be confirmed; automatic music and video playback skipped."
        }
        report("Aborted: reason=$reason outcome=${outcome.name} target=$targetValue actual=$actual steps=$stepsIssued durationMs=$duration")
        val res = StartupVolumeResult(outcome, original ?: actual, configuredMaximum, targetValue, actual,
            stepsIssued, duration, receiverOverride, safe, diagnostic)
        completionResult = res
        notifyLocked(res)
    }

    private fun abortFailureLocked(e: Exception) {
        val actual = currentOr()
        val duration = (scheduler.now() - startedAtMs).coerceAtLeast(0L)
        adjustmentActive = false
        adjustmentToken++
        pendingTask?.cancel()
        pendingTask = null
        report("Aborted: reason=failure error=${e.javaClass.simpleName} target=$targetValue actual=$actual steps=$stepsIssued durationMs=$duration")
        val isMuted = runCatching { muted() }.getOrDefault(false)
        val safe = isMuted || (actual >= 0 && actual <= allowedMaximum)
        val diagnostic = if (safe) "" else "Startup volume could not be confirmed; automatic music and video playback skipped."
        val res = StartupVolumeResult(StartupVolumeOutcome.FAILED, original ?: actual, configuredMaximum,
            targetValue, actual, stepsIssued, duration, receiverOverride, safe, diagnostic)
        completionResult = res
        notifyLocked(res)
    }

    private fun cancelAdjustmentLocked() {
        adjustmentActive = false
        adjustmentToken++
        pendingTask?.cancel()
        pendingTask = null
    }

    private fun cancelRestoreLocked() {
        restoreActive = false
        restoreToken++
        restoreTask?.cancel()
        restoreTask = null
    }

    private fun clearSessionLocked(release: Boolean) {
        cancelAdjustmentLocked()
        cancelRestoreLocked()
        original = null
        originalMuted = false
        changed = false
        expected = 0
        receiverOverride = false
        stepsIssued = 0
        stepRetryUsed = false
        currentExpected = 0
        completionResult = null
        if (release && ownership.isOwner(this)) ownership.release(this)
    }

    fun userVolume() {
        synchronized(lock) {
            markManualLocked()
            if (adjustmentActive && !stopped && !superseded && ownership.isOwner(this)) {
                abortLocked(StartupVolumeOutcome.ABORTED_MANUAL, "manual_volume", currentOr())
            }
            if (restoreActive) {
                cancelRestoreLocked()
                report("Restore skipped: manual volume change preserved")
                clearSessionLocked(release = ownership.isOwner(this))
            }
        }
    }

    fun stopSession() {
        synchronized(lock) {
            stopped = true
            if (adjustmentActive) {
                cancelAdjustmentLocked()
                report("Aborted: reason=dream_stopped target=$targetValue steps=$stepsIssued")
            }
            if (restoreActive) {
                cancelRestoreLocked()
                report("Restore skipped: dream_stopped current=${currentOr()}")
                clearSessionLocked(release = ownership.isOwner(this))
            }
        }
    }

    /** Invalidates a superseded session so delayed startup/restore callbacks cannot touch the new session. */
    internal fun supersede() {
        synchronized(lock) {
            stopped = true
            superseded = true
            cancelAdjustmentLocked()
            cancelRestoreLocked()
            original = null
            originalMuted = false
            changed = false
            expected = 0
            receiverOverride = false
            stepsIssued = 0
            completionResult = null
            startupListener = null
            notifiedResult = null
            if (ownership.isOwner(this)) ownership.release(this)
        }
    }

    /** Restore once at dream termination after owned playback has stopped. */
    fun restore(safe: Boolean) {
        synchronized(lock) {
            if (!ownership.isOwner(this)) return@synchronized
            if (restoreActive) return@synchronized
            try {
                if (adjustmentActive) {
                    cancelAdjustmentLocked()
                    report("Aborted: reason=dream_stopped target=$targetValue steps=$stepsIssued")
                }
                val currentNow = current()
                val before = original
                if (guard.mayRestore(safe, changed, expected, currentNow) && before != null) {
                    if (receiverOverride && before > currentNow) {
                        startRestoreLocked(before, currentNow)
                        return@synchronized
                    }
                    if (originalMuted && !muted()) port.mute()
                    if (!muted() && current() != before) { port.setVolume(before); changed = true }
                    expected = current()
                    report("Restored volume where safe: ${current()}")
                } else if (!safe) report("Playback stop uncertain; leaving volume unchanged")
                else if (guard.isManual()) report("Restore skipped: manual volume change preserved")
                else if (!changed) report("Restore skipped: no owned volume change")
                else report("Restore skipped: volume changed externally expected=$expected current=$currentNow")
            } catch (e: Exception) {
                report("Restore failed: ${e.javaClass.simpleName}: ${e.message ?: "no message"}")
            }
            clearSessionLocked(release = true)
        }
    }

    private fun startRestoreLocked(goal: Int, from: Int) {
        restoreActive = true
        val token = ++restoreToken
        restoreGoal = goal
        restoreExpected = from
        restoreStartedAt = scheduler.now()
        restoreStepsIssued = 0
        report("Restore: original=$goal current=$from stepwise=true receiverOverride=true")
        issueRestoreStepLocked(token)
    }

    private fun activeRestoreLocked(token: Long): Boolean {
        if (!restoreActive || token != restoreToken) return false
        if (!ownership.isOwner(this)) {
            restoreActive = false
            restoreToken++
            restoreTask = null
            original = null
            originalMuted = false
            changed = false
            expected = 0
            receiverOverride = false
            restoreStepsIssued = 0
            return false
        }
        return true
    }

    private fun scheduleRestoreLocked(delayMs: Long, action: () -> Unit) {
        restoreTask?.cancel()
        restoreTask = scheduler.postDelayed(delayMs.coerceAtLeast(0L)) { action() }
    }

    private fun issueRestoreStepLocked(token: Long) {
        if (!activeRestoreLocked(token)) return
        restoreTask = null
        val now = scheduler.now()
        if (restoreStepsIssued >= MAX_RESTORE_STEPS || now + STEP_INTERVAL_MS > restoreStartedAt + RESTORE_DEADLINE_MS) {
            report("Restore incomplete: original=$restoreGoal actual=${currentOr()} steps=$restoreStepsIssued reason=limit_or_timeout")
            clearSessionLocked(release = true)
            return
        }
        if (guard.isManual()) { report("Restore skipped: manual volume change preserved"); clearSessionLocked(release = true); return }
        if (muted()) {
            markManualLocked()
            report("Restore skipped: mute preserved current=${currentOr()}")
            clearSessionLocked(release = true)
            return
        }
        val actualBefore = current()
        if (actualBefore != restoreExpected) {
            report("Restore skipped: volume changed externally expected=$restoreExpected current=$actualBefore")
            clearSessionLocked(release = true)
            return
        }
        val next = minOf(restoreGoal, restoreExpected + 1)
        restoreStepsIssued++
        try {
            port.setVolume(next)
            changed = true
            expected = next
            restoreExpected = next
        } catch (e: Exception) {
            report("Restore failed: ${e.javaClass.simpleName}: ${e.message ?: "no message"}")
            clearSessionLocked(release = true)
            return
        }
        report("RestoreStep: index=$restoreStepsIssued target=$next")
        scheduleRestoreLocked(STEP_INTERVAL_MS) { onRestoreStepSettled(token, next) }
    }

    private fun onRestoreStepSettled(token: Long, expectedStep: Int) {
        synchronized(lock) {
            if (!activeRestoreLocked(token)) return
            restoreTask = null
            try {
                if (guard.isManual()) { report("Restore skipped: manual volume change preserved"); clearSessionLocked(release = true); return }
                if (muted()) {
                    markManualLocked()
                    report("Restore skipped: mute preserved current=${currentOr()}")
                    clearSessionLocked(release = true)
                    return
                }
                val actual = current()
                if (actual != expectedStep) {
                    report("Restore skipped: volume changed externally expected=$expectedStep current=$actual")
                    clearSessionLocked(release = true)
                    return
                }
                if (expectedStep >= restoreGoal) {
                    report("Restored volume where safe: $actual")
                    clearSessionLocked(release = true)
                    return
                }
                issueRestoreStepLocked(token)
            } catch (e: Exception) {
                report("Restore failed: ${e.javaClass.simpleName}: ${e.message ?: "no message"}")
                clearSessionLocked(release = true)
            }
        }
    }
}
