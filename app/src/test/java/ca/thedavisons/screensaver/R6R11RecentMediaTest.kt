package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class R6R11RecentMediaTest {
    private fun <T> tempDir(block: (File) -> T): T {
        val dir = Files.createTempDirectory("r6r11-media").toFile()
        try { return block(dir) } finally { dir.walkBottomUp().forEach { runCatching { it.delete() } } }
    }

    private fun photo(at: Long, id: String, repeat: PhotoRepeat = PhotoRepeat.NEW_IN_CYCLE,
                      mode: PresentationMode = PresentationMode.AUTOMATIC, counted: Boolean = true,
                      companion: Boolean = false, companionOf: String? = null, cycle: Int? = 1,
                      scope: String? = null) = RecentMediaEntry(
        at = at, kind = MediaKind.PHOTO, assetId = id, scope = scope, mode = mode, counted = counted,
        companion = companion, companionOf = companionOf, cycle = cycle, photoRepeat = repeat
    )

    private fun video(at: Long, id: String, asset: VideoAssetClass, footage: VideoFootageClass,
                      mode: PresentationMode = PresentationMode.AUTOMATIC, counted: Boolean = true,
                      start: Long? = null, end: Long? = null, overlap: Long? = null, prior: Long? = null,
                      after: Long? = null) = RecentMediaEntry(
        at = at, kind = MediaKind.VIDEO, assetId = id, mode = mode, counted = counted, cycle = if (counted) 1 else null,
        videoAsset = asset, videoFootage = footage, segmentStartMs = start, segmentEndMs = end,
        sourceDurationMs = 60_000L, priorCoveredMs = prior, overlapMs = overlap, coverageAfterMs = after,
        sourceObserved = start != null
    )

    @Test fun historyRetainsFiveHundredAndCumulativeStatsSurviveExpiry() = tempDir { dir ->
        val base = 1_800_000_000_000L
        var clock = base
        val store = RecentMediaHistoryStore(dir) { clock }
        for (i in 1..520) {
            clock = base + i * 1_000L
            store.append(photo(clock, "asset-$i",
                repeat = if (i % 5 == 0) PhotoRepeat.CROSS_CYCLE else PhotoRepeat.NEW_IN_CYCLE))
        }
        val entries = store.read()
        assertEquals(500, entries.size)
        assertEquals("asset-520", entries.first().assetId)
        assertEquals("asset-21", entries.last().assetId)
        val stats = store.stats()
        assertEquals(520, stats.presentations)
        assertEquals(520, stats.photoCounted)
        assertEquals(104, stats.photoCrossCycleRepeats)
        assertEquals(416, stats.photoNewInCycle)
        assertTrue(File(dir, RecentMediaHistoryStore.FILE_NAME).length() <= RecentMediaHistoryStore.MAX_BYTES)
        clock = base + 8L * 86_400_000L
        assertTrue(store.read().isEmpty())
        val retained = store.stats()
        assertEquals(520, retained.presentations)
        assertEquals(104, retained.photoCrossCycleRepeats)
        store.append(photo(clock, "new-after-expiry"))
        assertEquals(1, store.read().size)
        val after = store.stats()
        assertEquals(521, after.presentations)
        assertEquals(104, after.photoCrossCycleRepeats)
        assertEquals(417, after.photoNewInCycle)
    }

    @Test fun compactionKeepsFileWithinByteCap() = tempDir { dir ->
        val base = 1_800_000_000_000L
        var clock = base
        val store = RecentMediaHistoryStore(dir) { clock }
        val longId = "a".repeat(120)
        val scope = "b".repeat(64)
        for (i in 1..700) {
            clock = base + i * 500L
            store.append(photo(clock, longId + i, companion = true, companionOf = longId + "c",
                scope = scope, repeat = PhotoRepeat.CROSS_CYCLE).copy(
                segmentStartMs = 1000L + i, segmentEndMs = 9000L + i, overlapMs = 500L, priorCoveredMs = 12000L,
                coverageAfterMs = 20000L, previousAt = base + i, previousCycle = 2, previousCount = 3))
        }
        val file = File(dir, RecentMediaHistoryStore.FILE_NAME)
        assertTrue("file size ${file.length()}", file.length() <= RecentMediaHistoryStore.MAX_BYTES)
        assertTrue(store.read().size <= RecentMediaHistoryStore.MAX_ENTRIES)
        assertTrue(store.read().all { it.assetId.length <= 128 })
        assertEquals(700, store.stats().presentations)
    }

    @Test fun previousPresentationIsFilledFromRetainedHistory() = tempDir { dir ->
        val base = 1_800_000_000_000L
        val store = RecentMediaHistoryStore(dir) { base + 10_000L }
        store.append(photo(base - 5_000L, "asset-a", cycle = 1))
        store.append(photo(base - 1_000L, "asset-b", cycle = 1))
        val latest = store.append(photo(base, "asset-a", repeat = PhotoRepeat.CROSS_CYCLE, cycle = 2))
        assertEquals(base - 5_000L, latest.previousAt)
        assertEquals(1, latest.previousCycle)
        assertEquals(1, latest.previousCount)
        val entries = store.read()
        assertEquals("asset-a", entries.first().assetId)
        val fields = RecentMediaDiagnostics.fields(entries, 0).toMap()
        assertTrue(fields.getValue("Previous presentation").contains("cycle 1"))
        assertTrue(fields.getValue("Classification").contains("Cross-cycle repeat"))
        store.append(video(base + 1, "asset-a", VideoAssetClass.NEW_ASSET_IN_CYCLE, VideoFootageClass.FIRST_FOOTAGE,
            start = 0L, end = 10_000L, overlap = 0L, prior = 0L, after = 10_000L))
        val videoEntry = store.read().first()
        assertEquals(0, videoEntry.previousCount)
        assertNull(videoEntry.previousAt)
    }

    @Test fun corruptExpiredAndUnwritableHistoryNeverThrows() = tempDir { dir ->
        val base = 1_800_000_000_000L
        val file = File(dir, RecentMediaHistoryStore.FILE_NAME)
        val good = """{"at":${base - 1_000L},"k":"photo","a":"good-asset","m":"automatic","c":true,"pr":"new_in_cycle"}"""
        val expired = """{"at":${base - 9L * 86_400_000L},"k":"photo","a":"old-asset","m":"automatic","c":true}"""
        file.writeText(listOf(good, "not json", "", expired, """{"at":0,"k":"photo","a":"zero"}""").joinToString("\n"))
        val store = RecentMediaHistoryStore(dir) { base }
        val entries = store.read()
        assertEquals(1, entries.size)
        assertEquals("good-asset", entries.first().assetId)
        val stats = store.stats()
        assertFalse(stats.complete)
        assertEquals(0L, stats.presentations)
        val blocker = File(dir, "blocker").apply { writeText("x") }
        val broken = RecentMediaHistoryStore(File(blocker, "sub")) { base }
        assertEquals("asset", broken.append(photo(base, "asset")).assetId)
        assertTrue(broken.read().isEmpty())
        assertEquals(0L, broken.stats().presentations)
    }

    @Test fun identifiersAreSanitizedAndExportsTruncateIds() = tempDir { dir ->
        val base = 1_800_000_000_000L
        val store = RecentMediaHistoryStore(dir) { base }
        val stored = store.append(photo(base, "bad id/../secret", scope = "../not-a-scope", companionOf = "bad id"))
        assertEquals("invalid", stored.assetId)
        assertNull(stored.scope)
        assertNull(stored.companionOf)
        val longId = "abcdefghijklmnop"
        store.append(photo(base + 1, longId, companion = true, companionOf = longId))
        val entries = store.read()
        val fields = RecentMediaDiagnostics.fields(entries, 0).toMap()
        assertEquals("abcdefghij…", fields.getValue("Asset id (truncated)"))
        assertTrue(fields.getValue("Companion display").contains("abcdefghij…"))
        assertFalse(fields.getValue("Companion display").contains(longId))
        val lines = RecentMediaDiagnostics.exportLines(entries)
        assertTrue(lines.any { it.contains("Photo abcdefghij…") })
        assertFalse(lines.joinToString("\n").contains(longId))
        assertTrue(lines.any { it.contains("Recent media history (2 retained of 500") })
    }

    @Test fun readingHistoryAndExportsDoesNotModifyFiles() = tempDir { dir ->
        val base = 1_800_000_000_000L
        val store = RecentMediaHistoryStore(dir) { base + 5_000L }
        store.append(photo(base - 3_000L, "asset-a"))
        store.append(video(base - 1_000L, "video-a", VideoAssetClass.NEW_ASSET_IN_CYCLE, VideoFootageClass.FIRST_FOOTAGE,
            start = 0L, end = 10_000L, overlap = 0L, prior = 0L, after = 10_000L))
        val history = File(dir, RecentMediaHistoryStore.FILE_NAME)
        val statsFile = File(dir, RecentMediaHistoryStore.STATS_FILE_NAME)
        val hBytes = history.readBytes(); val sBytes = statsFile.readBytes()
        val hStamp = history.lastModified(); val sStamp = statsFile.lastModified()
        val entries = store.read(); val stats = store.stats()
        RecentMediaDiagnostics.fields(entries, 0)
        RecentMediaDiagnostics.exportLines(entries)
        RotationDiagnostics.photoFields(PhotoRotationSnapshot(PhotoRotationMode.SMART), stats, base)
        RotationDiagnostics.videoFields(VideoRotationSnapshot(configured = true), stats, base)
        assertTrue(hBytes.contentEquals(history.readBytes()))
        assertTrue(sBytes.contentEquals(statsFile.readBytes()))
        assertEquals(hStamp, history.lastModified())
        assertEquals(sStamp, statsFile.lastModified())
    }

    @Test fun freshProcessReadsLatestAfterMoreThanOneThousandSmallPresentations() = tempDir { dir ->
        val base = 1_800_000_000_000L
        var now = base
        val first = RecentMediaHistoryStore(dir) { now }
        repeat(1_205) { i ->
            now = base + i * 1_000L
            first.append(photo(now, "small-$i"))
        }
        val restarted = RecentMediaHistoryStore(dir) { now }
        assertEquals(500, restarted.read().size)
        assertEquals("small-1204", restarted.read().first().assetId)
        assertEquals("small-705", restarted.read().last().assetId)
        assertEquals(1_205L, restarted.stats().photoCounted)
        assertTrue(File(dir, RecentMediaHistoryStore.FILE_NAME).length() <= RecentMediaHistoryStore.MAX_BYTES)
        now += RecentMediaHistoryStore.MAX_AGE_MS + 1
        assertTrue(RecentMediaHistoryStore(dir) { now }.read().isEmpty())
        assertEquals(1_205L, RecentMediaHistoryStore(dir) { now }.stats().photoCounted)
    }

    @Test fun interruptedStatsWriteReplaysOnceAndDuplicateEventDoesNotCountTwice() = tempDir { dir ->
        val base = 1_800_000_000_000L
        val store = RecentMediaHistoryStore(dir) { base + 10_000L }
        val first = photo(base, "one")
        val second = photo(base + 1, "two", PhotoRepeat.CROSS_CYCLE)
        store.append(first)
        val oldStats = File(dir, RecentMediaHistoryStore.STATS_FILE_NAME).readBytes()
        store.append(second)
        // A process can stop after the NDJSON append but before the stats replacement.
        File(dir, RecentMediaHistoryStore.STATS_FILE_NAME).writeBytes(oldStats)
        val restarted = RecentMediaHistoryStore(dir) { base + 10_000L }
        assertEquals(2L, restarted.stats().photoCounted)
        assertEquals(1L, restarted.stats().photoCrossCycleRepeats)
        restarted.append(second)
        assertEquals(2L, restarted.stats().photoCounted)
        assertEquals(2, restarted.read().size)
        File(dir, RecentMediaHistoryStore.FILE_NAME).appendText("{partial")
        restarted.append(photo(base + 2, "three"))
        assertEquals(3L, RecentMediaHistoryStore(dir) { base + 10_000L }.stats().photoCounted)
    }

    @Test fun shuffleCrossCycleUsesRetainedEvidenceOrReportsUnknown() = tempDir { dir ->
        val base = 1_800_000_000_000L
        val store = RecentMediaHistoryStore(dir) { base + 10_000L }
        store.append(photo(base, "known", cycle = 1))
        val known = store.append(photo(base + 1, "known", PhotoRepeat.UNKNOWN, cycle = 2))
        val unknown = store.append(photo(base + 2, "newly-added", PhotoRepeat.UNKNOWN, cycle = 2))
        assertEquals(PhotoRepeat.CROSS_CYCLE, known.photoRepeat)
        assertEquals(PhotoRepeat.UNKNOWN, unknown.photoRepeat)
        assertEquals(1L, store.stats().photoCrossCycleRepeats)
        assertEquals(1L, store.stats().photoUnknownRepeatClass)
    }

    @Test fun interruptedReplacementReadsLastValidStatsBackup() = tempDir { dir ->
        val now = 1_800_000_000_000L
        val store = RecentMediaHistoryStore(dir) { now }
        store.append(photo(now, "one"))
        val stats = File(dir, RecentMediaHistoryStore.STATS_FILE_NAME)
        val backup = File(dir, RecentMediaHistoryStore.STATS_FILE_NAME + ".bak")
        if (backup.exists()) backup.delete()
        assertTrue(stats.renameTo(backup)) // interruption after target was preserved
        val restarted = RecentMediaHistoryStore(dir) { now }
        assertEquals(1L, restarted.stats().photoCounted)
        restarted.append(photo(now + 1, "two"))
        assertEquals(2L, restarted.stats().photoCounted)
    }
}
