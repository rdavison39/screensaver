package ca.thedavisons.screensaver

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class MailSettings(val url: String, val pin: String, val token: String) {
    fun valid(): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty() &&
            parsed.encodedPath == "/" && parsed.query == null && parsed.fragment == null &&
            pin.matches(Regex("[0-9a-fA-F]{64}")) && token.matches(Regex("[0-9a-fA-F]{64}"))
    }
}
internal object InteractiveSettings {
    private fun prefs(c: Context) = c.getSharedPreferences("interactive_private", Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, value: Boolean) { prefs(c).edit().putBoolean("enabled", value).apply() }
    fun mail(c: Context): MailSettings? = prefs(c).let {
        MailSettings(it.getString("url", "").orEmpty(), it.getString("pin", "").orEmpty(),
            it.getString("token", "").orEmpty()).takeIf(MailSettings::valid)
    }
    fun saveMail(c: Context, value: MailSettings) {
        require(value.valid()); prefs(c).edit().putString("url", value.url).putString("pin", value.pin)
            .putString("token", value.token).apply()
    }
    fun clearMail(c: Context) { prefs(c).edit().remove("url").remove("pin").remove("token").apply() }
}
