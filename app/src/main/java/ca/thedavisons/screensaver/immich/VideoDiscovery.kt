package ca.thedavisons.screensaver.immich

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject

internal data class VideoScope(val auth: ImmichAuthConfig, val albums: Set<String>?, val peopleOnly: Boolean = false)
/** Separate inventory. No photo database or shuffle writes. */
internal data class VideoInventory(val durations: Map<String, Long?>, val mp4: Set<String>)

internal class VideoDiscovery(private val request: suspend (ImmichAuthConfig,List<String>,JSONObject?) -> JSONObject = ImmichApiClient()::requestDiscovery) {
    suspend fun load(scope: VideoScope): VideoInventory {
        require(!scope.peopleOnly || scope.albums == null) { "People scope must not use unrestricted album discovery" }
        val durations = linkedMapOf<String, Long?>()
        val companions = hashSetOf<String>()
        val mp4 = hashSetOf<String>()
        fun rows(items: JSONArray) {
            for (i in 0 until items.length()) {
                val row=items.getJSONObject(i)
                row.optString("livePhotoVideoId","").takeIf { it.isNotBlank() && it!="null" }?.let { companions.add(it) }
                if (row.optString("type")!="VIDEO" || row.optBoolean("isOffline") || row.optBoolean("isTrashed") || row.optBoolean("isArchived") ||
                    row.optBoolean("isHidden") || (row.has("trashedAt") && !row.isNull("trashedAt")) ||
                    (row.has("visibility") && row.optString("visibility")!="timeline")) continue
                // Missing visibility is not sufficient evidence that this is a standalone timeline video.
                if (!row.has("visibility")) continue
                val id=row.getString("id")
                if (id.isBlank()) throw DiscoveryFailure("invalid_video_id")
                // Immich 3.4.2 supplies original duration as nullable milliseconds.
                val duration = (row.opt("duration") as? Number)?.toLong()?.takeIf { it > 0L }
                if (duration != null || id !in durations) durations[id] = duration
                if (row.optString("originalMimeType") == "video/mp4") mp4.add(id)
            }
        }
        if (scope.albums==null) {
            var cursor: String?=null; val cursors=hashSetOf<String>(); var pages=0
            do {
                currentCoroutineContext().ensureActive()
                if (++pages>1000) throw DiscoveryFailure("video_page_limit")
                val filter=JSONObject().put("type",JSONObject().put("eq","VIDEO"))
                    .put("isOffline",JSONObject().put("eq",false)).put("trashedAt",JSONObject().put("eq",JSONObject.NULL))
                    .put("visibility",JSONObject().put("eq","timeline"))
                if (scope.peopleOnly) filter.put("hasPeople",JSONObject().put("eq",true))
                val body=JSONObject().put("size",1000).put("withExif",false).put("withPeople",false).put("filter",filter)
                cursor?.let { body.put("cursor",it) }
                val assets=request(scope.auth,listOf("search","metadata"),body).getJSONObject("assets")
                rows(assets.getJSONArray("items"))
                if (!assets.has("nextCursor")) throw DiscoveryFailure("video_missing_cursor")
                cursor=if(assets.isNull("nextCursor")) null else assets.getString("nextCursor")
                if(cursor!=null && (cursor.isBlank() || !cursors.add(cursor))) throw DiscoveryFailure("video_repeated_cursor")
            } while(cursor!=null)
        } else for (album in scope.albums) {
            currentCoroutineContext().ensureActive()
            val detail=request(scope.auth,listOf("albums",album),null)
            if(detail.has("assets")) rows(detail.getJSONArray("assets"))
            else {
                var page=1
                while(true) {
                    currentCoroutineContext().ensureActive()
                    if(page>1000) throw DiscoveryFailure("video_page_limit")
                    val body=JSONObject().put("albumIds",JSONArray().put(album)).put("page",page).put("size",500).put("withStacked",true)
                    val assets=request(scope.auth,listOf("search","metadata"),body).getJSONObject("assets")
                    rows(assets.getJSONArray("items"))
                    if(!assets.has("nextPage")) throw DiscoveryFailure("video_missing_page")
                    if(assets.isNull("nextPage")) break
                    if(assets.optString("nextPage").toIntOrNull()!=page+1) throw DiscoveryFailure("video_invalid_page")
                    page++
                }
            }
        }
        return VideoInventory(durations.filterKeys { it !in companions }, mp4 - companions)
    }
}
