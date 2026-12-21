package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupVolumeControllerTest {
    private class FakeScheduler : StartupVolumeScheduler {
        var time = 0L
        private var seq = 0
        private data class Entry(var due: Long, val order: Int, var cancelled: Boolean, val action: () -> Unit)
        private val tasks = mutableListOf<Entry>()
        override fun now() = time
        override fun postDelayed(delayMs: Long, action: () -> Unit): StartupVolumeTask {
            val entry = Entry(time + delayMs.coerceAtLeast(0L), seq++, false, action)
            tasks.add(entry)
            return object : StartupVolumeTask { override fun cancel() { entry.cancelled = true } }
        }
        fun advance(ms: Long) {
            val target = time + ms.coerceAtLeast(0L)
            while (true) {
                val next = tasks.filter { !it.cancelled && it.due <= target }
                    .minWithOrNull(compareBy<Entry> { it.due }.thenBy { it.order }) ?: break
                tasks.remove(next)
                time = next.due
                next.action()
            }
            if (time < target) time = target
        }
    }

    private class FakePort(var level: Int, var mutedValue: Boolean = false) : StartupVolumePort {
        var maxValue = 100
        var minValue = 0
        var fixed = false
        var policy = StartupVolumePolicy()
        var failRead = false
        var failSet = false
        val reports = mutableListOf<String>()
        override fun current() = level
        override fun muted() = mutedValue
        override fun max() = maxValue
        override fun min() = minValue
        override fun isVolumeFixed() = fixed
        override fun setVolume(value: Int) {
            if (failSet) throw IllegalStateException("set failed")
            level = value
        }
        override fun mute() { mutedValue = true }
        override fun readPolicy(): StartupVolumePolicy {
            if (failRead) throw IllegalStateException("policy read failed")
            return policy
        }
        override fun report(message: String) { reports.add(message) }
    }

    private fun controller(port: FakePort, scheduler: FakeScheduler, ownership: StartupVolumeOwnership = StartupVolumeOwnership()) =
        SpotifyVolumeController(port, ownership, scheduler)

    @Test fun reducesActualVolumeAboveMaximumAndLeavesAtOrBelowUnchanged() {
        val cases = mapOf(70 to 35, 50 to 35, 40 to 35, 35 to 35, 25 to 25, 10 to 10, 0 to 0)
        for ((initial, expected) in cases) {
            val port = FakePort(initial)
            val scheduler = FakeScheduler()
            assertTrue(controller(port, scheduler).prepare())
            scheduler.advance(1_400L)
            assertEquals("initial=$initial", expected, port.level)
            val summary = port.reports.first { it.startsWith("Prepared:") }
            assertTrue(summary.contains("target=$expected"))
        }
        val low = FakePort(25)
        val scheduler = FakeScheduler()
        assertTrue(controller(low, scheduler).prepare())
        scheduler.advance(700L)
        assertTrue(low.reports.any { it.startsWith("No reduction required:") })
        assertTrue(low.reports.any { it.contains("configuredMaximum=35") })
    }

    @Test fun changedMaximumAndNon100DeviceRangeUseActualIndices() {
        val changed = FakePort(70).apply { policy = StartupVolumePolicy(40) }
        val s1 = FakeScheduler()
        assertTrue(controller(changed, s1).prepare()); s1.advance(700L)
        assertEquals(40, changed.level)
        val unchanged = FakePort(25).apply { policy = StartupVolumePolicy(40) }
        val s2 = FakeScheduler()
        assertTrue(controller(unchanged, s2).prepare()); s2.advance(700L)
        assertEquals(25, unchanged.level)
        val privateRange = FakePort(50).apply { maxValue = 60; policy = StartupVolumePolicy(35) }
        val s3 = FakeScheduler()
        assertTrue(controller(privateRange, s3).prepare()); s3.advance(700L)
        assertEquals(35, privateRange.level)
        val lowerDevice = FakePort(20).apply { maxValue = 15; policy = StartupVolumePolicy(35) }
        val s4 = FakeScheduler()
        assertTrue(controller(lowerDevice, s4).prepare()); s4.advance(700L)
        assertEquals(15, lowerDevice.level)
    }

    @Test fun nonzeroMinimumRespectsRangeWithoutRaising() {
        val above = FakePort(12).apply { minValue = 5; maxValue = 15; policy = StartupVolumePolicy(35) }
        val s1 = FakeScheduler()
        assertTrue(controller(above, s1).prepare()); s1.advance(700L)
        assertEquals(12, above.level)
        val belowMinimum = FakePort(0).apply { minValue = 5; maxValue = 15; policy = StartupVolumePolicy(35) }
        val s2 = FakeScheduler()
        assertTrue(controller(belowMinimum, s2).prepare()); s2.advance(700L)
        assertEquals(0, belowMinimum.level)
        val configured = FakePort(10).apply { minValue = 5; maxValue = 15; policy = StartupVolumePolicy(7) }
        val s3 = FakeScheduler()
        assertTrue(controller(configured, s3).prepare()); s3.advance(700L)
        assertEquals(7, configured.level)
        val floorClamp = FakePort(12).apply { minValue = 5; maxValue = 15; policy = StartupVolumePolicy(3) }
        val s4 = FakeScheduler()
        assertTrue(controller(floorClamp, s4).prepare()); s4.advance(700L)
        assertEquals(5, floorClamp.level)
    }

    @Test fun explicitMuteIsPreserved() {
        val port = FakePort(50, mutedValue = true)
        val scheduler = FakeScheduler()
        val controller = controller(port, scheduler)
        assertTrue(controller.prepare())
        scheduler.advance(0L)
        assertEquals(50, port.level)
        assertTrue(port.reports.any { it.contains("Mute preserved") })
        controller.restore(safe = true)
        assertTrue(port.mutedValue)
        assertEquals(50, port.level)
    }

    @Test fun staleOwnerIsSupersededAndOldRestoreCannotOverwrite() {
        val port = FakePort(50)
        val scheduler = FakeScheduler()
        val ownership = StartupVolumeOwnership()
        val first = controller(port, scheduler, ownership)
        assertTrue(first.prepare())
        assertEquals(35, port.level)
        port.level = 50
        val second = controller(port, scheduler, ownership)
        assertTrue(second.prepare())
        assertEquals(35, port.level)
        assertTrue(port.reports.any { it.contains("Superseded previous volume session") })
        first.restore(safe = true)
        assertEquals(35, port.level)
        second.restore(safe = true)
        assertEquals(50, port.level)
    }

    @Test fun preparationFailureReleasesOwnershipForNextLaunch() {
        val ownership = StartupVolumeOwnership()
        val scheduler = FakeScheduler()
        val failing = FakePort(50).apply { failSet = true }
        val first = controller(failing, scheduler, ownership)
        assertFalse(first.prepare())
        assertEquals(50, failing.level)
        assertTrue(failing.reports.any { it.startsWith("Preparation failed: IllegalStateException") })
        val retry = FakePort(50)
        val second = controller(retry, FakeScheduler(), ownership)
        assertTrue(second.prepare())
        assertEquals(35, retry.level)
    }

    @Test fun policyReadFailureReleasesOwnershipForNextLaunch() {
        val ownership = StartupVolumeOwnership()
        val scheduler = FakeScheduler()
        val failing = FakePort(50).apply { failRead = true }
        val first = controller(failing, scheduler, ownership)
        assertFalse(first.prepare())
        assertEquals(50, failing.level)
        assertTrue(failing.reports.any { it.startsWith("Preparation failed: IllegalStateException") })
        val retry = FakePort(50)
        val second = controller(retry, FakeScheduler(), ownership)
        assertTrue(second.prepare())
        assertEquals(35, retry.level)
    }

    @Test fun manualVolumeAdjustmentIsPreservedAtRestore() {
        val port = FakePort(50)
        val scheduler = FakeScheduler()
        val controller = controller(port, scheduler)
        assertTrue(controller.prepare())
        scheduler.advance(700L)
        assertEquals(35, port.level)
        controller.userVolume()
        port.level = 42
        controller.restore(safe = true)
        assertEquals(42, port.level)
        assertTrue(port.reports.any { it.contains("manual volume change preserved") })
    }

    @Test fun restorationSafeguardsSkipUncertainOrExternallyChangedVolume() {
        val uncertain = FakePort(50)
        val s1 = FakeScheduler()
        val first = controller(uncertain, s1)
        assertTrue(first.prepare())
        s1.advance(700L)
        first.restore(safe = false)
        assertEquals(35, uncertain.level)
        assertTrue(uncertain.reports.any { it.contains("Playback stop uncertain") })
        val external = FakePort(50)
        val s2 = FakeScheduler()
        val second = controller(external, s2)
        assertTrue(second.prepare())
        s2.advance(700L)
        external.level = 40
        second.restore(safe = true)
        assertEquals(40, external.level)
        assertTrue(external.reports.any { it.contains("volume changed externally") })
    }
}
