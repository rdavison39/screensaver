package ca.thedavisons.screensaver

import android.content.Context
import android.os.Build
import ca.thedavisons.screensaver.immich.DiscoveryConfig
import ca.thedavisons.screensaver.immich.InventoryDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

internal object DiagnosticReport {
    data class Snapshot(val inventory: String, val details: String)

    suspend fun create(context: Context, config: DiscoveryConfig,
        photoCache: PhotoCache? = null): Snapshot = withContext(Dispatchers.IO) {
        val scope = config.shuffleScope().orEmpty()
        val saved = InventoryDatabase(context).use { it.read(config) }
        val eligible = saved?.ids?.toHashSet().orEmpty()
        val cache = (photoCache ?: PhotoStorage.cache(context)).stats(scope, eligible)
        val state = PlaybackDiagnostics.read(scope)
        val lastContact = ServerContactHistory.read(context, scope) ?: saved?.savedAt
        val shuffle = if (config.shuffle && !config.smart && scope.isNotEmpty() && saved != null)
            ShuffleDatabase(context).use { it.progress(scope).read() } else null
        val displayed = shuffle?.used?.count { it in eligible }

        val inventory = inventoryLabel(state.loading, saved?.ids?.size)
        val details = buildString {
            appendLine("ScreenSaver ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE} • ${Build.MODEL}")
            appendLine("Photo source: ${config.source.label}")
            appendLine("Background music: ${if (SpotifyAudio.enabled(context)) "Enabled" else "Off"}")
            appendLine("Spotify authorization stored: ${if (SpotifyAudio.connected(context)) "Yes" else "No"}")
            appendLine("Spotify playlist selected: ${if (SpotifyAudio.selected(context) != null) "Yes" else "No"}")
            appendLine("Spotify account (last verified): ${SpotifyAudio.savedAccount(context)?.name ?: "Unknown"}")
            appendLine("Spotify playlist discovery: ${SpotifyAudio.lastPlaylistDiscovery}")
            appendLine("Spotify device discovery: ${SpotifyAudio.lastDeviceDiscovery}")
            appendLine("Spotify playback monitor: ${SpotifyAudio.lastMonitor}")
            appendLine("Spotify last operation: ${SpotifyAudio.lastStatus}")
            appendLine("Eligible photographs: $inventory")
            appendLine("Stored photographs: ${cache.count} of ${PhotoCache.MAX_PHOTOS}")
            appendLine("Stored photographs eligible for this source: ${cache.eligible}")
            appendLine("Cache storage: ${cache.bytes} of ${PhotoCache.MAX_BYTES} bytes")
            appendLine("Cache replenishment: ${state.replenishment}")
            appendLine("Cache hits this process: ${state.hits} • misses: ${state.misses}")
            appendLine("Immich connection: ${state.connection}")
            appendLine("Last successful server communication: ${date(lastContact)}")
            appendLine("Last successful inventory refresh: ${date(saved?.savedAt)}")
            appendLine("Inventory refresh interval: ${config.refreshMinutes} minutes")
            appendLine("Last refresh: ${state.refreshResult}" + (state.refreshDuration?.let { " ($it ms)" } ?: ""))
            appendLine("Refresh successes this process: ${state.refreshSuccess} • failures: ${state.refreshFailure}")
            if (state.refreshResult == "Failed") {
                appendLine(if (saved == null) "Retained inventory: unavailable" else "Retained inventory: ${saved.ids.size} eligible photographs")
            }
            appendLine("Recent failure: ${state.failure ?: state.recentFailure ?: "Unavailable"}")
            appendLine("Offline playback: ${if (state.offline) "Yes" else "No"}")
            appendLine("Offline repeat: ${if (state.repeating) "Yes" else "No"}")
            if (config.smart && scope.isNotEmpty()) {
                SmartPlaybackWriter.flush()
                SmartStore(context).use { store ->
                    appendLine(store.diagnostics(scope, eligible))
                    store.cycleDetails(scope,eligible).forEach { (label,value) -> appendLine("$label: $value") }
                }
            } else if (shuffle != null && displayed != null) {
                appendLine("Shuffle cycle: ${shuffle.cycle}")
                appendLine("Shuffle displayed: $displayed of ${eligible.size}")
                appendLine("Shuffle remaining: ${eligible.size - displayed}")
            } else {
                appendLine(if (config.shuffle) "Shuffle progress: unavailable" else "Playback order: fixed")
            }
            if (state.events.isNotEmpty()) appendLine("Recent connection events: ${state.events.joinToString(" → ")}")
            if (state.errors.isNotEmpty()) appendLine("Recent application errors: ${state.errors.joinToString(" / ")}")
            runCatching { MediaDiagnostics.flush() }
            appendLine()
            runCatching {
                appendLine(StartupMusicDiagnostics.exportLines(MediaDiagnostics.startupStore(context).read()).joinToString("\n"))
            }.onFailure { appendLine("Music startup diagnostics unavailable.") }
            appendLine()
            runCatching {
                val videoScope = videoScopeFor(config, VideoSettings.read(context))
                val view = RotationDiagnosticsReader.load(context, config, videoScope)
                appendLine(RotationDiagnostics.exportLines(view.snapshot, view.stats, view.recent, view.capturedAt).joinToString("\n"))
            }.onFailure { appendLine("Rotation diagnostics unavailable.") }
        }.trimEnd()
        Snapshot(inventory, details)
    }

    private fun date(time: Long?): String = time?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "Unavailable"

    fun inventoryLabel(loading: Boolean, count: Int?): String = when {
        loading && count != null -> "$count (refresh in progress)"
        loading -> "Loading"
        count == null -> "Unknown"
        else -> count.toString()
    }
}
