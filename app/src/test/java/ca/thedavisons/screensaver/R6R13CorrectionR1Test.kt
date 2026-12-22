package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * R6-R13 (54) Correction R1 integration-level tests.
 *
 * These drive the production recovery orchestration (`SpotifyPlaybackMonitor`) the way
 * `SpotifyMusicSession` does: main-thread timer ticks (`runTick`/`onTick`), the serialized worker
 * tick (`tick`) with mocked Spotify responses, the real persisted `StartupMusicRecorder` behind a
 * queued single-thread dispatcher, and simulated session lifecycle events (owner pause, music off,
 * account change, playlist change, session end). No live Spotify request is issued; every reading
 * is synthetic.
 */
class R6R13CorrectionR1Test {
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
        val dir = Files.createTempDirectory("r6r13-r1").toFile()
        try { block(dir) } finally { dir.walkBottomUp().forEach { runCatching { it.delete() } } }
    }

    /** FIFO dispatcher standing in for the single-thread diagnostic writer. */
    private class QueueDispatcher {
        private val queue = ArrayDeque<() -> Unit>()
        fun submit(block: () -> Unit) { queue.addLast(block) }
        fun flush() { while (queue.isNotEmpty()) queue.removeFirst().invoke() }
    }

    /** Session + worker harness around the production orchestration. */
    private inner class Harness(dir: File) {
        // Session state (the session's volatile fields).
        var now = t0
        var closed = false
        var lifecycle = 0L
        var musicEnabled = true
        var wantsPlayback = true
        var sessionAccount: String? = account
        var savedAccountId: String? = account
        var deviceId: String? = device
        var ownedUri: String? = uri
        var renewalInProgress = false
        var busyFlag = false
        // Mocked Spotify responses.
        var playback: SpotifyPlayback? = null
        var playbackError: Exception? = null
        var devices: List<SpotifyDevice> = listOf(SpotifyDevice(device, tvName, false, "Television", false))
        var devicesError: Exception? = null
        var commandError: Exception? = null
        var onRead: (() -> Unit)? = null
        var onDevices: (() -> Unit)? = null
        var onCommand: (() -> Unit)? = null
        // Observed effects.
        val commands = mutableListOf<String>()
        val reads = mutableListOf<Long>()
        val scheduled = mutableMapOf<MonitorTickKind, Long>()
        val statusCalls = mutableListOf<SpotifyWatchStatus>()
        val recoveryResults = mutableListOf<Pair<Boolean, String?>>()
        val monitorUpdates = mutableListOf<MonitorUpdate>()
        val recorderAttempts = mutableListOf<String>()
        val overlay = mutableListOf<String>()
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { now }
        val dispatcher = QueueDispatcher()
        val recorder: StartupMusicRecorder
        val monitor: SpotifyPlaybackMonitor

        init {
            store.append(StartupMusicSession(id = "s1", startedAt = t0, version = "2.10.3-r6-r13", build = 54))
            recorder = StartupMusicRecorder(store, "s1", clock = { now }, dispatch = { block -> dispatcher.submit(block) })
            val actions = object : SpotifyMonitorActions {
                override fun readPlayback(report: SpotifyOperationReport): SpotifyPlayback? {
                    reads += now
                    onRead?.invoke()
                    playbackError?.let { throw it }
                    return playback
                }
                override fun devices(report: SpotifyOperationReport): List<SpotifyDevice> {
                    onDevices?.invoke()
                    devicesError?.let { throw it }
                    return devices
                }
                override fun resumePlay(report: SpotifyOperationReport, deviceId: String) {
                    onCommand?.invoke()
                    commandError?.let { throw it }
                    commands += "resume:$deviceId"
                }
                override fun restartContext(report: SpotifyOperationReport, deviceId: String, playlistUri: String) {
                    onCommand?.invoke()
                    commandError?.let { throw it }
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
                statusCalls += state
                recorder.recordWatchStatus(state.code, detail, at, event)
            }
            override fun monitor(update: MonitorUpdate) {
                monitorUpdates += update
                recorder.recordMonitor(update)
            }
            override fun exception(where: String, t: Throwable) {
                recorder.recordMonitorException("$where:${t.javaClass.simpleName}", now)
            }
            override fun recoveryAttempt(at: Long, detail: String) {
                recorderAttempts += detail
                recorder.recordRecoveryAttempt(at, detail)
            }
            override fun recoveryResult(at: Long, confirmed: Boolean, detail: String?) {
                recoveryResults += confirmed to detail
                recorder.recordRecoveryResult(at, confirmed, detail)
            }
            override fun observation(playing: Boolean?, at: Long, reads: Int) {
                recorder.recordObservation(playing, at, reads)
            }
            override fun overlayStatus(text: String) { overlay += text }
        }

        fun report() = SpotifyOperationReport(1L, account, { op, error -> SpotifyOperationProblem(spotifyIssue(error), "${op.label} problem") })

        /** Simulates the main-thread Handler firing a scheduled monitor timer. */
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

        /** Advances the controlled clock, firing every due timer in time order. */
        fun advanceTo(time: Long) {
            while (true) {
                val next = scheduled.entries.filter { it.value <= time }.minByOrNull { it.value } ?: break
                fire(next.key)
            }
            if (time > now) now = time
            dispatcher.flush()
        }

        /** Starts monitoring (what the session does in begin()). */
        fun start() {
            monitor.begin()
            dispatcher.flush()
        }

        /** Ends the session (what MyDreamService/session.end() does: endedAt then terminal stopped status). */
        fun end() {
            closed = true
            lifecycle++
            now += 1
            recorder.recordEnded(now)
            monitor.ended(now)
            dispatcher.flush()
        }

        fun entry() = store.read().first { it.id == "s1" }
    }

    // --- Finding 1: fresh ownership revalidation immediately before any recovery command ---

    @Test fun ownershipChangeBeforeCommandSuppressesRecovery() = tempDir { dir ->
        // Control: owned paused playback at the fresh read permits exactly one resume command.
        val ok = Harness(dir)
        ok.playback = playback(playing = false, progress = 10_000)
        ok.start()
        ok.advanceTo(t0 + 75_000)
        assertEquals(listOf("resume:$device"), ok.commands)
        assertEquals(1, ok.monitor.snapshot().recoveryAttempts)
        assertTrue(ok.monitor.snapshot().recoveryPending)
        assertEquals("requested", ok.entry().watchRecoveryResult)

        // (a) the fresh read reports another device: suppressed, no attempt consumed, ownership invalidated.
        val other = Harness(dir)
        other.playback = playback(playing = false, progress = 10_000)
        other.onRead = { if (other.reads.size >= 3) other.playback = playback(progress = 20_000, deviceId = "phone") }
        other.start()
        other.advanceTo(t0 + 75_000)
        assertEquals(emptyList<String>(), other.commands)
        assertEquals(0, other.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE, other.monitor.snapshot().status)
        assertNull(other.monitor.snapshot().lastPlayingAt)
        assertFalse(other.monitor.snapshot().recoveryPending)
        assertTrue(other.entry().monitorEvents.any { it.endsWith("|suppressed:other_device") })

        // (b) the fresh read reports a different playlist context: suppressed, no attempt consumed.
        val context = Harness(dir)
        context.playback = playback(playing = false, progress = 10_000)
        context.onRead = { if (context.reads.size >= 3) context.playback = playback(progress = 20_000, contextUri = "spotify:playlist:other") }
        context.start()
        context.advanceTo(t0 + 75_000)
        assertEquals(emptyList<String>(), context.commands)
        assertEquals(0, context.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_OTHER_CONTEXT, context.monitor.snapshot().status)
        assertNull(context.monitor.snapshot().lastPlayingAt)
        assertTrue(context.entry().monitorEvents.any { it.endsWith("|suppressed:other_context") })

        // (c) the fresh read shows playback already resumed on the owned TV: no command is needed.
        val resumed = Harness(dir)
        resumed.playback = playback(playing = false, progress = 10_000)
        resumed.onRead = { if (resumed.reads.size >= 3) resumed.playback = playback(playing = true, progress = 30_000) }
        resumed.start()
        resumed.advanceTo(t0 + 75_000)
        assertEquals(emptyList<String>(), resumed.commands)
        assertEquals(0, resumed.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.MONITORING, resumed.monitor.snapshot().status)
        assertTrue(resumed.entry().monitorEvents.any { it.endsWith("|suppressed:already_playing") })

        // (d) the fresh read returns no active player (the TV player disappeared): suppressed as ambiguous.
        val gone = Harness(dir)
        gone.playback = playback(playing = false, progress = 10_000)
        gone.onRead = { if (gone.reads.size >= 3) gone.playback = null }
        gone.start()
        gone.advanceTo(t0 + 75_000)
        assertEquals(emptyList<String>(), gone.commands)
        assertEquals(0, gone.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, gone.monitor.snapshot().status)
        assertTrue(gone.entry().monitorEvents.any { it.endsWith("|suppressed:ambiguous") })
    }

    @Test fun anotherDeviceActiveDuringNoPlayerRecoverySuppressesRestart() = tempDir { dir ->
        // Control: fresh owned playback at +60 s, then no player at +120 s; the restart is issued once.
        val ok = Harness(dir)
        ok.playback = playback(progress = 10_000)
        ok.start()
        ok.advanceTo(t0 + 60_000)
        ok.playback = null
        ok.advanceTo(t0 + 135_000)
        assertEquals(listOf("restart:$device:$uri"), ok.commands)
        assertEquals(1, ok.monitor.snapshot().recoveryAttempts)
        assertEquals("requested", ok.entry().watchRecoveryResult)

        // (a) the device list reports another active device: suppressed, no attempt consumed.
        val other = Harness(dir)
        other.playback = playback(progress = 10_000)
        other.start()
        other.advanceTo(t0 + 60_000)
        other.playback = null
        other.devices = listOf(
            SpotifyDevice(device, tvName, false, "Television", false),
            SpotifyDevice("phone", "Phone", false, "Smartphone", true))
        other.advanceTo(t0 + 135_000)
        assertEquals(emptyList<String>(), other.commands)
        assertEquals(0, other.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE, other.monitor.snapshot().status)
        assertNull(other.monitor.snapshot().lastPlayingAt)

        // (b) a player appears in the fresh read after the device check: suppressed.
        val appeared = Harness(dir)
        appeared.playback = playback(progress = 10_000)
        appeared.start()
        appeared.advanceTo(t0 + 60_000)
        appeared.playback = null
        appeared.onDevices = { appeared.playback = playback(progress = 20_000, deviceId = "phone") }
        appeared.advanceTo(t0 + 135_000)
        assertEquals(emptyList<String>(), appeared.commands)
        assertEquals(0, appeared.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE, appeared.monitor.snapshot().status)

        // (c) the intended TV is missing from the device list: suspended as TV unavailable.
        val missing = Harness(dir)
        missing.playback = playback(progress = 10_000)
        missing.start()
        missing.advanceTo(t0 + 60_000)
        missing.playback = null
        missing.devices = listOf(SpotifyDevice("kitchen", "Kitchen speaker", false, "Speaker", false))
        missing.advanceTo(t0 + 135_000)
        assertEquals(emptyList<String>(), missing.commands)
        assertEquals(0, missing.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_TV_UNAVAILABLE, missing.monitor.snapshot().status)

        // (d) the TV device id changed: suppressed as ambiguous.
        val changed = Harness(dir)
        changed.playback = playback(progress = 10_000)
        changed.start()
        changed.advanceTo(t0 + 60_000)
        changed.playback = null
        changed.devices = listOf(SpotifyDevice("tv-id-new", tvName, false, "Television", false))
        changed.advanceTo(t0 + 135_000)
        assertEquals(emptyList<String>(), changed.commands)
        assertEquals(0, changed.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, changed.monitor.snapshot().status)
    }

    @Test fun dreamTerminationDuringOutstandingRequestIssuesNoCommand() = tempDir { dir ->
        // Termination while a normal playback read is outstanding: no observation, no status, no command.
        val read = Harness(dir)
        read.playback = playback(playing = false, progress = 10_000)
        read.onRead = {
            read.onRead = null
            read.closed = true
            read.lifecycle++
            read.monitor.ended(read.now)
        }
        read.start()
        read.fire(MonitorTickKind.NORMAL)
        assertEquals(emptyList<String>(), read.commands)
        assertTrue(read.monitorUpdates.isEmpty())
        assertEquals(SpotifyWatchStatus.STOPPED, read.monitor.snapshot().status)
        assertEquals("stopped", read.entry().monitorState)
        assertTrue(read.monitor.isStopped())
        assertNull(read.scheduled[MonitorTickKind.NORMAL])

        // Termination while the fresh recovery read is outstanding: the confirmed interruption issues no command.
        val recovery = Harness(dir)
        recovery.playback = playback(playing = false, progress = 10_000)
        var readCount = 0
        recovery.onRead = {
            readCount++
            if (readCount == 3) {
                recovery.closed = true
                recovery.lifecycle++
                recovery.monitor.ended(recovery.now)
            }
        }
        recovery.start()
        recovery.advanceTo(t0 + 75_000)
        assertEquals(emptyList<String>(), recovery.commands)
        assertEquals(0, recovery.monitor.snapshot().recoveryAttempts)
        assertEquals("stopped", recovery.entry().monitorState)
        assertTrue(recovery.recorderAttempts.isEmpty())
    }

    @Test fun accountChangeDuringOutstandingRequestSuppressesCommand() = tempDir { dir ->
        // Account changes while the normal playback read is outstanding: the observation is not recorded.
        val read = Harness(dir)
        read.playback = playback(playing = false, progress = 10_000)
        read.onRead = { read.savedAccountId = "acct-2" }
        read.start()
        read.advanceTo(t0 + 60_000)
        assertEquals(emptyList<String>(), read.commands)
        assertTrue(read.monitorUpdates.isEmpty())
        assertEquals(SpotifyWatchStatus.SUSPENDED_ACCOUNT, read.monitor.snapshot().status)
        assertEquals("suspended_account", read.entry().monitorState)

        // Account changes while the fresh recovery read is outstanding: the command is suppressed.
        val recovery = Harness(dir)
        recovery.playback = playback(playing = false, progress = 10_000)
        var count = 0
        recovery.onRead = {
            count++
            if (count == 3) recovery.savedAccountId = "acct-2"
        }
        recovery.start()
        recovery.advanceTo(t0 + 75_000)
        assertEquals(emptyList<String>(), recovery.commands)
        assertEquals(0, recovery.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_ACCOUNT, recovery.monitor.snapshot().status)
        assertNull(recovery.monitor.snapshot().lastPlayingAt)
        assertTrue(recovery.entry().monitorEvents.any { it.endsWith("|suppressed:account_changed") })
    }

    @Test fun intentionalPauseWhileRecoveryIsPendingStopsRecoveryWithoutDisabling() = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        h.start()
        h.advanceTo(t0 + 75_000)
        assertEquals(listOf("resume:$device"), h.commands)
        assertTrue(h.monitor.snapshot().recoveryPending)
        val attemptAt = h.monitor.snapshot().lastRecoveryAt!!
        // The owner presses Pause in the ScreenSaver overlay while recovery is pending verification.
        h.now = t0 + 80_000
        h.wantsPlayback = false
        h.lifecycle++
        h.monitor.ownerPaused(h.now)
        h.dispatcher.flush()
        assertFalse(h.monitor.snapshot().recoveryPending)
        assertFalse(h.monitor.snapshot().recoveryDisabled)
        assertEquals(1, h.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_PAUSED, h.monitor.snapshot().status)
        assertNull(h.monitor.snapshot().lastPlayingAt)
        assertEquals("suspended_paused", h.entry().monitorState)
        assertTrue(h.entry().monitorEvents.any { it.endsWith("|suppressed:owner_paused") })
        // Monitoring continues without any further command and without an unconfirmed failure result.
        val updatesBefore = h.monitorUpdates.size
        h.advanceTo(attemptAt + 200_000)
        assertEquals(listOf("resume:$device"), h.commands)
        assertTrue(h.monitorUpdates.size > updatesBefore)
        assertTrue(h.recoveryResults.none { !it.first && it.second == "Recovery was not confirmed" })
        assertEquals(SpotifyWatchStatus.SUSPENDED_PAUSED, h.monitor.snapshot().status)
    }

    @Test fun musicSwitchedOffWhileRecoveryIsPendingStopsRecovery() = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        h.start()
        h.advanceTo(t0 + 75_000)
        assertEquals(listOf("resume:$device"), h.commands)
        val readsBefore = h.reads.size
        // Music is switched off in the overlay while recovery is pending verification.
        h.now = t0 + 80_000
        h.musicEnabled = false
        h.lifecycle++
        h.monitor.musicSwitchedOff(h.now)
        h.dispatcher.flush()
        assertFalse(h.monitor.snapshot().recoveryPending)
        assertFalse(h.monitor.snapshot().recoveryDisabled)
        assertNull(h.monitor.snapshot().lastPlayingAt)
        assertEquals("suspended_music_off", h.entry().monitorState)
        h.advanceTo(t0 + 300_000)
        assertEquals(listOf("resume:$device"), h.commands)
        assertEquals(readsBefore, h.reads.size)   // music off: monitoring records status without Spotify requests
        assertEquals(SpotifyWatchStatus.SUSPENDED_MUSIC_OFF, h.monitor.snapshot().status)
        val refreshed = h.entry()
        assertEquals("suspended_music_off", refreshed.monitorState)
        assertTrue(refreshed.monitorStateAt!! >= t0 + 180_000)
        assertEquals(StartupMusicDiagnostics.MonitorFreshness.CURRENT,
            StartupMusicDiagnostics.monitorFreshness(refreshed, h.now))
    }

    @Test fun staleAsynchronousResponseCannotTriggerRecovery() = tempDir { dir ->
        // The session lifecycle changes while the fresh recovery read is outstanding: no command.
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        var count = 0
        h.onRead = {
            count++
            if (count == 3) {
                // Owner pauses and resumes (for example via the remote) while the request is in flight.
                h.wantsPlayback = false; h.lifecycle++
                h.wantsPlayback = true; h.lifecycle++
            }
        }
        h.start()
        h.advanceTo(t0 + 75_000)
        assertEquals(emptyList<String>(), h.commands)
        assertEquals(0, h.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, h.monitor.snapshot().status)
        assertTrue(h.entry().monitorEvents.any { it.endsWith("|suppressed:stale") })

        // A normal read that completes after a playlist change is discarded instead of being recorded.
        val changed = Harness(dir)
        changed.playback = playback(progress = 10_000)
        changed.onRead = {
            if (changed.reads.size == 1) { changed.ownedUri = "spotify:playlist:list2"; changed.lifecycle++ }
        }
        changed.start()
        changed.advanceTo(t0 + 60_000)
        assertTrue(changed.monitorUpdates.isEmpty())
        assertEquals(emptyList<String>(), changed.commands)
        assertEquals(1, changed.reads.size)
        assertEquals(SpotifyWatchStatus.PENDING, changed.monitor.snapshot().status)
    }

    // --- Finding 3: 120-second ownership window and explicit invalidation ---

    @Test fun noPlayerOwnershipExpiresAt120Seconds() = tempDir { dir ->
        // Control: owned playback 75 s before the restart is still valid (within 120 s).
        val ok = Harness(dir)
        ok.playback = playback(progress = 10_000)
        ok.start()
        ok.advanceTo(t0 + 60_000)
        ok.playback = null
        ok.advanceTo(t0 + 135_000)
        assertEquals(listOf("restart:$device:$uri"), ok.commands)
        assertTrue(ok.monitor.ownershipValidAt(t0 + 135_000))

        // Aged ownership: a failed check does not refresh ownership, and at the confirmation the last
        // verified owned playback is older than 120 s, so the restart is suppressed as ambiguous.
        val stale = Harness(dir)
        stale.playback = playback(progress = 10_000)
        stale.start()
        stale.advanceTo(t0 + 60_000)          // ownership evidence at +60 s
        stale.playbackError = SpotifyCapabilityFailure(SpotifyIssue.TIMEOUT, "Playback details")
        stale.advanceTo(t0 + 120_000)         // failed check: ownership is not refreshed
        stale.playbackError = null
        stale.playback = null
        stale.advanceTo(t0 + 195_000)         // +180 s suspicion (121 s after ownership), +195 s confirmation
        assertEquals(emptyList<String>(), stale.commands)
        assertEquals(0, stale.monitor.snapshot().recoveryAttempts)
        assertEquals(SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, stale.monitor.snapshot().status)
        assertEquals(t0 + 60_000, stale.monitor.snapshot().lastPlayingAt)
        assertFalse(stale.monitor.ownershipValidAt(t0 + 181_000))
    }

    @Test fun ownershipInvalidatedByConflictingPlaybackAndOwnerActions() = tempDir { dir ->
        // Conflicting device: ownership cleared immediately, so a later no-player report is ambiguous.
        val h = Harness(dir)
        h.playback = playback(progress = 10_000)
        h.start()
        h.advanceTo(t0 + 60_000)
        assertEquals(t0 + 60_000, h.monitor.snapshot().lastPlayingAt)
        h.playback = playback(progress = 20_000, deviceId = "phone")
        h.advanceTo(t0 + 120_000)
        assertEquals(SpotifyWatchStatus.SUSPENDED_OTHER_DEVICE, h.monitor.snapshot().status)
        assertNull(h.monitor.snapshot().lastPlayingAt)
        h.playback = null
        h.advanceTo(t0 + 195_000)
        assertEquals(SpotifyWatchStatus.SUSPENDED_AMBIGUOUS, h.monitor.snapshot().status)
        assertEquals(emptyList<String>(), h.commands)

        // Conflicting playlist context clears ownership too.
        val context = Harness(dir)
        context.playback = playback(progress = 10_000)
        context.start()
        context.advanceTo(t0 + 60_000)
        context.playback = playback(progress = 20_000, contextUri = "spotify:playlist:other")
        context.advanceTo(t0 + 120_000)
        assertNull(context.monitor.snapshot().lastPlayingAt)

        // Owner pause, music off and session termination each clear ownership evidence as well.
        val actions = Harness(dir)
        actions.playback = playback(progress = 10_000)
        actions.start()
        actions.advanceTo(t0 + 60_000)
        actions.now = t0 + 61_000
        actions.wantsPlayback = false
        actions.lifecycle++
        actions.monitor.ownerPaused(actions.now)
        assertNull(actions.monitor.snapshot().lastPlayingAt)
        actions.playback = playback(progress = 30_000)
        actions.now = t0 + 200_000
        actions.wantsPlayback = true
        actions.lifecycle++
        actions.fire(MonitorTickKind.NORMAL)
        assertEquals(t0 + 200_000, actions.monitor.snapshot().lastPlayingAt)
        actions.now = t0 + 210_000
        actions.musicEnabled = false
        actions.lifecycle++
        actions.monitor.musicSwitchedOff(actions.now)
        assertNull(actions.monitor.snapshot().lastPlayingAt)
        actions.playback = playback(progress = 60_000)
        actions.now = t0 + 300_000
        actions.musicEnabled = true
        actions.lifecycle++
        actions.fire(MonitorTickKind.NORMAL)
        assertEquals(t0 + 300_000, actions.monitor.snapshot().lastPlayingAt)
        actions.end()
        assertNull(actions.monitor.snapshot().lastPlayingAt)
    }

    // --- Finding 2: recovery confirmed only by advancing progress or a valid track transition ---

    @Test fun commandAcceptedWithoutAdvancingPlaybackIsNotRecovered() = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        h.start()
        h.advanceTo(t0 + 75_000)
        assertEquals(listOf("resume:$device"), h.commands)
        val attemptAt = h.monitor.snapshot().lastRecoveryAt!!
        // Spotify accepts the command and always reports is_playing=true on the owned TV and playlist,
        // but playback progress never advances and the track never changes.
        h.onRead = { if (h.reads.size >= 4) h.playback = playback(playing = true, progress = 10_000) }
        h.advanceTo(attemptAt + SpotifyWatchdog.RECOVERY_CONFIRM_WINDOW_MS + 15_000)
        assertEquals(1, h.commands.size)                       // no second attempt is issued
        assertEquals(1, h.monitor.snapshot().recoveryAttempts)
        assertFalse(h.monitor.snapshot().recoveryPending)
        assertTrue(h.monitor.snapshot().recoveryDisabled)
        assertEquals("unconfirmed", h.monitor.snapshot().lastRecoveryResult)
        assertTrue(h.recoveryResults.any { !it.first && it.second == "Recovery was not confirmed" })
        assertEquals("unconfirmed", h.entry().watchRecoveryResult)
        assertTrue(h.entry().monitorEvents.any { it.endsWith("|recovery_unconfirmed") })
        assertFalse(h.entry().monitorEvents.any { it.endsWith("|recovered") })
        // Frozen playback is still observed, the confirmed episode reports failure and no further command is sent.
        h.advanceTo(attemptAt + SpotifyWatchdog.RECOVERY_CONFIRM_WINDOW_MS + 120_000)
        assertEquals(1, h.commands.size)
        assertEquals(SpotifyWatchStatus.RECOVERY_FAILED, h.monitor.snapshot().status)
    }

    @Test fun recoveryConfirmedByAdvancingPlayback() = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        h.start()
        h.advanceTo(t0 + 75_000)
        assertEquals(listOf("resume:$device"), h.commands)
        val attemptAt = h.monitor.snapshot().lastRecoveryAt!!
        // First follow-up read: owned is_playing=true, progress unchanged (buffering): still pending.
        var seeded = false
        h.onRead = {
            if (!seeded && h.reads.size >= 4) { seeded = true; h.playback = playback(playing = true, progress = 10_000) }
        }
        h.advanceTo(attemptAt + 15_000)
        assertTrue(h.monitor.snapshot().recoveryPending)
        assertEquals(SpotifyWatchStatus.RECOVERING, h.monitor.snapshot().status)
        // Second follow-up read: progress advanced by 15 s: recovered.
        h.playback = playback(playing = true, progress = 25_000)
        h.advanceTo(attemptAt + 30_000)
        assertFalse(h.monitor.snapshot().recoveryPending)
        assertEquals("recovered", h.monitor.snapshot().lastRecoveryResult)
        assertEquals(SpotifyWatchStatus.RECOVERED, h.monitor.snapshot().status)
        assertTrue(h.recoveryResults.any { it.first && it.second == "Playback confirmed progressing on the TV" })
        assertEquals("recovered", h.entry().watchRecoveryResult)
        assertTrue(h.entry().monitorEvents.any { it.endsWith("|recovered") })
        assertNull(h.scheduled[MonitorTickKind.RECOVERY_VERIFY])
        assertEquals(1, h.commands.size)
    }

    @Test fun validTrackTransitionConfirmsRecovery() = tempDir { dir ->
        // Context restart after no player: the first owned playing read is the reference; a track change confirms.
        val h = Harness(dir)
        h.playback = playback(progress = 190_000)
        h.start()
        h.advanceTo(t0 + 60_000)
        h.playback = null
        h.advanceTo(t0 + 135_000)
        assertEquals(listOf("restart:$device:$uri"), h.commands)
        val attemptAt = h.monitor.snapshot().lastRecoveryAt!!
        var seeded = false
        h.onRead = {
            if (!seeded && h.reads.size >= 5) { seeded = true; h.playback = playback(playing = true, progress = 4_000, track = "First song") }
        }
        h.advanceTo(attemptAt + 15_000)
        assertTrue(h.monitor.snapshot().recoveryPending)
        assertEquals(SpotifyWatchStatus.RECOVERING, h.monitor.snapshot().status)
        h.playback = playback(playing = true, progress = 6_000, track = "Second song")
        h.advanceTo(attemptAt + 30_000)
        assertEquals("recovered", h.monitor.snapshot().lastRecoveryResult)
        assertEquals(SpotifyWatchStatus.RECOVERED, h.monitor.snapshot().status)
        assertTrue(h.entry().monitorEvents.any { it.endsWith("|recovered") })

        // Paused resume: a track change (the next track) confirms recovery against the paused reference.
        val resumed = Harness(dir)
        resumed.playback = playback(playing = false, progress = 199_500, track = "Song A")
        resumed.start()
        resumed.advanceTo(t0 + 75_000)
        assertEquals(listOf("resume:$device"), resumed.commands)
        var resumedSeeded = false
        resumed.onRead = {
            if (!resumedSeeded && resumed.reads.size >= 4) { resumedSeeded = true; resumed.playback = playback(playing = true, progress = 2_000, track = "Song B") }
        }
        resumed.advanceTo(resumed.monitor.snapshot().lastRecoveryAt!! + 15_000)
        assertEquals("recovered", resumed.monitor.snapshot().lastRecoveryResult)
        assertEquals(SpotifyWatchStatus.RECOVERED, resumed.monitor.snapshot().status)
    }

    @Test fun recoveryConfirmationTimesOutAfterBoundedPeriod() = tempDir { dir ->
        // The resume command is accepted but playback stays paused: the bounded period expires as unconfirmed.
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        h.start()
        h.advanceTo(t0 + 75_000)
        assertEquals(listOf("resume:$device"), h.commands)
        val attemptAt = h.monitor.snapshot().lastRecoveryAt!!
        h.advanceTo(attemptAt + SpotifyWatchdog.RECOVERY_CONFIRM_WINDOW_MS + 15_000)
        assertEquals(1, h.commands.size)
        assertFalse(h.monitor.snapshot().recoveryPending)
        assertTrue(h.monitor.snapshot().recoveryDisabled)
        assertEquals("unconfirmed", h.monitor.snapshot().lastRecoveryResult)
        assertEquals(SpotifyWatchStatus.RECOVERY_FAILED, h.monitor.snapshot().status)
        assertTrue(h.recoveryResults.any { !it.first && it.second == "Recovery was not confirmed" })
        assertEquals("unconfirmed", h.entry().watchRecoveryResult)
        assertTrue(h.entry().monitorEvents.any { it.endsWith("|recovery_unconfirmed") })

        // Follow-up reads that fail with API errors are inconclusive: the period still expires as unconfirmed.
        val failing = Harness(dir)
        failing.playback = playback(playing = false, progress = 10_000)
        failing.start()
        failing.advanceTo(t0 + 75_000)
        assertEquals(listOf("resume:$device"), failing.commands)
        failing.playbackError = SpotifyCapabilityFailure(SpotifyIssue.TIMEOUT, "Playback details")
        failing.advanceTo(failing.monitor.snapshot().lastRecoveryAt!! + SpotifyWatchdog.RECOVERY_CONFIRM_WINDOW_MS + 15_000)
        failing.playbackError = null
        failing.advanceTo(failing.now + 120_000)
        assertEquals(1, failing.commands.size)
        assertEquals("unconfirmed", failing.monitor.snapshot().lastRecoveryResult)
        assertTrue(failing.monitor.snapshot().recoveryDisabled)
        assertEquals(SpotifyWatchStatus.RECOVERY_FAILED, failing.monitor.snapshot().status)
    }

    @Test fun monitoringContinuesAfterUnsuccessfulRecovery() = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(playing = false, progress = 10_000)
        h.start()
        h.advanceTo(t0 + 75_000)
        assertEquals(listOf("resume:$device"), h.commands)
        h.advanceTo(h.monitor.snapshot().lastRecoveryAt!! + SpotifyWatchdog.RECOVERY_CONFIRM_WINDOW_MS + 15_000)
        assertTrue(h.monitor.snapshot().recoveryDisabled)
        val checksAfterFailure = h.monitor.snapshot().checks
        val readsAfterFailure = h.reads.size
        // Playback resumes later: monitoring keeps checking and reports normal playback.
        h.playback = playback(playing = true, progress = 40_000)
        h.fire(MonitorTickKind.NORMAL)
        assertEquals(SpotifyWatchStatus.MONITORING, h.monitor.snapshot().status)
        assertTrue(h.monitor.snapshot().checks > checksAfterFailure)
        assertTrue(h.reads.size > readsAfterFailure)
        // A later interruption is still observed and recorded, but is never recovered automatically again.
        h.playback = playback(playing = false, progress = 50_000)
        h.advanceTo(h.now + 200_000)
        assertEquals(1, h.commands.size)
        assertEquals(1, h.monitor.snapshot().recoveryAttempts)
        assertTrue(h.monitor.snapshot().checks > checksAfterFailure + 1)
        assertTrue(h.entry().monitorChecks >= h.monitor.snapshot().checks)
        assertEquals(SpotifyWatchStatus.RECOVERY_FAILED, h.monitor.snapshot().status)
    }

    // --- Finding 4: System Health freshness and terminal status protection ---

    @Test fun lateDiagnosticWritesAfterSessionEndCannotOverwriteStopped() = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(progress = 10_000)
        h.start()
        h.advanceTo(t0 + 60_000)
        assertEquals("monitoring", h.entry().monitorState)
        // Session end is recorded while a playback read is outstanding, and a late worker write for
        // the in-flight result is submitted after the terminal stopped status.
        var terminated = false
        h.onRead = {
            if (!terminated) {
                terminated = true
                h.closed = true
                h.lifecycle++
                h.recorder.recordEnded(h.now)
                h.monitor.ended(h.now)
                h.recorder.recordMonitor(MonitorUpdate(at = h.now, state = "monitoring", detail = "Late result",
                    classification = "playing", checks = 99, lastCheckAt = h.now, lastSuccessAt = h.now, interruptions = 0,
                    lastInterruptionAt = null, lastInterruptionKind = null, recoveryAttempts = 0, lastRecoveryAt = null,
                    lastRecoveryResult = null, events = listOf("playing")))
            }
        }
        h.advanceTo(t0 + 120_000)
        h.dispatcher.flush()
        val entry = h.entry()
        assertEquals("stopped", entry.monitorState)
        assertEquals(1, entry.monitorChecks)
        assertEquals(t0 + 60_000, entry.lastCheckAt)
        assertEquals("playing", entry.lastPlaybackState)
        assertTrue(entry.monitorEvents.any { it.endsWith("|monitor_stopped") })
        assertFalse(entry.monitorEvents.any { it == "${t0 + 120_000}|playing" })
        assertTrue(StartupMusicDiagnostics.monitorFields(entry, t0 + 600_000).toMap().getValue("Monitoring freshness")
            .startsWith("Monitoring stopped — screensaver session ended"))
    }

    @Test fun systemHealthReportsStaleMonitoringAfterUncleanStop() = tempDir { dir ->
        val h = Harness(dir)
        h.playback = playback(progress = 10_000)
        h.start()
        h.advanceTo(t0 + 60_000)
        h.playback = playback(progress = 70_000)
        h.fire(MonitorTickKind.NORMAL)
        val current = h.entry()
        assertEquals("monitoring", current.monitorState)
        val currentFields = StartupMusicDiagnostics.monitorFields(current, h.now).toMap()
        assertEquals("Monitoring normally", currentFields.getValue("Playback monitoring"))
        assertTrue(currentFields.getValue("Monitoring freshness").startsWith("Current — last playback check"))
        // Unclean stop: nothing wrote stopped or ended; the retained monitoring status must not present as current.
        val staleAt = h.now + 30 * 60_000L
        val staleFields = StartupMusicDiagnostics.monitorFields(current, staleAt).toMap()
        assertTrue(staleFields.getValue("Playback monitoring").startsWith("Stale · Monitoring normally"))
        assertTrue(staleFields.getValue("Monitoring freshness").startsWith("Stale — last playback check"))
        assertTrue(staleFields.getValue("Last observed playback").startsWith("Stale · Playing"))
        // A normal session end presents the terminal monitoring status instead.
        h.playback = playback(progress = 130_000)
        h.fire(MonitorTickKind.NORMAL)
        h.end()
        val ended = h.entry()
        assertEquals("stopped", ended.monitorState)
        val endedFields = StartupMusicDiagnostics.monitorFields(ended, h.now + 900_000).toMap()
        assertEquals("Monitoring stopped — screensaver ended", endedFields.getValue("Playback monitoring"))
        assertTrue(endedFields.getValue("Monitoring freshness").startsWith("Monitoring stopped — screensaver session ended"))
    }
}


