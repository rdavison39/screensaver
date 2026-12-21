package ca.thedavisons.screensaver

import android.content.Context
import android.content.SharedPreferences
import ca.thedavisons.screensaver.immich.VideoScope
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.MessageDigest

private fun videoLibraryIdentity(scope: VideoScope): String {
    val server = scope.auth.serverUrl.trim()
    val canonical = server.toHttpUrlOrNull()?.toString()?.trimEnd('/') ?: server.trimEnd('/')
    return videoRotationDigest(listOf(canonical,scope.auth.apiKey))
}

internal fun videoScopeIdentity(scope: VideoScope) = videoRotationDigest(listOf(
    videoLibraryIdentity(scope),if (scope.peopleOnly) "people" else "standalone",
    if (scope.albums == null) "all" else "albums")+scope.albums.orEmpty().sorted())

/** Library digest reused by read-only diagnostics without activating or mutating rotation state. */
internal fun videoLibraryKey(scope: VideoScope): String = videoLibraryIdentity(scope)

private fun videoRotationDigest(fields: List<String>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fields.forEach {
        val bytes = it.toByteArray()
        digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
        digest.update(bytes)
    }
    val digits = "0123456789abcdef"
    return buildString(64) {
        digest.digest().forEach {
            val value = it.toInt() and 255
            append(digits[value ushr 4]); append(digits[value and 15])
        }
    }
}

/** V1 recorded intended ranges before playback. Keep its data separate from measured V3 evidence. */
internal class VideoSpanStore(private val prefs: SharedPreferences) : VideoHistorySource {
    constructor(context: Context) : this(context.getSharedPreferences("video_rotation_v3", Context.MODE_PRIVATE))
    private var scopeKey: String? = null
    private var libraryKey: String? = null
    private var current = VideoRotation()
    private var quarantine = VideoQuarantine()
    private var deferred = linkedMapOf<String,Long>()
    private var views = linkedMapOf<String,List<SourceSpan>>()
    private val ids = mutableMapOf<String,String>()
    private val valid = Regex("[0-9a-f]{64}")

    fun activate(scope: VideoScope) {
        val library = videoLibraryIdentity(scope)
        val key = videoScopeIdentity(scope)
        if (libraryKey != library) {
            libraryKey = library
            ids.clear()
            views = readViews(library)
            quarantine = VideoQuarantine.decode(prefs.getString("quarantine:$library",null))
            // Migrate old individual records only until the newer service has rechecked them.
            if (prefs.getString("quarantine-capability:$library",null) != "2.10.0-dev1-r6-r7") {
                prefs.getString("incompatible:keys","").orEmpty().split(',').filter(valid::matches).forEach { key ->
                    val expiry = prefs.getLong("incompatible:$key",0L)
                    if (expiry > System.currentTimeMillis()) quarantine.mark(key,expiry-6*60*60_000L)
                }
            }
        }
        if (scopeKey != key) {
            scopeKey = key
            current = readRotation(key)
            deferred = readDeferred(key)
        }
    }

    fun asset(id: String) = ids.getOrPut(id) {
        if (ids.size > MAX_ROTATION_ASSETS*2) ids.clear()
        videoRotationDigest(listOf(requireNotNull(libraryKey),id))
    }

    fun rotation() = current

    /** Read-only helpers for presentation classification and diagnostics; never writes or alters rotation. */
    fun keyFor(id: String): String? = libraryKey?.let { videoRotationDigest(listOf(it, id)) }
    override fun hasSeen(assetId: String): Boolean = keyFor(assetId)?.let { it in current.seen } == true
    override fun hasRecent(assetId: String): Boolean = keyFor(assetId)?.let { it in current.recent } == true
    override fun footageFor(assetId: String): List<SourceSpan> = keyFor(assetId)?.let { views[it] } ?: emptyList()
    override fun rotationCycle(): Int = current.cycle

    fun recheckCompatibility(serviceVersion: String) {
        val library = libraryKey ?: return
        if (serviceVersion != "2.10.0-dev1-r6-r7" ||
            prefs.getString("quarantine-capability:$library",null) == serviceVersion) return
        quarantine = VideoQuarantine()
        prefs.edit().putString("quarantine-capability:$library",serviceVersion)
            .putString("quarantine:$library","[]").apply()
    }

    fun deferredAssets(now: Long): Set<String> = deferred.filterValues { it > now }.keys

    fun markDeferred(id: String, now: Long) {
        val key = asset(id)
        deferred.remove(key)
        deferred[key] = now + 30*60_000L
        while (deferred.size > MAX_ROTATION_ASSETS) deferred.remove(deferred.keys.first())
        saveDeferred(now)
    }

    fun clearDeferred(id: String) {
        if (deferred.remove(asset(id)) != null) saveDeferred(System.currentTimeMillis())
    }

    private fun readDeferred(scope: String): LinkedHashMap<String,Long> {
        val result = linkedMapOf<String,Long>()
        val rows = runCatching { JSONArray(prefs.getString("deferred:$scope",null) ?: "[]") }.getOrNull() ?: return result
        for (i in 0 until minOf(rows.length(),MAX_ROTATION_ASSETS)) {
            val row = rows.optJSONArray(i) ?: continue
            val key = row.optString(0)
            val expiry = row.optLong(1)
            if (valid.matches(key) && expiry > System.currentTimeMillis() && expiry-System.currentTimeMillis() <= 30*60_000L)
                result[key] = expiry
        }
        return result
    }

    private fun saveDeferred(now: Long) {
        deferred.entries.removeAll { it.value <= now }
        val rows = JSONArray()
        deferred.forEach { (key,expiry) -> rows.put(JSONArray().put(key).put(expiry)) }
        putBounded("deferred",requireNotNull(scopeKey),rows.toString(),8)
    }

    fun incompatible(id: String, now: Long) = quarantine.contains(asset(id),now)

    fun markIncompatible(id: String, now: Long) {
        quarantine.mark(asset(id),now)
        putBounded("quarantine",requireNotNull(libraryKey),quarantine.encode(now),3)
    }

    fun present(reservation: VideoReservation) {
        current.present(reservation)
        val key = requireNotNull(scopeKey)
        putBounded("cycle",key,JSONObject().put("number",current.cycle)
            .put("last",current.last).put("seen",JSONArray(current.seen.toList()))
            .put("recent",JSONArray(current.recent.toList())).toString(),8)
    }

    private fun opportunityRow(): JSONObject = scopeKey?.let { key ->
        runCatching { JSONObject(prefs.getString("opportunity:$key",null) ?: "{}") }.getOrElse { JSONObject() }
    } ?: JSONObject()
    fun opportunityCounts(): OpportunityCounts {
        val row=opportunityRow()
        return OpportunityCounts(row.optLong("played",0).coerceAtLeast(0),row.optLong("deferred",0).coerceAtLeast(0),row.optLong("failed",0).coerceAtLeast(0))
    }
    fun opportunityPending() = opportunityRow().optBoolean("pending",false)
    private fun saveOpportunity(counts: OpportunityCounts, pending: Boolean) {
        val key=scopeKey ?: return
        putBounded("opportunity",key,JSONObject().put("played",counts.played).put("deferred",counts.deferred)
            .put("failed",counts.failed).put("pending",pending).toString(),8)
    }
    fun beginOpportunity() = saveOpportunity(opportunityCounts(),true)
    fun recordOpportunity(outcome: OpportunityEnd) {
        saveOpportunity(opportunityCounts().add(outcome),false)
    }
    fun recoverInterruptedOpportunity() {
        if(opportunityPending()) recordOpportunity(OpportunityEnd.DEFERRED)
    }
    fun recent(id: String) = views[asset(id)].orEmpty()

    fun footageStats(): FootageStats = FootageStats(views.size,views.values.sumOf { it.size },
        views.values.sumOf { spans -> spans.sumOf { it.length } })

    fun displayed(id: String, span: SourceSpan, extendsPresentation: Boolean) {
        if (span.length <= 0) return
        val key = asset(id)
        val old = views.remove(key).orEmpty()
        val history = if (extendsPresentation && old.firstOrNull()?.start == span.start) old.drop(1) else old
        views[key] = mergeSourceSpans(listOf(span) + history)
        while (views.size > MAX_ROTATION_ASSETS) views.remove(views.keys.first())
        val rows = JSONArray()
        views.forEach { (hash,ranges) ->
            val values = JSONArray()
            ranges.forEach { values.put(JSONArray().put(it.start).put(it.length)) }
            rows.put(JSONArray().put(hash).put(values))
        }
        putBounded("spans",requireNotNull(libraryKey),rows.toString(),3)
    }

    private fun readRotation(key: String): VideoRotation = runCatching {
        val row = JSONObject(prefs.getString("cycle:$key",null)?.take(1_000_000) ?: "{}")
        fun idsIn(name: String, limit: Int): List<String> {
            val array = row.optJSONArray(name) ?: return emptyList()
            return (0 until minOf(array.length(),limit)).map { array.optString(it) }.filter(valid::matches)
        }
        VideoRotation(idsIn("seen",MAX_ROTATION_ASSETS),row.optString("last").takeIf(valid::matches),
            idsIn("recent",512),row.optInt("number",1).coerceAtLeast(1))
    }.getOrElse { VideoRotation() }

    private fun readViews(key: String): LinkedHashMap<String,List<SourceSpan>> {
        val result = linkedMapOf<String,List<SourceSpan>>()
        val rows = runCatching { JSONArray(prefs.getString("spans:$key",null)?.take(32_000_000) ?: "[]") }
            .getOrElse { return result }
        for (i in maxOf(0,rows.length()-MAX_ROTATION_ASSETS) until rows.length()) {
            val row = rows.optJSONArray(i) ?: continue
            val hash = row.optString(0)
            val ranges = row.optJSONArray(1) ?: continue
            if (!valid.matches(hash)) continue
            result[hash] = mergeSourceSpans((0 until ranges.length()).mapNotNull { index ->
                val sample = ranges.optJSONArray(index) ?: return@mapNotNull null
                val start = sample.optLong(0,-1L)
                val length = sample.optLong(1,0L)
                if (start in 0L..86_400_000L && length > 0L && length <= 86_400_000L-start)
                    SourceSpan(start,length) else null
            })
        }
        return result
    }

    private fun putBounded(prefix: String, key: String, value: String, limit: Int) {
        val order = prefs.getString("$prefix:keys","").orEmpty().split(',').filter(valid::matches).distinct()
        val next = (order.filterNot { it == key } + key).takeLast(limit)
        val edit = prefs.edit().putString("$prefix:$key",value).putString("$prefix:keys",next.joinToString(","))
        order.filterNot { it in next }.forEach { edit.remove("$prefix:$it") }
        edit.apply()
    }

}

internal data class FootageStats(val videos: Int, val intervals: Int, val coveredMs: Long)

internal object VideoTestRequest {
    private data class Pending(val mode: VideoTestMode, val scope: VideoScope?, val armed: Long)
    private var pending: Pending? = null
    fun arm(mode: VideoTestMode, scope: VideoScope?, now: Long) { pending = Pending(mode, scope, now) }
    fun clear() { pending = null }
    fun take(scope: VideoScope?, now: Long): VideoTestMode? {
        val request = pending
        pending = null
        return request?.takeIf {
            now - it.armed in 0L..120_000L && (it.mode == VideoTestMode.SUITE || (scope != null && it.scope == scope))
        }?.mode
    }
}
