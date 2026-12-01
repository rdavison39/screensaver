package ca.thedavisons.screensaver.immich

import org.json.JSONObject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class MetadataDiscovery(private val request: suspend (List<String>, JSONObject?) -> JSONObject) {
    suspend fun discover(source: PhotoSource): DiscoveryResult {
        require(source != PhotoSource.ALBUMS)
        val ids = linkedSetOf<String>()
        val cursors = hashSetOf<String>()
        var cursor: String? = null
        var refs = 0
        var pages = 0
        do {
            currentCoroutineContext().ensureActive()
            if (++pages > 1000) throw DiscoveryFailure("page_limit")
            val filter = JSONObject().put("type", JSONObject().put("eq", "IMAGE"))
                .put("isOffline", JSONObject().put("eq", false))
                .put("trashedAt", JSONObject().put("eq", JSONObject.NULL))
                .put("visibility", JSONObject().put("eq", "timeline"))
            if (source == PhotoSource.PEOPLE) filter.put("hasPeople", JSONObject().put("eq", true))
            val body = JSONObject().put("size", 1000).put("withExif", false).put("withPeople", false).put("filter", filter)
            cursor?.let { body.put("cursor", it) }
            val assets = request(listOf("search", "metadata"), body).getJSONObject("assets")
            val items = assets.getJSONArray("items")
            if (!assets.has("nextCursor")) throw DiscoveryFailure("missing_cursor")
            for (i in 0 until items.length()) {
                val row = items.getJSONObject(i)
                val id = row.getString("id")
                if (id.isBlank() || row.getString("type") != "IMAGE") throw DiscoveryFailure("invalid_asset")
                if (row.optBoolean("isOffline") || row.optBoolean("isTrashed") ||
                    (row.has("visibility") && row.optString("visibility") != "timeline")) throw DiscoveryFailure("ineligible_asset")
                refs++
                ids.add(id)
            }
            cursor = if (assets.isNull("nextCursor")) null else assets.getString("nextCursor")
            if (cursor != null && (cursor.isBlank() || !cursors.add(cursor))) throw DiscoveryFailure("repeated_cursor")
        } while (cursor != null)
        return DiscoveryResult(ids.toList(), 0, refs, ids.size, refs, 0, 0, source.name, null)
    }
}
