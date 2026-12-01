package ca.thedavisons.screensaver.immich

import android.content.Context
import android.util.Log
import ca.thedavisons.screensaver.ServerContactHistory
import ca.thedavisons.screensaver.shuffleScope
import kotlinx.coroutines.NonCancellable
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

class ImmichRepository(
    private val apiClient: ImmichApiClient = ImmichApiClient()
) {

    suspend fun testConnection(context: Context): ImmichPingResult {
        val source = ImmichSettingsStore.discoveryConfig(context)
        val auth = source.auth ?: return ImmichPingResult(false, "Immich settings are not configured")
        val result = apiClient.pingWithDetails(auth)
        if (result.success) recordSetupContact(context, source, result.resolvedServerUrl)
        return result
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
        val source = ImmichSettingsStore.discoveryConfig(context)
        val auth = source.auth ?: return ImmichAlbumsResult(emptyList(), "Immich settings are not configured")
        val result = apiClient.getAlbumsWithDetails(auth)
        result.resolvedServerUrl?.let { recordSetupContact(context, source, it) }
        return result
    }

    private suspend fun recordSetupContact(context: Context, source: DiscoveryConfig, resolvedUrl: String?) {
        val auth = source.auth ?: return
        val resolved = source.copy(auth = auth.copy(serverUrl = resolvedUrl ?: auth.serverUrl))
        resolved.shuffleScope()?.let { ServerContactHistory.record(context, it, System.currentTimeMillis()) }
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
        var lastContact: Long? = null
        suspend fun request(path: List<String>, body: JSONObject?): JSONObject {
            val response = apiClient.requestDiscovery(auth, path, body)
            if (path.firstOrNull() != "server") lastContact = System.currentTimeMillis()
            return response
        }
        val discovery = try {
            if (config.source != PhotoSource.ALBUMS) {
                MetadataDiscovery(::request).discover(config.source)
            } else {
                AlbumDiscovery(request = ::request, log = { Log.i(DISCOVERY_TAG, it) }).discover(config.albums)
            }
        } finally {
            val scope = config.shuffleScope()
            val contactAt = lastContact
            if (context != null && scope != null && contactAt != null) {
                // Publish once per discovery, including a successful page before a later failure.
                withContext(NonCancellable) { ServerContactHistory.record(context, scope, contactAt) }
            }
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
