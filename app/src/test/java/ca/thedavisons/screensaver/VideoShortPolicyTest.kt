package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class VideoShortPolicyTest {
    @Test fun missingAndInvalidSettingsMigrateToSlowAndTwoSeconds() {
        assertEquals(VideoShortPolicy(ShortVideoHandling.SLOW, 2), VideoShortPolicy.read(null, null))
        assertEquals(VideoShortPolicy(ShortVideoHandling.SLOW, 2), VideoShortPolicy.read("unknown", 4))
    }

    @Test fun savedChoicesReadBackWithoutChangingPolicy() {
        for (mode in ShortVideoHandling.entries) for (seconds in VideoShortPolicy.minimumChoices) {
            assertEquals(VideoShortPolicy(mode, seconds), VideoShortPolicy.read(mode.preference, seconds))
        }
    }

    @Test fun intelligentHandlingMatchesAllSevenSecondExamples() {
        val cap = 7000L
        val slow = VideoShortPolicy.read(null, null)
        assertEquals(VideoEnd.BELOW_MINIMUM, slow.exclusion(1000, 1000, cap))
        val examples = listOf(
            Triple(2000L, .5f, 4000L), Triple(3000L, .5f, 6000L),
            Triple(4000L, 4f / 7f, 7000L), Triple(5000L, 5f / 7f, 7000L),
            Triple(6000L, 6f / 7f, 7000L), Triple(7000L, 1f, 7000L),
            Triple(120_000L, 1f, 7000L)
        )
        for ((media, speed, visible) in examples) {
            assertNull(slow.exclusion(media, media, cap))
            assertEquals(speed, slow.speed(media, cap), .000001f)
            assertEquals(visible, intendedVisibleTime(media, cap, speed))
        }
    }

    @Test fun normalAndSkipApplyDifferentRulesAtFractionalBoundaries() {
        val normal = VideoShortPolicy.read("normal", 2)
        val skip = VideoShortPolicy.read("skip", 2)
        assertEquals(VideoEnd.BELOW_MINIMUM, normal.exclusion(1999, 2000, 7000))
        assertNull(normal.exclusion(2000, 1900, 7000))
        assertEquals(1f, normal.speed(2001, 7000), 0f)
        assertEquals(VideoEnd.SHORT_CLIP, skip.exclusion(6999, 7100, 7000))
        assertEquals(VideoEnd.SHORT_CLIP, skip.exclusion(7100, 6999, 7000))
        assertNull(skip.exclusion(7000, 7000, 7000))
        assertEquals(7000L, VideoShortPolicy.read("skip", 7).threshold(5000))
        assertEquals(VideoEnd.BELOW_MINIMUM, VideoShortPolicy.read("skip", 7).exclusion(6999, 7100, 5000))
    }

    @Test fun unknownDurationUsesBoundedMetadataWaitAndExplicitFallback() {
        val slow = VideoShortPolicy.read(null, null)
        assertFalse(timingMetadataReady(null, 1199L))
        assertTrue(timingMetadataReady(null, 1200L))
        assertTrue(timingMetadataReady(1234, 0L))
        assertNull(knownVideoDuration(0))
        assertNull(knownVideoDuration(-1))
        assertEquals(VideoEnd.DURATION_UNKNOWN, slow.exclusion(null, -1, 7000))
        assertNull(slow.exclusion(null, 2001, 7000))
        assertNull(slow.exclusion(3000, null, 7000))
        assertEquals(1f, slow.speed(null, 7000), 0f)
        assertEquals(VideoEnd.DURATION_UNKNOWN, VideoShortPolicy.read("skip", 0).exclusion(9000, null, 7000))
        assertNull(VideoShortPolicy.read("normal", 0).exclusion(null, null, 7000))
    }

    @Test fun knownDurationCountsSeparatePendingAndExcludedCandidates() {
        val values = listOf(null, 0L, 1999L, 2000L, 6999L, 7000L)
        assertEquals(VideoDurationCounts(3, 2, 1), values.videoDurationCounts(2000))
        assertEquals(VideoDurationCounts(1, 2, 3), values.videoDurationCounts(7000))
    }

    @Test fun randomLongSegmentsReserveTheEntireCapAndShortClipsStartAtZero() {
        val random = Random(11)
        val cap = 7000L
        repeat(100) {
            val start = VideoPolicy.start(12_345, cap, true, true, random)
            val remaining = remainingVideoTime(12_345, start)!!
            assertTrue(remaining >= cap)
            assertEquals(1f, VideoShortPolicy.read(null, null).speed(remaining, cap), 0f)
        }
        assertEquals(0L, VideoPolicy.start(6999, cap, true, true, random))
        assertEquals(0L, VideoPolicy.start(12_345, cap, false, true, random))
    }

    @Test fun unsupportedSlowSpeedCanFallbackOnceAndHistoryRetainsItsSpeed() {
        val requests = mutableListOf<Float>()
        fun acceptsNormal(value: Float): Float? {
            requests.add(value)
            return value.takeIf { it == 1f }
        }
        assertEquals(1f, setClipSpeed(.5f, false, ::acceptsNormal)!!, 0f)
        assertEquals(listOf(.5f, 1f), requests)
        requests.clear()
        val segment = VideoSegment("test-video", 750, 7000, 4f / 7f)
        assertNull(setClipSpeed(segment.speed, true, ::acceptsNormal))
        assertEquals(listOf(segment.speed), requests)
        val history = DisplayHistory<VideoSegment>()
        history.append(segment)
        history.append(VideoSegment("next", 0, 5000))
        val saved = history.back()!!
        assertEquals(750L, saved.start)
        assertEquals(7000L, clipCap(5000, saved))
        assertEquals(segment.speed, setClipSpeed(saved.speed, true) { it }!!, 0f)
    }

    @Test fun halfSpeedCountsVisibleWallTimeAndIgnoresPauseBufferingAndSeek() {
        val clock = VideoClock(7000, .5f)
        clock.restartObservation(10000)
        clock.observe(10000, 2000, false)
        clock.observe(11000, 2000, false)
        clock.playingChanged(11000, 2000, true)
        clock.observe(13000, 3000, true)
        clock.playingChanged(14000, 3500, false)
        clock.observe(21000, 3500, false)
        assertEquals(3000L, clock.elapsed)
        clock.restartObservation(22000)
        clock.playingChanged(22000, 3500, true)
        clock.observe(24000, 4500, true)
        assertFalse(clock.stalled(25000))
        clock.observe(25000, 75_000, true)
        assertEquals(5000L, clock.elapsed)
        clock.observe(27000, 76_000, true)
        assertEquals(7000L, clock.elapsed)
        assertTrue(clock.ended())
    }

    @Test fun policyAndSeekSkipsDoNotSuppressAssetsAsDecoderFailures() {
        assertTrue(VideoEnd.BELOW_MINIMUM.durationRejected)
        assertTrue(VideoEnd.SHORT_CLIP.durationRejected)
        assertTrue(VideoEnd.DURATION_UNKNOWN.durationRejected)
        assertFalse(VideoEnd.SEEK_UNAVAILABLE.suppressAsset)
        assertFalse(VideoEnd.REPLAY_SPEED.suppressAsset)
        assertFalse(VideoEnd.BELOW_MINIMUM.suppressAsset)
        assertFalse(VideoEnd.NATURAL_END.failed)
        assertTrue(VideoEnd.UNSUPPORTED.suppressAsset)
    }
}
