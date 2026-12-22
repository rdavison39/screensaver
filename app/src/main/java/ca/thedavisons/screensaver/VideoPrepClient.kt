package ca.thedavisons.screensaver

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import ca.thedavisons.screensaver.immich.ImmichSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class VideoPrepConfig(val endpoint: HttpUrl, val token: String) {
    companion object {
        const val PROFILE = "video_prep_profile"

        fun endpoint(value: String): HttpUrl? = value.trim().toHttpUrlOrNull()?.takeIf {
            it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
        }

        fun parse(value: String, token: String): VideoPrepConfig? {
            val url = endpoint(value) ?: return null
            return token.takeIf { it.length in 24..256 && it.all { ch -> ch in '!'..'~' } }
                ?.let { VideoPrepConfig(url, it) }
        }

        fun read(context: Context): VideoPrepConfig? {
            val p = ImmichSettingsStore.discoveryPreferences(context)
            val saved = p.getString(PROFILE, null)
            if (saved != null) return runCatching {
                val json = JSONObject(saved)
                parse(json.getString("endpoint"), json.getString("token"))
            }.getOrNull()
            return parse(p.getString("video_prep_endpoint", "").orEmpty(), p.getString("video_prep_token", "").orEmpty())
        }

        fun save(context: Context, config: VideoPrepConfig): Boolean =
            ImmichSettingsStore.discoveryPreferences(context).edit()
                .putString(PROFILE, JSONObject().put("endpoint", config.endpoint.toString()).put("token", config.token).toString())
                .remove("video_prep_endpoint").remove("video_prep_token").remove("video_prep_vpn_http").commit()
    }
}

internal class VideoPrepException(val reason: String, val sourceDuration: Long? = null) : IOException(reason)

internal data class PreparedMedia(
    val file: File?, val poster: Bitmap?, val sourceStart: Long, val span: Long,
    val sourceDuration: Long?, val verifiedOriginal: Boolean, val reference: String,
    val observedSource: SourceSpan? = null,
    /** True when the service relocated an automatic segment to fit the measured source duration. */
    val relocated: Boolean = false
) {
    fun release() { file?.delete() }
}

internal fun preparedBelowMinimum(media: PreparedMedia?, minimumMs: Long): Boolean =
    media != null && minimumMs > 0 &&
        media.sourceDuration != null && media.sourceDuration < minimumMs

internal class VideoPrepClient(private val context: Context, private val config: VideoPrepConfig) {
    companion object {
        private val jobPattern = Regex("[0-9a-f]{32}")
        private val casePattern = Regex("V[0-9]{2}")
        private val reasons = setOf("busy", "asset_unavailable", "range_unsupported", "range_invalid", "range_truncated",
            "unsupported_container", "upstream_unavailable", "video_stream_missing", "storage_unavailable",
            "timeout", "input_budget", "media_process_failed", "segment_validation_failed", "saved_segment_unavailable",
            "source_geometry_unavailable",
            "segment_unavailable", "fixture_unavailable", "invalid_segment", "cancelled")
        private const val CLIP_LIMIT = 30_000_000L
        private const val POSTER_LIMIT = 350_000L
        internal const val TRANSPORT_TIMEOUT = "transport_timeout"
        internal fun transportFailureReason(error: IOException): String = when (error) {
            is VideoPrepException -> error.reason
            is javax.net.ssl.SSLException -> "tls_unverified"
            is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> TRANSPORT_TIMEOUT
            is java.net.UnknownHostException, is java.net.NoRouteToHostException -> "route_unavailable"
            else -> "service_unavailable"
        }
        internal fun responseFailureReason(status: Int, json: JSONObject): String = when (status) {
            401, 403 -> "service_auth"
            404 -> "service_endpoint"
            in 300..399 -> "redirect_rejected"
            408 -> TRANSPORT_TIMEOUT
            429 -> "busy"
            in 500..599 -> "service_unavailable"
            else -> json.optString("reason").takeIf { it in reasons } ?: "service_protocol"
        }
        internal fun jobFailureReason(info: JSONObject): String =
            info.optString("reason").takeIf { it in reasons } ?: "service_protocol"

        /**
         * Applies the segment start returned by the preparation service to the requested window
         * (R6-R14 FR-02). A saved replay must reproduce its saved start exactly. An automatic segment
         * that the service relocated — the requested window did not fit the measured source duration,
         * so the service returned the beginning of the source — is accepted with that actual start:
         * the prepared clip is valid, playback and footage history use the returned start, and the
         * reported source duration corrects the inventory for later selections.
         */
        internal fun resolvedSegmentStart(requested: Long, selected: Long, replay: Boolean, fixture: Boolean): Long {
            if (fixture) return selected
            if (replay && selected != requested) throw VideoPrepException("saved_segment_unavailable")
            return selected
        }
        internal fun preparationWaitTimeoutReason(): String = TRANSPORT_TIMEOUT
        internal fun unexpectedFailureReason(error: Throwable): String = when (error) {
            is VideoPrepException -> error.reason
            is javax.net.ssl.SSLException -> "tls_unverified"
            is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> TRANSPORT_TIMEOUT
            is java.net.UnknownHostException, is java.net.NoRouteToHostException -> "route_unavailable"
            else -> "download_failed"
        }
        fun cleanStale(context: Context) {
            val dir = File(context.cacheDir, "video-r5")
            val cutoff = System.currentTimeMillis() - 180_000L
            dir.listFiles()?.filter { it.name.startsWith("clip-") && it.lastModified() < cutoff }?.forEach { it.delete() }
        }
    }

    private val transport = VideoPrepTransport(context)

    private fun request(path: String, key: String? = null): Request.Builder {
        val root = config.endpoint.newBuilder()
        if (config.endpoint.encodedPath.endsWith("/")) root.removePathSegment(config.endpoint.pathSize - 1)
        return Request.Builder().url(root.addPathSegments(path).build())
            .header("Authorization", "Bearer ${config.token}").apply {
                if (key != null) header("X-Immich-Key", key)
            }
    }

    private suspend fun call(request: Request): Response = suspendCancellableCoroutine { continuation ->
        val call = transport.client(request.url).newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(when (e) {
                    is VideoPrepException -> e
                    else -> VideoPrepException(transportFailureReason(e))
                })
            }

            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response) { _, failedResponse, _ -> failedResponse.close() }
            }
        })
    }

    private fun responseError(status: Int, json: JSONObject) = VideoPrepException(responseFailureReason(status, json))

    private suspend fun objectResponse(request: Request): JSONObject = withContext(Dispatchers.IO) {
        call(request).use { response ->
            val body = response.body ?: throw VideoPrepException("service_protocol")
            val raw = body.byteStream().readNBytesBounded(32_768)
            val json = runCatching { JSONObject(raw.decodeToString()) }.getOrDefault(JSONObject())
            if (!response.isSuccessful) throw responseError(response.code, json)
            json
        }
    }

    suspend fun status(immichKey: String? = null): JSONObject = withTimeout(7_000L) {
        objectResponse(request("v1/status", immichKey).get().build())
    }

    suspend fun testConnection() {
        try { status() } catch (e: VideoPrepException) {
            if (e.reason != "service_endpoint") throw e
            suite() // R5 compatibility. This read requires authentication and starts no job.
        }
    }

    suspend fun suite(): List<VideoSuiteCase> = withTimeout(8_000L) {
        val rows = objectResponse(request("v1/cases").get().build()).optJSONArray("cases")
            ?: throw VideoPrepException("service_protocol")
        if (rows.length() !in 1..30) throw VideoPrepException("service_protocol")
        (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            val ref = row.optString("case").takeIf(casePattern::matches) ?: throw VideoPrepException("service_protocol")
            val label = row.optString("label").filter { it.isLetterOrDigit() || it in " -()." }.take(55)
            val format = row.optString("format").filter { it.isLetterOrDigit() || it in " -()." }.take(35)
            val rotation = row.optInt("rotation")
            val expectation = row.optString("expectation").takeIf {
                it in setOf("visible", "slow_motion", "below_minimum", "unsupported")
            } ?: throw VideoPrepException("service_protocol")
            VideoSuiteCase(ref, label, format, rotation, row.optLong("start_ms"), expectation,
                row.optString("marker").takeIf { it in setOf("red", "green", "blue") } ?: "unknown")
        }
    }

    suspend fun prepare(
        id: String?, key: String?, span: SourceSpan, replay: Boolean, normalize: Boolean, fixture: VideoSuiteCase?,
        timeoutMillis: Long, trace: String = "forced"
    ): PreparedMedia {
        var job: String? = null
        var file: File? = null
        var success = false
        try {
            return withTimeout(timeoutMillis) {
                val expectedKey = if (fixture != null) null else key ?: throw VideoPrepException("service_auth")
                val data = if (fixture != null) JSONObject().put("case", fixture.reference) else JSONObject()
                    .put("id", id).put("start_ms", span.start).put("span_ms", span.length)
                    .put("replay", replay).put("normalize", normalize)
                val post = request("v1/jobs", expectedKey).post(data.toString()
                    .toRequestBody("application/json".toMediaType())).build()
                val started = SystemClock.elapsedRealtime()
                val added = try { objectResponse(post) } catch (e: VideoPrepException) {
                    if (e.reason != "busy") throw e
                    delay(650L)
                    objectResponse(post)
                }
                val ref = added.optString("job").takeIf(jobPattern::matches) ?: throw VideoPrepException("service_protocol")
                job = ref
                VideoDiagnostics.event("prep_job",SystemClock.elapsedRealtime()-started,
                    "asset=$trace job=${ref.take(10)}")
                var info: JSONObject
                do {
                    info = objectResponse(request("v1/jobs/$ref", expectedKey).get().build())
                    when (info.optString("state")) {
                        "ready" -> break
                        "preparing" -> delay(450L)
                        "failed" -> {
                            val reason=jobFailureReason(info)
                            VideoDiagnostics.event("prep_response",SystemClock.elapsedRealtime()-started,
                                "asset=$trace job=${ref.take(10)} reason=$reason server_ms=${info.optLong("prepare_ms")}")
                            throw VideoPrepException(reason)
                        }
                        else -> throw VideoPrepException("service_protocol")
                    }
                } while (true)
                val direct = when (info.optString("mode")) {
                    "direct" -> fixture == null
                    "normalized" -> false
                    else -> throw VideoPrepException("service_protocol")
                }
                val selected = info.optLong("start_ms", -1)
                val length = info.optLong("span_ms", -1)
                if (selected !in 0L..86_400_000L || length !in 1L..120_100L) throw VideoPrepException("service_protocol")
                if (fixture == null && ((info.has("request_start_ms") && info.optLong("request_start_ms",-1) != span.start) ||
                    (info.has("request_span_ms") && info.optLong("request_span_ms",-1) != span.length))) {
                    throw VideoPrepException("service_protocol")
                }
                val start = resolvedSegmentStart(span.start, selected, replay, fixture != null)
                val relocated = fixture == null && !replay && start != span.start
                if (relocated) VideoDiagnostics.event("segment_relocated", SystemClock.elapsedRealtime() - started,
                    "asset=$trace requested_ms=${span.start} selected_ms=$start source_ms=${info.optLong("source_duration_ms")} " +
                        "span_ms=${info.optLong("request_span_ms")}")
                val observedStart = info.optLong("source_observed_start_ms",-1L)
                val observedEnd = info.optLong("source_observed_end_ms",-1L)
                val evidence = if (!direct && observedStart in selected..(selected+125L) &&
                    observedEnd > observedStart && observedEnd <= selected+length+125L)
                    SourceSpan(observedStart,observedEnd-observedStart) else null
                withContext(Dispatchers.IO) {
                    val downloadAt = SystemClock.elapsedRealtime()
                    if (!direct) {
                        val dir = File(context.cacheDir, "video-r5")
                        dir.mkdirs()
                        // Release stale clips first, then keep the bounded reserve allowance
                        // (current + reserved ahead + this download) within a fixed cache budget.
                        dir.listFiles().orEmpty().filter {
                            it.name.startsWith("clip-") && it.lastModified() < System.currentTimeMillis() - 180_000L
                        }.forEach { it.delete() }
                        if (dir.usableSpace < CLIP_LIMIT + 8_000_000L ||
                            dir.listFiles().orEmpty().sumOf { it.length() } + CLIP_LIMIT > CLIP_LIMIT * (VIDEO_RESERVE_AHEAD + 2))
                            throw VideoPrepException("storage_unavailable")
                        file = File.createTempFile("clip-", ".mp4", dir)
                        call(request("v1/jobs/$ref/clip", expectedKey).get().build()).use { response ->
                            if (!response.isSuccessful) throw VideoPrepException(responseFailureReason(response.code, JSONObject()))
                            val body = response.body ?: throw VideoPrepException("download_failed")
                            val count = body.contentLength()
                            if (count !in 1L..CLIP_LIMIT) throw VideoPrepException("download_failed")
                            var read = 0L
                            file!!.outputStream().use { out ->
                                val buffer = ByteArray(32_768)
                                val stream = body.byteStream()
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val n = stream.read(buffer)
                                    if (n < 0) break
                                    read += n
                                    if (read > count) throw VideoPrepException("download_failed")
                                    out.write(buffer, 0, n)
                                }
                            }
                            if (read != count) throw VideoPrepException("download_failed")
                        }
                    }
                    val still = if (info.optBoolean("poster")) {
                        try {
                            call(request("v1/jobs/$ref/poster", expectedKey).get().build()).use { response ->
                                val raw = response.body?.byteStream()?.readNBytesBounded(POSTER_LIMIT.toInt())
                                if (!response.isSuccessful || raw == null) null else {
                                    val dimensions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                    BitmapFactory.decodeByteArray(raw, 0, raw.size, dimensions)
                                    if (dimensions.outWidth !in 1..1024 || dimensions.outHeight !in 1..2048) null else
                                        BitmapFactory.decodeByteArray(raw, 0, raw.size)?.let { bitmap ->
                                            try { PictureFrameBackground.create(BitmapDrawable(context.resources, bitmap)) }
                                            finally { bitmap.recycle() }
                                        }
                                }
                            }
                        } catch (_: IOException) { null }
                    } else null
                    val reference = fixture?.reference ?: ref.take(10)
                    VideoDiagnostics.event("preparation_ready", SystemClock.elapsedRealtime() - started,
                        "asset=$trace ref=$reference path=${if (direct) "direct" else "normalized"} start_ms=$start span_ms=$length source_ms=${info.optLong("source_duration_ms")} " +
                        "server_ms=${info.optLong("prepare_ms")} upstream_ms=${info.optLong("upstream_ms")} " +
                        "transfer_ms=${SystemClock.elapsedRealtime() - downloadAt}")
                    PreparedMedia(file, still, start, length,
                        info.optLong("source_duration_ms", 0).takeIf { it > 0 }, direct, reference, evidence, relocated)
                }
            }.also { success = true }
        } finally {
            if (!success) file?.delete()
            job?.let { ref ->
                val release = request("v1/jobs/$ref", if (fixture == null) key else null).delete().build()
                runCatching {
                    transport.client(release.url).newCall(release).enqueue(object : Callback {
                        override fun onFailure(call: Call, e: IOException) = Unit
                        override fun onResponse(call: Call, response: Response) { response.close() }
                    })
                } // The server lease expires if the verified route disappeared.
            }
        }
    }

    private fun java.io.InputStream.readNBytesBounded(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = read(buffer)
            if (count < 0) return out.toByteArray()
            if (out.size() + count > limit) throw VideoPrepException("service_protocol")
            out.write(buffer, 0, count)
        }
    }
}
