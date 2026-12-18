package ca.thedavisons.screensaver

import android.content.SharedPreferences
import ca.thedavisons.screensaver.immich.ImmichAuthConfig
import ca.thedavisons.screensaver.immich.VideoScope
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONArray
import kotlin.random.Random

class R6R7VideoRecoveryTest {
    private fun key(n: Int) = n.toString(16).padStart(64,'0')

    private fun preferences(values: MutableMap<String,Any>): SharedPreferences {
        lateinit var editor: SharedPreferences.Editor
        val loader=SharedPreferences::class.java.classLoader
        editor=Proxy.newProxyInstance(loader,arrayOf(SharedPreferences.Editor::class.java)) { _,method,args ->
            when(method.name) {
                "putString" -> { values[args!![0] as String]=args[1]!!; editor }
                "remove" -> { values.remove(args!![0] as String); editor }
                "apply" -> null
                "commit" -> true
                else -> throw IllegalStateException(method.name)
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(loader,arrayOf(SharedPreferences::class.java)) { _,method,args ->
            when(method.name) {
                "getString","getLong" -> values[args!![0] as String] ?: args[1]
                "edit" -> editor
                else -> throw IllegalStateException(method.name)
            }
        } as SharedPreferences
    }

    @Test fun productionTailDefersWithoutCountingFailedVideosAsSeen() {
        val seen=(0 until 1104).map(::key)
        val incompatible=(1104 until 1111).map(::key).toSet()
        val troubled=(1111 until 1114).map(::key).toSet()
        val eligible=(seen.toSet()+troubled)
        val rotation=VideoRotation(seen)
        assertEquals(1114,eligible.size+incompatible.size)
        assertNull(rotation.select(eligible,troubled,emptySet(),Random(1),false))
        assertNull(rotation.select(eligible,troubled,emptySet(),Random(1),true))
        val deferred=troubled
        val rollover=rotation.select(eligible,troubled,emptySet(),Random(1),true,deferred)!!
        assertTrue(rollover.newCycle)
        assertTrue(rollover.asset in seen)
        assertEquals(1104,rotation.seen.size) // reservation alone spends no history
        assertTrue(rotation.valid(rollover,eligible,true,deferred))
        rotation.present(rollover)
        assertEquals(2,rotation.cycle)
        assertEquals(setOf(rollover.asset),rotation.seen)
        val next=rotation.select(eligible,troubled,emptySet(),Random(2),true,deferred)!!
        assertFalse(next.newCycle)
        assertNotEquals(rollover.asset,next.asset)
        assertTrue(troubled.none { it in rotation.seen })
        assertTrue(incompatible.none { it in rotation.seen })
    }

    @Test fun temporaryUnavailabilityRecoversBeforeAnyRepeat() {
        val pool=(0 until 5).map(::key).toSet()
        assertNull(VideoRotation().select(pool,pool,emptySet(),Random(1),true,pool))
        val rotation=VideoRotation(pool.take(3))
        val blocked=pool-rotation.seen
        assertNull(rotation.select(pool,blocked,emptySet(),Random(1),true))
        val recovered=blocked.first()
        val selection=rotation.select(pool,blocked-recovered,emptySet(),Random(2),true)!!
        assertEquals(recovered,selection.asset)
        assertFalse(selection.newCycle)
        rotation.present(selection)
        assertEquals(1,rotation.cycle)
        assertEquals(blocked-recovered, pool-rotation.seen)
    }

    @Test fun intelligentFootageCoversLongSourceBeforeReusingIt() {
        val rng=Random(27)
        var history=emptyList<SourceSpan>()
        repeat(20) {
            val before=history.sumOf { it.length }
            if (before < 180_000L) {
                val chosen=chooseVideoSpan(180_000,10_000,VideoShortPolicy.read("normal",2),
                    VideoClipStart.INTELLIGENT,history,rng)
                history=mergeSourceSpans(listOf(chosen)+history)
                assertTrue(history.sumOf { it.length } > before)
            }
        }
        assertEquals(180_000L,history.sumOf { it.length })
        val reused=chooseVideoSpan(180_000,10_000,VideoShortPolicy.read("normal",2),
            VideoClipStart.INTELLIGENT,history,rng)
        assertTrue(history.any(reused::overlaps))
    }

    @Test fun mergedHistoryRetainsOldCoverageAndMeasuredSlowMotionProgress() {
        val old=(0 until 1200).map { SourceSpan(it*10_000L,10_000L) }
        val migrated=mergeSourceSpans(listOf(SourceSpan(4_000,5_000))+old)
        assertEquals(1,migrated.size)
        assertEquals(12_000_000L,migrated.single().length)
        val clock=VideoClock(10_000,0.5f)
        clock.observe(1_000,0,true)
        clock.observe(2_000,500,true)
        clock.observe(3_000,900,true)
        assertEquals(900L,clock.sourceProgress)
        assertEquals(SourceSpan(10_000,900),observedCoverage(10_000,clock.sourceProgress,20_000))
    }

    @Test fun existingFootageHistoryAbove1024AndDeferredStateSurviveRestart() {
        val values=mutableMapOf<String,Any>()
        val prefs=preferences(values)
        val scope=VideoScope(ImmichAuthConfig("https://example.invalid","synthetic"),null,false)
        val first=VideoSpanStore(prefs)
        first.activate(scope)
        first.displayed("seed",SourceSpan(0,1000),false)
        val library=values.getValue("spans:keys") as String
        val rows=JSONArray()
        repeat(1100) { rows.put(JSONArray().put(key(it)).put(JSONArray().put(JSONArray().put(0).put(1000)))) }
        values["spans:$library"]=rows.toString()
        val restarted=VideoSpanStore(prefs)
        restarted.activate(scope)
        assertEquals(1100,restarted.footageStats().videos)
        assertEquals(1_100_000L,restarted.footageStats().coveredMs)
        val now=System.currentTimeMillis()
        restarted.markDeferred("unavailable",now)
        val again=VideoSpanStore(prefs)
        again.activate(scope)
        assertEquals(1,again.deferredAssets(now).size)
        assertTrue(again.deferredAssets(now+31*60_000L).isEmpty())
    }

    @Test fun mergedThreeMinuteAndPartialFootageRoundTripAcrossRestarts() {
        val values=mutableMapOf<String,Any>()
        val prefs=preferences(values)
        val scope=VideoScope(ImmichAuthConfig("https://example.invalid","synthetic"),null,false)
        val first=VideoSpanStore(prefs)
        first.activate(scope)
        repeat(18) { first.displayed("long",SourceSpan(it*10_000L,10_000L),false) }
        first.displayed("partial",SourceSpan(20_000,2_500),false)
        first.displayed("partial",SourceSpan(20_000,5_000),true)
        first.displayed("partial",SourceSpan(40_000,2_000),false)
        val restarted=VideoSpanStore(prefs)
        restarted.activate(scope)
        assertEquals(listOf(SourceSpan(0,180_000)),restarted.recent("long"))
        assertEquals(setOf(SourceSpan(20_000,5_000),SourceSpan(40_000,2_000)),
            restarted.recent("partial").toSet())
        restarted.displayed("long",SourceSpan(180_000,10_000),false)
        restarted.displayed("partial",SourceSpan(40_000,5_000),true)
        val again=VideoSpanStore(prefs)
        again.activate(scope)
        assertEquals(listOf(SourceSpan(0,190_000)),again.recent("long"))
        assertEquals(setOf(SourceSpan(20_000,5_000),SourceSpan(40_000,5_000)),
            again.recent("partial").toSet())
    }

    @Test fun footageReloadRejectsCorruptOutOfBoundsWithoutLosingValidLongInterval() {
        val values=mutableMapOf<String,Any>()
        val prefs=preferences(values)
        val scope=VideoScope(ImmichAuthConfig("https://example.invalid","synthetic"),null,false)
        val first=VideoSpanStore(prefs)
        first.activate(scope)
        first.displayed("long",SourceSpan(0,180_000),false)
        val library=values.getValue("spans:keys") as String
        val hash=first.asset("long")
        values["spans:$library"]=JSONArray().put(JSONArray().put(hash).put(JSONArray()
            .put(JSONArray().put(0).put(180_000))
            .put(JSONArray().put(86_400_000).put(1))
            .put(JSONArray().put(-1).put(50)))).toString()
        val restarted=VideoSpanStore(prefs)
        restarted.activate(scope)
        assertEquals(listOf(SourceSpan(0,180_000)),restarted.recent("long"))
    }

    @Test fun incompatibleMediaReentersOnlyAfterConfirmedServiceUpgrade() {
        val values=mutableMapOf<String,Any>()
        val prefs=preferences(values)
        val scope=VideoScope(ImmichAuthConfig("https://example.invalid","synthetic"),null,false)
        val before=VideoSpanStore(prefs)
        before.activate(scope)
        val now=System.currentTimeMillis()
        before.markIncompatible("legacy",now)
        val key=before.asset("legacy")
        values["incompatible:keys"]=key
        values["incompatible:$key"]=now+6*60*60_000L
        val restarted=VideoSpanStore(prefs)
        restarted.activate(scope)
        assertTrue(restarted.incompatible("legacy",now+1))
        restarted.recheckCompatibility("2.10.0-dev1-r6-r3")
        assertTrue(restarted.incompatible("legacy",now+1))
        restarted.recheckCompatibility("2.10.0-dev1-r6-r7")
        assertFalse(restarted.incompatible("legacy",now+1))
        val after=VideoSpanStore(prefs)
        after.activate(scope)
        assertFalse(after.incompatible("legacy",now+1))
    }

    @Test fun preparedAutomaticClipRemainsEligibleForFirstPhotoHandoff() {
        val short=PreparedMedia(null,null,0,1933,1933,false,"synthetic")
        assertTrue(preparedBelowMinimum(short,2000))
        assertFalse(preparedBelowMinimum(short,0))
        assertFalse(preparedBelowMinimum(short.copy(sourceDuration=5_000),2_000))
        assertFalse(preparedBelowMinimum(short.copy(sourceDuration=null),2_000))
        assertFalse(preparedBelowMinimum(short.copy(span=2500,sourceDuration=2500),2000))
        val cadence=VideoCadence()
        cadence.beginPhotoDisplay()
        cadence.visible("photo-a",true)
        assertTrue(cadence.lookahead(2,1))
        val rotation=VideoRotation()
        val eligible=setOf(key(1),key(2))
        val reservation=rotation.select(eligible,emptySet(),emptySet(),Random(5),true)!!
        assertTrue(rotation.valid(reservation,eligible,true))
        assertTrue(rotation.seen.isEmpty())
        cadence.beginPhotoDisplay()
        cadence.visible("photo-b",true)
        assertTrue(cadence.due(2))
        assertTrue(rotation.valid(reservation,eligible,true))
    }
}
