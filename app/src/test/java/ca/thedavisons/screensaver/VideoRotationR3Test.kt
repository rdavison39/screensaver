package ca.thedavisons.screensaver

import ca.thedavisons.screensaver.immich.ImmichAuthConfig
import ca.thedavisons.screensaver.immich.VideoScope
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class VideoRotationR3Test {
    @Test fun emptySingleAndTwoAssetsRemainFair() {
        val rng=Random(3)
        val rotation=VideoRotation()
        assertNull(rotation.select(emptySet(),emptySet(),emptySet(),rng))
        val sole=rotation.select(setOf("a"),emptySet(),emptySet(),rng)!!
        rotation.present(sole)
        assertEquals("a",rotation.select(setOf("a"),emptySet(),emptySet(),rng)?.asset)
        val next=rotation.select(setOf("a","b"),emptySet(),emptySet(),rng)!!
        assertEquals("b",next.asset)
        rotation.present(next)
        val crossing=rotation.select(setOf("a","b"),emptySet(),emptySet(),rng)!!
        assertTrue(crossing.newCycle)
        assertEquals("a",crossing.asset)
        rotation.present(crossing)
        assertEquals(setOf("a"),rotation.seen)
    }

    @Test fun cycleResumesAcrossSessionsAndBeatsSessionLocalBag() {
        val scope=(0 until 80).map { "fixture-$it" }.toSet()
        val before=mutableListOf<String>()
        val after=mutableListOf<String>()
        var state=VideoRotation()
        repeat(16) { session ->
            before += scope.shuffled(Random(session)).take(5)
            state=VideoRotation(state.seen,state.last,state.recent,state.cycle)
            repeat(5) {
                val selection=state.select(scope,emptySet(),emptySet(),Random(session*5+it))!!
                after+=selection.asset
                state.present(selection)
            }
        }
        assertTrue(before.distinct().size < scope.size)
        assertEquals(scope.size,after.distinct().size)
        assertEquals(1,state.cycle)
        println("Synthetic rotation: ${before.distinct().size}/80 session-local distinct vs ${after.distinct().size}/80 durable distinct across 16 sessions")
    }

    @Test fun reservationAndFailureDoNotSpendCycleAndCooldownRetries() {
        val rotation=VideoRotation()
        val pool=setOf("a","b","c")
        val inflated=setOf("a","b")
        val rng=Random(1)
        val held=rotation.select(pool,inflated,emptySet(),rng)!!
        assertEquals("c",held.asset)
        assertNull(rotation.select(pool,inflated,setOf("c"),rng))
        assertTrue(rotation.seen.isEmpty())
        assertEquals("c",rotation.select(pool,inflated,emptySet(),rng)?.asset)
        rotation.present(held)
        assertNull(rotation.select(pool,inflated,emptySet(),rng))
        assertEquals(setOf("c"),rotation.seen)
        val failures=VideoFailures()
        failures.reject("a",1_000L)
        assertFalse(failures.playable("a",15_999L))
        assertTrue(failures.playable("a",16_000L))
        val retry=rotation.select(pool,setOf("b"),emptySet(),rng)!!
        assertEquals("a",retry.asset)
        assertFalse(retry.fallback)
    }

    @Test fun scopeChangesAndActualRangesHaveDistinctIdentities() {
        val auth=ImmichAuthConfig("https://example.invalid","synthetic-one")
        val a=VideoScope(auth,null,false)
        val b=VideoScope(auth,null,true)
        assertNotEquals(videoScopeIdentity(a),videoScopeIdentity(b))
        assertNotEquals(videoScopeIdentity(a),videoScopeIdentity(a.copy(auth=auth.copy(apiKey="synthetic-two"))))
        assertEquals(videoScopeIdentity(a.copy(albums=setOf("sample-a","sample-b"))),
            videoScopeIdentity(a.copy(albums=setOf("sample-b","sample-a"))))
        val empty=VideoWatch(0, null)
        assertFalse(empty.presented)
        assertFalse(VideoWatch(499,SourceSpan(2_000,240)).presented)
        assertTrue(VideoWatch(500,SourceSpan(2_000,240)).presented)
        assertNull(observedCoverage(null,1_000,10_000))
        assertEquals(SourceSpan(2_000,300),observedCoverage(2_000,800,2_300))
    }

    @Test fun fullGapsPrecedeTailAndCapChangesUseSourceTime() {
        val used=mutableListOf<SourceSpan>()
        val rng=Random(12)
        repeat(7) {
            val next=intelligentSpan(60_000,7_000,used,rng)
            assertFalse(used.any(next::overlaps))
            used.add(0,next)
        }
        val narrower=intelligentSpan(60_000,2_000,used,rng)
        assertFalse(used.any(narrower::overlaps))
        val tail=intelligentSpan(17_000,7_000,listOf(SourceSpan(7_000,7_000),SourceSpan(0,7_000)),rng)
        assertEquals(17_000L,tail.end)
        val wrapped=intelligentSpan(14_000,7_000,listOf(SourceSpan(7_000,7_000),SourceSpan(0,7_000)),rng)
        assertEquals(0L,wrapped.start)
    }

    @Test fun replayKeepsTheSavedRequestAndDoesNotConsumeAProgressSlot() {
        val chosen=VideoSegment("fixture-a",8_033,7_000,1f,6_966,SourceSpan(8_000,7_000),SourceSpan(8_033,6_935))
        val history=DisplayHistory<VideoSegment>()
        history.append(chosen)
        history.append(chosen.copy(id="fixture-b"))
        val replay=history.back()!!
        assertEquals(chosen,replay)
        assertEquals(SourceSpan(8_000,7_000),chooseVideoSpan(60_000,5000,VideoShortPolicy.read(null,null),
            VideoClipStart.INTELLIGENT,listOf(SourceSpan(8_000,7000)),Random(2),replay))
        val exact=VideoPreparation(VideoStart.FORCED,0L,true)
        exact.select(8_033L,0L)
        assertFalse(exact.positionMatches(8_500L))
        assertEquals("fixture-b",history.forward()?.id)
    }

    @Test fun healthDenominatorRequiresFreshCompleteInventory() {
        val rows=RotationStats("scope-fingerprint","People",20,0,5,2,2,3,1,4,1,1,1_100,true,1_000)
        assertEquals("5 of 20",rows.detail(1_200)["Rotation progress"])
        assertEquals("3",rows.copy(incompatible=3).detail(1_200)["Incompatible, retry after six hours"])
        assertNull(rows.copy(pending=1).detail(1_200)["Rotation progress"])
        assertNull(rows.detail(120*60_000L+1_001L)["Rotation progress"])
    }
}
