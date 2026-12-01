package ca.thedavisons.screensaver.immich

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

class ImmichRepository(
    private val apiClient: ImmichApiClient = ImmichApiClient()
) {

    suspend fun testConnection(context: Context): ImmichPingResult {
        val config = ImmichSettingsStore.loadAuthConfig(context)
            ?: return ImmichPingResult(false, "Immich settings are not configured")
        return apiClient.pingWithDetails(config)
    }

    suspend fun isConfiguredAndReachable(context: Context): Boolean {
        val config = ImmichSettingsStore.loadAuthConfig(context) ?: return false
        return apiClient.ping(config)
    }

    suspend fun fetchAlbums(context: Context): List<ImmichAlbum> {
        val config = ImmichSettingsStore.loadAuthConfig(context) ?: return emptyList()
        return apiClient.getAlbums(config)
    }

    suspend fun fetchAlbumsDetailed(context: Context): ImmichAlbumsResult {
        val config = ImmichSettingsStore.loadAuthConfig(context)
            ?: return ImmichAlbumsResult(emptyList(), "Immich settings are not configured")
        return apiClient.getAlbumsWithDetails(config)
    }

    suspend fun fetchSlideshowUrls(
        context: Context,
        albumId: String,
        page: Int,
        pageSize: Int,
        useShuffle: Boolean
    ): List<String> = withContext(Dispatchers.IO) {
        val config = ImmichSettingsStore.loadAuthConfig(context) ?: return@withContext emptyList()
        val assetPage = apiClient.getAlbumAssetsPage(
            config = config,
            albumId = albumId,
            page = page,
            size = pageSize
        )

        val images = assetPage.items
            .filter { it.type.equals("IMAGE", ignoreCase = true) }
            .map { apiClient.buildOriginalUrl(config, it.id) }

        if (!useShuffle || images.size < 2) {
            return@withContext images
        }

        images.shuffled(Random(System.currentTimeMillis()))
    }

    internal suspend fun cached(context: Context, config: DiscoveryConfig): Triple<List<String>, List<String>, Long>? = withContext(Dispatchers.IO) {
        val auth = config.auth ?: return@withContext null
        InventoryDatabase(context.applicationContext).use { db ->
            db.read(config)?.let { snapshot -> Triple(snapshot.ids, snapshot.ids.map { apiClient.buildOriginalUrl(auth, it) }, snapshot.savedAt) }
        }
    }

    internal suspend fun discoverSelectedAlbums(
        config: DiscoveryConfig,
        shufflePreview: Boolean = config.shuffle,
        context: Context? = null
    ): Triple<DiscoveryResult, List<String>, Long> =
        withContext(Dispatchers.IO) {
            inventoryRefresh.withLock {
                discoverAndSave(config, shufflePreview, context)
            }
        }

    private suspend fun discoverAndSave(config: DiscoveryConfig, shufflePreview: Boolean,
        context: Context?): Triple<DiscoveryResult, List<String>, Long> {
        val auth = config.auth ?: throw DiscoveryFailure("not_configured")
        val discovery = if (config.source != PhotoSource.ALBUMS) {
            MetadataDiscovery { path, body -> apiClient.requestDiscovery(auth, path, body) }.discover(config.source)
        } else {
            AlbumDiscovery(
                request = { path, body -> apiClient.requestDiscovery(auth, path, body) },
                log = { Log.i(DISCOVERY_TAG, it) }
            ).discover(config.albums)
        }
        val savedAt = context?.let {
            InventoryDatabase(it.applicationContext).use { db -> db.replace(config, discovery.ids) }
        } ?: System.currentTimeMillis()
        val urls = discovery.ids.map { apiClient.buildOriginalUrl(auth, it) }
        val ordered = if (shufflePreview && urls.size > 1) urls.shuffled(Random(System.currentTimeMillis())) else urls
        return Triple(discovery, ordered, savedAt)
    }

    private companion object {
        val inventoryRefresh = Mutex()
    }
}
