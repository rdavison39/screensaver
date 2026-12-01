package ca.thedavisons.screensaver

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShufflePersistenceTest {
    @Test
    fun test002ReopenedDatabaseResumesTheCurrentCycle() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scope = UUID.randomUUID().toString()
        val inventory = List(20) { "photo-$it" }
        try {
            val first = ShuffleDatabase(context).use { db ->
                val rotation = ShuffleRotation(db.progress(scope)).apply { reconcile(inventory) }
                List(7) { checkNotNull(rotation.nextPrimary()).also { rotation.displayed(it) } }
            }
            ShuffleDatabase(context).use { db ->
                val store = db.progress(scope)
                val resumed = ShuffleRotation(store).apply { reconcile(inventory) }
                repeat(13) {
                    val id = checkNotNull(resumed.nextPrimary())
                    assertFalse(id in first)
                    resumed.displayed(id)
                }
                assertEquals(inventory.toSet(), store.read().used)
            }
        } finally {
            ShuffleDatabase(context).use { db ->
                db.writableDatabase.delete("used", "source = ?", arrayOf(scope))
                db.writableDatabase.delete("last_frame", "source = ?", arrayOf(scope))
            }
        }
    }
}
