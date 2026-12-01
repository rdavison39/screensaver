package ca.thedavisons.screensaver.immich

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import ca.thedavisons.screensaver.shuffleScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class InventorySnapshot(val ids: List<String>, val savedAt: Long)

internal class InventoryDatabase(context: Context): SQLiteOpenHelper(context, "photo_inventory.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE inventory (source TEXT NOT NULL, position INTEGER NOT NULL, asset TEXT NOT NULL, PRIMARY KEY(source, position))")
        db.execSQL("CREATE TABLE snapshots (source TEXT PRIMARY KEY, saved INTEGER NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    fun read(config: DiscoveryConfig): InventorySnapshot? {
        val key = config.shuffleScope() ?: return null
        val sql = "SELECT snapshots.saved, inventory.asset FROM snapshots " +
            "LEFT JOIN inventory ON inventory.source = snapshots.source " +
            "WHERE snapshots.source = ? ORDER BY inventory.position"
        return readableDatabase.rawQuery(sql, arrayOf(key)).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val saved = cursor.getLong(0)
            val ids = buildList {
                do {
                    if (!cursor.isNull(1)) add(cursor.getString(1))
                } while (cursor.moveToNext())
            }
            InventorySnapshot(ids, saved)
        }
    }
    suspend fun replace(config: DiscoveryConfig, ids: List<String>): Long {
        val key = requireNotNull(config.shuffleScope())
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("inventory", "source=?", arrayOf(key))
            db.compileStatement("INSERT INTO inventory VALUES (?,?,?)").use { stmt ->
                ids.forEachIndexed { i, id ->
                    if (i % 128 == 0) currentCoroutineContext().ensureActive()
                    stmt.bindString(1,key); stmt.bindLong(2,i.toLong()); stmt.bindString(3,id); stmt.executeInsert()
                }
            }
            val savedAt = System.currentTimeMillis()
            db.execSQL("INSERT OR REPLACE INTO snapshots VALUES (?,?)", arrayOf<Any>(key, savedAt))
            currentCoroutineContext().ensureActive()
            db.setTransactionSuccessful()
            return savedAt
        } finally { db.endTransaction() }
    }
}
