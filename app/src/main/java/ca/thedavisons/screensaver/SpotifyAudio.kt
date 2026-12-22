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
    private const val PHONE_REDIRECT = "https://screensaver.thedavisons.ca/spotify/callback"
    private const val REDIRECT = "http://127.0.0.1:8888/callback"
    private const val KEY_ALIAS = "screensaver_spotify_refresh_v1"
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS).callTimeout(18, TimeUnit.SECONDS).build()
    @Volatile private var access = ""
    @Volatile private var accessUntil = 0L
    @Volatile private var retryAfter = 0L
    fun waitingForRateLimit() = android.os.SystemClock.elapsedRealtime() < retryAfter
    private data class Pending(val result: JSONObject, val account: SpotifyAccount, val created: Long)
    private var pendingAccount: Pending? = null
    @Volatile var lastMonitor = "Not yet monitored"; private set
    @Volatile var lastPlaylistDiscovery = "Not yet retrieved"; private set
    @Volatile var lastDeviceDiscovery = "Not yet retrieved"; private set
    fun monitorStatus(value: String) { lastMonitor = value }
    fun savedAccount(c: Context): SpotifyAccount? = prefs(c).let { p ->
        p.getString("account_id", null)?.takeIf { it.isNotBlank() }?.let { SpotifyAccount(it,p.getString("account_name", "Unknown").orEmpty()) }
    }
    private val preferenceKeys = listOf("playlist", "name", "device", "enabled", "shuffle", "account_name", "authorized_date", "renew_required")
    private fun accountKey(id: String) = b64(MessageDigest.getInstance("SHA-256").digest(id.toByteArray(Charsets.UTF_8)))
    private fun accountFile(c: Context, id: String) = privateFile(c,"spotify_account_${accountKey(id)}.enc")
    private fun refreshFile(c: Context):File {
        val a=savedAccount(c) ?: return privateFile(c,"spotify_refresh.enc")
        val f=accountFile(c,a.id)
        return if(f.exists() || a.id in prefs(c).getStringSet("accounts",emptySet()).orEmpty()) f else privateFile(c,"spotify_refresh.enc")
    }
    fun accounts(c: Context): List<SpotifyAccount> {
        val p=prefs(c); val ids=p.getStringSet("accounts",emptySet()).orEmpty().toMutableSet()
        savedAccount(c)?.let { ids.add(it.id) }
        return ids.sorted().map { id -> SpotifyAccount(id, if(savedAccount(c)?.id==id) savedAccount(c)!!.name else p.getString("account_${accountKey(id)}_account_name",id).orEmpty()) }
    }
    private fun archiveActive(c: Context) {
        val a=savedAccount(c) ?: return; val p=prefs(c); val prefix="account_${accountKey(a.id)}_"
        val legacy=privateFile(c,"spotify_refresh.enc"); val target=accountFile(c,a.id)
        if(!target.exists() && legacy.exists()) {
            val f=AtomicFile(target); val out=f.startWrite()
            try { out.write(AtomicFile(legacy).readFully()); f.finishWrite(out) } catch(e:Exception) { f.failWrite(out); throw e }
        }
        val e=p.edit().putStringSet("accounts",p.getStringSet("accounts",emptySet()).orEmpty()+a.id)
        preferenceKeys.forEach { k -> when(val v=p.all[k]) { is String -> e.putString(prefix+k,v); is Boolean -> e.putBoolean(prefix+k,v); else -> e.remove(prefix+k) } }
        if(!e.commit()) fail("Could not preserve account preferences.")
        if(target.exists()) AtomicFile(legacy).delete()
    }
    fun switchAccount(c: Context, id: String) {
        if(savedAccount(c)?.id==id) return
        val a=accounts(c).firstOrNull { it.id==id } ?: fail("Unknown saved account.")
        if(!accountFile(c,id).exists()) fail("Account needs authorization.")
        archiveActive(c); activateAccount(c,a)
    }
    private fun activateAccount(c: Context,a: SpotifyAccount) {
        val p=prefs(c); val prefix="account_${accountKey(a.id)}_"; val e=p.edit()
        preferenceKeys.forEach { k -> e.remove(k); when(val v=p.all[prefix+k]) { is String -> e.putString(k,v); is Boolean -> e.putBoolean(k,v) } }
        e.putString("account_id",a.id).putString("account_name",a.name).putStringSet("accounts",p.getStringSet("accounts",emptySet()).orEmpty()+a.id)
        if(!e.commit()) fail("Could not activate account.")
        access=""; accessUntil=0; retryAfter=0; evidence.reset()
    }
    fun authorizationDate(c: Context)=prefs(c).getString("authorized_date",null)
    fun renewalStatus(c: Context): String {
        if(prefs(c).getBoolean("renew_required",false)) return "Authorization must be renewed."
        val date=authorizationDate(c) ?: return "Original authorization date unknown. Renew to establish a date."
        val expiry=SpotifyRenewal.estimatedExpiry(date)
        return "Estimated renewal date: $expiry"
    }
    fun syncReminderDate(c:Context) {
        val a=savedAccount(c) ?: return; val date=authorizationDate(c) ?: return; val mail=InteractiveSettings.mail(c) ?: return
        runCatching { kotlinx.coroutines.runBlocking { val m=PhotoMailer(mail); val ids=m.reminderRecipients(a.id); if(ids.isNotEmpty()) m.saveReminder(a,date,ids.toList()) } }.onFailure { lastMonitor="Account saved; reminder synchronization failed. Open reminder settings to retry." }
    }
    fun needsRenewal(c:Context)=prefs(c).getBoolean("renew_required",false)
    fun warning(c:Context):String? = if(needsRenewal(c)) "Spotify authorization needs renewal. Open Settings to scan a new code." else authorizationDate(c)?.let { SpotifyRenewal.warning(it) }
    private fun clearSelection(c: Context) { prefs(c).edit().remove("playlist").remove("name").putBoolean("enabled",false).apply() }
    private fun rememberAccount(c: Context, account: SpotifyAccount) { prefs(c).edit().putString("account_id",account.id).putString("account_name",account.name).apply() }
    private fun clearPairFiles(c: Context) { listOf("spotify_pair_pending.json","spotify_pair_response.json","spotify_pair_request.json").forEach { privateFile(c,it).delete() } }
    fun disconnect(c: Context) {
        pendingAccount=null; clearPairFiles(c); access=""; accessUntil=0L; evidence.reset()
        val id=savedAccount(c)?.id
        if(id!=null) AtomicFile(accountFile(c,id)).delete()
        AtomicFile(privateFile(c,"spotify_refresh.enc")).delete()
        val editor=prefs(c).edit(); if(id!=null) preferenceKeys.forEach { editor.remove("account_${accountKey(id)}_$it") }; val cleared=editor.putStringSet("accounts",prefs(c).getStringSet("accounts",emptySet()).orEmpty().filterNot { it==id }.toSet()).remove("authorized_date").remove("renew_required").remove("account_id").remove("account_name").remove("playlist").remove("name").putBoolean("enabled",false).commit()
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
        if(old!=null && SpotifyRules.accountChanged(old.id,account.id)) fail("Spotify account identity changed; renew the saved account.")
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
    private val evidence = SpotifyEvidence()
    fun healthEvidence(context: Context) = evidence.snapshot(savedAccount(context)?.id)
    private class Failure(message: String) : Exception(message)
    private fun fail(message: String): Nothing = throw Failure(message)
    fun operationProblem(c: Context, operation: SpotifyOperation, error: Exception): SpotifyOperationProblem {
        val issue=if(needsRenewal(c)) SpotifyIssue.AUTH else if(error is SpotifyOwnershipFailure) SpotifyIssue.NO_DEVICE else spotifyIssue(error)
        val text=when {
            needsRenewal(c) -> "Spotify authorization expired or revoked. Renew in Settings."
            error is SpotifyOwnershipFailure -> "Playback controls not sent: the TV or selected playlist is no longer the active player."
            error is SpotifyStartupVolumeFailure -> "Music startup volume unavailable. Music was not started."
            error is Failure && operation !in setOf(SpotifyOperation.SHUFFLE,SpotifyOperation.REPEAT) -> error.message ?: "${operation.label} could not be confirmed."
            else -> "${operation.label}: ${issue.label}."
        }
        return SpotifyOperationProblem(issue,text)
    }
    fun operationDiagnostic(operation: SpotifyOperation,error: Exception?) {
        SpotifyOperationDiagnostics.emit(operation,error,android.os.SystemClock.elapsedRealtime()) { android.util.Log.i("SpotifyR4",it) }
    }
    fun submit(work: () -> Unit, done: (String?) -> Unit = {}) {
        executor.execute {
            val error = try { work(); null } catch (e: Failure) { e.message ?: "Spotify request failed." }
                catch (e: SpotifyCapabilityFailure) { e.message }
                catch (_: Exception) { "Spotify unavailable. Check network or service and retry." }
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
    fun connected(c: Context) = refreshFile(c).exists()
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
    private fun saveRefresh(c: Context, token: String, destination: File = refreshFile(c)) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE,key()) }
        val data = JSONObject().put("iv",b64(cipher.iv)).put("cipher",b64(cipher.doFinal(token.toByteArray(Charsets.UTF_8)))).toString()
        val file = AtomicFile(destination); val out = file.startWrite()
        try { out.write(data.toByteArray(Charsets.UTF_8)); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
    }
    private fun refresh(c: Context): String {
        if (access.isNotBlank() && android.os.SystemClock.elapsedRealtime() < accessUntil) return access
        val token = try {
            val data = JSONObject(AtomicFile(refreshFile(c)).readFully().toString(Charsets.UTF_8))
            val flags = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(data.getString("iv"),flags))) }
            cipher.doFinal(Base64.decode(data.getString("cipher"),flags)).toString(Charsets.UTF_8)
        } catch (_: Exception) { fail("Connect or renew Spotify in Background Music settings.") }
        val result = try { tokenRequest(mapOf("grant_type" to "refresh_token","refresh_token" to token,"client_id" to CLIENT_ID)) } catch(e: RenewalRequired) { prefs(c).edit().putBoolean("renew_required",true).apply(); fail("Spotify authorization expired or revoked. Renew in Settings.") }
        acceptToken(c,result,token)
        return access
    }

    internal fun cachedAccessForHealth(): String? =
        access.takeIf { it.isNotBlank() && android.os.SystemClock.elapsedRealtime() < accessUntil }

    private class RenewalRequired : Exception()
    private fun tokenRequest(fields: Map<String,String>): JSONObject {
        val form = FormBody.Builder().apply { fields.forEach { (k,v) -> add(k,v) } }.build()
        http.newCall(Request.Builder().url("https://accounts.spotify.com/api/token").post(form).build()).execute().use { r ->
            if (r.code == 400 || r.code == 401) {
                val error=runCatching { JSONObject(r.body?.string().orEmpty()).optString("error") }.getOrDefault("")
                if(error=="invalid_grant" && fields["grant_type"]=="refresh_token") throw RenewalRequired()
                fail("Spotify authorization request declined. Check settings.")
            }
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
        if(savedAccount(c)==null && connected(c)) profile(c)
        archiveActive(c)
        val token=pending.result.optString("refresh_token")
        if(token.isBlank()) fail("Missing refresh token.")
        saveRefresh(c,token,accountFile(c,pending.account.id))
        if(savedAccount(c)?.id!=pending.account.id) activateAccount(c,pending.account)
        rememberAccount(c,pending.account)
        prefs(c).edit().putString("authorized_date",SpotifyRenewal.today()).remove("renew_required").commit()
        evidence.reset()
        access=pending.result.optString("access_token"); accessUntil=android.os.SystemClock.elapsedRealtime()+(pending.result.optLong("expires_in",3600)-60).coerceAtLeast(0)*1000
        archiveActive(c); pendingAccount=null
        lastPlaylistDiscovery="Refresh required"; lastDeviceDiscovery="Refresh required"
    }
    private data class Phone(val session:String,val verifier:String,val until:Long)
    private var phone:Phone?=null
    fun checkRelay(c:Context):String {
        val challenge=b64(MessageDigest.getInstance("SHA-256").digest(random().toByteArray(Charsets.US_ASCII)))
        val response=relay(c,"session",JSONObject().put("challenge",challenge))
        val session=response.getString("session")
        relay(c,"cancel",JSONObject().put("session",session))
        return "Relay reachable and authenticated. Test session cancelled."
    }
    fun renewalSummary(c:Context):String = accounts(c).joinToString("\n\n") { a ->
        val p=prefs(c); val prefix=if(a.id==savedAccount(c)?.id) "" else "account_${accountKey(a.id)}_"
        val date=p.getString(prefix+"authorized_date",null)
        val required=p.getBoolean(prefix+"renew_required",false)
        val estimate=date?.let { runCatching { SpotifyRenewal.estimatedExpiry(it) }.getOrNull() }
        "${a.name}\nAuthorized: ${date ?: "Unknown"}\nEstimated renewal: ${estimate ?: "Unknown — renew to establish date"}\n${if(required) "Renewal required" else "No confirmed authorization failure"}"
    }.ifBlank { "No saved Spotify accounts." }
    fun relayProvisioned(c:Context):Boolean = runCatching { privateFile(c,"spotify_relay.key").readText().trim().matches(Regex("[A-Za-z0-9_-]{43}")) }.getOrDefault(false)
    private fun relay(c:Context,path:String,body:JSONObject):JSONObject {
        val secret=privateFile(c,"spotify_relay.key").takeIf { it.isFile }?.readText()?.trim().orEmpty()
        if(!secret.matches(Regex("[A-Za-z0-9_-]{43}"))) fail("Phone authorization relay key is not provisioned.")
        http.newCall(Request.Builder().url("https://screensaver.thedavisons.ca/v1/$path").header("Authorization","Bearer $secret").post(body.toString().toRequestBody(jsonType)).build()).execute().use { r ->
            if(r.code==401) fail("Phone authorization relay credential rejected. Reprovision the TV relay key.")
            if(r.code==410) return JSONObject().put("status","expired")
            if(!r.isSuccessful) fail("Phone authorization relay unavailable (HTTP ${r.code}).")
            return JSONObject(r.body?.string().orEmpty())
        }
    }
    fun preparePhone(c:Context):String {
        cancelPhone(c); pendingAccount=null
        val verifier=random(); val challenge=b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        val result=relay(c,"session",JSONObject().put("challenge",challenge))
        val url=result.getString("url"); val parsed=url.toHttpUrl()
        if(!parsed.isHttps || parsed.host!="screensaver.thedavisons.ca" || !parsed.encodedPath.startsWith("/start/")) fail("Invalid phone authorization URL.")
        phone=Phone(result.getString("session"),verifier,android.os.SystemClock.elapsedRealtime()+result.getLong("expires_in").coerceIn(1,300)*1000)
        return url
    }
    fun cancelPhone(c:Context) { val p=phone; phone=null; if(p!=null) runCatching { relay(c,"cancel",JSONObject().put("session",p.session)) } }
    fun pollPhone(c:Context):SpotifyAccount? {
        val p=phone ?: fail("No pending phone authorization.")
        if(android.os.SystemClock.elapsedRealtime()>=p.until) { cancelPhone(c); fail("Phone authorization expired. Start again.") }
        val response=relay(c,"poll",JSONObject().put("session",p.session))
        when(response.optString("status")) { "waiting" -> return null; "complete" -> phone=null; else -> { phone=null; fail("Phone authorization declined or expired.") } }
        val result=tokenRequest(mapOf("grant_type" to "authorization_code","code" to response.getString("code"),"redirect_uri" to PHONE_REDIRECT,"client_id" to CLIENT_ID,"code_verifier" to p.verifier))
        val token=result.optString("access_token"); if(token.isBlank() || result.optString("refresh_token").isBlank()) fail("Incomplete authorization.")
        val a=http.newCall(Request.Builder().url("https://api.spotify.com/v1/me").header("Authorization","Bearer $token").build()).execute().use { r ->
            if(!r.isSuccessful) fail("Cannot verify new account. Existing account unchanged.")
            accountFrom(JSONObject(r.body?.string().orEmpty()))
        }
        pendingAccount=Pending(result,a,android.os.SystemClock.elapsedRealtime()); return a
    }
    /** Renew only the selected account; never activate a different phone identity silently. */
    fun confirmRenewal(c:Context, expectedId:String, account:SpotifyAccount) {
        if(savedAccount(c)?.id!=expectedId || account.id!=expectedId) {
            cancelPair(c); fail("Phone signed into a different Spotify account. Existing account preserved; renew using the correct account.")
        }
        confirmPair(c,account); syncReminderDate(c)
    }
    private fun api(c: Context, path: String, method: String = "GET", payload: String = ""): JSONObject? {
        if(waitingForRateLimit()) throw SpotifyCapabilityFailure(SpotifyIssue.RATE_LIMIT,"Spotify request")
        require(path.startsWith("/") && !path.startsWith("//"))
        fun request(token: String) = http.newCall(Request.Builder().url("https://api.spotify.com/v1$path")
            .header("Authorization","Bearer $token").method(method,if(method == "GET") null else payload.toRequestBody(jsonType)).build()).execute()
        var response = request(refresh(c))
        if (response.code == 401) { response.close(); access = ""; response = request(refresh(c)) }
        response.use { r ->
            if (r.code == 429) retryAfter=android.os.SystemClock.elapsedRealtime()+((r.header("Retry-After")?.toLongOrNull() ?: 60L).coerceIn(1L,3600L)*1000L)
            if (!r.isSuccessful) throw SpotifyCapabilityFailure(spotifyHttpIssue(r.code),"Spotify request")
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
        val ticket = evidence.begin(savedAccount(c)?.id,SpotifySignal.PLAYBACK)
        return try {
            val result = readPlayback(c)
            val label = when (result?.playing) {
                true -> "Spotify reported active playback."
                false -> "Spotify reported paused playback."
                null -> "Spotify replied with no active player."
            }
            evidence.finish(ticket,SpotifyReading(label,System.currentTimeMillis()))
            result
        } catch (error: Exception) {
            val failure = SpotifyCapabilityFailure(
                if (needsRenewal(c)) SpotifyIssue.AUTH else spotifyIssue(error),"Playback details")
            evidence.finish(ticket,SpotifyReading(failure.message.orEmpty(),System.currentTimeMillis(),failure.issue))
            throw failure
        }
    }
    private fun readPlayback(c: Context): SpotifyPlayback? {
        val s = api(c,"/me/player") ?: return null
        val item = s.optJSONObject("item"); val artists = item?.optJSONArray("artists")
        val names = if (artists == null) "" else (0 until artists.length()).mapNotNull { artists.optJSONObject(it)?.optString("name") }.joinToString(", ")
        val progress = if (s.has("progress_ms") && !s.isNull("progress_ms")) s.optLong("progress_ms", -1L) else -1L
        val duration = if (item != null && item.has("duration_ms") && !item.isNull("duration_ms")) item.optLong("duration_ms", -1L) else -1L
        return SpotifyPlayback(s.optJSONObject("device")?.optString("id").orEmpty(),s.optJSONObject("context")?.optString("uri").orEmpty(),s.optBoolean("is_playing"),item?.optString("name").orEmpty(),names,s.optString("repeat_state"), if(s.has("shuffle_state") && !s.isNull("shuffle_state")) s.optBoolean("shuffle_state") else null, progress.takeIf { it >= 0 }, duration.takeIf { it >= 0 })
    }
    private fun deviceQuery(id: String) = "device_id=" + java.net.URLEncoder.encode(id,"UTF-8")
    fun resolveTarget(c: Context): SpotifyDevice {
        val list=devices(c); val name=deviceName(c)
        return SpotifyRules.target(list,name) ?: fail(SpotifyRules.targetError(list,name))
    }
    fun start(c: Context, id: String, p: SpotifyPlaylist) { api(c,"/me/player/play?${deviceQuery(id)}","PUT",JSONObject().put("context_uri",p.uri).toString()) }
    fun shuffle(c: Context,id: String,value: Boolean) { api(c,"/me/player/shuffle?state=$value&${deviceQuery(id)}","PUT") }
    fun repeat(c: Context,id: String) { api(c,"/me/player/repeat?state=context&${deviceQuery(id)}","PUT") }
    fun command(c: Context,id: String, action: String) {
        require(action in setOf("pause","play","next","previous"))
        val ticket = evidence.begin(savedAccount(c)?.id,SpotifySignal.CONTROLS)
        try {
            api(c,"/me/player/$action?${deviceQuery(id)}",if(action in setOf("next","previous")) "POST" else "PUT")
            evidence.finish(ticket,SpotifyReading("Spotify accepted the last track control.",System.currentTimeMillis()))
        } catch (error: Exception) {
            val failure = SpotifyCapabilityFailure(
                if (needsRenewal(c)) SpotifyIssue.AUTH else spotifyIssue(error),"Track control")
            evidence.finish(ticket,SpotifyReading(failure.message.orEmpty(),System.currentTimeMillis(),failure.issue))
            throw failure
        }
    }
}
