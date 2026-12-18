package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class R6R5RotationTest {
    private val settings=SmartSettings()
    private fun photos(n:Int)= (0 until n).map { SmartPhoto("p$it","event-${it/16}",it/40,null) }
    @Test fun completeLargeLibraryCycleWithMigratedExposure() {
        val photos=photos(47_315)
        val old=photos.take(11_898).mapIndexed { i,p -> p.id to (i+1L) }.toMap()
        val seen=old.keys.toMutableSet()
        val engine=SmartRotation(photos,old,initialSequence=11_898)
        assertEquals(PhotoCycleProgress(47_315,11_898,1),engine.progress())
        repeat(47_315-11_898) {
            val choice=requireNotNull(engine.choose(settings,emptySet()))
            assertTrue(seen.add(choice.photo.id))
            assertFalse(engine.displayed(choice,false,null).prematureRepeat)
        }
        assertEquals(47_315,engine.progress().seen)
        assertNull(engine.choose(settings,emptySet(),allowNewCycle=false))
        val next=requireNotNull(engine.choose(settings,emptySet()))
        assertTrue(next.nextCycle)
        assertEquals(1,engine.progress().number)
        val result=engine.displayed(next,false,null)
        assertEquals(2,result.cycle)
        assertEquals(47_315L,result.cycleStart)
        assertEquals(1,engine.progress().seen)
    }
    @Test fun restartAfterWrapUsesPersistedBoundaryNotLifetimeSeen() {
        val engine=SmartRotation(photos(3),mapOf("p0" to 9L,"p1" to 8L,"p2" to 7L),initialSequence=9,initialCycle=2,initialCycleStart=8)
        assertEquals(PhotoCycleProgress(3,1,2),engine.progress())
        assertNotEquals("p0",engine.choose(settings,emptySet())?.photo?.id)
    }
    @Test fun pairedFrameNeverWrapsUntilNextPrimary() {
        val engine=SmartRotation(photos(2),mapOf("p0" to 1L),initialSequence=1)
        val first=requireNotNull(engine.choose(settings,emptySet()))
        assertEquals("p1",first.photo.id); engine.displayed(first,false,null)
        assertNull(engine.choose(settings,setOf("p1"),primary="p1",allowNewCycle=false))
        val second=requireNotNull(engine.choose(settings,setOf("p1")))
        assertEquals("p0",second.photo.id); assertTrue(second.nextCycle)
    }
    @Test fun offlineFreshPreferredAndExhaustedCacheDoesNotWrap() {
        val engine=SmartRotation(photos(3),mapOf("p0" to 1L),initialSequence=1)
        val first=requireNotNull(engine.choose(settings,emptySet(),setOf("p0","p1")))
        assertEquals("p1",first.photo.id); engine.displayed(first,true,null)
        val repeat=requireNotNull(engine.choose(settings,emptySet(),setOf("p0","p1")))
        assertTrue(engine.displayed(repeat,true,null).offlineRepeat)
        assertEquals(PhotoCycleProgress(3,2,1),engine.progress())
        assertEquals("p2",engine.choose(settings,emptySet())?.photo?.id)
    }
    @Test fun blockedFreshAssetCannotForceCycleWrapOrRepeat() {
        val engine=SmartRotation(photos(3),mapOf("p0" to 1L,"p1" to 2L),initialSequence=2)
        assertNull(engine.choose(settings,setOf("p2")))
        val retry=requireNotNull(engine.choose(settings,emptySet())); engine.rejected(retry.photo.id)
        assertEquals("p2",engine.choose(settings,emptySet())?.photo?.id)
        assertEquals(2,engine.progress().seen)
    }
    @Test fun newInventoryAssetRemainsUnseenEvenAfterPriorFullCycle() {
        val engine=SmartRotation(photos(4),mapOf("p0" to 1L,"p1" to 2L,"p2" to 3L),initialSequence=3)
        val new=requireNotNull(engine.choose(settings,emptySet()))
        assertEquals("p3",new.photo.id); assertFalse(new.nextCycle)
    }
    @Test fun videosDeferUnavailableFreshAndRejectStalePrefetch() {
        val rotation=VideoRotation(listOf("a"),"a",listOf("a")); val pool=setOf("a","b")
        assertNull(rotation.select(pool,setOf("b"),emptySet(),Random(1)))
        assertNull(rotation.select(pool,emptySet(),setOf("b"),Random(1)))
        val reservation=requireNotNull(rotation.select(pool,emptySet(),emptySet(),Random(1)))
        assertTrue(rotation.valid(reservation,pool,true)); assertEquals("b",reservation.asset)
        rotation.present(reservation); assertFalse(rotation.valid(reservation,pool,true))
        assertNull(rotation.select(pool,emptySet(),emptySet(),Random(1),false))
        val next=requireNotNull(rotation.select(pool,emptySet(),emptySet(),Random(1),true))
        assertTrue(next.newCycle); assertFalse(rotation.valid(next,pool+"c",true)); assertFalse(rotation.valid(next,pool,false))
    }
    @Test fun eightHundredVideosAcrossRestartsHaveNoEarlyRepeats() {
        val ids=(0 until 800).map { "v$it" }.toSet(); val seen=mutableSetOf<String>()
        var rotation=VideoRotation()
        repeat(800) { index ->
            if(index%31==0) rotation=VideoRotation(rotation.seen,rotation.last,rotation.recent,rotation.cycle)
            val next=requireNotNull(rotation.select(ids,emptySet(),emptySet(),Random(index)))
            assertFalse(next.fallback); assertFalse(next.newCycle); assertTrue(seen.add(next.asset)); rotation.present(next)
        }
        assertEquals(800,rotation.seen.size)
        assertTrue(requireNotNull(rotation.select(ids,emptySet(),emptySet(),Random(0))).newCycle)
    }
    @Test fun rampDefaultAndUserDurationsDoNotChangeTotal() {
        assertEquals(2000L,CinematicEnding.duration(true,2000,10_000))
        assertEquals(2000L,CinematicEnding.duration(true,999,10_000))
        for(ms in CinematicEnding.durations) assertEquals(ms.toLong(),CinematicEnding.duration(true,ms,10_000))
        assertEquals(0L,CinematicEnding.duration(false,2000,10_000))
        assertEquals(1f,CinematicEnding.speed(1f,8000,10_000,2000),.00001f)
        assertEquals(.625f,CinematicEnding.speed(1f,9000,10_000,2000),.00001f)
        assertEquals(.25f,CinematicEnding.speed(1f,10_000,10_000,2000),.00001f)
    }
    @Test fun shortClipClampsEndingAndRespectsBaseSpeed() {
        assertEquals(1000L,CinematicEnding.duration(true,4000,2000))
        assertEquals(.5f,CinematicEnding.speed(.5f,1000,2000,1000),.00001f)
        assertEquals(.375f,CinematicEnding.speed(.5f,1500,2000,1000),.00001f)
        assertEquals(.25f,CinematicEnding.speed(.5f,2000,2000,1000),.00001f)
    }
    @Test fun measuredSourceTimeDiffersFromScreenTimeAndPauseDoesNotCount() {
        val clock=VideoClock(10_000,1f); clock.restartObservation(0); clock.observe(0,0,true)
        var position=0.0
        for(i in 1..90) {
            position += 100*CinematicEnding.speed(1f,i*100L-50,10_000,2000)
            clock.observe(i*100L,position.toLong(),true)
        }
        assertEquals(9000L,clock.elapsed)
        clock.restartObservation(20_000); clock.observe(20_000,position.toLong(),true)
        for(i in 91..100) {
            position+=100*CinematicEnding.speed(1f,i*100L-50,10_000,2000)
            clock.observe(20_000+(i-90)*100L,position.toLong(),true)
        }
        assertTrue(clock.ended()); assertEquals(10_000L,clock.elapsed)
        assertTrue(clock.sourceProgress in 9249L..9251L)
    }
    @Test fun rejectedCinematicSpeedRestoresBaseOnce() {
        val requests=mutableListOf<Float>()
        assertFalse(CinematicEnding.applySpeed(.25f,.75f) { speed -> requests.add(speed); if(speed==.25f) null else speed })
        assertEquals(listOf(.25f,.75f),requests)
        assertTrue(CinematicEnding.applySpeed(.5f,1f) { it })
    }
    @Test fun opportunityHasOneTerminalOutcomeAndCountersDoNotInventRate() {
        val ledger=VideoOpportunity(); assertTrue(ledger.begin()); assertFalse(ledger.begin())
        assertEquals(OpportunityEnd.DEFERRED,ledger.end(OpportunityEnd.DEFERRED)); assertNull(ledger.end(OpportunityEnd.FAILED))
        assertTrue(ledger.begin()); assertEquals(OpportunityEnd.PLAYED,ledger.end(OpportunityEnd.PLAYED))
        val counts=OpportunityCounts().add(OpportunityEnd.DEFERRED).add(OpportunityEnd.PLAYED).add(OpportunityEnd.FAILED)
        assertEquals(3L,counts.finalized)
        assertEquals("4",counts.detail(true)["Scheduled video opportunities since R5"])
        assertEquals("33.3%",counts.detail(false)["Successful opportunities"])
        assertTrue(OpportunityCounts().detail(false).getValue("Successful opportunities").startsWith("Unknown"))
    }
}
