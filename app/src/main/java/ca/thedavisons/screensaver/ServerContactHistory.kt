package ca.thedavisons.screensaver

import android.content.Context
import coil.decode.DataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object ServerContactHistory {
    private const val PREFS = "server_contact_history"
    private val scopePattern = Regex("[a-f0-9]{64}")

    fun photoContactTime(source: DataSource, at: Long): Long? =
        at.takeIf { source == DataSource.NETWORK }

    suspend fun recordPhoto(context: Context, scope: String, source: DataSource, at: Long) {
        photoContactTime(source, at)?.let { record(context, scope, it) }
    }

    suspend fun record(context: Context, scope: String, at: Long) = withContext(Dispatchers.IO) {
        save(context, scope, at)
    }

    @Synchronized
    private fun save(context: Context, scope: String, at: Long) {
        if (!scopePattern.matches(scope) || at <= 0L) return
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (at > preferences.getLong(scope, 0L)) {
            preferences.edit().putLong(scope, at).apply()
        }
    }

    // Callers already assemble diagnostics on IO.
    fun read(context: Context, scope: String): Long? {
        if (!scopePattern.matches(scope)) return null
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(scope, 0L).takeIf { it > 0L }
    }
}
