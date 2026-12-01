package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class OfflinePlaybackTest {
    private class Progress : ShuffleProgressStore {
        val used = linkedSetOf<String>()
        var cycles = 0
        var lastFrame = emptyList<String>()
        override fun read() = ShuffleProgress(used.toSet(), lastFrame)
        override fun beginCycle() {
            cycles++
            used.clear()
        }
        override fun record(newlyUsed: Set<String>, frame: List<String>) {
            used.addAll(newlyUsed)
            lastFrame = frame
        }
    }

    @Test fun offlineCompanionRecordsTheWholeFrameWithARepeatedPrimary() {
        val store = Progress().apply { used.add("seen") }
        val rotation = ShuffleRotation(store).apply { reconcile(listOf("seen", "new")) }
        assertEquals("seen", rotation.nextOffline(listOf("seen"), primary = true))
        rotation.displayedOffline("seen")
        assertEquals("new", rotation.nextOffline(listOf("new"), primary = false))
        rotation.displayedOffline("seen", "new")
        assertEquals(listOf("seen", "new"), store.lastFrame)
        assertEquals(setOf("seen", "new"), store.used)
        assertEquals(0, store.cycles)
    }

    @Test fun offlineCandidatesPreferUnusedAndNeverConsumeFailuresOrRepeats() {
        val store = Progress()
        val rotation = ShuffleRotation(store, Random(5)).apply {
            reconcile(listOf("first", "second", "online-only"))
        }
        assertEquals(3, rotation.upcoming(3).size)
        assertTrue(store.used.isEmpty())
        assertEquals("first", rotation.nextOffline(listOf("unrelated", "first"), true))
        // A failed load never calls displayed.
        assertTrue(store.used.isEmpty())
        assertEquals("first", rotation.nextOffline(listOf("first"), true))
        rotation.displayed("first")
        assertEquals("second", rotation.nextOffline(listOf("first", "second"), false))
        rotation.displayed("first", "second")
        assertEquals(setOf("first", "second"), store.used)
        assertEquals("first", rotation.nextOffline(listOf("first"), true))
        rotation.displayed("first")
        assertEquals(0, store.cycles)
        assertEquals(setOf("first", "second"), store.used)
        assertEquals("online-only", rotation.nextPrimary())
        rotation.reconcile(listOf("online-only"))
        assertNull(rotation.nextOffline(listOf("first", "second"), true))
    }

    @Test fun cachedSubsetCanRepeatAndAvoidCurrentFrame() {
        val order = OfflineOrder()
        val ids = listOf("a", "b", "c")
        assertEquals("a", order.candidates(ids, emptySet()).first())
        order.displayed("a")
        order.displayed("b")
        assertEquals(listOf("c"), order.candidates(ids, setOf("b")))
        order.displayed("c")
        assertEquals(listOf("a", "b"), order.candidates(ids, setOf("c")))
        assertTrue(order.hasPlayed("a"))
    }

    @Test fun retryBacksOffCapsAndStartsOverAfterRecovery() {
        val retry = ConnectionRetry()
        for (delay in listOf(5, 10, 20, 40, 60, 60)) {
            retry.failed(500L, ConnectionRetry.UNAVAILABLE)
            assertEquals(500L + delay * 1000L, retry.retryAt)
        }
        retry.failed(1000L, ConnectionRetry.AUTH)
        assertEquals(301_000L, retry.retryAt)
        retry.succeeded(42L)
        assertNull(retry.failure)
        assertEquals(42L, retry.lastSuccess)
        assertEquals(0L, retry.retryAt)
        retry.failed(1000L, ConnectionRetry.UNAVAILABLE)
        assertEquals(6000L, retry.retryAt)
    }

    @Test fun freshInventoryKeepsItsRemainingInterval() {
        assertEquals(240_000L, inventoryRefreshDelay(1000L, 61_000L, 5))
        assertEquals(0L, inventoryRefreshDelay(1000L, 301_000L, 5))
        assertEquals(0L, inventoryRefreshDelay(1000L, 999L, 5))
    }

    @Test fun distinguishesInventoryStatesAndSanitizesFailureReasons() {
        assertEquals("Unknown", DiagnosticReport.inventoryLabel(false, null))
        assertEquals("Loading", DiagnosticReport.inventoryLabel(true, null))
        assertEquals("0", DiagnosticReport.inventoryLabel(false, 0))
        assertEquals("7 (refresh in progress)", DiagnosticReport.inventoryLabel(true, 7))
        assertEquals(ConnectionRetry.AUTH, ConnectionRetry.discoveryFailure("http_401 albumSlot=1"))
        assertEquals(ConnectionRetry.UNAVAILABLE, ConnectionRetry.discoveryFailure("network_error"))
        assertNull(ConnectionRetry.discoveryFailure("arbitrary exception details"))
    }
}
