package ca.thedavisons.screensaver

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ca.thedavisons.screensaver.immich.DiscoveryConfig
import ca.thedavisons.screensaver.immich.ImmichAuthConfig
import ca.thedavisons.screensaver.immich.InventoryDatabase
import ca.thedavisons.screensaver.immich.PhotoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class Build005StorageTest {
    @get:Rule val temporary = TemporaryFolder(
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
    )

    private fun isolatedContext(): Context {
        val directory = temporary.newFolder()
        return object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getDatabasePath(name: String): File = File(directory, name)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?) =
                SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?,
                errorHandler: DatabaseErrorHandler?) =
                SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).path, factory, errorHandler)
        }
    }

    @Test fun diagnosticCountsAreScopedAndClearPreservesInventoryAndShuffle() = runBlocking {
        val context = isolatedContext()
        val config = DiscoveryConfig(
            ImmichAuthConfig("https://example.invalid/private", "test-secret-marker"),
            emptyList(), true, PhotoSource.ALL
        )
        val scope = checkNotNull(config.shuffleScope())
        val otherScope = checkNotNull(config.copy(source = PhotoSource.PEOPLE).shuffleScope())
        val cache = PhotoCache(temporary.newFolder())
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        try {
            for ((key, id) in listOf(scope to "a", scope to "removed", otherScope to "other")) {
                assertTrue(cache.put(key, id, cache.generation()) { bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it) })
            }
        } finally {
            bitmap.recycle()
        }
        InventoryDatabase(context).use { it.replace(config, listOf("a", "b")) }
        try {
            InventoryDatabase(context).use { it.replace(config, object : AbstractList<String>() {
                override val size = 2
                override fun get(index: Int): String = if (index == 0) "partial" else throw CancellationException()
            }) }
            fail("Expected interrupted write")
        } catch (_: CancellationException) {
            InventoryDatabase(context).use { assertEquals(listOf("a", "b"), it.read(config)?.ids) }
        }
        ShuffleDatabase(context).use { it.progress(scope).record(setOf("a"), listOf("a")) }

        val report = DiagnosticReport.create(context, config, cache)
        assertEquals("2", report.inventory)
        assertTrue(report.details.contains("Stored photographs: 3 of 100"))
        assertTrue(report.details.contains("eligible for this source: 1"))
        assertTrue(report.details.contains("Shuffle displayed: 1 of 2"))
        for (privateValue in listOf("example.invalid", "test-secret-marker", scope, otherScope)) {
            assertFalse(report.details.contains(privateValue))
        }
        assertTrue(cache.clear())
        assertTrue(DiagnosticReport.create(context, config, cache).details.contains("Stored photographs: 0 of 100"))
        InventoryDatabase(context).use { assertEquals(listOf("a", "b"), it.read(config)?.ids) }
        ShuffleDatabase(context).use { assertEquals(setOf("a"), it.progress(scope).read().used) }
    }

    @Test fun versionOneRotationDatabaseMigratesInPlace() {
        val context = isolatedContext()
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("photo_rotation.db"), null).use {
            it.execSQL("CREATE TABLE used (source TEXT NOT NULL, asset TEXT NOT NULL, PRIMARY KEY(source, asset))")
            it.execSQL("CREATE TABLE last_frame (source TEXT PRIMARY KEY, primary_asset TEXT NOT NULL, companion_asset TEXT)")
            it.execSQL("INSERT INTO used VALUES ('scope', 'photo')")
            it.execSQL("INSERT INTO last_frame VALUES ('scope', 'photo', NULL)")
            it.version = 1
        }
        ShuffleDatabase(context).use {
            val store = it.progress("scope")
            assertEquals(ShuffleProgress(setOf("photo"), listOf("photo"), 1), store.read())
            store.beginCycle()
            assertEquals(ShuffleProgress(emptySet(), listOf("photo"), 2), store.read())
        }
    }
}
