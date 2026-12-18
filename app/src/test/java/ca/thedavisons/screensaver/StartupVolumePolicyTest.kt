package ca.thedavisons.screensaver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
class StartupVolumePolicyTest {
    @Test fun defaultMaximumIs35() { assertEquals(35, StartupVolumePolicy().maximum) }

    @Test fun targetIsMinimumOfCurrentAndConfiguredMaximum() {
        val policy = StartupVolumePolicy()
        val cases = mapOf(70 to 35, 50 to 35, 40 to 35, 35 to 35, 25 to 25, 10 to 10, 0 to 0)
        for ((current, expected) in cases) assertEquals("current=$current", expected, policy.target(current, 100))
    }

    @Test fun changedMaximumAppliesActualVolumeIndices() {
        val policy = StartupVolumePolicy(40)
        assertEquals(40, policy.target(70, 100))
        assertEquals(40, policy.target(50, 100))
        assertEquals(40, policy.target(40, 100))
        assertEquals(35, policy.target(35, 100))
        assertEquals(25, policy.target(25, 100))
        val low = StartupVolumePolicy(10)
        assertEquals(10, low.target(35, 100))
        assertEquals(10, low.target(10, 100))
        assertEquals(5, low.target(5, 100))
    }

    @Test fun maximumIsActualVolumeIndexNotPercentage() {
        // Device range 0..60: maximum 35 means index 35, not 35% (which would be 21).
        val policy = StartupVolumePolicy(35)
        assertEquals(35, policy.target(50, 60))
        assertEquals(35, policy.target(35, 60))
        assertEquals(30, policy.target(30, 60))
        assertEquals(0, policy.target(0, 60))
        // Device maximum lower than 35 clamps to the supported ceiling without raising current.
        assertEquals(15, policy.target(20, 15))
        assertEquals(10, policy.target(10, 15))
        assertEquals(0, policy.target(0, 15))
    }

    @Test fun nonzeroMinimumRespectsSupportedRangeWithoutRaising() {
        val policy = StartupVolumePolicy(35)
        assertEquals(15, policy.target(20, 15, 5))
        assertEquals(10, policy.target(10, 15, 5))
        assertEquals(5, policy.target(5, 15, 5))
        assertEquals(0, policy.target(0, 15, 5))
        val low = StartupVolumePolicy(3)
        assertEquals(5, low.target(10, 15, 5))
        assertEquals(5, low.target(5, 15, 5))
    }

    @Test fun targetNeverExceedsCurrentAcrossBounds() {
        for (max in listOf(0, 15, 60, 100)) for (min in 0..3)
            for (configured in listOf(0, 3, 35, 100)) for (current in 0..max) {
                val target = StartupVolumePolicy(configured).target(current, max, min)
                val ceiling = max.coerceAtLeast(min)
                assertTrue("configured=$configured current=$current max=$max min=$min target=$target",
                    target <= current.coerceAtMost(ceiling))
                assertTrue("target=$target ceiling=$ceiling", target <= ceiling)
            }
    }
}
