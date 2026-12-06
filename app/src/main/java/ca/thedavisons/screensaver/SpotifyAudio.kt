package ca.thedavisons.screensaver

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Private household controller. No media is downloaded or decoded here. */
internal object SpotifyAudio {
    const val DEFAULT_DEVICE = "Sony Bravia 4k UR2 - family room"
    private const val CLIENT_ID = "c3d141fdefa542c781783a31922c644a"
    private const val REDIRECT = "http://127.0.0.1:8888/callback"
    private const val KEY_ALIAS = "screensaver_spotify_refresh_v1"
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS).callTimeout(18, TimeUnit.SECONDS).build()
    private var access = ""
    private var accessUntil = 0L
    private var retryAfter = 0L
    private data class Pending(val result: JSONObject, val account: SpotifyAccount, val created: Long)
    private var pendingAccount: Pending? = null
    @Volatile var lastMonitor = "Not yet monitored"; private set
    @Volatile var lastPlaylistDiscovery = "Not yet retrieved"; private set
    @Volatile var lastDeviceDiscovery = "Not yet retrieved"; private set
    fun monitorStatus(value: String) { lastMonitor = value }
    fun savedAccount(c: Context): SpotifyAccount? = prefs(c).let { p ->
        p.getString("account_id", null)?.takeIf { it.isNotBlank() }?.let { SpotifyAccount(it,p.getString("account_name", "Unknown").orEmpty()) }
    }
    private fun clearSelection(c: Context) { prefs(c).edit().remove("playlist").remove("name").putBoolean("enabled",false).apply() }
    private fun rememberAccount(c: Context, account: SpotifyAccount) { prefs(c).edit().putString("account_id",account.id).putString("account_name",account.name).apply() }
    private fun clearPairFiles(c: Context) { listOf("spotify_pair_pending.json","spotify_pair_response.json","spotify_pair_request.json").forEach { privateFile(c,it).delete() } }
    fun disconnect(c: Context) {
        pendingAccount=null; clearPairFiles(c); access=""; accessUntil=0L
        AtomicFile(privateFile(c,"spotify_refresh.enc")).delete()
        val cleared=prefs(c).edit().remove("account_id").remove("account_name").remove("playlist").remove("name").putBoolean("enabled",false).commit()
        if(!cleared || connected(c)) fail("Local disconnect could not be verified. Retry disconnect.")
        lastPlaylistDiscovery="Disconnected"; lastDeviceDiscovery="Disconnected"; lastMonitor="Disconnected"
    }
    private fun accountFrom(s: JSONObject): SpotifyAccount {
        val id=s.optString("account_id").takeUnless { it.isBlank() || it=="null" } ?: s.optString("id").takeUnless { it.isBlank() || it=="null" } ?: fail("Spotify did not return an account identity.")
        val name=s.optString("display_name").takeUnless { it.isBlank() || it=="null" } ?: "Spotify user"
        return SpotifyAccount(id,name)
    }
    fun profile(c: Context): SpotifyAccount {
        val account=accountFrom(api(c,"/me") ?: fail("Spotify did not return an account profile."))
        val old=savedAccount(c)
        if(old!=null && SpotifyRules.accountChanged(old.id,account.id)) clearSelection(c)
        rememberAccount(c,account); return account
    }
    fun requireSelected(c: Context,p: SpotifyPlaylist) { if(selected(c)?.id!=p.id) fail("Saved playlist no longer available for this account. Choose a playlist in Settings.") }
    fun validateSelection(c: Context, available: List<SpotifyPlaylist>) {
        val selected=selected(c) ?: return
        val fresh=SpotifyRules.retainedPlaylist(selected,available)
        if(fresh==null) clearSelection(c) else select(c,fresh)
    }
    private val jsonType = "application/json".toMediaType()
    @Volatile var lastStatus: String = "No requests this process"; private set
    private class Failure(message: String) : Exception(message)
    private fun fail(message: String): Nothing = throw Failure(message)
    fun submit(work: () -> Unit, done: (String?) -> Unit = {}) {
        executor.execute {
            val error = try { work(); null } catch (e: Failure) { e.message ?: "Spotify request failed." }
                catch (_: Exception) { "Spotify unavailable. Check network or reconnect in Settings." }
            lastStatus = error ?: "Successful request"
            main.post { done(error) }
        }
    }
    private fun prefs(c: Context) = c.getSharedPreferences("spotify_music", Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, value: Boolean) { prefs(c).edit().putBoolean("enabled",value).apply() }
    fun shuffle(c: Context) = prefs(c).getBoolean("shuffle", true)
    fun setShuffle(c: Context, value: Boolean) { prefs(c).edit().putBoolean("shuffle",value).apply() }
    fun selected(c: Context) = prefs(c).let { p -> SpotifyPlaylist(p.getString("playlist", "").orEmpty(), p.getString("name", "").orEmpty()).takeIf { it.id.isNotBlank() } }
    fun select(c: Context, p: SpotifyPlaylist) { prefs(c).edit().putString("playlist",p.id).putString("name",p.name).apply() }
    fun deviceName(c: Context) = prefs(c).getString("device",DEFAULT_DEVICE).orEmpty().ifBlank { DEFAULT_DEVICE }
    fun setDeviceName(c: Context, value: String) { prefs(c).edit().putString("device",value).apply() }
    private fun privateFile(c: Context, name: String) = File(c.noBackupFilesDir,name)
    fun connected(c: Context) = privateFile(c,"spotify_refresh.enc").exists()
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS,null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()); generateKey()
        }
    }
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun random() = b64(ByteArray(48).also { SecureRandom().nextBytes(it) })
    private fun saveRefresh(c: Context, token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE,key()) }
        val data = JSONObject().put("iv",b64(cipher.iv)).put("cipher",b64(cipher.doFinal(token.toByteArray(Charsets.UTF_8)))).toString()
        val file = AtomicFile(privateFile(c,"spotify_refresh.enc")); val out = file.startWrite()
        try { out.write(data.toByteArray(Charsets.UTF_8)); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
    }
    private fun refresh(c: Context): String {
        if (access.isNotBlank() && android.os.SystemClock.elapsedRealtime() < accessUntil) return access
        val token = try {
            val data = JSONObject(AtomicFile(privateFile(c,"spotify_refresh.enc")).readFully().toString(Charsets.UTF_8))
            val flags = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(data.getString("iv"),flags))) }
            cipher.doFinal(Base64.decode(data.getString("cipher"),flags)).toString(Charsets.UTF_8)
        } catch (_: Exception) { fail("Connect or renew Spotify in Background Music settings.") }
        val result = tokenRequest(mapOf("grant_type" to "refresh_token","refresh_token" to token,"client_id" to CLIENT_ID))
        acceptToken(c,result,token)
        return access
    }
    private fun tokenRequest(fields: Map<String,String>): JSONObject {
        val form = FormBody.Builder().apply { fields.forEach { (k,v) -> add(k,v) } }.build()
        http.newCall(Request.Builder().url("https://accounts.spotify.com/api/token").post(form).build()).execute().use { r ->
            if (r.code == 400 || r.code == 401) fail("Spotify authorization expired or declined. Reconnect in Settings.")
            if (!r.isSuccessful) fail("Spotify authorization unavailable (HTTP ${r.code}).")
            return JSONObject(r.body?.string().orEmpty())
        }
    }
    private fun acceptToken(c: Context, result: JSONObject, fallback: String = "") {
        val newRefresh = result.optString("refresh_token").ifBlank { fallback }
        val newAccess = result.optString("access_token")
        if (newRefresh.isBlank() || newAccess.isBlank()) fail("Spotify did not return complete authorization.")
        saveRefresh(c,newRefresh)
        access = newAccess; accessUntil = android.os.SystemClock.elapsedRealtime() + (result.optLong("expires_in",3600)-60).coerceAtLeast(0)*1000
    }
    // The verifier never leaves the television. ADB transfers only the challenge URL and one-time code.
    fun prepare(c: Context) {
        pendingAccount=null
        val verifier = random(); val state = random()
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        val url = "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("client_id",CLIENT_ID).addQueryParameter("response_type","code")
            .addQueryParameter("redirect_uri",REDIRECT).addQueryParameter("scope","playlist-read-private playlist-read-collaborative user-read-private user-read-playback-state user-modify-playback-state")
            .addQueryParameter("show_dialog","true").addQueryParameter("state",state).addQueryParameter("code_challenge_method","S256").addQueryParameter("code_challenge",challenge).build()
        privateFile(c,"spotify_pair_response.json").delete()
        privateFile(c,"spotify_pair_pending.json").writeText(JSONObject().put("verifier",verifier).put("state",state).put("created",System.currentTimeMillis()).toString())
        privateFile(c,"spotify_pair_request.json").writeText(JSONObject().put("url",url.toString()).put("state",state).toString())
    }
    fun finishPair(c: Context): SpotifyAccount {
        val pending = privateFile(c,"spotify_pair_pending.json"); val response = privateFile(c,"spotify_pair_response.json")
        if (!pending.exists() || !response.exists()) fail("Prepare connection, then run the laptop pairing utility first.")
        try {
            val p = JSONObject(pending.readText()); val r = JSONObject(response.readText())
            if (System.currentTimeMillis()-p.getLong("created") !in 0L..600_000L || p.getString("state") != r.getString("state")) fail("Connection request expired or did not match. Prepare a new one.")
            val result=tokenRequest(mapOf("grant_type" to "authorization_code","code" to r.getString("code"),"redirect_uri" to REDIRECT,"client_id" to CLIENT_ID,"code_verifier" to p.getString("verifier")))
            val token=result.optString("access_token")
            if(token.isBlank() || result.optString("refresh_token").isBlank()) fail("Spotify returned incomplete authorization.")
            val account=http.newCall(Request.Builder().url("https://api.spotify.com/v1/me").header("Authorization","Bearer $token").build()).execute().use { resp ->
                if(!resp.isSuccessful) fail("Cannot verify new Spotify account (HTTP ${resp.code}). Previous connection unchanged.")
                accountFrom(JSONObject(resp.body?.string().orEmpty()))
            }
            pendingAccount=Pending(result,account,android.os.SystemClock.elapsedRealtime())
            return account
        } finally { pending.delete(); response.delete(); privateFile(c,"spotify_pair_request.json").delete() }
    }
    fun cancelPair(c: Context) { pendingAccount=null; clearPairFiles(c) }
    fun confirmPair(c: Context, expected: SpotifyAccount) {
        val pending=pendingAccount ?: fail("No new account to confirm. Prepare a new connection.")
        if(pending.account!=expected || android.os.SystemClock.elapsedRealtime()-pending.created !in 0L..300_000L) { pendingAccount=null; fail("Account confirmation expired. Prepare a new connection.") }
        if(SpotifyRules.accountChanged(savedAccount(c)?.id,pending.account.id)) clearSelection(c)
        acceptToken(c,pending.result); rememberAccount(c,pending.account); pendingAccount=null
        lastPlaylistDiscovery="Refresh required"; lastDeviceDiscovery="Refresh required"
    }
    private fun api(c: Context, path: String, method: String = "GET", payload: String = ""): JSONObject? {
        if(android.os.SystemClock.elapsedRealtime()<retryAfter) fail("Spotify rate limiting: wait before retrying.")
        require(path.startsWith("/") && !path.startsWith("//"))
        fun request(token: String) = http.newCall(Request.Builder().url("https://api.spotify.com/v1$path")
            .header("Authorization","Bearer $token").method(method,if(method == "GET") null else payload.toRequestBody(jsonType)).build()).execute()
        var response = request(refresh(c))
        if (response.code == 401) { response.close(); access = ""; response = request(refresh(c)) }
        response.use { r ->
            if (r.code == 429) { retryAfter=android.os.SystemClock.elapsedRealtime()+((r.header("Retry-After")?.toLongOrNull() ?: 60L).coerceIn(1L,3600L)*1000L); fail("Spotify rate limiting: wait before retrying.") }
            if (r.code == 403) fail("Spotify refused this action. Check Premium and account permissions.")
            if (r.code == 404) fail("Sony Spotify player is not available. Open Spotify once, then retry.")
            if (!r.isSuccessful) fail("Spotify request failed (HTTP ${r.code}).")
            val body = r.body?.string().orEmpty(); return if (body.isBlank()) null else JSONObject(body)
        }
    }
    fun playlists(c: Context): List<SpotifyPlaylist> {
        val items = linkedMapOf<String,SpotifyPlaylist>(); var path: String? = "/me/playlists?limit=50"
        val visited = mutableSetOf<String>(); var total=0; var rawCount=0; var skipped=0
        while (path != null) {
            val pagePath = path
            if (!visited.add(pagePath)) fail("Spotify returned a repeated playlist page. Refresh again.")
            val page = api(c,pagePath) ?: fail("Spotify returned no playlist page.")
            val rows = page.optJSONArray("items") ?: fail("Spotify playlist response incomplete.")
            total=page.optInt("total",total); rawCount+=rows.length()
            for (i in 0 until rows.length()) { val row = rows.optJSONObject(i); val id = row?.optString("id").orEmpty(); if (id.isNotBlank() && id!="null") items[id] = SpotifyPlaylist(id,row!!.optString("name").ifBlank { "Unnamed playlist" }) else skipped++ }
            val next = page.optString("next", "").takeUnless { it.isBlank() || it == "null" }
            path = next?.let { val u = it.toHttpUrl(); if (!u.isHttps || u.host != "api.spotify.com" || u.encodedPath != "/v1/me/playlists") fail("Unexpected Spotify playlist page."); u.encodedPath.removePrefix("/v1") + (u.encodedQuery?.let { q -> "?$q" } ?: "") }
        }
        lastPlaylistDiscovery="Spotify reports $total; ${items.size} unique playlists, ${visited.size} page(s), $rawCount rows, $skipped invalid rows"
        return items.values.toList()
    }
    fun devices(c: Context): List<SpotifyDevice> {
        val rows = api(c,"/me/player/devices")?.optJSONArray("devices") ?: return emptyList()
        val result=(0 until rows.length()).mapNotNull { i -> rows.optJSONObject(i)?.let { SpotifyDevice(it.optString("id",""),it.optString("name"),it.optBoolean("is_restricted"),it.optString("type"),it.optBoolean("is_active")) } }
        lastDeviceDiscovery="${result.size} devices; ${SpotifyRules.targetError(result,deviceName(c))}"
        return result
    }
    fun playback(c: Context): SpotifyPlayback? {
        val s = api(c,"/me/player") ?: return null
        val item = s.optJSONObject("item"); val artists = item?.optJSONArray("artists")
        val names = if (artists == null) "" else (0 until artists.length()).mapNotNull { artists.optJSONObject(it)?.optString("name") }.joinToString(", ")
        return SpotifyPlayback(s.optJSONObject("device")?.optString("id").orEmpty(),s.optJSONObject("context")?.optString("uri").orEmpty(),s.optBoolean("is_playing"),item?.optString("name").orEmpty(),names,s.optString("repeat_state"))
    }
    private fun deviceQuery(id: String) = "device_id=" + java.net.URLEncoder.encode(id,"UTF-8")
    fun resolveTarget(c: Context): SpotifyDevice {
        val list=devices(c); val name=deviceName(c)
        return SpotifyRules.target(list,name) ?: fail(SpotifyRules.targetError(list,name))
    }
    fun start(c: Context, id: String, p: SpotifyPlaylist) { api(c,"/me/player/play?${deviceQuery(id)}","PUT",JSONObject().put("context_uri",p.uri).toString()) }
    fun shuffle(c: Context,id: String,value: Boolean) { api(c,"/me/player/shuffle?state=$value&${deviceQuery(id)}","PUT") }
    fun repeat(c: Context,id: String) { api(c,"/me/player/repeat?state=context&${deviceQuery(id)}","PUT") }
    fun command(c: Context,id: String, action: String) { require(action in setOf("pause","play","next","previous")); api(c,"/me/player/$action?${deviceQuery(id)}",if(action in setOf("next","previous")) "POST" else "PUT") }
}
