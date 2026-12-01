package ca.thedavisons.screensaver

import ca.thedavisons.screensaver.immich.DiscoveryConfig
import ca.thedavisons.screensaver.immich.ImmichAuthConfig
import ca.thedavisons.screensaver.immich.PhotoSource
import coil.decode.DataSource
import org.junit.Assert.*
import org.junit.Test

class ServerContactHistoryTest {
    @Test fun onlyNetworkPhotoLoadsQualifyAsNewContact() {
        assertEquals(100L, ServerContactHistory.photoContactTime(DataSource.NETWORK, 100L))
        assertNull(ServerContactHistory.photoContactTime(DataSource.DISK, 200L))
        assertNull(ServerContactHistory.photoContactTime(DataSource.MEMORY, 300L))
        assertNull(ServerContactHistory.photoContactTime(DataSource.MEMORY_CACHE, 400L))
    }

    @Test fun contactKeysAreOpaqueAndIsolateSourceServerAndCredential() {
        val auth = ImmichAuthConfig("https://one.invalid", "synthetic-key")
        val config = DiscoveryConfig(auth, emptyList(), true, PhotoSource.ALL)
        val variants = listOf(config, config.copy(source = PhotoSource.PEOPLE),
            config.copy(auth = auth.copy(apiKey = "other-synthetic-key")),
            config.copy(auth = auth.copy(serverUrl = "https://two.invalid")))
        val keys = variants.map { checkNotNull(it.shuffleScope()) }
        assertEquals(variants.size, keys.toSet().size)
        assertTrue(keys.all { it.matches(Regex("[a-f0-9]{64}")) })
        assertTrue(keys.none { it.contains(auth.apiKey) || it.contains(auth.serverUrl) })
    }
}
