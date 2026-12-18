package ca.thedavisons.screensaver

import org.json.JSONArray

/** Bounded by the same inventory limit as rotation history. Keys are library-specific digests. */
internal class VideoQuarantine private constructor(private val until: LinkedHashMap<String,Long>) {
    constructor() : this(linkedMapOf())

    fun contains(key: String, now: Long): Boolean =
        until[key]?.let { it > now && it - now <= 24*60*60_000L } ?: false

    fun mark(key: String, now: Long) {
        until.remove(key)
        until[key] = now + 6*60*60_000L
        while (until.size > MAX_ROTATION_ASSETS) until.remove(until.keys.first())
    }

    fun encode(now: Long): String {
        val rows = JSONArray()
        until.forEach { (key,expiry) ->
            if (expiry > now && expiry - now <= 24*60*60_000L)
                rows.put(JSONArray().put(key).put(expiry))
        }
        return rows.toString()
    }

    companion object {
        private val valid = Regex("[0-9a-f]{64}")
        fun decode(data: String?): VideoQuarantine {
            val result = VideoQuarantine()
            val rows = runCatching { JSONArray(data ?: "[]") }.getOrElse { return result }
            for (i in 0 until minOf(rows.length(),MAX_ROTATION_ASSETS)) {
                val row = rows.optJSONArray(i) ?: continue
                val key = row.optString(0)
                val expiry = row.optLong(1)
                if (valid.matches(key) && expiry > 0L) result.until[key] = expiry
            }
            return result
        }
    }
}
