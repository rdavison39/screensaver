package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test

class VideoPreparationTest {
    @Test fun delayedReadyAndFirstFrameCanPlayAtALaterPhotoBoundary() {
        val plan = VideoPreparation(VideoStart.AUTOMATIC, 0)
        val output = plan.openOutput(0)
        plan.select(0, 1000)
        assertFalse(plan.admit(7000, 0, layoutReady = true, safeBoundary = true))
        assertNull(plan.retry(7000, texture = true, surfaceBound = true, usableLayout = true, canRetrySeek = false))
        plan.ready(true, 8200)
        assertTrue(plan.firstFrame(output, 9500))
        assertFalse(plan.admit(9500, 0, layoutReady = true, safeBoundary = false))
        assertTrue(plan.admit(14000, 0, layoutReady = true, safeBoundary = true))
        assertFalse(plan.admit(14001, 0, layoutReady = true, safeBoundary = true))
    }

    @Test fun readinessAloneCannotPresentAndDeadlineGatesLateFrames() {
        val plan = VideoPreparation(VideoStart.FORCED, 1000)
        val output = plan.openOutput(1000)
        plan.select(0, 1200)
        plan.ready(true, 2000)
        assertFalse(plan.admit(6000, 0, layoutReady = true, safeBoundary = true))
        assertFalse(plan.expired(20999))
        assertTrue(plan.expired(21000))
        assertFalse(plan.firstFrame(output, 21000))
        assertFalse(plan.admit(21000, 0, layoutReady = true, safeBoundary = true))
    }

    @Test fun surfaceFallbackKeepsBudgetAndInvalidatesOldOutput() {
        val plan = VideoPreparation(VideoStart.FORCED, 50)
        val texture = plan.openOutput(50)
        plan.select(0, 90)
        plan.ready(true, 9000)
        assertEquals(VideoPreparation.Retry.SURFACE,
            plan.retry(13000, texture = true, surfaceBound = true, usableLayout = true, canRetrySeek = false))
        val surface = plan.openOutput(13100)
        assertEquals(20050L, plan.deadline)
        assertFalse(plan.owns(texture))
        assertFalse(plan.firstFrame(texture, 13150))
        assertTrue(plan.owns(surface))
        plan.select(0, 14000)
        plan.ready(true, 14800)
        assertTrue(plan.firstFrame(surface, 15000))
        assertFalse(plan.firstFrame(surface, 15001))
        assertFalse(plan.admit(15002, 0, layoutReady = false, safeBoundary = true))
        assertTrue(plan.admit(15003, 0, layoutReady = true, safeBoundary = true))
    }

    @Test fun missingTextureTriggersStationaryFallbackButLeavesRetryReserve() {
        val plan = VideoPreparation(VideoStart.FORCED, 0)
        plan.openOutput(0)
        assertNull(plan.retry(5000, texture = true, surfaceBound = false, usableLayout = false, canRetrySeek = false))
        assertEquals(VideoPreparation.Retry.SURFACE,
            plan.retry(5000, texture = true, surfaceBound = false, usableLayout = true, canRetrySeek = false))
        assertNull(plan.retry(18500, texture = true, surfaceBound = false, usableLayout = true, canRetrySeek = false))
    }

    @Test fun seekingRequiresANewFrameAtTheSelectedPosition() {
        val plan = VideoPreparation(VideoStart.AUTOMATIC, 0)
        val output = plan.openOutput(0)
        assertTrue(plan.firstFrame(output, 500))
        plan.select(8000, 600)
        plan.ready(true, 700)
        assertFalse(plan.firstFrame(output, 599))
        assertFalse(plan.admit(900, 8000, layoutReady = true, safeBoundary = true))
        assertTrue(plan.firstFrame(output, 1000))
        assertFalse(plan.admit(1001, 0, layoutReady = true, safeBoundary = true))
        assertTrue(plan.admit(1002, 8000, layoutReady = true, safeBoundary = true))
    }

    @Test fun failedRandomSeekCanRetryFromBeginningWithinOriginalDeadline() {
        val plan = VideoPreparation(VideoStart.AUTOMATIC, 0)
        plan.openOutput(0)
        plan.select(10000, 3000)
        assertEquals(VideoPreparation.Retry.BEGINNING,
            plan.retry(9000, texture = true, surfaceBound = true, usableLayout = true, canRetrySeek = true))
        val retry = plan.openOutput(9000)
        assertEquals(20000L, plan.deadline)
        plan.select(0, 10000)
        assertTrue(plan.firstFrame(retry, 11000))
        plan.ready(true, 11100)
        assertTrue(plan.admit(11200, 0, layoutReady = true, safeBoundary = true))
    }

    @Test fun cancellationRejectsOldCallbacksAndPreventsHandoff() {
        val plan = VideoPreparation(VideoStart.FORCED, 0)
        val output = plan.openOutput(0)
        plan.select(0, 100)
        plan.ready(true, 200)
        plan.cancel()
        assertFalse(plan.owns(output))
        assertFalse(plan.firstFrame(output, 500))
        assertFalse(plan.admit(600, 0, layoutReady = true, safeBoundary = true))
    }

    @Test fun pausedPreparationCanBufferButWaitsForResumeToPresent() {
        val plan = VideoPreparation(VideoStart.FORCED, 0)
        val output = plan.openOutput(0)
        plan.select(0, 100)
        plan.paused = true
        plan.ready(true, 300)
        assertTrue(plan.firstFrame(output, 500))
        assertFalse(plan.admit(1000, 0, layoutReady = true, safeBoundary = true))
        plan.paused = false
        assertTrue(plan.admit(1500, 0, layoutReady = true, safeBoundary = true))
    }

    @Test fun historyCanCueSavedSegmentWhilePausedAndDoesNotRetryAtBeginning() {
        val plan = VideoPreparation(VideoStart.HISTORY, 0)
        val output = plan.openOutput(0)
        plan.paused = true
        plan.select(15000, 1000)
        assertNull(plan.retry(9000, texture = false, surfaceBound = true, usableLayout = true, canRetrySeek = false))
        plan.ready(true, 9500)
        assertTrue(plan.firstFrame(output, 9600))
        assertTrue(plan.admit(9900, 15000, layoutReady = true, safeBoundary = true))
        assertTrue(plan.paused)
    }

    @Test fun failedIdsSurviveInventoryRefreshAndCooldownIsBounded() {
        val failures = VideoFailures()
        failures.reject("failed", 100)
        assertFalse(failures.playable("failed"))
        assertTrue(failures.playable("other"))
        assertFalse(failures.automaticAllowed(5099))
        assertTrue(failures.automaticAllowed(5100))
        assertFalse(failures.playable("failed"))
        failures.reset()
        assertTrue(failures.playable("failed"))
    }
    @Test fun failedAssetRetriesAfterCooldownWithoutMarkingWatched() {
        val failures=VideoFailures()
        failures.reject("asset",1_000)
        assertEquals(false,failures.playable("asset",1_001))
        assertEquals(true,failures.playable("asset",16_000))
    }
}