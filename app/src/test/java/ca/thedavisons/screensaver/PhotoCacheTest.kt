package ca.thedavisons.screensaver

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PhotoCacheTest {
    @get:Rule val temporary = TemporaryFolder()
    private val source = "a".repeat(64)
    private val other = "b".repeat(64)

    // The cache checks the envelope. Android's decoder validates the image payload on access.
    private fun jpeg(size: Int) = ByteArray(size).apply {
        this[0] = 0xff.toByte()
        this[1] = 0xd8.toByte()
        this[size - 2] = 0xff.toByte()
        this[size - 1] = 0xd9.toByte()
    }

    private fun PhotoCache.write(id: String, size: Int, scope: String = source, protect: Set<String> = emptySet()) =
        put(scope, id, generation(), protect) { it.write(jpeg(size)); true }

    @Test fun survivesRecreationAndScopesEligibility() {
        val directory = temporary.newFolder()
        val cache = PhotoCache(directory)
        assertTrue(cache.write("a", 12))
        assertTrue(cache.write("b", 14, other))
        val reopened = PhotoCache(directory)
        assertEquals(PhotoCache.Stats(2, 1, 26), reopened.stats(source, setOf("a", "b")))
        assertNull(reopened.acquire(source, "b"))
        val lease = checkNotNull(reopened.acquire(source, "a"))
        assertArrayEquals(jpeg(12), lease.file.readBytes())
        lease.release()
    }

    @Test fun enforcesCountAndBytesIncludingPendingWrites() {
        val directory = temporary.newFolder()
        val cache = PhotoCache(directory, maxPhotos = 2, maxBytes = 20)
        assertTrue(cache.write("old", 8))
        assertTrue(cache.write("recent", 8))
        assertTrue(cache.write("third", 8, protect = setOf("old")))
        assertEquals(setOf("old", "third"), cache.assets(source))
        val lease = checkNotNull(cache.acquire(source, "old"))
        try {
            assertTrue(cache.write("large", 12))
            assertEquals(setOf("old", "large"), cache.assets(source))
            assertEquals(20L, cache.stats(source, setOf("old")).bytes)
            assertFalse(cache.write("too-large", 21))
            assertFalse(File(directory, "pending.tmp").exists())
        } finally {
            lease.release()
        }
    }

    @Test fun reconcilesMissingCorruptAndAbandonedFiles() {
        val dir = temporary.newFolder()
        val cache = PhotoCache(dir)
        assertTrue(cache.write("good", 8))
        assertTrue(cache.write("missing", 8))
        File(dir, "$source-missing.jpg").delete()
        assertNull(cache.acquire(source, "missing"))
        File(dir, "pending.tmp").writeText("partial")
        File(dir, "orphan").writeText("orphan")
        File(dir, "$source-corrupt.jpg").writeText("invalid image")
        assertFalse(cache.put(source, "failed", cache.generation()) { it.write(jpeg(8)); false })
        assertEquals(setOf("good"), PhotoCache(dir).assets(source))
        assertEquals(listOf("$source-good.jpg"), dir.list().orEmpty().toList())
    }

    @Test fun clearingRejectsQueuedWritesAndAllowsReplenishment() {
        val cache = PhotoCache(temporary.newFolder())
        assertTrue(cache.write("before", 12))
        val before = cache.generation()
        assertTrue(cache.clear())
        assertFalse(cache.put(source, "stale", before) { it.write(jpeg(8)); true })
        assertTrue(cache.assets(source).isEmpty())
        assertTrue(cache.write("after", 12))
    }

    @Test fun failedWriteAtCountLimitKeepsPublishedPhoto() {
        val cache = PhotoCache(temporary.newFolder(), maxPhotos = 1, maxBytes = 100)
        assertTrue(cache.write("retained", 12))
        assertFalse(cache.put(source, "failed", cache.generation()) { it.write(jpeg(8)); false })
        assertEquals(setOf("retained"), cache.assets(source))
    }
}
