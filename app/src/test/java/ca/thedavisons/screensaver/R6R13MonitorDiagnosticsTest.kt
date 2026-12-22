package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** R6-R13 tests for persisted playback-monitor diagnostics, compatibility, bounds and health text. */
class R6R13MonitorDiagnosticsTest {
    private fun <T> tempDir(block: (File) -> T): T {
        val dir = Files.createTempDirectory("r6r13-monitor").toFile()
        try { return block(dir) } finally { dir.walkBottomUp().forEach { runCatching { it.delete() } } }
    }
    private val now = 1_800_000_000_000L

    private fun session(id: String = "s1", startedAt: Long = now) = StartupMusicSession(
        id = id, startedAt = startedAt, version = "2.10.3-r6-r13", build = 54,
        trigger = StartupTrigger.NORMAL, autostartEnabled = true, accountName = "Example account", playlistName = "Example playlist")

    private fun update(at: Long, state: String, classification: String, checks: Int, detail: String? = null, events: List<String> = emptyList()) =
        MonitorUpdate(at = at, state = state, detail = detail, classification = classification, checks = checks,
            lastCheckAt = at, lastSuccessAt = at, interruptions = 0, lastInterruptionAt = null,
            lastInterruptionKind = null, recoveryAttempts = 0, lastRecoveryAt = null, lastRecoveryResult = null, events = events)

    @Test fun diagnosticRecordsPersistCorrectly() = tempDir { dir ->
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { now }
        store.append(session())
        val recorder = StartupMusicRecorder(store, "s1")
        recorder.recordMonitor(update(now + 60_000, "monitoring", "playing", 1, events = listOf("playing")))
        recorder.recordMonitor(update(now + 120_000, "confirming", "paused", 2,
            detail = "Playback interruption suspected (paused); confirming in about 15 seconds.", events = listOf("confirmation:paused")))
        recorder.recordMonitor(MonitorUpdate(at = now + 135_000, state = "recovering", detail = "Requested playback resume from the TV.",
            classification = "paused", checks = 3, lastCheckAt = now + 135_000, lastSuccessAt = now + 135_000, interruptions = 1,
            lastInterruptionAt = now + 135_000, lastInterruptionKind = "paused", recoveryAttempts = 1, lastRecoveryAt = now + 135_000,
            lastRecoveryResult = "requested", events = listOf("interruption:paused", "recovery:resume_play")))
        recorder.recordMonitor(MonitorUpdate(at = now + 195_000, state = "recovered", detail = "Playback resumed and is progressing.",
            classification = "playing", checks = 4, lastCheckAt = now + 195_000, lastSuccessAt = now + 195_000, interruptions = 1,
            lastInterruptionAt = now + 135_000, lastInterruptionKind = "paused", recoveryAttempts = 1, lastRecoveryAt = now + 135_000,
            lastRecoveryResult = "recovered", events = listOf("recovered")))
        recorder.recordMonitorException("tick:IllegalStateException", now + 200_000)
        recorder.recordWatchStatus("stopped", null, now + 240_000, "monitor_stopped")
        val entry = store.read().single()
        assertEquals("stopped", entry.monitorState)
        assertEquals(4, entry.monitorChecks)
        assertEquals(now + 195_000, entry.lastCheckAt)
        assertEquals(now + 195_000, entry.lastSuccessAt)
        assertEquals(now + 240_000, entry.monitorStateAt)
        assertEquals("playing", entry.lastPlaybackState)
        assertEquals(now + 195_000, entry.lastPlaybackAt)
        assertEquals(1, entry.interruptionsDetected)
        assertEquals(now + 135_000, entry.lastInterruptionAt)
        assertEquals("paused", entry.lastInterruptionKind)
        assertEquals(1, entry.watchRecoveryAttempts)
        assertEquals(now + 135_000, entry.watchRecoveryAt)
        assertEquals("recovered", entry.watchRecoveryResult)
        assertEquals(1, entry.monitorExceptions)
        assertEquals(listOf(
            "${now + 60_000}|playing",
            "${now + 120_000}|confirmation:paused",
            "${now + 135_000}|interruption:paused",
            "${now + 135_000}|recovery:resume_play",
            "${now + 195_000}|recovered",
            "${now + 200_000}|exception:tick:IllegalStateException",
            "${now + 240_000}|monitor_stopped"), entry.monitorEvents)
        // Existing startup fields are untouched by monitor updates.
        assertNull(entry.initialResult)
        // A fresh store instance reads the same persisted values (survives dream end and restart).
        val restarted = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { now }
        val reread = restarted.read().single()
        assertEquals(entry.monitorState, reread.monitorState)
        assertEquals(entry.monitorEvents, reread.monitorEvents)
        assertEquals(entry.interruptionsDetected, reread.interruptionsDetected)
    }

    @Test fun existingDiagnosticRecordsRemainReadable() = tempDir { dir ->
        val legacy = """{"schema":1,"sessions":[{"id":"legacy-1","startedAt":1800000000000,"version":"2.10.2-r6-r12","build":53,"trigger":"Normal (start source not detectable)","autostart":true,"initialResult":"started","observedPlayback":"playing","observedAt":1800000060000,"startAttempts":1,"verificationReads":1,"recoveryAttempts":0,"endedAt":1800000600000}]}"""
        val file = File(dir, StartupMusicStore.FILE_NAME)
        file.writeText(legacy, Charsets.UTF_8)
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { 1_800_000_700_000L }
        val s = store.read().single()
        assertEquals("legacy-1", s.id)
        assertEquals("started", s.initialResult)
        assertEquals("playing", s.observedPlayback)
        assertEquals(1_800_000_600_000L, s.endedAt)
        assertNull(s.monitorState)
        assertEquals(0, s.monitorChecks)
        assertEquals(0, s.interruptionsDetected)
        assertEquals(0, s.watchRecoveryAttempts)
        assertEquals(0, s.monitorExceptions)
        assertTrue(s.monitorEvents.isEmpty())
        // Existing diagnostics still render, and monitor updates preserve the legacy startup values.
        val fields = StartupMusicDiagnostics.fields(listOf(s), 0).toMap()
        assertEquals("Started - request accepted and playback verified", fields.getValue("Original startup result"))
        val monitor = StartupMusicDiagnostics.monitorFields(s, 1_800_000_700_000L).toMap()
        assertEquals("Screensaver session ended — no playback monitoring recorded", monitor.getValue("Playback monitoring"))
        assertEquals("None recorded", monitor.getValue("Recent playback monitor events"))
        // The legacy record is already ended: a late monitor update must not overwrite its terminal state.
        val recorder = StartupMusicRecorder(store, "legacy-1")
        recorder.recordMonitor(update(1_800_000_660_000L, "monitoring", "playing", 1))
        val unchanged = store.read().single()
        assertEquals("started", unchanged.initialResult)
        assertEquals("playing", unchanged.observedPlayback)
        assertEquals(1_800_000_600_000L, unchanged.endedAt)
        assertNull(unchanged.monitorState)
        assertEquals(0, unchanged.monitorChecks)
        // A legacy record that has not ended still accepts monitor updates and keeps its startup values.
        store.append(session("legacy-2", 1_800_000_000_000L))
        val active = StartupMusicRecorder(store, "legacy-2")
        active.recordMonitor(update(1_800_000_660_000L, "monitoring", "playing", 1))
        val updated = store.read().first { it.id == "legacy-2" }
        assertEquals("monitoring", updated.monitorState)
        assertEquals(1, updated.monitorChecks)
    }

    @Test fun diagnosticStorageRemainsBounded() = tempDir { dir ->
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { now }
        store.append(session("s1"))
        val recorder = StartupMusicRecorder(store, "s1")
        val longEvent = "interruption:" + "x".repeat(120)
        for (i in 1..60) {
            recorder.recordMonitor(MonitorUpdate(at = now + i * 60_000L, state = "monitoring",
                detail = "detail ".repeat(40), classification = "playing", checks = i,
                lastCheckAt = now + i * 60_000L, lastSuccessAt = now + i * 60_000L, interruptions = i,
                lastInterruptionAt = now + i * 60_000L, lastInterruptionKind = "paused", recoveryAttempts = i,
                lastRecoveryAt = now + i * 60_000L, lastRecoveryResult = "recovered",
                events = listOf("interruption:paused", "recovery:resume_play", longEvent)))
        }
        val file = File(dir, StartupMusicStore.FILE_NAME)
        val s = store.read().first()
        assertEquals("monitoring", s.monitorState)
        assertEquals(60, s.monitorChecks)
        assertEquals(60, s.interruptionsDetected)
        assertEquals(60, s.watchRecoveryAttempts)
        assertTrue(s.monitorEvents.size <= StartupMusicStore.MAX_MONITOR_EVENTS)
        assertTrue(s.monitorEvents.all { it.length <= 96 })
        assertTrue(s.monitorDetail!!.length <= 200)
        assertTrue(file.length() <= StartupMusicStore.MAX_BYTES)
        // Many sessions with monitor history also stay inside the byte cap.
        for (i in 1..25) {
            store.append(session("many-$i", now - (25 - i)))
            val r = StartupMusicRecorder(store, "many-$i")
            r.recordMonitor(MonitorUpdate(at = now, state = "monitoring", detail = "detail ".repeat(30),
                classification = "playing", checks = 1, lastCheckAt = now, lastSuccessAt = now, interruptions = 1,
                lastInterruptionAt = now, lastInterruptionKind = "paused", recoveryAttempts = 1, lastRecoveryAt = now,
                lastRecoveryResult = "recovered", events = List(10) { "interruption:paused" }))
        }
        assertTrue(file.length() <= StartupMusicStore.MAX_BYTES)
        assertTrue(store.read().size in 1..StartupMusicStore.MAX_SESSIONS)
        assertTrue(store.read().all { it.monitorEvents.size <= StartupMusicStore.MAX_MONITOR_EVENTS })
    }

    @Test fun systemHealthPresentsAccuratePlaybackAndRecoveryInformation() {
        val at = now + 600_000
        val base = session("s", now).copy(
            monitorState = "monitoring", monitorChecks = 10, lastCheckAt = at, lastSuccessAt = at,
            lastPlaybackState = "playing", lastPlaybackAt = at, interruptionsDetected = 0, watchRecoveryAttempts = 0)
        val fields = StartupMusicDiagnostics.monitorFields(base, at).toMap()
        assertEquals("Monitoring normally", fields.getValue("Playback monitoring"))
        assertTrue(fields.getValue("Monitoring freshness").startsWith("Current"))
        assertTrue(fields.getValue("Normal monitoring interval").contains("60 seconds"))
        assertTrue(fields.getValue("Normal monitoring interval").contains("15 seconds"))
        assertTrue(fields.getValue("Playback checks").contains("10 check(s)"))
        assertTrue(fields.getValue("Last observed playback").startsWith("Playing"))
        assertEquals("0", fields.getValue("Interruptions detected"))
        assertEquals("None recorded", fields.getValue("Last interruption"))
        assertEquals("0 of 2", fields.getValue("Recovery attempts (monitor)"))
        assertEquals("No automatic recovery attempted", fields.getValue("Last recovery result"))
        assertEquals("No", fields.getValue("Automatic recovery suspended"))
        assertTrue(fields.getValue("Session duration (monitored)").startsWith("10:00"))
        val suspended = base.copy(monitorState = "suspended_other_device", monitorChecks = 11,
            monitorDetail = "Another Spotify device is playing; passive monitoring continues and playback is not reclaimed.")
        val sf = StartupMusicDiagnostics.monitorFields(suspended, at).toMap()
        assertTrue(sf.getValue("Playback monitoring").startsWith("Recovery suspended — another device is playing"))
        assertEquals("Another Spotify device is playing; passive monitoring continues and playback is not reclaimed.",
            sf.getValue("Automatic recovery suspended"))
        val recovered = base.copy(monitorState = "recovered", monitorDetail = "Playback resumed and is progressing.",
            interruptionsDetected = 1, lastInterruptionAt = now + 120_000, lastInterruptionKind = "paused",
            watchRecoveryAttempts = 1, watchRecoveryAt = now + 125_000, watchRecoveryResult = "recovered",
            monitorEvents = listOf("${now + 120_000}|interruption:paused", "${now + 125_000}|recovery:resume_play", "${now + 180_000}|recovered"))
        val rf = StartupMusicDiagnostics.monitorFields(recovered, at).toMap()
        assertEquals("Playback successfully recovered — Playback resumed and is progressing.", rf.getValue("Playback monitoring"))
        assertEquals("1", rf.getValue("Interruptions detected"))
        assertTrue(rf.getValue("Last interruption").contains("Paused on the TV"))
        assertEquals("1 of 2", rf.getValue("Recovery attempts (monitor)"))
        assertTrue(rf.getValue("Last recovery result").startsWith("Playback successfully recovered"))
        assertTrue(rf.getValue("Recent playback monitor events").contains("Interruption confirmed: Paused on the TV"))
        assertTrue(rf.getValue("Recent playback monitor events").contains("Recovery requested: resume playback on the TV"))
        val paused = StartupMusicDiagnostics.monitorFields(base.copy(monitorState = "suspended_paused",
            monitorDetail = "Music was paused in the ScreenSaver overlay; automatic recovery stays off."), at).toMap()
        assertTrue(paused.getValue("Playback monitoring").startsWith("Recovery suspended — music intentionally paused"))
        val failed = StartupMusicDiagnostics.monitorFields(base.copy(monitorState = "recovery_failed",
            monitorDetail = "A previous recovery was not confirmed; further automatic recovery is disabled for this session.",
            watchRecoveryAttempts = 1, watchRecoveryAt = now + 125_000, watchRecoveryResult = "unconfirmed"), at).toMap()
        assertEquals("Recovery unsuccessful — A previous recovery was not confirmed; further automatic recovery is disabled for this session.",
            failed.getValue("Playback monitoring"))
        assertTrue(failed.getValue("Last recovery result").startsWith("Recovery unconfirmed - automatic recovery disabled"))
        val limit = StartupMusicDiagnostics.monitorFields(base.copy(monitorState = "limit_reached",
            monitorDetail = "The limit of two automatic recovery attempts for this session was reached.", watchRecoveryAttempts = 2), at).toMap()
        assertTrue(limit.getValue("Playback monitoring").startsWith("Recovery limit reached"))
        assertTrue(StartupMusicDiagnostics.monitorStatusText(base.copy(monitorState = "waiting_api"), at).startsWith("Waiting for Spotify API availability"))
        assertTrue(StartupMusicDiagnostics.monitorStatusText(base.copy(monitorState = "confirming"), at).startsWith("Confirming playback interruption"))
        assertTrue(StartupMusicDiagnostics.monitorStatusText(base.copy(monitorState = "recovering"), at).startsWith("Attempting playback recovery"))
        val none = StartupMusicDiagnostics.monitorFields(null, at).toMap()
        assertEquals("Unavailable — no playback monitoring recorded", none.getValue("Playback monitoring"))
        assertEquals("Unavailable — no playback state recorded", none.getValue("Last observed playback"))
        assertEquals("Unavailable — no playback monitoring recorded", none.getValue("Monitoring freshness"))
        assertEquals("None recorded", none.getValue("Recent playback monitor events"))
        assertEquals("0 of 2", none.getValue("Recovery attempts (monitor)"))
        val lines = StartupMusicDiagnostics.exportLines(listOf(recovered), at)
        assertTrue(lines.any { it.contains("Playback monitoring: Playback successfully recovered") })
        assertTrue(lines.any { it.trim() == "Interruptions detected: 1" })
        assertTrue(lines.any { it.contains("Interruption confirmed: Paused on the TV") })
        assertTrue(lines.any { it.trim() == "Recent playback monitor events:" })
    }

    @Test fun systemHealthDistinguishesStaleStoppedEndedAndUnavailableMonitoring() {
        // Stale: the monitor stopped checking (unclean stop) while the session never ended or wrote stopped.
        val stale = session("stale", now).copy(
            monitorState = "monitoring", monitorChecks = 3, lastCheckAt = now + 60_000, lastSuccessAt = now + 60_000,
            lastPlaybackState = "playing", lastPlaybackAt = now + 60_000)
        val staleNow = now + 600_000
        assertEquals(StartupMusicDiagnostics.MonitorFreshness.STALE,
            StartupMusicDiagnostics.monitorFreshness(stale, staleNow))
        val sf = StartupMusicDiagnostics.monitorFields(stale, staleNow).toMap()
        assertTrue(sf.getValue("Playback monitoring").startsWith("Stale · Monitoring normally"))
        assertTrue(sf.getValue("Monitoring freshness").startsWith("Stale — last playback check"))
        assertTrue(sf.getValue("Last observed playback").startsWith("Stale · Playing"))
        // Boundary: 75 s is still current (60 s cadence + 15 s grace), 76 s is stale.
        assertEquals(StartupMusicDiagnostics.MonitorFreshness.CURRENT,
            StartupMusicDiagnostics.monitorFreshness(stale, now + 60_000 + StartupMusicDiagnostics.MONITOR_FRESH_MS))
        assertEquals(StartupMusicDiagnostics.MonitorFreshness.STALE,
            StartupMusicDiagnostics.monitorFreshness(stale, now + 60_000 + StartupMusicDiagnostics.MONITOR_FRESH_MS + 1))
        // Stopped: end() wrote the terminal monitoring status.
        val stopped = stale.copy(monitorState = "stopped", monitorDetail = null, monitorStateAt = now + 300_000, endedAt = now + 300_000)
        assertEquals(StartupMusicDiagnostics.MonitorFreshness.STOPPED,
            StartupMusicDiagnostics.monitorFreshness(stopped, staleNow))
        val stoppedFields = StartupMusicDiagnostics.monitorFields(stopped, staleNow).toMap()
        assertEquals("Monitoring stopped — screensaver ended", stoppedFields.getValue("Playback monitoring"))
        assertTrue(stoppedFields.getValue("Monitoring freshness").startsWith("Monitoring stopped — screensaver session ended"))
        // Screensaver session ended without a stopped monitoring status (for example ended before monitoring wrote it).
        val ended = stale.copy(endedAt = now + 300_000)
        assertEquals(StartupMusicDiagnostics.MonitorFreshness.SESSION_ENDED,
            StartupMusicDiagnostics.monitorFreshness(ended, staleNow))
        val endedFields = StartupMusicDiagnostics.monitorFields(ended, staleNow).toMap()
        assertTrue(endedFields.getValue("Playback monitoring").endsWith("· screensaver session ended"))
        assertTrue(endedFields.getValue("Monitoring freshness").startsWith("Screensaver session ended"))
        // Unavailable: a legacy record with no monitoring information at all.
        val legacy = session("legacy", now)
        assertEquals(StartupMusicDiagnostics.MonitorFreshness.UNAVAILABLE,
            StartupMusicDiagnostics.monitorFreshness(legacy, staleNow))
        assertEquals("Unavailable — no playback monitoring recorded",
            StartupMusicDiagnostics.monitorFields(legacy, staleNow).toMap().getValue("Playback monitoring"))
    }

    @Test fun lateDiagnosticWritesCannotOverwriteTerminalStatus() = tempDir { dir ->
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { now + 400_000 }
        store.append(session("s1"))
        val recorder = StartupMusicRecorder(store, "s1")
        recorder.recordMonitor(update(now + 60_000, "monitoring", "playing", 1, events = listOf("playing")))
        // MyDreamService records the session end, then the session records the terminal stopped status.
        recorder.recordEnded(now + 300_000)
        recorder.recordWatchStatus("stopped", null, now + 300_000, "monitor_stopped")
        assertEquals("stopped", store.read().single().monitorState)
        // Late asynchronous worker writes after the terminal status are ignored.
        recorder.recordMonitor(update(now + 301_000, "monitoring", "playing", 2, events = listOf("playing")))
        recorder.recordWatchStatus("monitoring", "Late status", now + 302_000, "playing")
        recorder.recordMonitorException("tick:IllegalStateException", now + 303_000)
        recorder.recordObservation(true, now + 304_000, 0)
        val after = store.read().single()
        assertEquals("stopped", after.monitorState)
        assertEquals(1, after.monitorChecks)
        assertEquals(now + 60_000, after.lastCheckAt)
        assertEquals(0, after.monitorExceptions)
        assertEquals(listOf("${now + 60_000}|playing", "${now + 300_000}|monitor_stopped"), after.monitorEvents)
        assertEquals(now + 300_000, after.endedAt)
        assertNull(after.observedPlayback)
        // After the session ended only the stopped transition itself is accepted; other statuses are ignored.
        store.append(session("s2"))
        val second = StartupMusicRecorder(store, "s2")
        second.recordEnded(now + 310_000)
        second.recordWatchStatus("monitoring", "Late status", now + 311_000, "playing")
        second.recordMonitor(update(now + 312_000, "monitoring", "playing", 1))
        assertEquals(null, store.read().first { it.id == "s2" }.monitorState)
        second.recordWatchStatus("stopped", null, now + 313_000, "monitor_stopped")
        val s2 = store.read().first { it.id == "s2" }
        assertEquals("stopped", s2.monitorState)
        assertEquals(now + 313_000, s2.monitorStateAt)
        assertEquals(listOf("${now + 313_000}|monitor_stopped"), s2.monitorEvents)
    }
}


