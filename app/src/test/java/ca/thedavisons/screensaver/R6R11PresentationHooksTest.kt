package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import kotlin.random.Random

class R6R11PresentationHooksTest {
    @Test fun onlineShufflePairCommitsAndRecordsTheVisibleCompanion() {
        val dir = Files.createTempDirectory("r6r11-pair").toFile()
        try {
            val persisted = mutableSetOf<String>()
            val progress = object : ShuffleProgressStore {
                override fun read() = ShuffleProgress(persisted.toSet(), emptyList())
                override fun beginCycle() { persisted.clear() }
                override fun record(newlyUsed: Set<String>, frame: List<String>) { persisted.addAll(newlyUsed) }
            }
            val shuffle = ShuffleRotation(progress, Random(4))
            shuffle.reconcile(listOf("primary", "companion"))
            val primary = requireNotNull(shuffle.nextPrimary())
            val companion = requireNotNull(shuffle.nextCompanion())
            shuffle.displayed(primary)
            val history = RecentMediaHistoryStore(dir) { 1_800_000_000_000L }
            PresentationHistoryHooks.onlineShuffleCompanion(shuffle, primary, companion, "scope", false,
                1_800_000_000_000L) { history.append(it) }
            assertTrue(companion in persisted)
            val entry = history.read().single()
            assertEquals(companion, entry.assetId)
            assertEquals(primary, entry.companionOf)
            assertTrue(entry.companion)
            assertEquals(1L, history.stats().photoCompanionDisplays)
        } finally { dir.walkBottomUp().forEach { it.delete() } }
    }

    @Test fun completedVideoHookUsesTerminalRangeRatherThanThresholdRange() {
        val dir = Files.createTempDirectory("r6r11-video").toFile()
        try {
            val at = 1_800_000_000_000L
            val history = RecentMediaHistoryStore(dir) { at }
            val prior = listOf(SourceSpan(0, 10_000))
            // At threshold only 15-17 seconds is visible; final 5-20 seconds overlaps prior footage.
            val terminal = VideoWatch(15_000L, SourceSpan(5_000, 15_000), completed = true)
            val entry = PresentationHistoryHooks.completedVideo(at, "video", PresentationMode.AUTOMATIC,
                true, 2, false, true, false, prior, terminal, 60_000L, false, false)
            history.append(entry)
            assertEquals(VideoFootageClass.PARTIAL_OVERLAP, history.read().single().videoFootage)
            assertEquals(5_000L, history.read().single().overlapMs)
            assertEquals(1L, history.stats().videoPartialOverlap)
            val positionKnownAtExit = PresentationHistoryHooks.completedVideo(at, "unknown-at-threshold",
                PresentationMode.AUTOMATIC, true, 1, false, false, false, emptyList(),
                VideoWatch(8_000L, SourceSpan(12_000, 8_000)), 60_000L, false, false)
            assertEquals(VideoFootageClass.FIRST_FOOTAGE, positionKnownAtExit.videoFootage)
            assertEquals(true, positionKnownAtExit.sourceObserved)
            history.append(PresentationHistoryHooks.completedVideo(at + 1, "reservation-rejected",
                PresentationMode.AUTOMATIC, false, 2, false, false, false, emptyList(),
                VideoWatch(8_000L, SourceSpan(0, 8_000)), 60_000L, false, false))
            assertEquals(1L, history.stats().videoCounted)
            assertEquals(1L, history.stats().notCounted)
        } finally { dir.walkBottomUp().forEach { it.delete() } }
    }
}
