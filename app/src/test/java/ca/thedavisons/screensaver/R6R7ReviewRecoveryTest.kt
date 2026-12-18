package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Exercises the same recovery decision called by MyDreamService.pickRotation. */
class R6R7ReviewRecoveryTest {
    private fun key(n: Int) = n.toString(16).padStart(64,'0')

    @Test fun productionTailRestartAndProbeBreakCircularDependency() {
        val seen=(0 until 1104).map(::key)
        val incompatible=(1104 until 1111).map(::key).toSet()
        val unseen=(1111 until 1114).map(::key).toSet()
        val eligible=seen.toSet()+unseen
        assertEquals(1114,eligible.size+incompatible.size)
        val rotation=VideoRotation(seen)
        assertFalse(VideoRecoveryPolicy.proofRecent(null,100_000L))
        assertFalse(VideoRecoveryPolicy.proofRecent(0L,100_000L))
        val failures=VideoFailures()
        assertFalse(VideoRecoveryPolicy.shouldDefer("timeout",failures.reject("tail",1_000L)))
        assertFalse(VideoRecoveryPolicy.shouldDefer("timeout",failures.reject("tail",20_000L)))
        assertTrue(VideoRecoveryPolicy.shouldDefer("timeout",failures.reject("tail",60_000L)))
        val first=VideoRecoveryPolicy.select(rotation,eligible,unseen,emptySet(),emptySet(),
            true,null,100_000L,Random(1))
        assertNull(first.reservation)
        assertFalse(first.probeNeeded) // individual retries still have places
        val persistedDeferrals=unseen // saved by VideoSpanStore after three failures
        val restarted=VideoRecoveryPolicy.select(rotation,eligible,unseen,emptySet(),persistedDeferrals,
            true,null,100_000L,Random(1))
        assertNull(restarted.reservation)
        assertTrue(restarted.probeNeeded) // a known presented asset can be probed without display
        assertEquals(1,rotation.cycle)
        assertEquals(1104,rotation.seen.size)
        val proved=VideoRecoveryPolicy.select(rotation,eligible,unseen,emptySet(),persistedDeferrals,
            true,100_001L,100_002L,Random(2))
        assertNotNull(proved.reservation)
        assertTrue(proved.reservation!!.newCycle)
        assertFalse(proved.probeNeeded)
        assertEquals(1,rotation.cycle) // successful probe and reservation do not commit
        rotation.present(proved.reservation)
        assertEquals(2,rotation.cycle)
        assertEquals(1,rotation.seen.size)
    }

    @Test fun prolongedStallAndServiceOutageNeverCommitWithoutPresentation() {
        val rotation=VideoRotation(listOf("seen"))
        val eligible=setOf("seen","unseen")
        val deferred=setOf("unseen")
        val now=900_001L
        val expired=VideoRecoveryPolicy.select(rotation,eligible,deferred,emptySet(),deferred,
            true,100_000L,now,Random(1))
        assertNull(expired.reservation)
        assertTrue(expired.probeNeeded)
        assertTrue(VideoRecoveryPolicy.infrastructureFailure("service_unavailable"))
        assertFalse(VideoRecoveryPolicy.shouldDefer("service_unavailable",5))
        val outage=VideoRecoveryPolicy.select(rotation,eligible,deferred,emptySet(),deferred,
            true,null,now+120_000L,Random(1))
        assertNull(outage.reservation)
        assertEquals(1,rotation.cycle)
        val recovered=VideoRecoveryPolicy.select(rotation,eligible,deferred,emptySet(),deferred,
            true,now+120_001L,now+120_002L,Random(1))
        assertEquals("seen",recovered.reservation?.asset)
        assertEquals(1,rotation.cycle)
    }

    @Test fun deferredItemRejoinsAsFreshAfterActualRollover() {
        val rotation=VideoRotation(listOf("seen"))
        val eligible=setOf("seen","unseen")
        val deferred=setOf("unseen")
        val decision=VideoRecoveryPolicy.select(rotation,eligible,deferred,emptySet(),deferred,
            true,10_000L,10_001L,Random(1))
        rotation.present(decision.reservation!!)
        assertEquals(setOf("seen"),rotation.seen)
        val returned=VideoRecoveryPolicy.select(rotation,eligible,emptySet(),emptySet(),emptySet(),
            true,null,2_000_000L,Random(1))
        assertEquals("unseen",returned.reservation?.asset)
        assertFalse(returned.reservation!!.newCycle)
    }
}
