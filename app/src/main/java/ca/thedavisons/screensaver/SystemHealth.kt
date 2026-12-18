package ca.thedavisons.screensaver

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import ca.thedavisons.screensaver.immich.ImmichSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal enum class HealthState(val label: String, val tint: Int) {
    HEALTHY("Healthy", 0xff5bd6a0.toInt()), DEGRADED("Degraded", 0xfff3bb62.toInt()),
    OFFLINE("Offline", 0xffff7474.toInt()), UNKNOWN("Unknown", 0xffa9bed4.toInt()),
    STALE("Stale", 0xfff3bb62.toInt()), UNCONFIGURED("Not configured", 0xffa9bed4.toInt()),
    NOT_MONITORED("Not monitored", 0xffa9bed4.toInt());

    companion object {
        fun parse(code: String) = entries.firstOrNull { it.name.equals(code, true) } ?: UNKNOWN
    }
}

internal data class HealthReading(val state: HealthState, val detail: String, val observedAt: Long? = null,
                                  val fields: Map<String,String> = emptyMap())

internal class HealthHistory {
    var reading = HealthReading(HealthState.UNKNOWN, "Refresh to check.")
        private set
    var lastChecked: Long? = null
        private set
    var lastSuccess: Long? = null
        private set
    var lastError: String? = null
        private set

    fun update(value: HealthReading, now: Long) {
        reading = value
        if (value.state != HealthState.NOT_MONITORED && value.state != HealthState.UNCONFIGURED) lastChecked = now
        if (value.state == HealthState.HEALTHY) lastSuccess = maxOf(lastSuccess ?: 0L, value.observedAt ?: now)
        else if (value.state in listOf(HealthState.OFFLINE, HealthState.DEGRADED)) lastError = value.detail
    }

    fun state(now: Long): HealthState {
        val measured = when (reading.state) {
            HealthState.HEALTHY, HealthState.DEGRADED, HealthState.OFFLINE -> true
            else -> false
        }
        return if (measured && now - (reading.observedAt ?: lastChecked ?: now) > 150_000L) {
            HealthState.STALE
        } else reading.state
    }
}

internal val healthInventory = linkedMapOf(
    "tv" to "▣  ScreenSaver TV", "vpn" to "⛨  Configured VPN route", "prep" to "▷  Video preparation",
    "tv_immich" to "▧  TV to Immich", "upstream" to "⇄  Preparation to Immich",
    "host" to "▤  Raspberry Pi / host", "storage_mount" to "▰  Storage mount", "media_read" to "▧  Host media read",
    "docker" to "▤  Docker", "immich_server" to "▧  Immich server container",
    "immich_machine_learning" to "◈  Immich machine learning", "immich_redis" to "▤  Redis",
    "immich_postgres" to "▤  PostgreSQL", "nginx" to "◇  Nginx / proxy", "spotify" to "♫  Spotify"
)
private val collectorRows = healthInventory.keys.filter { it !in setOf("tv","vpn","prep","tv_immich","upstream","spotify") }
private val healthHttp = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
    .retryOnConnectionFailure(false)
    .connectTimeout(2,TimeUnit.SECONDS).readTimeout(2,TimeUnit.SECONDS).callTimeout(4,TimeUnit.SECONDS).build()

internal fun tvHealth() = HealthReading(HealthState.HEALTHY,
    "${Build.MODEL} • Android ${Build.VERSION.RELEASE} • ScreenSaver ${BuildConfig.VERSION_NAME}")

@Suppress("DEPRECATION")
internal fun healthAddresses(context: Context, vpn: Boolean): String? {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
    val links = if (vpn) listOfNotNull(manager.activeNetwork) else manager.allNetworks.toList()
    return links.flatMap { network ->
        val caps = manager.getNetworkCapabilities(network) ?: return@flatMap emptyList()
        val expected = if (vpn) caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        else !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) || caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
        if (expected) manager.getLinkProperties(network)?.linkAddresses.orEmpty().map { it.address } else emptyList()
    }.filterNot { it.isLinkLocalAddress || it.isLoopbackAddress }.mapNotNull { it.hostAddress }
        .distinct().take(3).joinToString(", ").ifBlank { null }
}

@Suppress("DEPRECATION")
internal fun wireGuardVersion(context: Context): String? = try {
    context.packageManager.getPackageInfo(WIREGUARD_PACKAGE,0).versionName
} catch (_: android.content.pm.PackageManager.NameNotFoundException) {
    null
}

internal fun configuredImmichEndpoint(context: Context) =
    ImmichSettingsStore.discoveryConfig(context).auth?.serverUrl?.toHttpUrlOrNull()?.takeIf {
        it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
    }

internal fun spotifyResponse(code: Int, authenticatedRequest: Boolean): HealthReading = when {
    authenticatedRequest && (code == 200 || code == 204) ->
        HealthReading(HealthState.HEALTHY,"Spotify accepted the current authorization. Playback remains independent.")
    code == 401 && !authenticatedRequest ->
        HealthReading(HealthState.UNKNOWN,"Spotify is reachable. Open Background Music to verify authorization.")
    code == 401 || code == 403 ->
        HealthReading(HealthState.DEGRADED,"Spotify is reachable but rejected the request. Check Background Music.")
    code == 429 ->
        HealthReading(HealthState.DEGRADED,"Spotify rate-limited this check. Try again later.")
    else -> HealthReading(HealthState.DEGRADED,"Spotify replied with HTTP $code.")
}

internal suspend fun spotifyHealth(context: Context): HealthReading = withContext(Dispatchers.IO) {
    if (!SpotifyAudio.connected(context)) {
        return@withContext HealthReading(HealthState.UNCONFIGURED,"Pair Spotify in Background Music. Photos and videos are independent.")
    }
    val now = System.currentTimeMillis()
    val evidence = SpotifyAudio.healthEvidence(context).values.filter { it.recent(now) }
    val latest = evidence.maxByOrNull { it.at }
    if (latest?.issue == SpotifyIssue.AUTH) {
        return@withContext HealthReading(HealthState.DEGRADED,"Spotify replied but authorization was rejected.",latest.at)
    }
    evidence.filter { it.authenticated }.maxByOrNull { it.at }?.let {
        return@withContext HealthReading(HealthState.HEALTHY,
            "Spotify accepted authorization on the last successful playback or control request.",it.at)
    }
    if (SpotifyAudio.waitingForRateLimit()) {
        return@withContext HealthReading(HealthState.DEGRADED,"Spotify rate limit is active. Try again later.")
    }
    val account = SpotifyAudio.savedAccount(context)?.id
    val token = SpotifyAudio.cachedAccessForHealth()
    val request = Request.Builder().url("https://api.spotify.com/v1/me/player")
    token?.let { request.header("Authorization","Bearer $it") }
    try {
        healthHttp.newCall(request.build()).execute().use {
            if (SpotifyAudio.savedAccount(context)?.id != account)
                HealthReading(HealthState.UNKNOWN,"The Spotify account changed during this check. Refresh again.")
            else spotifyResponse(it.code,token != null)
        }
    } catch (_: javax.net.ssl.SSLException) {
        HealthReading(HealthState.DEGRADED,"Spotify HTTPS verification failed.")
    } catch (_: java.io.InterruptedIOException) {
        HealthReading(HealthState.UNKNOWN,"Spotify did not respond before the check timed out.")
    } catch (_: java.io.IOException) {
        HealthReading(HealthState.OFFLINE,"TV could not reach Spotify.")
    }
}

internal suspend fun immichHealth(context: Context): HealthReading = withContext(Dispatchers.IO) {
    val base = configuredImmichEndpoint(context)
        ?: return@withContext HealthReading(HealthState.UNCONFIGURED,"Set up Immich in Settings.")
    try {
        val root = base.newBuilder()
        if (base.encodedPath.endsWith("/")) root.removePathSegment(base.pathSize-1)
        healthHttp.newCall(Request.Builder().url(root.addPathSegments("api/server/version").build()).build()).execute().use { response ->
            if (!response.isSuccessful) HealthReading(HealthState.DEGRADED,"Immich replied with HTTP ${response.code}. Check its address and service.")
            else {
                val source = response.body?.source() ?: error("missing body")
                val buffer = okio.Buffer()
                var total = 0L
                while (total < 2049L) {
                    val count = source.read(buffer,2049L-total)
                    if (count < 0) break
                    total += count
                }
                val fields = if (total <= 2048) JSONObject(buffer.readUtf8()) else JSONObject()
                val version = listOf("major","minor","patch").map { fields.optInt(it,-1) }
                if (version.any { it < 0 }) HealthReading(HealthState.DEGRADED,"Immich returned an unexpected version response.")
                else HealthReading(HealthState.HEALTHY,"Immich ${version.joinToString(".")} replied. This check measures reachability.")
            }
        }
    } catch (_: javax.net.ssl.SSLException) {
        HealthReading(HealthState.DEGRADED,"Immich HTTPS certificate verification failed.")
    } catch (_: java.io.IOException) {
        HealthReading(HealthState.OFFLINE,"TV could not reach its configured Immich endpoint.")
    } catch (_: Exception) { HealthReading(HealthState.UNKNOWN,"Immich version response could not be verified.") }
}

internal fun preparationReadings(configured: Boolean, https: Boolean, payload: JSONObject?, failure: String?): Map<String, HealthReading> {
    val rows = linkedMapOf<String,HealthReading>()
    val service = payload?.optJSONObject("service")
    val code = failure ?: "service_unavailable"
    val version = payload?.optString("version").orEmpty().takeIf { it.matches(Regex("[0-9A-Za-z._-]{1,40}")) }.orEmpty()
    rows["prep"] = when {
        !configured -> HealthReading(HealthState.UNCONFIGURED,"Set up the preparation endpoint and access key.")
        service != null -> HealthReading(HealthState.parse(service.optString("state")),"Authenticated preparation service replied.",
            fields=buildMap {
                if (version.isNotBlank()) put("Service version",version)
                service.optString("architecture").takeIf { it.matches(Regex("[A-Za-z0-9_]{1,20}")) }?.let { put("Runtime architecture",it) }
                for ((key,label) in listOf("fixture_count" to "Fixture inventory","cached_clips" to "Ready temporary clips")) {
                    service.optInt(key,-1).takeIf { it in 0..100_000 }?.let { put(label,it.toString()) }
                }
            })
        else -> HealthReading(if (code == "service_unavailable") HealthState.OFFLINE else HealthState.DEGRADED,preparationMessage(code))
    }
    rows["vpn"] = when {
        service != null && !https -> HealthReading(HealthState.HEALTHY,"Preparation used a bound VPN socket. The owner trusts the configured VPN; provider identity is not checked.")
        service != null -> HealthReading(HealthState.UNKNOWN,"Verified HTTPS. The VPN route was not measured.")
        code == "vpn_unavailable" -> HealthReading(HealthState.OFFLINE,preparationMessage(code))
        else -> HealthReading(HealthState.UNKNOWN,if (code.startsWith("vpn")) preparationMessage(code) else "VPN route health is unverified.")
    }
    val upstream = payload?.optJSONObject("upstream")
    rows["upstream"] = HealthReading(HealthState.parse(upstream?.optString("state").orEmpty()),when (upstream?.optString("reason")) {
        "authenticated" -> "Preparation service authenticated to its configured Immich origin."
        "upstream_unreachable" -> "Preparation service could not reach its Immich origin. The TV route is independent."
        "upstream_auth" -> "Immich rejected the scoped key. Check permissions."
        "upstream_response" -> "Immich replied with an unexpected status. Check its scoped API access."
        "check_busy" -> "Another upstream check was active. Try Refresh again."
        else -> "Upstream availability is unknown."
    })
    val probe = payload?.optJSONObject("host")
    val expired = probe?.optString("state") == "stale"
    val sampleTime = probe?.optLong("observed_at")?.takeIf { it > 0 && it < 10_000_000_000L }?.times(1000L)
    val metrics = probe?.optJSONObject("resources")
    val inventory = probe?.optJSONObject("inventory")
    val hasSample = sampleTime != null
    val resources = listOf("uptime_s" to "Uptime (s)","temperature_c" to "Temperature (°C)","cpu_pct" to "CPU (%)",
        "ram_available_mib" to "Available RAM (MiB)","ram_total_mib" to "Total RAM (MiB)","disk_free_mib" to "Free disk (MiB)")
    collectorRows.forEach { id ->
        val row = probe?.optJSONObject("components")?.optJSONObject(id)
        val actual = when {
            row != null -> HealthState.parse(row.optString("state"))
            id.startsWith("immich_") && hasSample -> HealthState.NOT_MONITORED
            else -> HealthState.UNKNOWN
        }
        val reason = when (row?.optString("reason")) {
            "mount_missing" -> "The expected mount was absent in the collector context."
            "identity_mismatch" -> "A different source is mounted at the configured location."
            "automount_idle" -> "The automount exists. The expected filesystem was not mounted during this check."
            "mount_ambiguous" -> "Multiple mounts share the path and the effective source could not be identified."
            "no_sentinel" -> "No read-only media sample is configured for the collector."
            "invalid_sentinel" -> "The sample must be a relative path within the verified mount."
            "unit_not_installed" -> "The collector did not find this system service."
            "readable" -> "The configured sample was readable in the collector context."
            "unreadable" -> "The sample could not be opened in the collector context."
            "mount_unverified" -> "Verify mount identity before using this read check."
            "active" -> "The host reported an active service."
            "inactive" -> "The host reported an inactive service."
            "measured" -> "Observed in the host collector."
            "not_configured" -> "The host check has no configured observation for this item."
            else -> if (actual == HealthState.NOT_MONITORED)
                "No authorized per-container probe is configured. Immich access is measured separately."
            else if (!hasSample) "No current host snapshot was available. Refresh and check the collector."
            else "The host collector has no observation for this component."
        }
        val componentVersion = row?.optString("version").orEmpty().takeIf { it.matches(Regex("[0-9A-Za-z ._+()-]{1,56}")) }.orEmpty()
        val fields = buildMap {
            if (componentVersion.isNotBlank()) put("Version",componentVersion)
            if (id == "host") {
                val host = inventory?.optJSONObject("host")
                for ((key,label) in listOf("model" to "Model","os" to "Operating system","configured_lan" to "Configured LAN address")) {
                    host?.optString(key)?.takeIf { it.isNotBlank() && it.length < 128 }?.let { put(label,it) }
                }
                probe?.optString("collector_version")?.takeIf { it.matches(Regex("[0-9A-Za-z._-]{1,40}")) }?.let { put("Collector version",it) }
                resources.forEach { (key,label) -> put(label,metrics.healthNumber(key)) }
            }
            if (id == "storage_mount") {
                val storage = inventory?.optJSONObject("storage")
                for ((key,label) in listOf("device" to "Configured device label","observed_share" to "Observed share",
                    "mount_location" to "Configured mount location","library_location" to "Configured library location")) {
                    storage?.optString(key)?.takeIf { it.isNotBlank() && it.length < 128 }?.let { put(label,it) }
                }
                row?.optString("mount_type")?.takeIf { it.matches(Regex("[a-z0-9_-]{1,20}")) }?.let { put("Observed filesystem",it) }
                put("Capacity (MiB)",metrics.healthNumber("storage_total_mib"))
                put("Free space (MiB)",metrics.healthNumber("storage_free_mib"))
            }
        }
        val detail = buildString {
            if (expired) append("Stale observation. ")
            append(reason)
        }
        rows[id] = HealthReading(if (expired && row != null && actual != HealthState.NOT_MONITORED) HealthState.STALE else actual,detail,sampleTime,fields)
    }
    return rows
}

private fun JSONObject?.healthNumber(key: String): String =
    this?.optDouble(key)?.takeIf { it.isFinite() && it >= 0 }?.toString() ?: "Not measured"
