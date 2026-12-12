package ca.thedavisons.screensaver

import ca.thedavisons.screensaver.immich.ImmichApiClient
import ca.thedavisons.screensaver.immich.ImmichAuthConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.ConnectionPool
import okhttp3.Connection
import okhttp3.Handshake
import okhttp3.Response
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import android.util.Log
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import java.security.cert.CertificateException

internal object PhotoInformation {
    fun text(asset: JSONObject, extended: Boolean = false): String {
        val exif = asset.optJSONObject("exifInfo") ?: JSONObject()
        fun value(o: JSONObject, key: String) = if (o.isNull(key)) "" else o.optString(key).trim()
        val lines = mutableListOf<String>()
        fun line(label: String, v: String) { if (v.isNotBlank()) lines.add("$label: $v") }
        val date = value(exif, "dateTimeOriginal").ifBlank { value(asset, "localDateTime") }
        line("Date taken", date.replace('T', ' '))
        val place = listOf("city", "state", "country").map { value(exif, it) }.filter { it.isNotBlank() }.distinct()
        line("Location", place.joinToString(", "))
        val people = asset.optJSONArray("people") ?: JSONArray()
        line("People", (0 until people.length()).mapNotNull { people.optJSONObject(it)?.let { p -> value(p, "name") } }
            .filter { it.isNotBlank() }.distinct().joinToString(", "))
        line("Camera", listOf(value(exif, "make"), value(exif, "model")).filter { it.isNotBlank() }.distinct().joinToString(" "))
        if (extended) {
            line("Filename", value(asset, "originalFileName"))
            line("Description", value(exif, "description"))
            val dimensions = listOf(value(exif, "exifImageWidth").ifBlank { value(asset, "width") }, value(exif, "exifImageHeight").ifBlank { value(asset, "height") })
            if (dimensions.all { it.isNotBlank() }) line("Resolution", dimensions.joinToString(" × "))
            val lat = value(exif, "latitude"); val lon = value(exif, "longitude")
            if (lat.isNotBlank() && lon.isNotBlank()) line("GPS", "$lat, $lon")
            for ((label, key) in listOf("Lens" to "lensModel", "ISO" to "iso", "Exposure" to "exposureTime", "Aperture" to "fNumber", "Focal length" to "focalLength")) line(label, value(exif, key))
        }
        return lines.joinToString("\n").ifBlank { "No metadata available." }
    }
    suspend fun load(auth: ImmichAuthConfig, id: String) = ImmichApiClient().requestDiscovery(auth, listOf("assets", id), null)
}
internal class MailRejected(message: String) : java.io.IOException(message)
internal data class MailRecipient(val id: String, val name: String)
// Only exception class names, never messages, URLs, headers, asset IDs or recipients.
internal fun mailFailureType(error: Throwable): String = generateSequence(error) { it.cause }
    .take(5).joinToString("/") { it.javaClass.simpleName }

internal fun photoMailPayload(ids: List<String>, recipients: Set<String>, requestId: String): JSONObject = JSONObject()
    .put("assets", JSONArray().apply { ids.forEach { put(it) } })
    .put("recipients", JSONArray().apply { recipients.forEach { put(it) } })
    .put("requestId", requestId)

private class MailTrace(private val route: String) : EventListener() {
    private fun stage(name: String) { Log.i("ScreenSaverMail", "route=$route stage=$name") }
    override fun callStart(call: Call) = stage("call_start")
    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) = stage("connect_start")
    override fun secureConnectStart(call: Call) = stage("tls_start")
    override fun secureConnectEnd(call: Call, handshake: Handshake?) = stage("tls_complete")
    override fun connectionAcquired(call: Call, connection: Connection) = stage("connection_acquired")
    override fun requestHeadersStart(call: Call) = stage("headers_start")
    override fun requestHeadersEnd(call: Call, request: Request) = stage("headers_sent")
    override fun requestBodyStart(call: Call) = stage("body_start")
    override fun requestBodyEnd(call: Call, byteCount: Long) = stage("body_sent")
    override fun responseHeadersStart(call: Call) = stage("response_start")
    override fun responseHeadersEnd(call: Call, response: Response) = stage("http_${response.code}")
    override fun responseBodyEnd(call: Call, byteCount: Long) = stage("response_complete")
    override fun callFailed(call: Call, ioe: IOException) = stage("failed_${mailFailureType(ioe)}")
}
internal class PhotoMailer(private val settings: MailSettings) {
    // Trust only the locally provisioned leaf certificate. OkHttp still verifies the hostname/IP SAN.
    private val trust = object : X509TrustManager {
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) { throw CertificateException("Client certificate unsupported") }
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            if (chain.isEmpty()) throw CertificateException("Missing certificate")
            chain[0].checkValidity()
            val digest = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded)
            val expected = settings.pin.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            if (!MessageDigest.isEqual(digest, expected)) throw CertificateException("Certificate mismatch")
        }
    }
    // The Pi uses a short-lived HTTP connection. Never reuse a recipients socket
    // for a non-idempotent send, or retry a send automatically after an uncertain outcome.
    private fun freshClient(route: String) = OkHttpClient.Builder().sslSocketFactory(SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(trust), null)
    }.socketFactory, trust).followRedirects(false).followSslRedirects(false)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .retryOnConnectionFailure(false).connectTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS).readTimeout(85, TimeUnit.SECONDS)
        .callTimeout(100, TimeUnit.SECONDS).eventListener(MailTrace(route)).build()
    private suspend fun call(path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val route = when(path) { "/send" -> "photo"; "/test" -> "test"; else -> "recipients" }
        Log.i("ScreenSaverMail", "route=$route stage=prepare")
        val client = freshClient(route)
        try {
            val request = Request.Builder().url(settings.url.trimEnd('/') + path)
                .header("Authorization", "Bearer ${settings.token}")
                .header("Connection", "close")
                .apply { if (body != null) post(body.toString().toRequestBody("application/json".toMediaType())) }.build()
            client.newCall(request).execute().use {
                val payload = JSONObject(it.body?.string().orEmpty())
                if (!it.isSuccessful) throw MailRejected(payload.optString("message", "Request failed").take(150))
                payload
            }
        } finally {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }
    suspend fun recipients(): List<MailRecipient> {
        val a = call("/recipients").getJSONArray("recipients")
        return (0 until a.length()).map { a.getJSONObject(it).let { r -> MailRecipient(r.getString("id"), r.getString("name")) } }
    }
    suspend fun reminderRecipients(accountId:String):Set<String> {
        val a=call("/spotify/reminders").getJSONArray("accounts")
        for(i in 0 until a.length()) { val row=a.getJSONObject(i); if(row.optString("accountId")==accountId && row.optBoolean("enabled")) {
            val ids=row.getJSONArray("recipients"); return (0 until ids.length()).map { ids.getString(it) }.toSet()
        } }
        return emptySet()
    }
    suspend fun saveReminder(account:SpotifyAccount,date:String,ids:List<String>) = call("/spotify/reminders",JSONObject().put("accountId",account.id).put("name",account.name).put("authorizedDate",date).put("enabled",ids.isNotEmpty()).put("recipients",JSONArray(ids)))
    suspend fun testReminder(accountId:String) = call("/spotify/reminders/test",JSONObject().put("accountId",accountId).put("requestId",java.util.UUID.randomUUID().toString()))
    suspend fun send(ids: List<String>, recipients: Set<String>, requestId: String): String = call("/send", photoMailPayload(ids, recipients, requestId)).getString("message")
    suspend fun test(): String = call("/test", JSONObject().put("requestId", java.util.UUID.randomUUID().toString())).getString("message")
}
