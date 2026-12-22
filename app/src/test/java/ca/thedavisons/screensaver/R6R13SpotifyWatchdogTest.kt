package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R6-R13 focused policy tests for the playback monitor and bounded recovery (synthetic Spotify
 * readings only). Correction R1: recovery attempts are consumed by `beginRecoveryAttempt` when the
 * command is issued, and a pending attempt is confirmed only by advancing progress or a valid
 * track transition inside the bounded confirmation period. The asynchronous orchestration and
 * session lifecycle are covered by R6R13CorrectionR1Test.
 */
class R6R13SpotifyWatchdogTest {
    private val device = "tv-id"
    private val uri = "spotify:playlist:list1"
    private val t0 = 1_800_000_000_000L

    private fun playback(
        playing: Boolean = true, progress: Long? = null, track: String = "Song A",
        deviceId: String = device, contextUri: String = uri
    ) = SpotifyPlayback(deviceId, contextUri, playing, track, "Artist", "context", true, progress, 200_000L)

    private fun input(
        now: Long, p: SpotifyPlayback? = null, failure: SpotifyIssue? = null,
        deviceId: String? = device, contextUri: String? = uri,
        musicEnabled: Boolean = true, wantsPlayback: Boolean = true, confirmation: Boolean = false
    ) = SpotifyWatchInput(now, p, failure, deviceId, contextUri, musicEnabled, wantsPlayback, confirmation)

    @Test fun normalPlaybackRequiresNoRecovery() {
        val w = SpotifyWatchdog()
        val first = w.record(input(t0, playback(progress = 1_000)))
        assertEquals(SpotifyWatchClass.PLAYING, first.classification)
        assertEquals(SpotifyRecoveryAction.NONE, first.action)
        assertEquals(SpotifyWatchStatus.MONITORING, first.status)
        assertFalse(first.scheduleConfirmation)
        val next = w.record(input(t0 + 60_000, playback(progress = 61_000)))
        assertEquals(SpotifyWatchClass.PLAYING, next.classification)
        assertFalse(next.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.NONE, next.action)
        val s = w.snapshot()
        assertEquals(2, s.checks)
        assertEquals(0, s.interruptions)
        assertEquals(0, s.recoveryAttempts)
    }

    @Test fun normalSongTransitionsDoNotTriggerRecovery() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 195_000, track = "Song A")))
        // A brief pause while Spotify buffers the next track is only a suspicion until confirmed.
        val suspect = w.record(input(t0 + 60_000, playback(playing = false, progress = 0, track = "Song A")))
        assertTrue(suspect.scheduleConfirmation)
        assertFalse(suspect.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.NONE, suspect.action)
        val confirm = w.record(input(t0 + 75_000, playback(progress = 15_000, track = "Song B"), confirmation = true))
        assertEquals(SpotifyWatchClass.PLAYING, confirm.classification)
        assertFalse(confirm.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.NONE, confirm.action)
        // A track change between two normal checks is ordinary playlist progress.
        val next = w.record(input(t0 + 135_000, playback(progress = 5_000, track = "Song C")))
        assertEquals(SpotifyWatchClass.PLAYING, next.classification)
        assertEquals(SpotifyRecoveryAction.NONE, next.action)
        val s = w.snapshot()
        assertEquals(0, s.interruptions)
        assertEquals(0, s.recoveryAttempts)
        assertEquals(SpotifyWatchStatus.MONITORING, s.status)
    }

    @Test fun advancingPlaybackProgressIsRecognized() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 150_000)))
        val advancing = w.record(input(t0 + 60_000, playback(progress = 210_000)))
        assertEquals(SpotifyWatchClass.PLAYING, advancing.classification)
        assertEquals(SpotifyRecoveryAction.NONE, advancing.action)
        // A repeat-one progress reset is normal playback, not frozen progress.
        val reset = w.record(input(t0 + 120_000, playback(progress = 200)))
        assertEquals(SpotifyWatchClass.PLAYING, reset.classification)
        assertFalse(reset.scheduleConfirmation)
        val after = w.record(input(t0 + 180_000, playback(progress = 60_200)))
        assertEquals(SpotifyWatchClass.PLAYING, after.classification)
        assertEquals(0, w.snapshot().interruptions)
    }

    @Test fun confirmedFrozenPlaybackIsDetected() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 50_000)))
        val frozen = w.record(input(t0 + 60_000, playback(progress = 50_000)))
        assertEquals(SpotifyWatchClass.STALLED, frozen.classification)
        assertTrue(frozen.scheduleConfirmation)
        assertFalse(frozen.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.NONE, frozen.action)
        val confirmed = w.record(input(t0 + 75_000, playback(progress = 50_000), confirmation = true))
        assertEquals(SpotifyWatchClass.STALLED, confirmed.classification)
        assertTrue(confirmed.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, confirmed.action)
        assertTrue(confirmed.events.contains("interruption:stalled"))
        assertEquals(1, w.snapshot().interruptions)
        // The decision only authorizes the attempt; the monitor consumes it immediately before the command.
        assertEquals(0, w.snapshot().recoveryAttempts)
        assertTrue(w.beginRecoveryAttempt(confirmed.action, t0 + 76_000, "Song A", 50_000L))
        assertEquals(1, w.snapshot().recoveryAttempts)
        assertTrue(w.snapshot().recoveryPending)
        // A fresh stalled read keeps the stalled resume eligible; progressing playback suppresses it.
        assertEquals(SpotifyRecoveryVerdict.ELIGIBLE,
            SpotifyRecoveryRevalidation.forResume(playback(progress = 50_000), playback(progress = 50_000), SpotifyWatchClass.STALLED, device, uri))
        assertEquals(SpotifyRecoveryVerdict.ALREADY_PLAYING,
            SpotifyRecoveryRevalidation.forResume(playback(progress = 53_000), playback(progress = 50_000), SpotifyWatchClass.STALLED, device, uri))
        assertEquals(SpotifyRecoveryVerdict.OTHER_DEVICE,
            SpotifyRecoveryRevalidation.forResume(playback(progress = 50_000, deviceId = "phone"), playback(progress = 50_000), SpotifyWatchClass.STALLED, device, uri))
        // If the confirmation check shows progress it was only a slow/buffering check, not an interruption.
        val w2 = SpotifyWatchdog()
        w2.record(input(t0, playback(progress = 50_000)))
        val f2 = w2.record(input(t0 + 60_000, playback(progress = 50_000)))
        assertTrue(f2.scheduleConfirmation)
        val progressed = w2.record(input(t0 + 75_000, playback(progress = 65_000), confirmation = true))
        assertEquals(SpotifyWatchClass.PLAYING, progressed.classification)
        assertEquals(SpotifyRecoveryAction.NONE, progressed.action)
        assertEquals(0, w2.snapshot().interruptions)
        assertEquals(0, w2.snapshot().recoveryAttempts)
    }

    @Test fun singleTransientPausedObservationDoesNotTriggerRecovery() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 10_000)))
        val suspect = w.record(input(t0 + 60_000, playback(playing = false)))
        assertTrue(suspect.scheduleConfirmation)
        assertFalse(suspect.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.NONE, suspect.action)
        assertEquals(SpotifyWatchStatus.CONFIRMING, suspect.status)
        assertEquals(0, w.snapshot().interruptions)
        assertEquals(0, w.snapshot().recoveryAttempts)
        val cleared = w.record(input(t0 + 75_000, playback(progress = 75_000), confirmation = true))
        assertEquals(SpotifyWatchClass.PLAYING, cleared.classification)
        assertFalse(cleared.scheduleConfirmation)
        assertEquals(SpotifyRecoveryAction.NONE, cleared.action)
        assertEquals(0, w.snapshot().interruptions)
    }

    @Test fun confirmedUnexpectedPauseIsHandledAccordingToPolicy() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 10_000)))
        w.record(input(t0 + 60_000, playback(playing = false)))
        val confirmed = w.record(input(t0 + 75_000, playback(playing = false), confirmation = true))
        assertTrue(confirmed.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, confirmed.action)
        assertEquals(SpotifyWatchStatus.RECOVERING, confirmed.status)
        assertTrue(confirmed.events.contains("interruption:paused"))
        val s = w.snapshot()
        assertEquals(1, s.interruptions)
        assertEquals(0, s.recoveryAttempts)
        assertTrue(w.beginRecoveryAttempt(confirmed.action, t0 + 76_000, "Song A", 10_000L))
        assertEquals(1, w.snapshot().recoveryAttempts)
        assertTrue(w.snapshot().recoveryPending)
        // A single is_playing=true observation without advancing progress does not confirm recovery.
        val playing = w.record(input(t0 + 91_000, playback(progress = 10_000)))
        assertEquals(SpotifyWatchStatus.RECOVERING, playing.status)
        assertTrue(w.snapshot().recoveryPending)
        assertEquals("requested", w.snapshot().lastRecoveryResult)
        // Advancing playback progress confirms the recovery.
        val progressing = w.record(input(t0 + 121_000, playback(progress = 40_000)))
        assertEquals(SpotifyWatchStatus.RECOVERED, progressing.status)
        assertFalse(w.snapshot().recoveryPending)
        assertEquals("recovered", w.snapshot().lastRecoveryResult)
        assertTrue(progressing.events.contains("recovered"))
    }

    @Test fun noActivePlayerWithSufficientOwnershipPermitsBoundedRecovery() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 10_000)))
        w.record(input(t0 + 60_000, playback(progress = 70_000)))
        val suspect = w.record(input(t0 + 120_000, null))
        assertEquals(SpotifyWatchClass.NO_PLAYER, suspect.classification)
        assertTrue(suspect.scheduleConfirmation)
        assertEquals(SpotifyRecoveryAction.NONE, suspect.action)
        val confirmed = w.record(input(t0 + 135_000, null, confirmation = true))
        assertTrue(confirmed.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.RESTART_CONTEXT, confirmed.action)
        assertTrue(confirmed.events.contains("interruption:no_player"))
        assertEquals(0, w.snapshot().recoveryAttempts)
        assertTrue(w.ownershipValidAt(t0 + 135_000))
        assertTrue(w.beginRecoveryAttempt(confirmed.action, t0 + 136_000, null, null))
        assertEquals(1, w.snapshot().recoveryAttempts)
        assertTrue(w.snapshot().recoveryPending)
        assertEquals(SpotifyRecoveryVerdict.ELIGIBLE_RESTART,
            SpotifyRecoveryRevalidation.forRestart(null, device, uri))
        assertEquals(SpotifyRecoveryVerdict.TV_UNAVAILABLE,
            SpotifyRecoveryRevalidation.forDevices(listOf(SpotifyDevice(device, "Living Room TV", false, "Television", false)), "Other TV name", device))
        assertEquals(SpotifyRecoveryVerdict.AMBIGUOUS,
            SpotifyRecoveryRevalidation.forDevices(listOf(SpotifyDevice("tv-id-new", "Living Room TV", false, "Television", false)), "Living Room TV", device))
        assertEquals(SpotifyRecoveryVerdict.OTHER_DEVICE,
            SpotifyRecoveryRevalidation.forDevices(listOf(
                SpotifyDevice(device, "Living Room TV", false, "Television", false),
                SpotifyDevice("phone", "Phone", false, "Smartphone", true)), "Living Room TV", device))
        // A confirmed good start counts as recent ownership evidence as well.
        val w2 = SpotifyWatchdog()
        w2.notePlaying(t0)
        w2.record(input(t0 + 10_000, null))
        val c2 = w2.record(input(t0 + 25_000, null, confirmation = true))
        assertEquals(SpotifyRecoveryAction.RESTART_CONTEXT, c2.action)
    }

    @Test fun noActivePlayerWithAmbiguousOwnershipDoesNotRecover() {
        val w = SpotifyWatchdog()
        val suspect = w.record(input(t0, null))
        assertTrue(suspect.scheduleConfirmation)
        val confirmed = w.record(input(t0 + 15_000, null, confirmation = true))
        assertTrue(confirmed.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.NONE, confirmed.action)
        assertEquals(SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, confirmed.status)
        assertEquals(0, w.snapshot().recoveryAttempts)
        assertTrue(confirmed.events.any { it.startsWith("suppressed:") })
        // Ownership beyond the recency window is also ambiguous.
        val w2 = SpotifyWatchdog(ownershipWindowMs = 60_000L)
        w2.notePlaying(t0)
        w2.record(input(t0 + 61_000, null))
        val stale = w2.record(input(t0 + 76_000, null, confirmation = true))
        assertEquals(SpotifyRecoveryAction.NONE, stale.action)
        assertEquals(0, w2.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, stale.status)
        // Correction R1: the default previous-ownership window is 120 seconds, not 30 minutes.
        assertEquals(120_000L, SpotifyWatchdog.OWNERSHIP_WINDOW_MS)
        val w3 = SpotifyWatchdog()
        w3.notePlaying(t0)
        w3.record(input(t0 + 121_000, null))
        val aged = w3.record(input(t0 + 136_000, null, confirmation = true))
        assertEquals(SpotifyRecoveryAction.NONE, aged.action)
        assertEquals(SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, aged.status)
        assertFalse(w3.ownershipValidAt(t0 + 121_000))
        assertTrue(w3.ownershipValidAt(t0 + 120_000))
    }

    @Test fun playbackOnAnotherDeviceNeverTriggersTakeover() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 10_000)))
        val other = w.record(input(t0 + 60_000, playback(progress = 20_000, deviceId = "phone")))
        assertEquals(SpotifyWatchClass.OTHER_DEVICE, other.classification)
        assertEquals(SpotifyRecoveryAction.NONE, other.action)
        assertFalse(other.scheduleConfirmation)
        assertFalse(other.confirmedInterruption)
        assertEquals(SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE, other.status)
        assertTrue(other.events.contains("suspended:other_device"))
        // Passive monitoring continues without any command while the other device plays.
        val again = w.record(input(t0 + 120_000, playback(progress = 80_000, deviceId = "phone")))
        assertEquals(SpotifyRecoveryAction.NONE, again.action)
        assertFalse(again.events.contains("suspended:other_device"))
        val s = w.snapshot()
        assertEquals(0, s.interruptions)
        assertEquals(0, s.recoveryAttempts)
        assertEquals(3, s.checks)
        assertEquals(SpotifyWatchClass.OTHER_DEVICE, s.lastObserved)
        // Conflicting playback invalidates previous ownership evidence immediately.
        assertNull(s.lastPlayingAt)
        // A takeover after a recovery request invalidates the unconfirmed recovery and is never reclaimed.
        val w2 = SpotifyWatchdog()
        w2.record(input(t0, playback(playing = false)))
        val attempt = w2.record(input(t0 +15_000, playback(playing = false), confirmation = true))
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, attempt.action)
        assertTrue(w2.beginRecoveryAttempt(attempt.action, t0 + 16_000, "Song A", null))
        val takeover = w2.record(input(t0 + 75_000, playback(progress = 1_000, deviceId = "phone")))
        assertEquals(SpotifyRecoveryAction.NONE, takeover.action)
        assertTrue(takeover.events.contains("recovery_unconfirmed"))
        assertEquals("unconfirmed", w2.snapshot().lastRecoveryResult)
        assertTrue(w2.snapshot().recoveryDisabled)
        assertEquals(SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE, takeover.status)
        assertNull(w2.snapshot().lastPlayingAt)
    }

    @Test fun differentPlaylistContextNeverTriggersTakeover() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 10_000)))
        val other = w.record(input(t0 + 60_000, playback(progress = 20_000, contextUri = "spotify:playlist:other")))
        assertEquals(SpotifyWatchClass.OTHER_CONTEXT, other.classification)
        assertEquals(SpotifyRecoveryAction.NONE, other.action)
        assertFalse(other.scheduleConfirmation)
        assertEquals(SpotifyWatchStatus.SUSPENDED_OTHER_CONTEXT, other.status)
        assertNull(w.snapshot().lastPlayingAt)
        assertEquals(0, w.snapshot().interruptions)
        assertEquals(0, w.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_OTHER_CONTEXT, w.record(input(t0 + 120_000, playback(progress = 90_000, contextUri = "spotify:playlist:other"))).status)
    }

    @Test fun intentionalScreenSaverPausesAreRespected() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 10_000)))
        val paused = w.record(input(t0 + 60_000, playback(playing = false), wantsPlayback = false))
        assertEquals(SpotifyWatchStatus.SUSPENDED_PAUSED, paused.status)
        assertEquals(SpotifyRecoveryAction.NONE, paused.action)
        assertFalse(paused.scheduleConfirmation)
        assertFalse(paused.confirmedInterruption)
        assertTrue(paused.events.contains("suppressed:owner_paused"))
        val again = w.record(input(t0 + 75_000, playback(playing = false), wantsPlayback = false, confirmation = true))
        assertEquals(SpotifyRecoveryAction.NONE, again.action)
        assertEquals(SpotifyWatchStatus.SUSPENDED_PAUSED, again.status)
        val s = w.snapshot()
        assertEquals(0, s.interruptions)
        assertEquals(0, s.recoveryAttempts)
        assertNull(s.lastPlayingAt)
        // An owner pause after an unexpected interruption closes the pending verification without a
        // failure and without any further automatic command.
        val w2 = SpotifyWatchdog()
        w2.record(input(t0, playback(playing = false)))
        val attempt = w2.record(input(t0 + 15_000, playback(playing = false), confirmation = true))
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, attempt.action)
        assertTrue(w2.beginRecoveryAttempt(attempt.action, t0 + 16_000, "Song A", null))
        assertEquals(2, w2.snapshot().checks)
        val owner = w2.record(input(t0 + 75_000, playback(playing = false), wantsPlayback = false))
        assertEquals(SpotifyRecoveryAction.NONE, owner.action)
        assertEquals(SpotifyWatchStatus.SUSPENDED_PAUSED, owner.status)
        assertFalse(w2.snapshot().recoveryPending)
        assertFalse(w2.snapshot().recoveryDisabled)
        assertEquals(1, w2.snapshot().recoveryAttempts)
        assertNull(w2.snapshot().lastPlayingAt)
    }

    @Test fun musicSwitchedOffPreventsRecovery() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 10_000)))
        val off = w.record(input(t0 + 60_000, playback(playing = false), musicEnabled = false))
        assertEquals(SpotifyWatchStatus.SUSPENDED_MUSIC_OFF, off.status)
        assertEquals(SpotifyRecoveryAction.NONE, off.action)
        assertFalse(off.scheduleConfirmation)
        assertTrue(off.events.contains("suppressed:music_off"))
        assertNull(w.snapshot().lastPlayingAt)
        val confirmed = w.record(input(t0 + 75_000, playback(playing = false), musicEnabled = false, wantsPlayback = true, confirmation = true))
        assertEquals(SpotifyRecoveryAction.NONE, confirmed.action)
        assertEquals(0, w.snapshot().interruptions)
        assertEquals(0, w.snapshot().recoveryAttempts)
    }

    @Test fun accountChangesInvalidatePendingRecoveryOperations() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(playing = false)))
        val attempt = w.record(input(t0 + 15_000, playback(playing = false), confirmation = true))
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, attempt.action)
        assertFalse(w.snapshot().recoveryPending)
        assertTrue(w.beginRecoveryAttempt(attempt.action, t0 + 16_000, "Song A", null))
        assertTrue(w.snapshot().recoveryPending)
        w.invalidateOwnership()
        assertFalse(w.snapshot().recoveryPending)
        assertNull(w.snapshot().lastPlayingAt)
        assertEquals(1, w.snapshot().interruptions)
        // The old episode is closed: a fresh interruption needs a fresh confirmation before any command.
        val next = w.record(input(t0 + 75_000, playback(playing = false)))
        assertFalse(next.confirmedInterruption)
        assertTrue(next.scheduleConfirmation)
        assertEquals(SpotifyRecoveryAction.NONE, next.action)
        assertEquals(1, w.snapshot().recoveryAttempts)
        // The previous attempt still counts for the five-minute spacing rule.
        val later = w.record(input(t0 + 90_000, playback(playing = false), confirmation = true))
        assertEquals(SpotifyRecoveryAction.NONE, later.action)
        assertEquals(SpotifyWatchStatus.SUSPENDED_SPACING, later.status)
    }

    @Test fun recoverableMonitoringExceptionsDoNotTerminateMonitoring() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 1_000)))
        val failed = w.record(input(t0 + 60_000, null, failure = SpotifyIssue.TIMEOUT))
        assertEquals(SpotifyWatchClass.UNREACHABLE, failed.classification)
        assertEquals(SpotifyRecoveryAction.NONE, failed.action)
        assertEquals(SpotifyWatchStatus.WAITING_API, failed.status)
        assertTrue(failed.events.contains("api_failure:unreachable"))
        val recovered = w.record(input(t0 + 120_000, playback(progress = 121_000)))
        assertEquals(SpotifyWatchClass.PLAYING, recovered.classification)
        assertEquals(SpotifyRecoveryAction.NONE, recovered.action)
        assertEquals(SpotifyWatchStatus.MONITORING, recovered.status)
        assertEquals(3, w.snapshot().checks)
        assertEquals(0, w.snapshot().recoveryAttempts)
    }

    @Test fun monitorLoopSurvivesRecoverableExceptionsAndDoesNotOverlap() {
        val scheduled = mutableListOf<Pair<MonitorTickKind, Long>>()
        val errors = mutableListOf<String>()
        val loop = MonitorLoop(normalIntervalMs = 60_000L,
            schedule = { kind, delay -> scheduled += kind to delay },
            cancel = { }, onError = { where, _ -> errors += where })
        loop.start()
        assertEquals(listOf(MonitorTickKind.NORMAL to 60_000L), scheduled.toList())
        loop.runTick(MonitorTickKind.NORMAL) { throw IllegalStateException("synthetic monitor error") }
        assertEquals(listOf("normal"), errors)
        assertEquals(MonitorTickKind.NORMAL to 60_000L, scheduled.last())
        // Re-entrant ticks cannot overlap; the running body keeps its own reschedule.
        var runs = 0
        loop.runTick(MonitorTickKind.NORMAL) {
            runs++
            loop.runTick(MonitorTickKind.NORMAL) { runs++; 60_000L }
            60_000L
        }
        assertEquals(1, runs)
        assertEquals(MonitorTickKind.NORMAL to 60_000L, scheduled.last())
        // A confirmation tick exception is also recorded and the normal loop continues.
        loop.runTick(MonitorTickKind.CONFIRMATION) { throw IllegalStateException("synthetic confirmation error") }
        assertEquals(listOf("normal", "confirmation"), errors)
        assertEquals(MonitorTickKind.NORMAL to 60_000L, scheduled.last())
        // A recovery verification tick never moves the normal 60 s cadence.
        val before = scheduled.size
        loop.runTick(MonitorTickKind.RECOVERY_VERIFY) { 60_000L }
        assertEquals(before, scheduled.size)
    }

    @Test fun monitoringStopsCleanlyWhenTheDreamEnds() {
        val pending = mutableSetOf<MonitorTickKind>()
        val events = mutableListOf<String>()
        val loop = MonitorLoop(60_000L,
            schedule = { kind, _ -> pending += kind; events += "schedule:${kind.name}" },
            cancel = { kind -> pending.remove(kind); events += "cancel:${kind.name}" })
        loop.start()
        assertTrue(pending.contains(MonitorTickKind.NORMAL))
        var runs = 0
        loop.runTick(MonitorTickKind.NORMAL) { runs++; 60_000L }
        assertEquals(1, runs)
        loop.stop()
        assertTrue(pending.isEmpty())
        assertTrue(loop.isStopped())
        val before = events.size
        // Late callbacks and re-schedules after the session ended must not restart monitoring.
        loop.runTick(MonitorTickKind.NORMAL) { runs++; 60_000L }
        loop.runTick(MonitorTickKind.CONFIRMATION) { runs++; 60_000L }
        loop.runTick(MonitorTickKind.RECOVERY_VERIFY) { runs++; 60_000L }
        assertEquals(1, runs)
        assertEquals(before, events.size)
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 10_000)))
        w.markStopped()
        assertEquals(SpotifyWatchStatus.STOPPED, w.snapshot().status)
        assertFalse(w.snapshot().recoveryPending)
        // Session termination also invalidates previous ownership evidence.
        assertNull(w.snapshot().lastPlayingAt)
    }

    @Test fun duplicateMonitoringLoopsArePrevented() {
        val timers = mutableMapOf<MonitorTickKind, Long>()
        val loop = MonitorLoop(60_000L, schedule = { kind, delay -> timers[kind] = delay })
        loop.start()
        loop.start()
        assertEquals(1, timers.size)
        assertEquals(60_000L, timers[MonitorTickKind.NORMAL])
        var depth = 0
        var maxDepth = 0
        loop.runTick(MonitorTickKind.NORMAL) {
            depth++; maxDepth = maxOf(maxDepth, depth)
            loop.runTick(MonitorTickKind.NORMAL) { depth++; maxDepth = maxOf(maxDepth, depth); 60_000L }
            depth--
            60_000L
        }
        assertEquals(1, maxDepth)
        assertEquals(1, timers.size)
        // A confirmation timer coexists with the normal timer as one timer per kind.
        val pending = mutableMapOf<MonitorTickKind, Long>()
        val loop2 = MonitorLoop(60_000L, schedule = { kind, delay -> pending[kind] = delay })
        loop2.start()
        loop2.runTick(MonitorTickKind.NORMAL) { pending[MonitorTickKind.CONFIRMATION] = SpotifyWatchdog.CONFIRM_DELAY_MS; 60_000L }
        loop2.runTick(MonitorTickKind.NORMAL) { pending[MonitorTickKind.CONFIRMATION] = SpotifyWatchdog.CONFIRM_DELAY_MS; 60_000L }
        assertEquals(15_000L, pending[MonitorTickKind.CONFIRMATION])
        assertEquals(60_000L, pending[MonitorTickKind.NORMAL])
        assertEquals(2, pending.size)
    }

    @Test fun recoveryAttemptsAreLimitedToTwoPerSession() {
        val w = SpotifyWatchdog()
        // First interruption: confirmed pause authorizes attempt 1; advancing progress confirms it.
        w.record(input(t0, playback(playing = false)))
        val a1 = w.record(input(t0 + 15_000, playback(playing = false), confirmation = true))
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, a1.action)
        assertTrue(w.beginRecoveryAttempt(a1.action, t0 + 16_000, "Song A", 0L))
        val recovered1 = w.record(input(t0 + 31_000, playback(progress = 16_000)))
        assertTrue(recovered1.events.contains("recovered"))
        assertEquals("recovered", w.snapshot().lastRecoveryResult)
        assertEquals(SpotifyWatchStatus.RECOVERED, w.snapshot().status)
        w.record(input(t0 + 60_000, playback(progress = 45_000)))
        assertEquals(SpotifyWatchStatus.MONITORING, w.snapshot().status)
        // Second interruption after the spacing interval: attempt 2.
        val second = t0 + 400_000
        w.record(input(second, playback(playing = false)))
        val a2 = w.record(input(second + 15_000, playback(playing = false), confirmation = true))
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, a2.action)
        assertTrue(w.beginRecoveryAttempt(a2.action, second + 16_000, "Song A", 45_000L))
        assertEquals(2, w.snapshot().recoveryAttempts)
        assertTrue(w.record(input(second + 31_000, playback(progress = 61_000))).events.contains("recovered"))
        // Third interruption: the two-attempt limit has been reached; no further command.
        val third = t0 + 900_000
        w.record(input(third, playback(playing = false)))
        val a3 = w.record(input(third + 15_000, playback(playing = false), confirmation = true))
        assertEquals(SpotifyRecoveryAction.NONE, a3.action)
        assertEquals(SpotifyWatchStatus.LIMIT_REACHED, a3.status)
        assertTrue(a3.events.contains("suppressed:limit_reached"))
        assertEquals(2, w.snapshot().recoveryAttempts)
        assertEquals(3, w.snapshot().interruptions)
    }

    @Test fun minimumRecoverySpacingIsEnforced() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(playing = false)))
        val a1 = w.record(input(t0 + 15_000, playback(playing = false), confirmation = true))
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, a1.action)
        assertTrue(w.beginRecoveryAttempt(a1.action, t0 + 16_000, "Song A", 0L))
        assertTrue(w.record(input(t0 + 31_000, playback(progress = 12_000))).events.contains("recovered"))
        w.record(input(t0 + 60_000, playback(progress = 40_000)))
        // A second interruption arrives within five minutes of the first attempt: wait, do not command.
        val second = t0 + 120_000
        w.record(input(second, playback(playing = false)))
        val early = w.record(input(second + 15_000, playback(playing = false), confirmation = true))
        assertEquals(SpotifyRecoveryAction.NONE, early.action)
        assertEquals(SpotifyWatchStatus.SUSPENDED_SPACING, early.status)
        assertTrue(early.events.contains("suppressed:spacing"))
        assertEquals(1, w.snapshot().recoveryAttempts)
        assertEquals(2, w.snapshot().interruptions)
        // Still interrupted after five minutes from the first attempt: the second attempt is allowed.
        val later = t0 + 16_000 + 300_000
        val allowed = w.record(input(later, playback(playing = false)))
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, allowed.action)
        assertTrue(w.beginRecoveryAttempt(allowed.action, later + 1_000, "Song A", 40_000L))
        assertEquals(2, w.snapshot().recoveryAttempts)
        assertTrue(w.snapshot().recoveryPending)
    }

    @Test fun failedOrUnconfirmedRecoveryPreventsAdditionalAutomaticAttempts() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(playing = false)))
        val attempt = w.record(input(t0 + 15_000, playback(playing = false), confirmation = true))
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, attempt.action)
        assertTrue(w.beginRecoveryAttempt(attempt.action, t0 + 16_000, "Song A", 0L))
        // A later still-paused observation keeps the attempt pending inside the bounded window.
        val after = w.record(input(t0 + 75_000, playback(playing = false)))
        assertEquals(SpotifyRecoveryAction.NONE, after.action)
        assertEquals(SpotifyWatchStatus.RECOVERING, after.status)
        assertTrue(w.snapshot().recoveryPending)
        // When the bounded confirmation period expires the attempt is unconfirmed and automatic recovery stops.
        val expiry = t0 + 16_000 + SpotifyWatchdog.RECOVERY_CONFIRM_WINDOW_MS + 1
        val expired = w.record(input(expiry, playback(playing = false)))
        assertEquals(SpotifyRecoveryAction.NONE, expired.action)
        assertTrue(expired.events.contains("recovery_unconfirmed"))
        assertEquals(SpotifyWatchStatus.RECOVERY_FAILED, expired.status)
        assertEquals("unconfirmed", w.snapshot().lastRecoveryResult)
        assertTrue(w.snapshot().recoveryDisabled)
        // Even much later, no further command is issued, but checks continue.
        val veryLate = w.record(input(t0 + 700_000, playback(playing = false)))
        assertEquals(SpotifyRecoveryAction.NONE, veryLate.action)
        assertEquals(SpotifyWatchStatus.RECOVERY_FAILED, veryLate.status)
        assertEquals(1, w.snapshot().recoveryAttempts)
        assertEquals(5, w.snapshot().checks)
        // A recovery command rejected by Spotify also disables further automatic recovery.
        val w2 = SpotifyWatchdog()
        w2.record(input(t0, playback(playing = false)))
        val a2 = w2.record(input(t0 + 15_000, playback(playing = false), confirmation = true))
        assertTrue(w2.beginRecoveryAttempt(a2.action, t0 + 16_000, "Song A", 0L))
        val failed = w2.finalizeRecoveryFailure()
        assertEquals(SpotifyRecoveryAction.NONE, failed.action)
        assertTrue(failed.events.contains("recovery_failed"))
        assertEquals(SpotifyWatchStatus.RECOVERY_FAILED, w2.snapshot().status)
        val later = w2.record(input(t0 + 400_000, playback(playing = false)))
        assertEquals(SpotifyRecoveryAction.NONE, later.action)
        assertEquals(1, w2.snapshot().recoveryAttempts)
    }

    @Test fun authenticationFailuresAndRateLimitsAreHandledCorrectly() {
        val w = SpotifyWatchdog()
        val auth = w.record(input(t0, null, failure = SpotifyIssue.AUTH))
        assertEquals(SpotifyWatchClass.AUTH, auth.classification)
        assertEquals(SpotifyWatchStatus.WAITING_AUTH, auth.status)
        assertEquals(SpotifyRecoveryAction.NONE, auth.action)
        assertTrue(auth.events.contains("api_failure:auth"))
        val rate = w.record(input(t0 + 60_000, null, failure = SpotifyIssue.RATE_LIMIT))
        assertEquals(SpotifyWatchClass.RATE_LIMIT, rate.classification)
        assertEquals(SpotifyWatchStatus.WAITING_API, rate.status)
        assertEquals(SpotifyRecoveryAction.NONE, rate.action)
        assertTrue(rate.events.contains("api_failure:rate_limit"))
        val unexpected = w.record(input(t0 + 120_000, null, failure = SpotifyIssue.RESPONSE))
        assertEquals(SpotifyWatchClass.API_ERROR, unexpected.classification)
        assertEquals(SpotifyRecoveryAction.NONE, unexpected.action)
        val s = w.snapshot()
        assertEquals(0, s.recoveryAttempts)
        assertEquals(0, s.interruptions)
        assertEquals(3, s.checks)
        // An API failure during a suspected interruption neither confirms it nor consumes an attempt.
        val w2 = SpotifyWatchdog()
        w2.record(input(t0, playback(playing = false)))
        val errDuring = w2.record(input(t0 + 15_000, null, failure = SpotifyIssue.TIMEOUT, confirmation = true))
        assertEquals(SpotifyWatchStatus.WAITING_API, errDuring.status)
        assertEquals(SpotifyRecoveryAction.NONE, errDuring.action)
        assertEquals(0, w2.snapshot().recoveryAttempts)
        assertEquals(0, w2.snapshot().interruptions)
        // After connectivity returns a fresh confirmation is required before any command.
        val retry = w2.record(input(t0 + 75_000, playback(playing = false)))
        assertTrue(retry.scheduleConfirmation)
        assertFalse(retry.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.NONE, retry.action)
        val confirmed = w2.record(input(t0 + 90_000, playback(playing = false), confirmation = true))
        assertTrue(confirmed.confirmedInterruption)
        assertEquals(SpotifyRecoveryAction.RESUME_PLAY, confirmed.action)
    }

    @Test fun temporaryNetworkFailuresDoNotConsumeRecoveryAttempts() {
        val w = SpotifyWatchdog()
        w.record(input(t0, playback(progress = 1_000)))
        val net = w.record(input(t0 + 60_000, null, failure = SpotifyIssue.NETWORK))
        assertEquals(SpotifyWatchStatus.WAITING_API, net.status)
        assertEquals(SpotifyRecoveryAction.NONE, net.action)
        assertEquals(0, w.snapshot().interruptions)
        assertEquals(0, w.snapshot().recoveryAttempts)
        val tls = w.record(input(t0 + 120_000, null, failure = SpotifyIssue.TLS))
        assertEquals(SpotifyWatchClass.UNREACHABLE, tls.classification)
        assertEquals(0, w.snapshot().recoveryAttempts)
        val back = w.record(input(t0 + 180_000, playback(progress = 181_000)))
        assertEquals(SpotifyWatchClass.PLAYING, back.classification)
        assertEquals(SpotifyRecoveryAction.NONE, back.action)
        assertEquals(0, w.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.MONITORING, w.snapshot().status)
    }
}






