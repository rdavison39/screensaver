package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * R6-R13 (54) Correction R2 integration tests: the local lifecycle / recovery command-dispatch
 * boundary (independent review finding 1 remainder) and late recovery-summary persistence
 * (new finding 2).
 *
 * The tests drive the production `SpotifyPlaybackMonitor` exactly as `SpotifyMusicSession` does:
 * main-thread timers (`onTick`/`runTick`), the serialized worker tick (`tick`), the action, state
 * and sink ports with mocked Spotify responses, and the real persisted `StartupMusicRecorder`
 * behind a synchronized FIFO dispatcher standing in for the single-thread diagnostic writer.
 * No live Spotify request is issued.
 */
class R6R13CorrectionR2Test {
    private val device = "tv-id"
    private val uri = "spotify:playlist:list1"
    private val tvName = "Living Room TV"
    private val account = "acct-1"
    private val t0 = 1_800_000_000_000L

    private fun playback(
        playing: Boolean = true, progress: Long? = null, track: String = "Song A",
        deviceId: String = device, contextUri: String = uri
    ) = SpotifyPlayback(deviceId, contextUri, playing, track, "Artist", "context", true, progress, 200_000L)

    private fun tempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("r6r13-r2").toFile()
        try { block(dir) } finally { dir.walkBottomUp().forEach { runCatching { it.delete() } } }
    }

    /** FIFO dispatcher standing in for the single-thread diagnostic writer (thread-safe). */
    private class QueueDispatcher {
        private val queue = ArrayDeque<() -> Unit>()
        @Synchronized fun submit(block: () -> Unit) { queue.addLast(block) }
        @Synchronized fun flush() { while (queue.isNotEmpty()) queue.removeFirst().invoke() }
    }

    /** Session + worker harness around the production orchestration. */
    private inner class Harness(dir: File) {
        @Volatile var now = t0
        @Volatile var closed = false
        @Volatile var lifecycle = 0L
        @Volatile var musicEnabled = true
        @Volatile var wantsPlayback = true
        @Volatile var sessionAccount: String? = account
        @Volatile var savedAccountId: String? = account
        @Volatile var deviceId: String? = device
        @Volatile var ownedUri: String? = uri
        @Volatile var renewalInProgress = false
        var busyFlag = false
        var playback: SpotifyPlayback? = null
        var playbackError: Exception? = null
        var onRead: (() -> Unit)? = null
        var onCommand: (() -> Unit)? = null
        /** Invoked inside the sink's recoveryAttempt port (inside the dispatch boundary after R2). */
        var onRecoveryAttempt: (() -> Unit)? = null
        val commands = java.util.Collections.synchronizedList(mutableListOf<String>())
        val scheduled = mutableMapOf<MonitorTickKind, Long>()
        val recoveryResults = java.util.Collections.synchronizedList(mutableListOf<Pair<Boolean, String?>>())
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { now }
        val dispatcher = QueueDispatcher()
        val recorder: StartupMusicRecorder
        val monitor: SpotifyPlaybackMonitor

        init {
            store.append(StartupMusicSession(id = "s1", startedAt = t0, version = "2.10.3-r6-r13", build = 54))
            recorder = StartupMusicRecorder(store, "s1", clock = { now }, dispatch = { block -> dispatcher.submit(block) })
            val actions = object : SpotifyMonitorActions {
                override fun readPlayback(report: SpotifyOperationReport): SpotifyPlayback? {
                    onRead?.invoke()
                    playbackError?.let { throw it }
                    return playback
                }
                override fun devices(report: SpotifyOperationReport): List<SpotifyDevice> =
                    listOf(SpotifyDevice(device, tvName, false, "Television", false))
                override fun resumePlay(report: SpotifyOperationReport, deviceId: String) {
                    onCommand?.invoke()
                    commands += "resume:$deviceId"
                }
                override fun restartContext(report: SpotifyOperationReport, deviceId: String, playlistUri: String) {
                    onCommand?.invoke()
                    commands += "restart:$deviceId:$playlistUri"
                }
                override fun configuredDeviceName(): String = tvName
                override fun issue(error: Exception): SpotifyIssue = spotifyIssue(error)
            }
            monitor = SpotifyPlaybackMonitor(
                actions = actions,
                state = { sessionState() },
                sink = sink(),
                busy = { busyFlag },
                clock = { now },
                scheduleTick = { kind, delay -> scheduled[kind] = now + delay },
                cancelTick = { kind -> scheduled.remove(kind) }
            )
        }

        fun sessionState() = SpotifyMonitorState(
            closed, lifecycle, musicEnabled, wantsPlayback, sessionAccount, savedAccountId, deviceId, ownedUri, renewalInProgress)

        private fun sink() = object : SpotifyMonitorSink {
            override fun status(state: SpotifyWatchStatus, detail: String?, at: Long, event: String?) {
                if (closed && state != SpotifyWatchStatus.STOPPED) return
                recorder.recordWatchStatus(state.code, detail, at, event)
            }
            override fun monitor(update: MonitorUpdate) { recorder.recordMonitor(update) }
            override fun exception(where: String, t: Throwable) {
                recorder.recordMonitorException("$where:${t.javaClass.simpleName}", now)
            }
            override fun recoveryAttempt(at: Long, detail: String) {
                onRecoveryAttempt?.invoke()
                recorder.recordRecoveryAttempt(at, detail)
            }
            override fun recoveryResult(at: Long, confirmed: Boolean, detail: String?) {
                recoveryResults += confirmed to detail
                recorder.recordRecoveryResult(at, confirmed, detail)
            }
            override fun observation(playing: Boolean?, at: Long, reads: Int) {
                recorder.recordObservation(playing, at, reads)
            }
            override fun overlayStatus(text: String) {}
        }

        fun report() = SpotifyOperationReport(1L, account, { op, error -> SpotifyOperationProblem(spotifyIssue(error), "${op.label} problem") })

        /** Simulates the main-thread Handler firing a scheduled monitor timer on the worker. */
        fun fire(kind: MonitorTickKind) {
            val due = scheduled.remove(kind)
            if (due != null && due > now) now = due
            monitor.runTick(kind) { body(kind) }
            dispatcher.flush()
        }

        private fun body(kind: MonitorTickKind): Long {
            val s = sessionState()
            if (s.closed) return SpotifyWatchdog.NORMAL_INTERVAL_MS
            if (!s.canRead) { monitor.statusOnly(); return SpotifyWatchdog.NORMAL_INTERVAL_MS }
            if (busyFlag) {
                if (kind != MonitorTickKind.NORMAL) monitor.schedule(kind, SpotifyPlaybackMonitor.RETRY_DELAY_MS)
                return SpotifyPlaybackMonitor.RETRY_DELAY_MS
            }
            busyFlag = true
            try { monitor.tick(kind, report()) } finally { busyFlag = false }
            return SpotifyWatchdog.NORMAL_INTERVAL_MS
        }

        fun advanceTo(time: Long) {
            while (true) {
                val next = scheduled.entries.filter { it.value <= time }.minByOrNull { it.value } ?: break
                fire(next.key)
            }
            if (time > now) now = time
            dispatcher.flush()
        }

        fun start() {
            monitor.begin()
            dispatcher.flush()
        }

        /**
         * Session end, mirroring the corrected session + MyDreamService ordering: the terminal
         * state mutation and stopped status run inside the dispatch gate, the session-end marker
         * is recorded afterwards.
         */
        fun end() {
            monitor.lifecycle {
                closed = true
                lifecycle++
                monitor.ended(now)
            }
            now += 1
            recorder.recordEnded(now)
            dispatcher.flush()
        }

        /** Intentional overlay pause, mirroring the session's gate-protected lifecycle transition. */
        fun ownerPause() {
            monitor.lifecycle {
                wantsPlayback = false
                lifecycle++
                monitor.ownerPaused(now)
            }
            dispatcher.flush()
        }

        /** Music switched off in the overlay, mirroring the session's gate-protected transition. */
        fun musicOff() {
            monitor.lifecycle {
                musicEnabled = false
                lifecycle++
                monitor.musicSwitchedOff(now)
            }
            dispatcher.flush()
        }

        /** Account change, mirroring the session's gate-protected lifecycle transition. */
        fun accountChange(id: String = "acct-2") {
            monitor.lifecycle {
                savedAccountId = id
                lifecycle++
                monitor.accountChanged(now)
            }
            dispatcher.flush()
        }

        fun entry() = store.read().first { it.id == "s1" }
    }

    // --- Finding 1 remainder: local lifecycle changes cannot interleave inside the dispatch boundary ---

    /**
     * Runs one real two-thread race: the worker is inside the attempt-diagnostic callback of the
     * automatic recovery command (inside the dispatch boundary) while another thread performs a
     * local lifecycle transition. The transition must not be able to complete before the attempt
     * commit; once the boundary is released the command was already dispatched and the historical
     * attempt evidence, terminal diagnostics and passive monitoring must stay consistent.
     */
    private fun raceAtDispatchBoundary(
        label: String, transition: (Harness) -> Unit,
        expectedStatus: SpotifyWatchStatus, expectedState: String
    ) = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        val transitionStarted = CountDownLatch(1)
        val transitionDone = CountDownLatch(1)
        val completedInsideBoundary = AtomicBoolean(false)
        h.onRecoveryAttempt = {
            val other = Thread {
                transitionStarted.countDown()
                transition(h)
                transitionDone.countDown()
            }
            other.isDaemon = true
            other.start()
            transitionStarted.await(2, TimeUnit.SECONDS)
            // The dispatch boundary is held while this callback runs: a local lifecycle transition
            // must not complete inside the check-to-command boundary.
            if (transitionDone.await(500, TimeUnit.MILLISECONDS)) completedInsideBoundary.set(true)
        }
        h.start()
        h.advanceTo(t0 + 75_000)
        assertTrue("$label: lifecycle transition did not complete", transitionDone.await(2, TimeUnit.SECONDS))
        assertFalse("$label: lifecycle transition completed inside the dispatch boundary", completedInsideBoundary.get())
        // The attempt was committed before the lifecycle change, so the command was already dispatched.
        assertEquals("$label: commands", listOf("resume:$device"), h.commands.toList())
        assertFalse("$label: recovery pending", h.monitor.snapshot().recoveryPending)
        assertEquals("$label: monitor status", expectedStatus, h.monitor.snapshot().status)
        var entry = h.entry()
        assertEquals("$label: persisted monitor state", expectedState, entry.monitorState)
        assertEquals("$label: historical attempt preserved", 1, entry.recoveryAttempts)
        assertEquals("$label: historical result", "recovery_requested", entry.recoveryResult)
        // Passive monitoring continues; no further command and no late recovery result mutates the summary.
        h.advanceTo(t0 + 3_600_000)
        assertEquals("$label: no further command", 1, h.commands.size)
        entry = h.entry()
        assertEquals("$label: no late recovery result", "recovery_requested", entry.recoveryResult)
        assertEquals("$label: terminal state retained", expectedState, entry.monitorState)
        assertEquals("$label: history retained", 1, entry.recoveryAttempts)
        assertTrue("$label: no premature success", h.recoveryResults.none { it.first })
    }

    @Test fun terminationRaceAtDispatchBoundaryIsSerialized() =
        raceAtDispatchBoundary("termination", { it.end() }, SpotifyWatchStatus.STOPPED, "stopped")

    @Test fun intentionalPauseRaceAtDispatchBoundaryIsSerialized() =
        raceAtDispatchBoundary("intentional pause", { it.ownerPause() }, SpotifyWatchStatus.SUSPENDED_PAUSED, "suspended_paused")

    @Test fun musicOffRaceAtDispatchBoundaryIsSerialized() =
        raceAtDispatchBoundary("music off", { it.musicOff() }, SpotifyWatchStatus.SUSPENDED_MUSIC_OFF, "suspended_music_off")

    @Test fun accountChangeRaceAtDispatchBoundaryIsSerialized() =
        raceAtDispatchBoundary("account change", { it.accountChange() }, SpotifyWatchStatus.SUSPENDED_ACCOUNT, "suspended_account")

    @Test fun lifecycleChangeBeforeTheDispatchBoundarySuppressesTheCommand() = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        val readInFlight = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        var reads = 0
        h.onRead = {
            reads++
            if (reads == 3) {                 // the fresh evidence read immediately before the boundary
                readInFlight.countDown()
                releaseRead.await(2, TimeUnit.SECONDS)
            }
        }
        h.start()
        val worker = Thread { h.advanceTo(t0 + 75_000) }
        worker.start()
        assertTrue(readInFlight.await(2, TimeUnit.SECONDS))
        // The lifecycle change wins while the worker is still in the fresh evidence read.
        h.ownerPause()
        releaseRead.countDown()
        worker.join(5_000)
        assertEquals(emptyList<String>(), h.commands.toList())
        assertEquals(0, h.monitor.snapshot().recoveryAttempts)
        assertEquals(0, h.entry().recoveryAttempts)
        assertEquals("suspended_paused", h.entry().monitorState)
    }

    // --- Commands already dispatched before a lifecycle change (cannot be recalled) ---

    private fun commandBoundaryTransition(
        label: String, transition: (Harness) -> Unit,
        expectedStatus: SpotifyWatchStatus, expectedState: String
    ) = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        h.onCommand = { transition(h) }
        h.start()
        h.advanceTo(t0 + 75_000)
        // The command was committed and is already being dispatched when the lifecycle changes.
        assertEquals("$label: one command", listOf("resume:$device"), h.commands.toList())
        var entry = h.entry()
        assertEquals("$label: persisted state", expectedState, entry.monitorState)
        assertEquals("$label: attempt recorded once", 1, entry.recoveryAttempts)
        assertEquals("$label: historical result", "recovery_requested", entry.recoveryResult)
        assertFalse("$label: not pending", h.monitor.snapshot().recoveryPending)
        assertEquals("$label: monitor status", expectedStatus, h.monitor.snapshot().status)
        // No verification, no late recovery result and no further command after the lifecycle change.
        h.advanceTo(t0 + 3_600_000)
        assertEquals("$label: no further command", 1, h.commands.size)
        entry = h.entry()
        assertEquals("$label: state retained", expectedState, entry.monitorState)
        assertEquals("$label: attempt retained", 1, entry.recoveryAttempts)
        assertEquals("$label: result not mutated late", "recovery_requested", entry.recoveryResult)
        assertTrue("$label: no recovery result recorded", h.recoveryResults.isEmpty())
    }

    @Test fun terminationAtCommandBoundaryKeepsTerminalDiagnosticsConsistent() =
        commandBoundaryTransition("termination", { it.end() }, SpotifyWatchStatus.STOPPED, "stopped")

    @Test fun accountChangeAtCommandBoundaryKeepsDiagnosticsConsistent() =
        commandBoundaryTransition("account change", { it.accountChange() }, SpotifyWatchStatus.SUSPENDED_ACCOUNT, "suspended_account")

    @Test fun intentionalPauseAtCommandBoundaryKeepsDiagnosticsConsistent() =
        commandBoundaryTransition("intentional pause", { it.ownerPause() }, SpotifyWatchStatus.SUSPENDED_PAUSED, "suspended_paused")

    @Test fun musicOffAtCommandBoundaryKeepsDiagnosticsConsistent() =
        commandBoundaryTransition("music off", { it.musicOff() }, SpotifyWatchStatus.SUSPENDED_MUSIC_OFF, "suspended_music_off")

    // --- New finding 2: late asynchronous recovery results cannot mutate a terminal session ---

    @Test fun lateRecoverySummaryWritesCannotMutateTerminalSession() = tempDir { dir ->
        val h = Harness(dir)
        // Active session: the recovery summary records the dispatched attempt and its result.
        h.recorder.recordRecoveryAttempt(t0 + 1_000, "Requested playback resume after a confirmed unexpected interruption")
        h.recorder.recordRecoveryResult(t0 + 2_000, true, "Playback confirmed progressing on the TV")
        h.dispatcher.flush()
        var entry = h.entry()
        assertEquals(1, entry.recoveryAttempts)
        assertEquals("resume_accepted", entry.recoveryResult)
        // The session becomes terminal: the stopped monitoring status, then the session end marker.
        h.recorder.recordWatchStatus(SpotifyWatchStatus.STOPPED.code, null, t0 + 3_000, "monitor_stopped")
        h.recorder.recordEnded(t0 + 3_001)
        h.dispatcher.flush()
        // Late asynchronous recovery writes are ignored; the historical summary is preserved unchanged.
        h.recorder.recordRecoveryAttempt(t0 + 4_000, "Late attempt")
        h.recorder.recordRecoveryResult(t0 + 5_000, false, "Recovery was not confirmed")
        h.dispatcher.flush()
        entry = h.entry()
        assertEquals("stopped", entry.monitorState)
        assertEquals(1, entry.recoveryAttempts)
        assertEquals(t0 + 2_000, entry.recoveryAt)
        assertEquals("resume_accepted", entry.recoveryResult)
        assertEquals("Playback confirmed progressing on the TV", entry.recoveryDetail)
    }

    @Test fun endedSessionDoesNotPresentARecoveryRequestAsActive() = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        h.onCommand = { h.end() }
        h.start()
        h.advanceTo(t0 + 75_000)
        val entry = h.entry()
        assertEquals("stopped", entry.monitorState)
        assertEquals(1, entry.recoveryAttempts)
        // The persisted summary keeps the historical request without implying an active recovery.
        val fields = StartupMusicDiagnostics.monitorFields(entry, h.now + 900_000).toMap()
        assertEquals("Monitoring stopped — screensaver ended", fields.getValue("Playback monitoring"))
        assertTrue(fields.getValue("Playback monitoring").startsWith("Monitoring stopped"))
        assertTrue(fields.getValue("Last recovery result").contains("session ended before confirmation"))
        assertFalse(fields.getValue("Last recovery result").contains("Recovery unconfirmed"))
    }

    // --- Preserved previously corrected behaviour through the production orchestration ---

    @Test fun orchestrationPreservesTwoAttemptsAndFiveMinuteSpacing() = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        h.start()
        h.advanceTo(t0 + 75_000)                       // confirmed pause -> attempt 1 (resume)
        assertEquals(listOf("resume:$device"), h.commands.toList())
        assertEquals(1, h.monitor.snapshot().recoveryAttempts)
        val attempt1 = h.monitor.snapshot().lastRecoveryAt!!
        h.playback = playback(playing = true, progress = 25_000)
        h.advanceTo(attempt1 + 15_000)                 // advancing progress confirms recovery
        assertEquals("recovered", h.monitor.snapshot().lastRecoveryResult)
        // A second interruption inside the five-minute spacing window is not recovered.
        h.playback = playback(playing = false, progress = 30_000)
        h.advanceTo(attempt1 + 120_000)
        assertEquals(1, h.commands.size)
        assertEquals(SpotifyWatchStatus.SUSPENDED_SPACING, h.monitor.snapshot().status)
        assertEquals(1, h.monitor.snapshot().recoveryAttempts)
        // The second attempt becomes eligible only after the five-minute spacing interval.
        h.advanceTo(attempt1 + 330_000)
        assertEquals(2, h.commands.size)
        assertEquals(2, h.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.RECOVERING, h.monitor.snapshot().status)
        h.playback = playback(playing = true, progress = 60_000)
        h.advanceTo(attempt1 + 345_000)
        assertEquals("recovered", h.monitor.snapshot().lastRecoveryResult)
        // A third interruption is refused by the two-attempt limit; passive monitoring continues.
        h.playback = playback(playing = false, progress = 70_000)
        h.advanceTo(h.now + 600_000)
        assertEquals(2, h.commands.size)
        assertEquals(2, h.monitor.snapshot().recoveryAttempts)
        assertEquals(3, h.monitor.snapshot().interruptions)
        assertEquals(SpotifyWatchStatus.LIMIT_REACHED, h.monitor.snapshot().status)
        assertTrue(h.monitor.snapshot().checks > 6)
        assertEquals("limit_reached", h.entry().monitorState)
    }
}

