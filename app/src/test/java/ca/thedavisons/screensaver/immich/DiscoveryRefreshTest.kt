package ca.thedavisons.screensaver.immich

import org.junit.Assert.*
import org.junit.Test

class DiscoveryRefreshTest {
    private val config = DiscoveryConfig(ImmichAuthConfig("https://example.invalid", "key"), listOf("a", "b"), true)
    private val refresh = DiscoveryRefresh().apply { updateConfig(config) }

    @Test fun manualSnapshotIsComparedAgainstTheCommittedTimestamp() {
        assertTrue(refresh.success(refresh.begin(config, 1)!!, listOf("background"), 10))
        assertTrue(refresh.restoreNewer(config, listOf("manual"), 15))
        assertFalse(refresh.restoreNewer(config, listOf("obsolete"), 12))
        assertEquals(listOf("manual"), refresh.urls)
        assertEquals(15L, refresh.lastSuccess)
    }

    @Test fun completeSuccessReplacesCollectionAndEmptySuccessUsesFallbackPool() {
        assertTrue(refresh.success(refresh.begin(config, 1)!!, listOf("old"), 2))
        val replacement = refresh.begin(config, 3)!!
        assertEquals(listOf("old"), refresh.urls)
        assertNull(refresh.begin(config, 4))
        assertTrue(refresh.success(replacement, listOf("replacement"), 5))
        assertEquals(listOf("replacement"), refresh.urls)
        assertTrue(refresh.success(refresh.begin(config, 6)!!, emptyList(), 7))
        assertTrue(refresh.urls.isEmpty())
        assertEquals(3, refresh.successes)
        assertEquals(7L, refresh.lastSuccess)
    }

    @Test fun failedOrIncompleteRefreshKeepsLastGoodAndRecovers() {
        assertTrue(refresh.fail(refresh.begin(config, 1)!!, "timeout"))
        assertTrue(refresh.urls.isEmpty())
        assertNull(refresh.lastSuccess)
        assertTrue(refresh.success(refresh.begin(config, 2)!!, listOf("old"), 3))
        assertTrue(refresh.fail(refresh.begin(config, 4)!!, "timeout albumSlot=2 mode=metadata_search"))
        assertEquals(listOf("old"), refresh.urls)
        assertEquals(3L, refresh.lastSuccess)
        assertEquals(2, refresh.failures)
        assertEquals(1, refresh.incomplete)
        assertTrue(refresh.lastFailure!!.contains("albumSlot=2"))
        assertTrue(refresh.success(refresh.begin(config, 5)!!, listOf("recovered"), 6))
        assertNull(refresh.lastFailure)
        assertEquals(listOf("recovered"), refresh.urls)
    }

    @Test fun configurationChangesInvalidateCollectionsAndRejectObsoleteCompletions() {
        refresh.success(refresh.begin(config, 1)!!, listOf("old"), 2)
        val obsolete = refresh.begin(config, 3)!!
        assertFalse(refresh.updateConfig(config.copy(albums = config.albums.reversed(), shuffle = false)))
        val next = config.copy(auth = config.auth!!.copy(apiKey = "new"))
        assertTrue(refresh.updateConfig(next))
        assertTrue(refresh.urls.isEmpty())
        assertNull(refresh.lastSuccess)
        assertNull(refresh.begin(config, 4))
        val current = refresh.begin(next, 5)!!
        assertTrue(refresh.success(current, listOf("new"), 6))
        assertFalse(refresh.success(obsolete, listOf("stale"), 7))
        assertFalse(refresh.fail(obsolete, "timeout"))
        assertEquals(listOf("new"), refresh.urls)
        assertTrue(refresh.updateConfig(next.copy(albums = listOf("a"))))
        assertTrue(refresh.urls.isEmpty())
    }
}
