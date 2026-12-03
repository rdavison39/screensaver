package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test

class DisplayHistoryTest {
    @Test fun retainsCurrentPlusTwenty() {
        val h = DisplayHistory<Int>(); (1..30).forEach(h::append)
        assertEquals((10..30).toList(), h.values())
        assertEquals(30, h.current); assertEquals(20, h.backCount)
        assertEquals((29 downTo 10).toList(), (1..20).map { h.back() })
        assertNull(h.back()); assertEquals(10, h.current)
        assertEquals((11..30).toList(), (1..20).map { h.forward() })
        assertNull(h.forward()); assertTrue(h.atLatest)
    }
    @Test fun pressureAtLatestPreservesMostRecent() {
        val h = DisplayHistory<Int>(); (1..30).forEach(h::append); h.trimTo(6)
        assertEquals((25..30).toList(), h.values()); assertEquals(30,h.current)
        assertEquals(5,h.backCount); h.append(31); assertEquals(31,h.current)
    }
    @Test fun pressureDuringReplayPreservesCurrentAndNext() {
        val h = DisplayHistory<Int>(); (1..30).forEach(h::append); repeat(15) { h.back() }
        h.trimTo(6); assertEquals(15,h.current); assertEquals((15..20).toList(),h.values())
        assertEquals(16,h.forward()); assertEquals(15,h.back()); assertNull(h.back())
    }
    @Test fun pressureOnEmptyHistoryIsSafe() {
        val h = DisplayHistory<Int>(); h.trimTo(6); assertNull(h.current); assertTrue(h.atLatest)
    }
    @Test fun forwardReturnsOriginalSequence() {
        val h = DisplayHistory<String>(); listOf("A", "B", "C").forEach(h::append)
        h.back(); h.back(); assertFalse(h.atLatest); assertEquals("B",h.forward()); assertEquals("C",h.forward())
        assertTrue(h.atLatest); assertNull(h.forward()); h.append("D"); assertEquals("D",h.current)
    }
    @Test fun companionReplacesNotAppends() {
        val h = DisplayHistory<List<String>>(); h.append(listOf("left")); h.updateLatest(listOf("left","right"))
        assertEquals(1,h.values().size); assertEquals(listOf("left","right"),h.current)
        h.append(listOf("next")); assertEquals(listOf("left","right"),h.back())
    }
    @Test fun sourceResetClearsAll() {
        val h = DisplayHistory<Int>(); h.append(1); h.append(2); h.back(); h.clear()
        assertTrue(h.atLatest); assertNull(h.current); assertNull(h.forward()); assertNull(h.back()); h.append(3); assertEquals(3,h.current)
    }
    @Test(expected=IllegalStateException::class) fun cannotAppendWhileReplaying() {
        val h=DisplayHistory<Int>(); h.append(1); h.append(2); h.back(); h.append(3)
    }
}
