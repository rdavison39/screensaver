package ca.thedavisons.screensaver

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class SmartStoreInstrumentedTest {
    @Test fun failedDisplayTransactionRollsBackExposureAndAllowsNextWrite() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="smart-test-rollback-"+UUID.randomUUID()
        val photos=listOf(SmartPhoto("a","event-a",0,null),SmartPhoto("b","event-b",0,null))
        try {
            SmartStore(context,name).use { store ->
                store.publish("one",emptyMap(),photos,10,10)
                val engine=store.load("one",photos.map(SmartPhoto::id)).rotation
                val a=requireNotNull(engine.choose(SmartSettings(),emptySet(),setOf("a")))
                val first=engine.displayed(a,true,null)
                store.record("one","a",first,256)
                try {
                    store.record("one","b",first,256) // same slot violates recent primary key
                    fail("Expected duplicate-slot transaction to fail")
                } catch (_: android.database.SQLException) { }
                val after=store.diagnostics("one",setOf("a","b"))
                assertTrue(after.contains("Successfully displayed: 1 | Unique eligible photos shown: 1"))
                val b=requireNotNull(engine.choose(SmartSettings(),emptySet(),setOf("b")))
                store.record("one","b",engine.displayed(b,true,null),256)
                assertTrue(store.diagnostics("one",setOf("a","b")).contains("Successfully displayed: 2 | Unique eligible photos shown: 2"))
            }
        } finally { context.deleteDatabase(name) }
    }

    @Test fun publishAndRestoreAreScopedAndPreserveVisibleExposure() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="smart-test-"+UUID.randomUUID()
        val photos=listOf(SmartPhoto("a","event-a",0,"dupe"),SmartPhoto("b","event-b",0,"dupe"),
            SmartPhoto("c","event-c",0,null))
        try {
            SmartStore(context,name).use {
                it.publish("one",emptyMap(),photos,10,10)
                val engine=it.load("one",photos.map(SmartPhoto::id)).rotation
                val shown=requireNotNull(engine.choose(SmartSettings(),emptySet(),setOf("a")))
                it.record("one","a",engine.displayed(shown,true,null),256)
            }
            SmartStore(context,name).use {
                val restored=it.load("one",photos.map(SmartPhoto::id)).rotation
                assertEquals("c",restored.choose(SmartSettings(),setOf("a"),setOf("b","c"),"a")?.photo?.id)
                assertTrue(it.diagnostics("one",setOf("a","b","c")).contains("Successfully displayed: 1"))
                assertTrue(it.diagnostics("two",setOf("a","b","c")).contains("Successfully displayed: 0"))
                assertTrue(it.eventMap("two").isEmpty())
            }
        } finally { context.deleteDatabase(name) }
    }
}
