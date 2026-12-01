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
        val db = readableDatabase
        val saved = db.rawQuery("SELECT saved FROM snapshots WHERE source=?", arrayOf(key)).use { if (it.moveToFirst()) it.getLong(0) else null } ?: return null
        val ids = db.rawQuery("SELECT asset FROM inventory WHERE source=? ORDER BY position", arrayOf(key)).use { c ->
            buildList { while(c.moveToNext()) add(c.getString(0)) }
        }
        return InventorySnapshot(ids, saved)
    }
    suspend fun replace(config: DiscoveryConfig, ids: List<String>) {
        val key = config.shuffleScope() ?: return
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
            db.execSQL("INSERT OR REPLACE INTO snapshots VALUES (?,?)", arrayOf<Any>(key,System.currentTimeMillis()))
            currentCoroutineContext().ensureActive()
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
