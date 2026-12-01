package ca.thedavisons.screensaver

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class ShuffleRotationTest {
    private class Store : ShuffleProgressStore {
        val used = hashSetOf<String>()
        var last = emptyList<String>()
        var rollovers = 0

        override fun read() = ShuffleProgress(used.toSet(), last)
        override fun beginCycle() {
            used.clear()
            rollovers++
        }
        override fun record(newlyUsed: Set<String>, frame: List<String>) {
            check(newlyUsed.none { it in used })
            used.addAll(newlyUsed)
            last = frame
        }
    }

    @Test
    fun test001FullHundredThousandAssetCycleAndRollover() {
        val ids = List(100_000, Int::toString)
        val store = Store()
        val rotation = ShuffleRotation(store, Random(123))
        rotation.reconcile(ids)
        repeat(ids.size) {
            rotation.displayed(checkNotNull(rotation.nextPrimary()))
        }
        assertEquals(ids.toSet(), store.used)
        assertEquals(0, store.rollovers)
        val last = store.last.single()
        val next = checkNotNull(rotation.nextPrimary())
        assertNotEquals(last, next)
        rotation.displayed(next)
        assertEquals(setOf(next), store.used)
        assertEquals(1, store.rollovers)
    }

    @Test
    fun test002RecreatedRotationContinuesFromSavedProgress() {
        val ids = List(20, Int::toString)
        val store = Store()
        val first = ShuffleRotation(store, Random(11)).apply { reconcile(ids) }
        repeat(7) { first.displayed(checkNotNull(first.nextPrimary())) }
        val shown = store.used.toSet()
        val restored = ShuffleRotation(store, Random(22)).apply { reconcile(ids) }
        repeat(13) {
            val remaining = checkNotNull(restored.nextPrimary())
            assertFalse(remaining in shown)
            restored.displayed(remaining)
        }
        assertEquals(ids.toSet(), store.used)
        assertEquals(0, store.rollovers)
    }

    @Test
    fun test003PairCountsAndFailureRetriesBehindOtherAssets() {
        val store = Store()
        val rotation = ShuffleRotation(store, Random(33))
        rotation.reconcile(listOf("one", "two", "three", "four"))
        val primary = checkNotNull(rotation.nextPrimary())
        rotation.displayed(primary)
        val companion = checkNotNull(rotation.nextCompanion())
        assertNotEquals(primary, companion)
        rotation.displayed(primary, companion)
        assertEquals(setOf(primary, companion), store.used)

        val failed = checkNotNull(rotation.nextPrimary())
        val next = checkNotNull(rotation.nextPrimary())
        assertNotEquals(failed, next)
        assertFalse(failed in store.used)
        rotation.displayed(next)
        assertEquals(failed, rotation.nextPrimary())
        assertEquals(0, store.rollovers)
        // A second failure leaves the ID unused and selectable in the next cycle.
        assertFalse(failed in store.used)
        val newCycle = List(4) {
            checkNotNull(rotation.nextPrimary()).also { rotation.displayed(it) }
        }
        assertEquals(1, store.rollovers)
        assertTrue(failed in newCycle)
    }

    @Test
    fun test004SuccessfulRefreshRetainsCycleAndChangesEligibility() {
        val store = Store()
        val rotation = ShuffleRotation(store, Random(44)).apply { reconcile(listOf("a", "b", "c")) }
        val used = checkNotNull(rotation.nextPrimary())
        rotation.displayed(used)
        val removed = checkNotNull(rotation.nextPrimary())
        val retained = (setOf("a", "b", "c") - used - removed).single()
        rotation.reconcile(listOf(used, retained, "new"))
        val remaining = List(2) {
            checkNotNull(rotation.nextPrimary()).also { rotation.displayed(it) }
        }
        assertEquals(setOf(retained, "new"), remaining.toSet())
        assertEquals(setOf(used, retained, "new"), store.used)
        assertEquals(0, store.rollovers)
    }
}
