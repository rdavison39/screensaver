package ca.thedavisons.screensaver

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class R6R5StoreInstrumentedTest {
    @Test fun additiveMigrationRetainsLegacyExposureAndCycleRestores() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="smart-r5-test-"+UUID.randomUUID()
        val photos=listOf(SmartPhoto("a","one",0,null),SmartPhoto("b","two",0,null),SmartPhoto("c","three",0,null))
        val ids=photos.map { it.id }; val settings=SmartSettings()
        try {
            SmartStore(context,name).use { store ->
                store.publish("scope",emptyMap(),photos,10,10)
                val engine=store.load("scope",ids).rotation
                val choice=requireNotNull(engine.choose(settings,emptySet()))
                store.record("scope",choice.photo.id,engine.displayed(choice,false,null),256)
                // Simulate the existing R4 version-1 schema with intact original tables.
                store.writableDatabase.execSQL("DROP TABLE smart_cycle")
            }
            SmartStore(context,name).use { store ->
                assertEquals(1,store.writableDatabase.version)
                val engine=store.load("scope",ids).rotation
                assertEquals(PhotoCycleProgress(3,1,1),engine.progress())
                repeat(2) {
                    val choice=requireNotNull(engine.choose(settings,emptySet()))
                    store.record("scope",choice.photo.id,engine.displayed(choice,false,null),256)
                }
                val next=requireNotNull(engine.choose(settings,emptySet()))
                assertTrue(next.nextCycle)
                store.record("scope",next.photo.id,engine.displayed(next,false,null),256)
            }
            SmartStore(context,name).use { store ->
                assertEquals(PhotoCycleProgress(3,1,2),store.load("scope",ids).rotation.progress())
                assertTrue(store.diagnostics("scope",ids.toSet()).contains("Successfully displayed: 4 | Unique eligible photos shown: 3"))
                assertEquals("0",store.cycleDetails("scope",ids.toSet())["Automatic premature repeats since R5"])
                assertEquals(PhotoCycleProgress(3,0,1),store.load("other",ids).rotation.progress())
            }
        } finally { context.deleteDatabase(name) }
    }
}
