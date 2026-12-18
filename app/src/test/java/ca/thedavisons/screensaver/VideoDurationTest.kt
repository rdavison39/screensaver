package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test

class VideoDurationTest {
    @Test fun missingModeMatchesActualPhotoIntervalAndRetainsCustomValue() {
        val savedCustomSeconds = 60
        val migrated = VideoDurationMode.read(null)
        assertEquals(VideoDurationMode.MATCH, migrated)
        assertEquals(7000L, migrated.effectiveMillis(7000L, savedCustomSeconds))
        assertEquals(11000L, migrated.effectiveMillis(11000L, savedCustomSeconds))
        assertEquals(60000L, VideoDurationMode.read("custom").effectiveMillis(11000L, savedCustomSeconds))
    }

    @Test fun customDurationsIgnorePhotoIntervalAndValidateInvalidSettings() {
        assertEquals(VideoDurationMode.MATCH, VideoDurationMode.read("invalid"))
        for (seconds in listOf(5, 7, 10, 15, 20, 30, 60)) {
            assertEquals(seconds * 1000L, VideoDurationMode.CUSTOM.effectiveMillis(7000L, seconds))
        }
        assertEquals(15000L, VideoDurationMode.CUSTOM.effectiveMillis(7000L, -1))
    }

    @Test fun historyKeepsSavedCapAfterChangingDurationMode() {
        val replay = VideoSegment("fixture", 1000, 7000)
        assertEquals(7000L, clipCap(15000, replay))
        assertEquals(15000L, clipCap(15000, null))
    }

    @Test fun clockOnlyCountsVisibleMovingPlaybackAndShortClipsCanEndNaturally() {
        val clock = VideoClock(7000)
        // Preroll and the initial paused handoff contribute no elapsed time.
        clock.restartObservation(12000)
        clock.observe(12000, 10000, false)
        clock.observe(20000, 10000, false)
        assertEquals(0L, clock.elapsed)
        clock.restartObservation(21000)
        clock.observe(21000, 10000, true)
        clock.observe(23000, 12000, true)
        clock.restartObservation(30000)
        clock.observe(30000, 12000, true)
        clock.observe(34000, 16000, true)
        assertEquals(6000L, clock.elapsed)
        assertFalse(clock.ended())
        assertFalse(VideoEnd.NATURAL_END.failed)
        clock.observe(35000, 17000, true)
        assertTrue(clock.ended())
    }
}