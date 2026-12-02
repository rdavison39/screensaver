package ca.thedavisons.screensaver

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class PhotoMotionTest {
    @Test fun motionBoundsAndDistribution() {
        val random = Random(42)
        val motions = List(10000) { PhotoMotion.choose(random) }
        for (m in motions) {
            assertTrue(m.start in 1f..1.1001f && m.end in 1f..1.1001f)
            assertTrue(m.x in 0.1499f..0.8501f && m.y in 0.1499f..0.8501f)
            when (m.kind) {
                PhotoMotion.Kind.EXPAND -> assertTrue(m.end > m.start)
                PhotoMotion.Kind.SHRINK -> assertTrue(m.end < m.start)
                PhotoMotion.Kind.PAN -> assertEquals(m.start, m.end, 0f)
            }
        }
        assertTrue(motions.count { it.kind == PhotoMotion.Kind.EXPAND } in 3200..3800)
        assertTrue(motions.count { it.kind == PhotoMotion.Kind.SHRINK } in 3200..3800)
        assertTrue(motions.count { it.kind == PhotoMotion.Kind.PAN } in 2700..3300)
        assertTrue(motions.zipWithNext().none { (a,b) -> a == b })
    }
    @Test fun allDirectionsHaveBoundedVisibleTravel() {
        for (d in PhotoMotion.Direction.values()) {
            val m = PhotoMotion(PhotoMotion.Kind.PAN, 1.08f, 1.08f, .5f, .5f, d)
            val t = m.travel(1920f, 1080f)
            assertEquals(1920f * .08f * d.dx, t.endX-t.startX, .001f)
            assertEquals(1080f * .08f * d.dy, t.endY-t.startY, .001f)
            assertTrue(kotlin.math.abs(t.endX) <= 1920f * .04001f)
            assertTrue(kotlin.math.abs(t.endY) <= 1080f * .04001f)
        }
    }
    @Test fun consecutivePanDirectionsDiffer() {
        val random = Random(17)
        var previous: PhotoMotion? = null
        val directions = mutableSetOf<PhotoMotion.Direction>()
        repeat(10000) {
            val m = PhotoMotion.choose(random, previous)
            if (m.kind == PhotoMotion.Kind.PAN) {
                assertNotNull(m.direction)
                assertNotEquals(previous?.direction, m.direction)
                directions.add(m.direction!!)
            }
            previous = m
        }
        assertEquals(8, directions.size)
    }
}
