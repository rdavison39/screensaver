package ca.thedavisons.screensaver.immich

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.security.MessageDigest

internal const val DISCOVERY_TAG = "ScreenSaverDiscovery"

internal data class DiscoveryConfig(
    val auth: ImmichAuthConfig?,
    val albums: List<String>,
    val shuffle: Boolean,
    val source: PhotoSource = PhotoSource.ALBUMS,
    val refreshMinutes: Int = 60,
    val smart: Boolean = false
) {
    fun hasSelection() = source != PhotoSource.ALBUMS || albums.isNotEmpty()
    fun sameSource(other: DiscoveryConfig) = auth == other.auth && source == other.source && (source != PhotoSource.ALBUMS || albums.toSet() == other.albums.toSet())
}

internal class DiscoveryFailure(val reason: String) : Exception(reason)

internal data class DiscoveryResult(
    val ids: List<String>,
    val albumCount: Int,
    val references: Int,
    val uniqueAssets: Int,
    val images: Int,
    val videos: Int,
    val unsupported: Int,
    val mode: String,
    val serverVersion: String?
) {
    fun summary(): String =
        "mode=$mode serverVersion=${serverVersion ?: "unavailable"} albums=$albumCount " +
            "refs=$references uniqueAssets=$uniqueAssets images=$images videos=$videos " +
            "unsupported=$unsupported filtered=${videos + unsupported} duplicates=${references - uniqueAssets} eligible=${ids.size}"
}

internal class AlbumDiscovery(
    private val request: suspend (path: List<String>, body: JSONObject?) -> JSONObject,
    private val log: (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun discover(albums: List<String>): DiscoveryResult {
        val version = try {
            val value = request(listOf("server", "version"), null)
            val components = listOf("major", "minor", "patch").map { value.optInt(it, -1) }
            components.takeIf { parts -> parts.all { it >= 0 } }?.joinToString(".")
        } catch (_: DiscoveryFailure) {
            null // Version is informational. Capability is verified by the actual response.
        }
        log("event=server serverVersion=${version ?: "unavailable"}")
        val allIds = HashSet<String>()
        val imageIds = LinkedHashSet<String>()
        val modes = linkedSetOf<String>()
        var images = 0
        var videos = 0
        var unsupported = 0
        for ((index, albumId) in albums.withIndex()) {
            val started = now()
            val albumIds = HashSet<String>()
            val albumImageIds = HashSet<String>()
            var pages = 0
            var refs = 0
            var albumImages = 0
            var reported: Int? = null
            var mode = "unavailable"
            var complete = false
            val label = "albumSlot=${index + 1} albumRef=${fingerprint(albumId).take(12)}"

            suspend fun process(rows: JSONArray, legacy: Boolean): List<String> {
                val pageIds = if (legacy) null else ArrayList<String>(rows.length())
                for (i in 0 until rows.length()) {
                    if (i % 128 == 0) currentCoroutineContext().ensureActive()
                    val row = rows.getJSONObject(i)
                    val id = row.opt("id") as? String
                    if (id.isNullOrBlank()) throw DiscoveryFailure("missing_asset_id")
                    val type = when {
                        legacy && !row.has("type") -> "IMAGE"
                        else -> row.opt("type") as? String ?: throw DiscoveryFailure("missing_asset_type")
                    }
                    pageIds?.add(id)
                    refs++
                    albumIds.add(id)
                    allIds.add(id)
                    when {
                        type.equals("IMAGE", true) -> {
                            images++
                            albumImages++
                            albumImageIds.add(id)
                            imageIds.add(id)
                        }
                        type.equals("VIDEO", true) -> videos++
                        else -> unsupported++
                    }
                }
                return pageIds.orEmpty()
            }

            try {
                val detail = request(listOf("albums", albumId), null)
                reported = detail.optInt("assetCount", -1).takeIf { it >= 0 }
                if (detail.has("assets")) {
                    mode = "legacy_embedded"
                    process(detail.getJSONArray("assets"), legacy = true)
                    pages++
                } else {
                    if (detail.opt("id") != albumId || reported == null) {
                        throw DiscoveryFailure("unsupported_album_response")
                    }
                    mode = "metadata_search"
                    val fingerprints = HashSet<String>()
                    var page = 1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val body = JSONObject().put("albumIds", JSONArray().put(albumId))
                            .put("page", page).put("size", PAGE_SIZE).put("withStacked", true)
                        val assets = request(listOf("search", "metadata"), body).getJSONObject("assets")
                        val rows = assets.getJSONArray("items")
                        if (assets.optInt("count", -1) != rows.length() || rows.length() > PAGE_SIZE) {
                            throw DiscoveryFailure("invalid_page_count")
                        }
                        val pageIds = process(rows, legacy = false)
                        pages++
                        val signature = fingerprint(pageIds.sorted().joinToString("") { "${it.length}:$it" })
                        if (pageIds.isNotEmpty() && !fingerprints.add(signature)) {
                            throw DiscoveryFailure("repeated_page")
                        }
                        if (!assets.has("nextPage")) throw DiscoveryFailure("missing_continuation")
                        if (assets.isNull("nextPage")) break
                        val next = (assets.opt("nextPage") as? String)?.toIntOrNull()
                        if (rows.length() == 0 || next == null || next <= page || next - page != 1) {
                            throw DiscoveryFailure("invalid_continuation")
                        }
                        page = next
                    }
                }
                if (reported != null && albumIds.size < reported) {
                    throw DiscoveryFailure("album_count_mismatch")
                }
                modes.add(mode)
                complete = true
            } catch (error: JSONException) {
                throw DiscoveryFailure("malformed_response albumSlot=${index + 1} mode=$mode")
            } catch (error: DiscoveryFailure) {
                throw DiscoveryFailure("${error.reason} albumSlot=${index + 1} mode=$mode")
            } finally {
                log("event=album $label mode=$mode reported=${reported ?: "unavailable"} pages=$pages " +
                    "refs=$refs images=$albumImages excluded=${refs - albumImages} duplicates=${refs - albumIds.size} eligible=${albumImageIds.size} " +
                    "complete=$complete durationMs=${(now() - started).coerceAtLeast(0)}")
            }
        }
        currentCoroutineContext().ensureActive()
        return DiscoveryResult(imageIds.toList(), albums.size, images + videos + unsupported,
            allIds.size, images, videos, unsupported, modes.joinToString("+"), version)
    }

    private fun fingerprint(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).hex()

    private fun ByteArray.hex(): String = joinToString("") {
        val value = it.toInt() and 255
        "${HEX[value shr 4]}${HEX[value and 15]}"
    }

    private companion object {
        const val PAGE_SIZE = 500
        const val HEX = "0123456789abcdef"
    }
}
