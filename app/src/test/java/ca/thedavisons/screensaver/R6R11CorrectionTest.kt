package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

class R6R11CorrectionTest {
    private fun <T> tempDir(block: (File) -> T): T {
        val dir = Files.createTempDirectory("r6r11-correction").toFile()
        try { return block(dir) } finally { dir.walkBottomUp().forEach { runCatching { it.delete() } } }
    }

    private fun photo(at: Long, id: String, repeat: PhotoRepeat = PhotoRepeat.NEW_IN_CYCLE) = RecentMediaEntry(
        at = at, kind = MediaKind.PHOTO, assetId = id, mode = PresentationMode.AUTOMATIC,
        counted = true, cycle = 1, photoRepeat = repeat
    )

    private class FakeVideoSource(
        private val rotation: VideoRotation,
        private val footage: Map<String, List<SourceSpan>> = emptyMap()
    ) : VideoHistorySource {
        override fun hasSeen(assetId: String): Boolean = assetId in rotation.seen
        override fun hasRecent(assetId: String): Boolean = assetId in rotation.recent
        override fun footageFor(assetId: String): List<SourceSpan> = footage[assetId].orEmpty()
        override fun rotationCycle(): Int = rotation.cycle
    }

    private fun videoPlan(
        scope: String?, assetId: String, intent: VideoStart, reservation: VideoReservation?,
        replay: Boolean = false
    ) = VideoHistoryPlan(scope, assetId, intent, reservation, 60_000L, false, replay)

    @Test fun rolloverVideoUsesCommittedCycleThroughProductionOrchestration() = tempDir { dir ->
        val base = 1_800_000_000_000L
        val rotation = VideoRotation(seen = listOf("video-1"), recent = listOf("video-1"), cycle = 1)
        val reservation = requireNotNull(rotation.select(setOf("video-1"), emptySet(), emptySet(), Random(1)))
        assertTrue(reservation.newCycle)
        val prior = listOf(SourceSpan(0, 10_000))
        val source = FakeVideoSource(rotation, mapOf("video-1" to prior))
        val plan = videoPlan("scope", "video-1", VideoStart.AUTOMATIC, reservation)
        val state = VideoHistoryState()
        val watch = VideoWatch(15_000L, SourceSpan(5_000, 15_000), completed = true)
        val store = RecentMediaHistoryStore(dir) { base + 1_000L }
        val emitted = mutableListOf<RecentMediaEntry>()
        // Same sequence as MyDreamService: threshold capture/present, then terminal accounting/history.
        VideoPresentationHistory.record(
            plan = plan, state = state, watch = watch, terminal = false, testMode = null,
            scopeMatches = true, source = source,
            attemptPresent = { rotation.present(reservation); true },
            terminalAccounting = null, at = base, emit = { emitted += it })
        assertEquals(2, rotation.cycle)
        assertTrue(emitted.isEmpty())
        VideoPresentationHistory.record(
            plan = plan, state = state, watch = watch, terminal = true, testMode = null,
            scopeMatches = true, source = source, attemptPresent = null, terminalAccounting = null,
            at = base + 1_000L, emit = { emitted += it; store.append(it) })
        val entry = emitted.single()
        assertEquals(2, entry.cycle)
        assertTrue(entry.counted)
        assertEquals(VideoAssetClass.CROSS_CYCLE_ASSET_REPEAT, entry.videoAsset)
        assertEquals(VideoFootageClass.PARTIAL_OVERLAP, entry.videoFootage)
        assertEquals(5_000L, entry.overlapMs)
        assertEquals(2, store.read().single().cycle)
        assertEquals(1L, store.stats().videoCounted)
        assertEquals(1L, store.stats().videoCrossCycleAssetRepeats)
    }

    @Test fun nonAutomaticVideoPlansAreRecordedWithoutRotationAccounting() = tempDir { dir ->
        val base = 1_800_000_000_000L
        val store = RecentMediaHistoryStore(dir) { base }
        val rotation = VideoRotation(seen = listOf("video-1"), recent = listOf("video-1"), cycle = 1)
        val source = FakeVideoSource(rotation, mapOf("video-1" to listOf(SourceSpan(0, 10_000))))
        val watch = VideoWatch(15_000L, SourceSpan(5_000, 15_000), completed = true)
        data class Case(
            val name: String, val plan: VideoHistoryPlan, val testMode: VideoTestMode?,
            val expectedMode: PresentationMode, val expectedFootage: VideoFootageClass
        )
        val cases = listOf(
            Case("forced", videoPlan("scope", "video-1", VideoStart.FORCED, null), null,
                PresentationMode.FORCED_VIDEO, VideoFootageClass.PARTIAL_OVERLAP),
            Case("continuous", videoPlan("scope", "video-1", VideoStart.FORCED, null), VideoTestMode.CONTINUOUS,
                PresentationMode.CONTINUOUS_TEST, VideoFootageClass.PARTIAL_OVERLAP),
            Case("suite", videoPlan(null, "video-1", VideoStart.FORCED, null), VideoTestMode.SUITE,
                PresentationMode.SUITE_TEST, VideoFootageClass.FIRST_FOOTAGE),
            Case("history", videoPlan("scope", "video-1", VideoStart.HISTORY, null, replay = true), null,
                PresentationMode.HISTORY_REPLAY, VideoFootageClass.PARTIAL_OVERLAP)
        )
        for ((index, case) in cases.withIndex()) {
            assertNull(case.plan.reservation)
            val state = VideoHistoryState()
            var emitted: RecentMediaEntry? = null
            VideoPresentationHistory.record(
                plan = case.plan, state = state, watch = watch, terminal = true, testMode = case.testMode,
                scopeMatches = true, source = source, attemptPresent = null, terminalAccounting = null,
                at = base + index, emit = { emitted = it; store.append(it) })
            val entry = requireNotNull(emitted)
            assertEquals(case.name, case.expectedMode, entry.mode)
            assertFalse(entry.counted)
            assertNull(entry.cycle)
            assertEquals(case.expectedFootage, entry.videoFootage)
        }
        assertEquals(1, rotation.cycle)
        assertEquals(setOf("video-1"), rotation.seen)
        val stats = store.stats()
        assertEquals(0L, stats.videoCounted)
        assertEquals(1L, stats.videoForcedNotCounted)
        assertEquals(2L, stats.videoTestNotCounted)
        assertEquals(1L, stats.videoHistoryReplaysNotCounted)
        assertEquals(4L, stats.notCounted)
    }

    @Test fun interruptedCompactionRecoversValidBackupAndContinuesAppending() = tempDir { dir ->
        val base = 1_800_000_000_000L
        var clock = base
        val store = RecentMediaHistoryStore(dir) { clock }
        for (i in 0 until 5) {
            clock = base + i * 1_000L
            store.append(photo(clock, "asset-$i"))
        }
        val target = File(dir, RecentMediaHistoryStore.FILE_NAME)
        val backup = File(dir, RecentMediaHistoryStore.FILE_NAME + ".bak")
        assertTrue(target.isFile)
        if (backup.exists()) backup.delete()
        // Interrupted compaction: target was moved to .bak, but .tmp was not renamed to target.
        assertTrue(target.renameTo(backup))
        File(dir, RecentMediaHistoryStore.FILE_NAME + ".tmp").writeText("{partial")
        val restarted = RecentMediaHistoryStore(dir) { clock }
        val recovered = restarted.read()
        assertEquals(5, recovered.size)
        assertEquals("asset-4", recovered.first().assetId)
        assertEquals(5L, restarted.stats().photoCounted)
        assertTrue(restarted.stats().complete)
        clock += 1_000L
        restarted.append(photo(clock, "asset-5"))
        val afterRestart = RecentMediaHistoryStore(dir) { clock }
        assertEquals(6, afterRestart.read().size)
        assertEquals(6L, afterRestart.stats().photoCounted)
        assertTrue(afterRestart.stats().complete)
    }

    @Test fun missingCumulativeStatsAfterExpiryRenderUnknown() = tempDir { dir ->
        val base = 1_800_000_000_000L
        var clock = base
        val store = RecentMediaHistoryStore(dir) { clock }
        store.append(photo(clock, "asset-1", PhotoRepeat.CROSS_CYCLE))
        for (name in listOf(RecentMediaHistoryStore.STATS_FILE_NAME,
            RecentMediaHistoryStore.STATS_FILE_NAME + ".bak",
            RecentMediaHistoryStore.STATS_FILE_NAME + ".bak2")) {
            File(dir, name).delete()
        }
        clock = base + RecentMediaHistoryStore.MAX_AGE_MS + 1
        val restarted = RecentMediaHistoryStore(dir) { clock }
        assertTrue(restarted.read().isEmpty())
        val stats = restarted.stats()
        assertFalse(stats.complete)
        val photoRows = RotationDiagnostics.photoFields(
            PhotoRotationSnapshot(PhotoRotationMode.SMART), stats, clock)
        val photoHistory = photoRows.filterKeys { it.contains("(R6-R11 history)") }
        assertTrue(photoHistory.isNotEmpty())
        assertTrue(photoHistory.values.all { it == "Unknown - cumulative statistics could not be fully recovered" })
        val videoRows = RotationDiagnostics.videoFields(
            VideoRotationSnapshot(configured = true), stats, clock)
        val videoHistory = videoRows.filterKeys { it.contains("(R6-R11 history)") }
        assertTrue(videoHistory.isNotEmpty())
        assertTrue(videoHistory.values.all { it == "Unknown - cumulative statistics could not be fully recovered" })
        val summary = RotationDiagnostics.summaryFields(
            RotationDiagnosticsSnapshot(PhotoRotationSnapshot(PhotoRotationMode.SMART),
                VideoRotationSnapshot(configured = true), clock), stats)
        assertTrue(summary.getValue("Cross-cycle repeats (R6-R11 history)").startsWith("Unknown"))
        assertTrue(summary.getValue("Repeated video assets - cross-cycle (R6-R11 history)").startsWith("Unknown"))
        tempDir { fresh ->
            assertTrue(RecentMediaHistoryStore(fresh) { clock }.stats().complete)
        }
    }

    @Test fun laterPlaybackObservationDoesNotCountAsRecoveryAttempt() = tempDir { dir ->
        val now = 1_800_000_000_000L
        val store = StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) { now + 100_000L }
        store.append(StartupMusicSession(id = "s", startedAt = now, version = "2.10.2-r6-r11", build = 52))
        val recorder = StartupMusicRecorder(store, "s")
        recorder.recordAttempt(StartupMusicRecorder.Attempt(true, "play", null, null, "TV", true, true, now + 1_000L))
        recorder.recordObservation(null, now + 3_000L, 3, initialVerification = true)
        // Later monitor observation without a recovery request: evidence only, not an attempt.
        recorder.recordObservation(true, now + 60_000L, 0)
        var entry = store.read().single()
        assertEquals("unconfirmed", entry.initialResult)
        assertEquals(0, entry.recoveryAttempts)
        assertEquals("playing_observed_later", entry.recoveryResult)
        // A real resume request is the only thing that increments recovery attempts.
        recorder.recordRecoveryAttempt(now + 70_000L, "Requested resume")
        recorder.recordRecoveryResult(now + 70_100L, true, "Playback resume confirmed")
        recorder.recordObservation(true, now + 70_200L, 0)
        entry = store.read().single()
        assertEquals(1, entry.recoveryAttempts)
        assertEquals("resume_accepted", entry.recoveryResult)
    }
}
