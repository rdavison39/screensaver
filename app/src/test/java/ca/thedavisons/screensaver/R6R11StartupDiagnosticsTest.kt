package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class R6R11StartupDiagnosticsTest {
    private fun <T> tempDir(block: (File) -> T): T {
        val dir = Files.createTempDirectory("r6r11-startup").toFile()
        try { return block(dir) } finally { dir.walkBottomUp().forEach { runCatching { it.delete() } } }
    }

    private fun session(id: String, startedAt: Long, message: String? = null) = StartupMusicSession(
        id = id, startedAt = startedAt, version = "2.10.2-r6-r11", build = 52,
        trigger = StartupTrigger.NORMAL, autostartEnabled = true, accountName = "Example account",
        playlistName = "Example playlist", initialMessage = message
    )

    @Test fun storeRetainsTwentyNewestSessionsAndThirtyDayAgeLimit() = tempDir { dir ->
        val now = 1_800_000_000_000L
        var clock = now
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { clock }
        store.append(session("expired", now - 31L * 86_400_000L))
        for (i in 1..25) store.append(session("s$i", now - (25 - i) * 1_000L))
        clock = now
        val sessions = store.read()
        assertEquals(20, sessions.size)
        assertEquals("s25", sessions.first().id)
        assertEquals("s6", sessions.last().id)
        assertTrue(sessions.none { it.id == "expired" })
        assertTrue(File(dir, StartupMusicStore.FILE_NAME).length() <= StartupMusicStore.MAX_BYTES)
    }

    @Test fun storeTrimsToByteCapAndToleratesCorruptOrUnwritableFiles() = tempDir { dir ->
        val now = 1_800_000_000_000L
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { now }
        val longMessage = "x".repeat(180)
        for (i in 1..80) store.append(session("s$i", now - (80 - i), longMessage))
        val file = File(dir, StartupMusicStore.FILE_NAME)
        assertTrue(file.length() <= StartupMusicStore.MAX_BYTES)
        assertTrue(store.read().size in 1..20)
        file.writeText("not json")
        assertTrue(store.read().isNotEmpty()) // last valid backup survives a corrupt current file
        val blocker = File(dir, "blocker").apply { writeText("x") }
        val broken = StartupMusicStore(File(blocker, "startup-music-history.json")) { now }
        assertEquals("s", broken.append(session("s", now)).id)
        assertTrue(broken.read().isEmpty())
        assertNull(broken.update("s", { it }))
    }

    @Test fun readingDiagnosticsDoesNotRewriteFiles() = tempDir { dir ->
        val now = 1_800_000_000_000L
        val file = File(dir, StartupMusicStore.FILE_NAME)
        val store = StartupMusicStore(file) { now }
        store.append(session("s1", now - 10_000L))
        val before = file.readBytes()
        val stamp = file.lastModified()
        val sessions = store.read()
        StartupMusicDiagnostics.fields(sessions, 0)
        StartupMusicDiagnostics.exportLines(sessions)
        assertTrue(before.contentEquals(file.readBytes()))
        assertEquals(stamp, file.lastModified())
    }

    @Test fun originalStartupFailureRemainsSeparateFromLaterRecovery() = tempDir { dir ->
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { 1_800_000_000_000L }
        val now = 1_800_000_000_000L
        store.append(session("s1", now))
        val recorder = StartupMusicRecorder(store, "s1")
        recorder.recordVolumeGate("COMPLETE", 50, 35, 35, 14, true, 8_400L, true, null)
        recorder.recordAttempt(StartupMusicRecorder.Attempt(false, "target", "NO_DEVICE",
            "TV 'Example TV' not found for this Spotify account.", "Example TV", false, false, now + 1_200L))
        recorder.recordObservation(null, now + 1_500L, 0)
        var entry = requireNotNull(store.read().first())
        assertEquals("failed", entry.initialResult)
        assertEquals("target", entry.initialPhase)
        assertEquals("NO_DEVICE", entry.initialIssue)
        assertTrue(entry.initialMessage!!.contains("not found"))
        assertEquals(false, entry.deviceAvailable)
        assertNull(entry.recoveryResult)
        recorder.recordAttempt(StartupMusicRecorder.Attempt(true, "play", null, null, "Example TV", true, true, now + 60_000L))
        recorder.recordObservation(true, now + 60_600L, 2)
        entry = requireNotNull(store.read().first())
        assertEquals("failed", entry.initialResult)
        assertEquals("target", entry.initialPhase)
        assertEquals("NO_DEVICE", entry.initialIssue)
        assertEquals("later_start_accepted", entry.recoveryResult)
        assertEquals(2, entry.startAttempts)
        assertEquals(2, entry.verificationReads)
        assertEquals(1, entry.recoveryAttempts)
        recorder.notAttempted("Gate blocked", now + 70_000L)
        entry = requireNotNull(store.read().first())
        assertEquals("failed", entry.initialResult)
        val fields = StartupMusicDiagnostics.fields(store.read(), 0).toMap()
        assertTrue(fields.getValue("Original startup result").startsWith("Failed - phase target: NO_DEVICE"))
        assertTrue(fields.getValue("Later recovery (separate from original result)").startsWith("Later start accepted"))
        assertTrue(fields.getValue("Later recovery (separate from original result)").contains("Playback observed playing later"))
        assertTrue(fields.getValue("Selected music startup").contains("most recent of 1 retained"))
    }

    @Test fun notAttemptedAndAcceptedObservationSetInitialResult() = tempDir { dir ->
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { 1_800_000_000_000L }
        val now = 1_800_000_000_000L
        store.append(session("a", now)); store.append(session("b", now + 1))
        val a = StartupMusicRecorder(store, "a")
        a.recordVolumeGate("ABORTED_UNEXPECTED", 40, 35, 40, 1, false, 900L, false, "above maximum")
        a.notAttempted("Startup volume gate withheld automatic audio", now + 500L)
        val b = StartupMusicRecorder(store, "b")
        b.recordAttempt(StartupMusicRecorder.Attempt(true, "play", null, null, "Example TV", true, true, now + 2))
        b.recordObservation(true, now + 2_600L, 1, initialVerification = true)
        val byId = store.read().associateBy { it.id }
        assertEquals("not_attempted", byId.getValue("a").initialResult)
        assertEquals(false, byId.getValue("a").gateReleased)
        assertNull(byId.getValue("a").recoveryResult)
        assertEquals("started", byId.getValue("b").initialResult)
        assertEquals(1, byId.getValue("b").verificationReads)
        val fields = StartupMusicDiagnostics.fields(store.read(), 1).toMap()
        assertTrue(fields.getValue("Playback gate").startsWith("Blocked"))
        assertTrue(fields.getValue("Selected music startup").contains("older record 2 of 2"))
    }

    @Test fun settingsTriggerIsBoundedAndTestModeHasPriority() {
        StartupTrigger.resetForTests()
        assertFalse(StartupTrigger.consumeSettingsStart(1_000L))
        StartupTrigger.markSettingsStart(1_000L)
        assertFalse(StartupTrigger.consumeSettingsStart(61_001L))
        StartupTrigger.markSettingsStart(2_000L)
        assertTrue(StartupTrigger.consumeSettingsStart(62_000L))
        assertFalse(StartupTrigger.consumeSettingsStart(62_100L))
        assertEquals(StartupTrigger.TEST, StartupTrigger.describe(true, true))
        assertEquals(StartupTrigger.SETTINGS, StartupTrigger.describe(false, true))
        assertEquals(StartupTrigger.NORMAL, StartupTrigger.describe(false, false))
    }

    @Test fun startupTextIsSanitizedAndIdentifiersAreBounded() {
        val message = "  bad\nline\u0007 with\ttabs " + "y".repeat(400)
        val cleaned = DiagnosticsSanitize.text(message, 100)!!
        assertFalse(cleaned.contains("\n")); assertFalse(cleaned.contains("\t")); assertFalse(cleaned.contains("\u0007"))
        assertTrue(cleaned.length <= 100)
        assertEquals("abc_123-x", DiagnosticsSanitize.identifier("  abc_123-x "))
        assertNull(DiagnosticsSanitize.identifier("bad id with spaces/../x"))
        assertEquals("abcdefghij…", DiagnosticsSanitize.shortId("abcdefghijklmnop", 10))
        assertEquals("Unavailable", DiagnosticsSanitize.shortId("bad id/../x"))
    }

    @Test fun exportUsesSelectedSessionHeadingAndEmptyStates() {
        val empty = StartupMusicDiagnostics.exportLines(emptyList())
        assertTrue(empty.first().contains("0 of 20 retained"))
        assertTrue(empty.any { it.contains("No startup records retained") })
        val fields = StartupMusicDiagnostics.fields(emptyList(), 0).toMap()
        assertEquals("Not recorded", fields.getValue("Selected music startup"))
        val entry = session("s", 1_800_000_000_000L).copy(version = "2.10.2-r6-r11", build = 52)
        val lines = StartupMusicDiagnostics.exportLines(listOf(entry))
        assertTrue(lines.any { it.contains("Selected music startup - most recent of 1 retained") })
        assertTrue(StartupMusicDiagnostics.heading(2, 5).contains("older record 3 of 5"))
    }

    @Test fun laterMonitorDoesNotRelabelUnconfirmedStartup() = tempDir { dir ->
        val now = 1_800_000_000_000L
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { now + 100_000L }
        store.append(session("late", now))
        val recorder = StartupMusicRecorder(store, "late")
        recorder.recordAttempt(StartupMusicRecorder.Attempt(true, "play", null, null, "TV", true, true, now + 1_000L))
        recorder.recordObservation(null, now + 3_000L, 3, initialVerification = true)
        recorder.recordObservation(true, now + 60_000L, 0)
        val result = store.read().first()
        assertEquals("unconfirmed", result.initialResult)
        assertEquals("playing_observed_later", result.recoveryResult)
        assertEquals("playing", result.observedPlayback)
        assertEquals(0, result.recoveryAttempts)
    }

    @Test fun interruptedStartupReplacementReadsLastValidBackup() = tempDir { dir ->
        val now = 1_800_000_000_000L
        val file = File(dir, StartupMusicStore.FILE_NAME)
        val store = StartupMusicStore(file) { now }
        store.append(session("kept", now))
        val backup = File(dir, StartupMusicStore.FILE_NAME + ".bak")
        if (backup.exists()) backup.delete()
        assertTrue(file.renameTo(backup))
        val restarted = StartupMusicStore(file) { now }
        assertEquals("kept", restarted.read().single().id)
        restarted.append(session("new", now))
        assertEquals(2, restarted.read().size)
    }
}
