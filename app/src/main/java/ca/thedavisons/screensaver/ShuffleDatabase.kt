package ca.thedavisons.screensaver

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import ca.thedavisons.screensaver.immich.DiscoveryConfig
import java.security.MessageDigest

internal class ShuffleDatabase(context: Context) :
    SQLiteOpenHelper(context, "photo_rotation.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE used (source TEXT NOT NULL, asset TEXT NOT NULL, PRIMARY KEY(source, asset))")
        db.execSQL("CREATE TABLE last_frame (source TEXT PRIMARY KEY, primary_asset TEXT NOT NULL, companion_asset TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun progress(source: String): ShuffleProgressStore = object : ShuffleProgressStore {
        private val args = arrayOf(source)

        override fun read(): ShuffleProgress {
            val db = readableDatabase
            val used = db.rawQuery("SELECT asset FROM used WHERE source = ?", args).use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
            val last = db.rawQuery(
                "SELECT primary_asset, companion_asset FROM last_frame WHERE source = ?", args
            ).use { cursor ->
                if (cursor.moveToFirst()) listOfNotNull(cursor.getString(0), cursor.getString(1))
                else emptyList()
            }
            return ShuffleProgress(used, last)
        }

        override fun beginCycle() {
            writableDatabase.delete("used", "source = ?", args)
        }

        override fun record(newlyUsed: Set<String>, frame: List<String>) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                for (asset in newlyUsed) {
                    db.insertOrThrow("used", null, ContentValues().apply {
                        put("source", source)
                        put("asset", asset)
                    })
                }
                db.replaceOrThrow("last_frame", null, ContentValues().apply {
                    put("source", source)
                    put("primary_asset", frame.first())
                    put("companion_asset", frame.getOrNull(1))
                })
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }
}

internal fun DiscoveryConfig.shuffleScope(): String? {
    val auth = auth ?: return null
    val digest = MessageDigest.getInstance("SHA-256")
    fun add(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        digest.update(bytes.size.toString().toByteArray(Charsets.US_ASCII))
        digest.update(':'.code.toByte())
        digest.update(bytes)
    }
    add(auth.serverUrl)
    // The API key identifies the configured account without storing the credential.
    add(auth.apiKey)
    if (source == ca.thedavisons.screensaver.immich.PhotoSource.ALBUMS) albums.distinct().sorted().forEach(::add)
    else add("source:${source.name}")
    return digest.digest().joinToString("") { "%02x".format(it) }
}
