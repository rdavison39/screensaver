package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class VideoSegmentsTest {
    private val slow = VideoShortPolicy.read(null, null)

    @Test fun migrationPreservesExplicitLegacyStarts() {
        assertEquals(VideoClipStart.INTELLIGENT, VideoClipStart.read(null, null))
        assertEquals(VideoClipStart.BEGINNING, VideoClipStart.read(null, false))
        assertEquals(VideoClipStart.RANDOM, VideoClipStart.read(null, true))
        assertEquals(VideoClipStart.INTELLIGENT, VideoClipStart.read("intelligent", true))
    }

    @Test fun intelligentIgnoresEdgesAndAvoidsPreviousPlayableSpan() {
        val first = chooseVideoSpan(70_000, 7000, slow, VideoClipStart.INTELLIGENT, emptyList(), Random(2))
        val second = chooseVideoSpan(70_000, 7000, slow, VideoClipStart.INTELLIGENT, listOf(first), Random(3))
        assertFalse(first.overlaps(second))
        for (span in listOf(first, second)) {
            assertTrue(span.start >= 3500)
            assertTrue(span.start + span.length <= 66_500)
        }
    }

    @Test fun exhaustedHistoryKeepsAllStartsWithinValidRange() {
        repeat(20) {
            val span = chooseVideoSpan(20_000, 7_000, slow, VideoClipStart.INTELLIGENT,
                listOf(SourceSpan(0, 20_000)), Random(it))
            assertTrue(span.start in 0..13_000)
            assertEquals(7_000, span.length)
        }
    }

    @Test fun shortClipAndReplayDeliverOnlyTheirMediaSpan() {
        assertEquals(SourceSpan(0, 3500), chooseVideoSpan(3500, 7000, slow, VideoClipStart.INTELLIGENT,
            emptyList(), Random(1)))
        val saved = VideoSegment("fixture", 31_000, 7_000, .5f)
        assertEquals(SourceSpan(31_000, 3500), chooseVideoSpan(50_000, saved.cap, slow, VideoClipStart.BEGINNING,
            emptyList(), Random(1), saved))
    }

    @Test fun lookaheadDoesNotSpendCadenceBeforeTheActualBoundary() {
        val cadence = VideoCadence()
        repeat(7) { cadence.visible("synthetic-$it", true) }
        assertTrue(cadence.lookahead(10, 3))
        assertFalse(cadence.lookahead(10, 1))
        assertFalse(cadence.due(10))
        repeat(3) { cadence.visible("next-$it", true) }
        assertTrue(cadence.due(10))
    }

    @Test fun testOutcomesKeepHumanEvidenceSeparateFromRendererEvidence() {
        val result = VideoTestProgress()
        result.visible = true
        result.readiness = "ready"
        result.outcome = "completed"
        result.surface = "TextureView"
        assertTrue(result.summary().contains("frame=reported outcome=completed owner_visual=not_tested"))
    }

    @Test fun videoTestsAreOneShotAndContinuousCannotWidenScope() {
        val auth = ca.thedavisons.screensaver.immich.ImmichAuthConfig("https://example.invalid", "synthetic")
        val people = ca.thedavisons.screensaver.immich.VideoScope(auth, null, true)
        val all = ca.thedavisons.screensaver.immich.VideoScope(auth, null, false)
        VideoTestRequest.arm(VideoTestMode.CONTINUOUS, people, 100L)
        assertNull(VideoTestRequest.take(all, 101L))
        assertNull(VideoTestRequest.take(people, 102L))
        VideoTestRequest.arm(VideoTestMode.CONTINUOUS, people, 100L)
        assertEquals(VideoTestMode.CONTINUOUS, VideoTestRequest.take(people, 101L))
        assertNull(VideoTestRequest.take(people, 102L))
        VideoTestRequest.arm(VideoTestMode.SUITE, null, 100L)
        assertEquals(VideoTestMode.SUITE, VideoTestRequest.take(null, 101L))
        VideoTestRequest.arm(VideoTestMode.SUITE, null, 100L)
        assertNull(VideoTestRequest.take(null, 120_101L))
    }

    @Test fun fallbackDoesNotBypassOriginalPermissionOrBroadenVideoFormats() {
        assertTrue(canFallbackToDirectVideo(true, false, false, "service_unavailable"))
        assertFalse(canFallbackToDirectVideo(false, false, false, "service_unavailable"))
        assertFalse(canFallbackToDirectVideo(true, true, false, "service_unavailable"))
        assertFalse(canFallbackToDirectVideo(true, false, true, "service_unavailable"))
        assertFalse(canFallbackToDirectVideo(true, false, false, "asset_unavailable"))
        assertFalse(canFallbackToDirectVideo(true, false, false, "unsupported_container"))
    }

    @Test fun serviceEndpointRequiresTlsOrOwnerTrustedVpnRoute() {
        assertNotNull(VideoPrepConfig.endpoint("https://prep.example.invalid/service"))
        // Syntax validation and permission to send credentials are separate operations.
        assertNotNull(VideoPrepConfig.endpoint("http://prep.example.invalid"))
        assertFalse(ownerTrustedVpn(false, true))
        assertFalse(ownerTrustedVpn(true, false))
        assertFalse(ownerTrustedVpn(false, false))
        assertTrue(ownerTrustedVpn(true, true))
        assertNull(VideoPrepConfig.endpoint("https://user@prep.example.invalid"))
        assertNull(VideoPrepConfig.endpoint("https://prep.example.invalid?token=private"))
    }
}
