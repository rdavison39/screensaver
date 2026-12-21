package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class R6R9CecVolumeTest {
    private class TestScheduler : StartupVolumeScheduler {
        var time = 0L
        private var seq = 0
        private data class Entry(var due: Long, val order: Int, var cancelled: Boolean, val action: () -> Unit)
        private val tasks = mutableListOf<Entry>()
        override fun now() = time
        override fun postDelayed(delayMs: Long, action: () -> Unit): StartupVolumeTask {
            val entry = Entry(time + delayMs.coerceAtLeast(0L), seq++, false, action)
            tasks.add(entry)
            return object : StartupVolumeTask { override fun cancel() { entry.cancelled = true } }
        }
        fun advance(ms: Long) {
            val target = time + ms.coerceAtLeast(0L)
            while (true) {
                val next = tasks.filter { !it.cancelled && it.due <= target }
                    .minWithOrNull(compareBy<Entry> { it.due }.thenBy { it.order }) ?: break
                tasks.remove(next)
                time = next.due
                next.action()
            }
            if (time < target) time = target
        }
    }

    private class PlainPort(var level: Int, var mutedValue: Boolean = false) : StartupVolumePort {
        var maxValue = 100
        var minValue = 0
        var fixed = false
        var policy = StartupVolumePolicy()
        val reports = mutableListOf<String>()
        var setCalls = 0
        override fun current() = level
        override fun muted() = mutedValue
        override fun max() = maxValue
        override fun min() = minValue
        override fun isVolumeFixed() = fixed
        override fun setVolume(value: Int) { setCalls++; level = value }
        override fun mute() { mutedValue = true }
        override fun readPolicy() = policy
        override fun report(message: String) { reports.add(message) }
    }

    /** Models the observed Sony/Onkyo CEC behavior: TV sets immediately; one CEC step later AVR reports back. */
    private class CecPort(initial: Int, private val scheduler: TestScheduler, var cecDelayMs: Long = 300L) : StartupVolumePort {
        var tvLevel = initial
        var avrLevel = initial
        var mutedValue = false
        var maxValue = 100
        var minValue = 0
        var fixed = false
        var policy = StartupVolumePolicy()
        var setCalls = 0
        val reports = mutableListOf<String>()
        override fun current() = tvLevel
        override fun muted() = mutedValue
        override fun max() = maxValue
        override fun min() = minValue
        override fun isVolumeFixed() = fixed
        override fun setVolume(value: Int) {
            setCalls++
            val oldAvr = avrLevel
            tvLevel = value
            avrLevel = when {
                value < oldAvr -> maxOf(oldAvr - 1, value)
                value > oldAvr -> minOf(oldAvr + 1, value)
                else -> oldAvr
            }
            val reported = avrLevel
            scheduler.postDelayed(cecDelayMs) { tvLevel = reported }
        }
        override fun mute() { mutedValue = true }
        override fun readPolicy() = policy
        override fun report(message: String) { reports.add(message) }
    }

    /** Receiver never follows programmatic changes: every set snaps back to the previous TV value. */
    private class SnapBackPort(initial: Int, private val scheduler: TestScheduler) : StartupVolumePort {
        var tvLevel = initial
        var mutedValue = false
        var maxValue = 100
        var minValue = 0
        var fixed = false
        var policy = StartupVolumePolicy()
        val reports = mutableListOf<String>()
        var setCalls = 0
        override fun current() = tvLevel
        override fun muted() = mutedValue
        override fun max() = maxValue
        override fun min() = minValue
        override fun isVolumeFixed() = fixed
        override fun setVolume(value: Int) {
            setCalls++
            val previous = tvLevel
            tvLevel = value
            scheduler.postDelayed(300L) { tvLevel = previous }
        }
        override fun mute() { mutedValue = true }
        override fun readPolicy() = policy
        override fun report(message: String) { reports.add(message) }
    }

    /** First set produces a legitimate single CEC step; subsequent step calls make no progress. */
    private class NoProgressCecPort(initial: Int, private val scheduler: TestScheduler) : StartupVolumePort {
        var tvLevel = initial
        var mutedValue = false
        var maxValue = 100
        var minValue = 0
        var fixed = false
        var policy = StartupVolumePolicy()
        val reports = mutableListOf<String>()
        var setCalls = 0
        override fun current() = tvLevel
        override fun muted() = mutedValue
        override fun max() = maxValue
        override fun min() = minValue
        override fun isVolumeFixed() = fixed
        override fun setVolume(value: Int) {
            setCalls++
            if (setCalls == 1) {
                val reported = (tvLevel - 1).coerceAtLeast(minValue)
                tvLevel = value
                scheduler.postDelayed(300L) { tvLevel = reported }
            }
        }
        override fun mute() { mutedValue = true }
        override fun readPolicy() = policy
        override fun report(message: String) { reports.add(message) }
    }

    /** Exact DEF-029 trace: request 35 from 50, receiver reports 42; request 41, receiver reports 40. */
    private class Def029Port(private val scheduler: TestScheduler) : StartupVolumePort {
        var level = 50
        var calls = 0
        val reports = mutableListOf<String>()
        override fun current() = level
        override fun muted() = false
        override fun max() = 100
        override fun min() = 0
        override fun isVolumeFixed() = false
        override fun setVolume(value: Int) {
            calls++
            val previous = level
            level = value
            val feedback = if (calls == 1) 42 else if (value > previous) value else (value - 1).coerceAtLeast(0)
            scheduler.postDelayed(300L) { level = feedback }
        }
        override fun mute() = Unit
        override fun readPolicy() = StartupVolumePolicy(35)
        override fun report(message: String) { reports.add(message) }
    }

    private fun result(
        outcome: StartupVolumeOutcome = StartupVolumeOutcome.COMPLETE,
        allow: Boolean = true,
        settled: Int = 35,
        maximum: Int = 35,
        diagnostic: String = ""
    ) = StartupVolumeResult(outcome, 50, maximum, maximum, settled, 0, 0L, false, allow, diagnostic)

    @Test fun normalTvFastPathVerifiesSettledAndAllowsPlayback() {
        val port = PlainPort(50)
        val scheduler = TestScheduler()
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        assertEquals(35, port.level)
        assertEquals(0, results.size)
        scheduler.advance(1_400L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.COMPLETE, result.outcome)
        assertTrue(result.success)
        assertTrue(result.allowAutomaticAudio)
        assertFalse(result.receiverOverride)
        assertEquals(0, result.steps)
        assertEquals(1_400L, result.durationMs)
        assertTrue(port.reports.any { it.startsWith("Settled:") && it.contains("actual=35") })
        assertTrue(port.reports.any { it.startsWith("Prepared:") })
    }

    @Test fun def029ExtraDownwardCecFeedbackConvergesAndUpdatesOverlay() {
        val scheduler = TestScheduler()
        val port = Def029Port(scheduler)
        val updates = mutableListOf<StartupVolumeProgress?>()
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler) { updates.add(it) }
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        assertEquals(50, updates.first()!!.current)
        assertEquals(35, updates.first()!!.target)
        scheduler.advance(700L)
        assertTrue(updates.any { it?.current == 42 })
        assertTrue(port.reports.any { it.startsWith("Step: index=1 target=41") })
        scheduler.advance(10_000L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.COMPLETE, result.outcome)
        assertTrue(result.settled <= 35)
        assertTrue(result.allowAutomaticAudio)
        assertEquals(40, updates.first { it?.current == 40 }!!.current)
        assertNull(updates.last())
        val gate = StartupAudioGate()
        gate.resolve(result)
        assertTrue(gate.allowsAutomaticAudio())
        controller.restore(safe = true)
        scheduler.advance(12_000L)
        assertEquals(50, port.level)
    }

    @Test fun cecSingleStepOverrideConvergesReliablyFrom50To35() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(700L)
        assertTrue(port.reports.any { it.startsWith("ReceiverOverrideDetected:") })
        scheduler.advance(10_000L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.COMPLETE, result.outcome)
        assertTrue(result.receiverOverride)
        assertEquals(50, result.original)
        assertEquals(35, result.target)
        assertEquals(35, result.settled)
        assertEquals(14, result.steps)
        assertEquals(9800L, result.durationMs)
        assertTrue(result.allowAutomaticAudio)
        assertEquals(35, port.tvLevel)
        assertEquals(35, port.avrLevel)
        assertEquals(14, port.reports.count { it.startsWith("Step:") })
        assertTrue(port.reports.any { it.startsWith("Settled:") && it.contains("actual=35") && it.contains("steps=14") })
    }

    @Test fun singleCecStep49IsRecognizedAsReceiverOverride() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(700L)
        assertTrue(port.reports.any { it.startsWith("ReceiverOverrideDetected: original=50 target=35 settled=49") })
        assertTrue(port.reports.any { it.startsWith("Step: index=1 target=48") })
        assertTrue(results.isEmpty())
        scheduler.advance(10_000L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.COMPLETE, result.outcome)
        assertTrue(result.receiverOverride)
        assertEquals(35, result.settled)
        assertEquals(35, port.tvLevel)
        assertEquals(35, port.avrLevel)
    }

    @Test fun volumeAlreadyBelowMaximumIsUnchangedAndSafe() {
        val port = PlainPort(25)
        val scheduler = TestScheduler()
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(1_400L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.COMPLETE, result.outcome)
        assertEquals(25, port.level)
        assertEquals(0, result.steps)
        assertEquals(0, port.setCalls)
        assertTrue(result.allowAutomaticAudio)
        assertTrue(port.reports.any { it.startsWith("No reduction required:") })
    }

    @Test fun volumeAtMaximumDoesNotIssueAnUpwardOrRedundantCommand() {
        val port = PlainPort(35)
        val scheduler = TestScheduler()
        val overlay = mutableListOf<StartupVolumeProgress?>()
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler) { overlay.add(it) }
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(1_400L)
        assertEquals(35, results.single().settled)
        assertEquals(0, port.setCalls)
        assertTrue(overlay.none { it != null })
    }

    @Test fun progressUsesActualDeviceRange() {
        val progress = StartupVolumeProgress(10, 50, 35, 42)
        assertEquals(0.625f, progress.targetFraction, 0.0001f)
        assertEquals(0.8f, progress.currentFraction, 0.0001f)
    }

    @Test fun mutedStartupIsPreservedAndAllowsPlayback() {
        val port = PlainPort(50, mutedValue = true)
        val scheduler = TestScheduler()
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(0L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.MUTED, result.outcome)
        assertTrue(result.allowAutomaticAudio)
        assertEquals(50, port.level)
        assertEquals(0, port.setCalls)
        assertTrue(port.mutedValue)
        assertTrue(port.reports.any { it.contains("Mute preserved: startup limit not applied") })
    }

    @Test fun partialDecreaseDuringInitialWaitContinuesReduction() {
        val scheduler = TestScheduler()
        val port = PlainPort(50)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.postDelayed(350L) { port.level = 40 }
        scheduler.advance(700L)
        assertTrue(results.isEmpty())
        assertTrue(port.reports.any { it.startsWith("ReceiverOverrideDetected: original=50 target=35 settled=40") })
        scheduler.advance(10_000L)
        assertEquals(StartupVolumeOutcome.COMPLETE, results.single().outcome)
        assertEquals(35, port.level)
    }

    @Test fun unchangedInitialSettleRetriesThenAllowsPlayback() {
        val scheduler = TestScheduler()
        val port = SnapBackPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(13_000L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.ABORTED_NO_PROGRESS, result.outcome)
        assertEquals(50, result.settled)
        assertEquals(2, result.steps)
        assertTrue(result.receiverOverride)
        assertTrue(result.allowAutomaticAudio)
        assertTrue(result.diagnostic.contains("playback continues"))
        assertTrue(port.reports.any { it.contains("Aborted: reason=no_progress") })
        controller.restore(safe = true)
        scheduler.advance(5_000L)
        assertTrue(port.setCalls > 1)
        assertEquals(50, port.tvLevel)
        assertTrue(port.reports.any { it.contains("Restore skipped:") })
    }

    @Test fun delayedCecResponseWithinVerificationWindowsIsHandled() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler, cecDelayMs = 500L)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(700L)
        assertTrue(port.reports.any { it.startsWith("ReceiverOverrideDetected:") })
        scheduler.advance(10_000L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.COMPLETE, result.outcome)
        assertEquals(35, port.tvLevel)
        assertEquals(35, port.avrLevel)
    }

    @Test fun delayedReceiverResponseBeyondStepWindowDoesNotReportFalseSuccess() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler, cecDelayMs = 650L)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(13_000L)
        val result = results.single()
        assertTrue(result.aborted)
        assertFalse(result.success)
        assertEquals(1, results.count { true })
    }

    @Test fun manualVolumeInterventionDuringCecLoopAbortsAndPreservesManualVolume() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(700L)
        controller.userVolume()
        scheduler.advance(10_000L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.ABORTED_MANUAL, result.outcome)
        assertTrue(result.allowAutomaticAudio)
        assertTrue(result.settled > 35)
        assertTrue(result.diagnostic.contains("playback continues"))
        assertTrue(port.reports.any { it.contains("Aborted: reason=manual_volume") })
        val stepsAtAbort = port.reports.count { it.startsWith("Step:") }
        scheduler.advance(10_000L)
        assertEquals(stepsAtAbort, port.reports.count { it.startsWith("Step:") })
        val levelAtAbort = port.tvLevel
        controller.restore(safe = true)
        assertEquals(levelAtAbort, port.tvLevel)
        assertTrue(port.reports.any { it.contains("manual volume change preserved") })
    }

    @Test fun additionalDownwardChangeCompletesSafely() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(700L)
        scheduler.postDelayed(500L) { port.tvLevel = 30 }
        scheduler.advance(1_400L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.COMPLETE, result.outcome)
        assertTrue(result.allowAutomaticAudio)
        assertEquals(30, result.settled)
    }

    @Test fun unexpectedUpwardChangeAbortsWithoutAllowingLoudPlayback() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(700L)
        scheduler.postDelayed(500L) { port.tvLevel = 70 }
        scheduler.advance(600L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.ABORTED_UNEXPECTED, result.outcome)
        assertTrue(result.allowAutomaticAudio)
        assertTrue(port.reports.any { it.contains("Aborted: reason=unexpected_increase") })
    }

    @Test fun noProgressRetriesOnceThenAborts() {
        val scheduler = TestScheduler()
        val port = NoProgressCecPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(13_000L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.ABORTED_NO_PROGRESS, result.outcome)
        assertTrue(result.allowAutomaticAudio)
        assertEquals(49, result.settled)
        assertEquals(2, result.steps)
        assertTrue(port.reports.any { it.startsWith("ReceiverOverrideDetected:") })
        assertEquals(1, port.reports.count { it.startsWith("StepRetry:") })
        assertTrue(port.reports.any { it.contains("Aborted: reason=no_progress") })
    }

    @Test fun excessiveReductionTimesOutWithoutSuccess() {
        val scheduler = TestScheduler()
        val port = CecPort(100, scheduler).apply { policy = StartupVolumePolicy(35) }
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(13_000L)
        val result = results.single()
        assertEquals(StartupVolumeOutcome.ABORTED_TIMEOUT, result.outcome)
        assertFalse(result.success)
        assertTrue(result.allowAutomaticAudio)
        assertEquals(17, result.steps)
        assertEquals(10_900L, result.durationMs)
        assertTrue(result.settled > 35)
        assertTrue(port.reports.any { it.contains("Aborted: reason=timeout") })
        assertTrue(port.reports.none { it.startsWith("Prepared: original=100") })
    }

    @Test fun dreamTerminationCancelsStartupAdjustmentAndDelayedCallbacks() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(300L)
        controller.stopSession()
        scheduler.advance(20_000L)
        assertTrue(results.isEmpty())
        assertTrue(port.reports.any { it.contains("Aborted: reason=dream_stopped") })
        assertEquals(0, port.reports.count { it.startsWith("Step:") })
        val level = port.tvLevel
        controller.restore(safe = true)
        scheduler.advance(5_000L)
        assertEquals(level, port.tvLevel)
        assertTrue(port.reports.any { it.contains("Restore skipped: volume changed externally") })
    }

    @Test fun ownershipChangeSupersedesCecLoopAndOldCallbacksCannotAffectNewSession() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val ownership = StartupVolumeOwnership()
        val old = SpotifyVolumeController(port, ownership, scheduler)
        val oldResults = mutableListOf<StartupVolumeResult>()
        assertTrue(old.prepare { oldResults.add(it) })
        scheduler.advance(1300L)
        assertTrue(port.reports.count { it.startsWith("Step:") } >= 2)
        val replacement = SpotifyVolumeController(port, ownership, scheduler)
        val newResults = mutableListOf<StartupVolumeResult>()
        assertTrue(replacement.prepare { newResults.add(it) })
        scheduler.advance(12_000L)
        assertTrue(oldResults.isEmpty())
        val result = newResults.single()
        assertEquals(StartupVolumeOutcome.COMPLETE, result.outcome)
        assertEquals(47, result.original)
        assertEquals(35, result.settled)
        assertEquals(35, port.tvLevel)
        assertEquals(35, port.avrLevel)
        val levelAfterNew = port.tvLevel
        old.restore(safe = true)
        assertEquals(levelAfterNew, port.tvLevel)
    }

    @Test fun cecExitRestorationRaisesOneStepAtATime() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(10_000L)
        assertEquals(StartupVolumeOutcome.COMPLETE, results.single().outcome)
        assertEquals(35, port.tvLevel)
        controller.restore(safe = true)
        scheduler.advance(12_000L)
        assertEquals(50, port.tvLevel)
        assertEquals(50, port.avrLevel)
        assertEquals(15, port.reports.count { it.startsWith("RestoreStep:") })
        assertTrue(port.reports.any { it.contains("Restore: original=50 current=35 stepwise=true") })
        assertTrue(port.reports.any { it.contains("Restored volume where safe: 50") })
    }

    @Test fun manualVolumeDuringCecRestorationCancelsRemainingSteps() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(10_000L)
        controller.restore(safe = true)
        scheduler.advance(600L)
        val levelAtManual = port.tvLevel
        controller.userVolume()
        scheduler.advance(5_000L)
        assertEquals(levelAtManual, port.tvLevel)
        assertEquals(2, port.reports.count { it.startsWith("RestoreStep:") })
        assertTrue(port.reports.any { it.contains("Restore skipped: manual volume change preserved") })
    }

    @Test fun externalVolumeChangeDuringCecRestorationSkipsRestore() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(10_000L)
        controller.restore(safe = true)
        scheduler.advance(600L)
        scheduler.postDelayed(500L) { port.tvLevel = 43 }
        scheduler.advance(600L)
        assertEquals(43, port.tvLevel)
        assertTrue(port.reports.any { it.contains("Restore skipped: volume changed externally expected=37 current=43") })
        scheduler.advance(5_000L)
        assertEquals(43, port.tvLevel)
    }

    @Test fun newSessionSupersedesInFlightCecRestoration() {
        val scheduler = TestScheduler()
        val port = CecPort(50, scheduler)
        val ownership = StartupVolumeOwnership()
        val old = SpotifyVolumeController(port, ownership, scheduler)
        val oldResults = mutableListOf<StartupVolumeResult>()
        assertTrue(old.prepare { oldResults.add(it) })
        scheduler.advance(10_000L)
        assertEquals(35, port.tvLevel)
        old.restore(safe = true)
        scheduler.advance(600L)
        val replacement = SpotifyVolumeController(port, ownership, scheduler)
        val newResults = mutableListOf<StartupVolumeResult>()
        assertTrue(replacement.prepare { newResults.add(it) })
        scheduler.advance(5_000L)
        val result = newResults.single()
        assertEquals(StartupVolumeOutcome.COMPLETE, result.outcome)
        assertEquals(35, port.tvLevel)
        assertEquals(35, port.avrLevel)
        assertEquals(1, oldResults.size)
        assertEquals(StartupVolumeOutcome.COMPLETE, oldResults.single().outcome)
        assertEquals(2, port.reports.count { it.startsWith("RestoreStep:") })
    }

    @Test fun audioPlaybackGateBlocksAutomaticAudioUntilResolved() {
        val gate = StartupAudioGate()
        assertTrue(gate.isPending())
        assertTrue(gate.allowsPresentation())
        assertFalse(gate.allowsAutomaticAudio())
        gate.resolve(result(outcome = StartupVolumeOutcome.COMPLETE, allow = true))
        assertFalse(gate.isPending())
        assertTrue(gate.allowsPresentation())
        assertTrue(gate.allowsAutomaticAudio())
        assertNull(gate.diagnosticMessage())
        gate.reset()
        assertTrue(gate.isPending())
        assertTrue(gate.allowsPresentation())
        assertFalse(gate.allowsAutomaticAudio())
    }

    @Test fun failedAdjustmentReleasesAutomaticPlaybackWithDiagnostic() {
        val failed = result(
            outcome = StartupVolumeOutcome.ABORTED_TIMEOUT,
            allow = false,
            settled = 49,
            maximum = 35,
            diagnostic = "Startup volume remains above the configured maximum 35 (current 49); playback continues."
        )
        val gate = StartupAudioGate()
        gate.resolve(failed)
        assertFalse(gate.isPending())
        assertTrue(gate.allowsAutomaticAudio())
        assertTrue(gate.allowsPresentation())
        val diagnostic = gate.diagnosticMessage()
        assertNotNull(diagnostic)
        assertTrue(diagnostic!!.contains("playback continues"))
    }

    @Test fun timedOutAdjustmentReleasesAutomaticPlaybackWithDiagnostic() {
        val scheduler = TestScheduler()
        val port = CecPort(100, scheduler).apply { policy = StartupVolumePolicy(35) }
        val controller = SpotifyVolumeController(port, StartupVolumeOwnership(), scheduler)
        val results = mutableListOf<StartupVolumeResult>()
        assertTrue(controller.prepare { results.add(it) })
        scheduler.advance(13_000L)
        val result = results.single()
        val gate = StartupAudioGate()
        gate.resolve(result)
        assertTrue(gate.allowsAutomaticAudio())
        assertTrue(gate.allowsPresentation())
        assertTrue(gate.diagnosticMessage()!!.contains("playback continues"))
    }
}
