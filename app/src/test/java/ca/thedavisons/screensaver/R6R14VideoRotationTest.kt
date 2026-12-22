package ca.thedavisons.screensaver

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * R6-R14 video rotation reliability: configured photo/video alternation, the bounded prepared-video
 * reserve, stable segment identity and the preserved slow-motion ending.
 */
class R6R14VideoRotationTest {
    private val slow = VideoShortPolicy(ShortVideoHandling.SLOW, 2)

    private data class Slot(val name: String, val ready: Boolean, val valid: Boolean = true)

    // --- FR-01: the configured number of photos between videos is respected ---

    @Test fun onePhotoBetweenVideosAlternatesPhotoAndVideo() {
        val cadence = VideoCadence()
        val between = mutableListOf<Int>()
        repeat(12) {
            cadence.reset() // showVideo() resets when a video is presented
            var photos = 0
            while (!cadence.due(1)) {
                cadence.beginPhotoDisplay(); cadence.visible("photo-$it-$photos", true); photos++
                if (photos > 20) fail("video never became due")
            }
            between += photos
            assertTrue(cadence.lookahead(1, 1))
        }
        assertEquals(List(12) { 1 }, between)
    }

    @Test fun configuredRatiosRespectPhotoCounts() {
        for (every in 1..5) {
            val cadence = VideoCadence()
            cadence.reset()
            for (photo in 1 until every) {
                cadence.beginPhotoDisplay(); cadence.visible("p$photo", true)
                assertFalse("every=$every overdue after $photo", cadence.due(every))
            }
            cadence.beginPhotoDisplay(); cadence.visible("due", true)
            assertTrue("every=$every not due after $every photos", cadence.due(every))
            cadence.reset()
            assertFalse(cadence.due(every))
        }
        // Lookahead still starts preparation before the boundary without consuming the cadence.
        val cadence = VideoCadence()
        repeat(7) { cadence.beginPhotoDisplay(); cadence.visible("a$it", true) }
        assertTrue(cadence.lookahead(10, 3)); assertFalse(cadence.lookahead(10, 1)); assertFalse(cadence.due(10))
        repeat(3) { cadence.beginPhotoDisplay(); cadence.visible("b$it", true) }
        assertTrue(cadence.due(10))
    }

    @Test fun missedBoundaryKeepsTheVideoDueAndCountsFallbackPhotos() {
        val cadence = VideoCadence()
        cadence.beginPhotoDisplay(); cadence.visible("p1", true)
        assertTrue(cadence.due(1))
        // Preparation is still running at this boundary: the photo advances, the video stays due.
        cadence.boundaryMissed()
        assertTrue(cadence.due(1)); assertTrue(cadence.lookahead(1, 1))
        cadence.beginPhotoDisplay(); cadence.visible("p2", true)
        assertTrue(cadence.due(1))
        cadence.boundaryMissed()
        assertEquals(2, cadence.fallbackPhotos)
        // A presented video resets the cadence for the next configured interval.
        cadence.reset()
        assertFalse(cadence.due(1)); assertEquals(0, cadence.fallbackPhotos)
        cadence.beginPhotoDisplay(); cadence.visible("p3", true)
        assertTrue(cadence.due(1))
    }

    @Test fun fallbackPhotosDoNotConsumeTheConfiguredRatioOrResetTheDueState() {
        val cadence = VideoCadence()
        cadence.reset()
        repeat(2) { cadence.beginPhotoDisplay(); cadence.visible("p$it", true) }
        assertTrue(cadence.due(2))
        repeat(5) { cadence.boundaryMissed(); cadence.beginPhotoDisplay(); cadence.visible("fallback$it", true) }
        assertTrue(cadence.due(2)); assertEquals(5, cadence.fallbackPhotos)
    }

    // --- FR-03/FR-06: bounded reserve ---

    @Test fun reserveIsBoundedOrderedAndReleasesEveryEntryOnce() {
        val reserve = VideoReserve<Slot>(capacity = VIDEO_RESERVE_AHEAD)
        val a = Slot("a", false); val b = Slot("b", true); val c = Slot("c", true)
        assertTrue(reserve.add(a)); assertTrue(reserve.add(b)); assertTrue(reserve.isFull())
        assertFalse("capacity is bounded", reserve.add(c))
        assertEquals(VIDEO_RESERVE_AHEAD, reserve.size)
        assertEquals(listOf(a, b), reserve.list())
        assertFalse("duplicates are rejected", reserve.add(a))
        val cleared = reserve.clear()
        assertEquals(listOf(a, b), cleared); assertTrue(reserve.isEmpty())
        assertTrue(reserve.add(c)); assertEquals(listOf(c), reserve.list())
        assertFalse(reserve.remove(a)); assertTrue(reserve.remove(c)); assertTrue(reserve.isEmpty())
    }

    // --- FR-04: a ready video is adopted before a photo fallback ---

    @Test fun readyReserveEntryIsAdoptedBeforeTheIntendedInProgressEntry() {
        val intended = Slot("intended", ready = false); val ready = Slot("ready", ready = true)
        val choice = chooseReserve(listOf(intended, ready), valid = { it.valid }, ready = { it.ready })
        assertSame(ready, choice.chosen); assertTrue(choice.substituted); assertTrue(choice.dropped.isEmpty())
    }

    @Test fun intendedEntryIsAdoptedWhenItIsReady() {
        val first = Slot("first", ready = true); val second = Slot("second", ready = true)
        val choice = chooseReserve(listOf(first, second), valid = { it.valid }, ready = { it.ready })
        assertSame(first, choice.chosen); assertFalse(choice.substituted)
    }

    @Test fun intendedInProgressEntryIsAdoptedWhenNothingIsReady() {
        val first = Slot("first", ready = false); val second = Slot("second", ready = false)
        val choice = chooseReserve(listOf(first, second), valid = { it.valid }, ready = { it.ready })
        assertSame(first, choice.chosen); assertFalse(choice.substituted)
    }

    @Test fun invalidEntryIsDroppedAndAnotherPreparedVideoTakesItsPlace() {
        val broken = Slot("broken", ready = true, valid = false); val ready = Slot("ready", ready = true)
        val choice = chooseReserve(listOf(broken, ready), valid = { it.valid }, ready = { it.ready })
        assertSame(ready, choice.chosen); assertEquals(listOf(broken), choice.dropped); assertTrue(choice.substituted)
        val only = chooseReserve(listOf(broken), valid = { it.valid }, ready = { it.ready })
        assertNull(only.chosen); assertEquals(listOf(broken), only.dropped); assertFalse(only.substituted)
        assertNull(chooseReserve(emptyList<Slot>(), valid = { it.valid }, ready = { it.ready }).chosen)
    }

    @Test fun failedIntendedVideoIsReplacedByTheReadyReserveInTheSamePhotoSlot() {
        val cadence = VideoCadence()
        val reserve = VideoReserve<Slot>()
        val intended = Slot("intended", ready = false); val backup = Slot("backup", ready = true)
        reserve.add(intended); reserve.add(backup)
        cadence.beginPhotoDisplay(); cadence.visible("p1", true)
        assertTrue(cadence.due(1))
        // The intended preparation fails while this photo is visible: it can no longer be used and
        // the ready backup is adopted immediately, so the video presents at this photo's boundary.
        val failed = Slot("intended", ready = false, valid = false)
        val choice = chooseReserve(reserve.list().map { if (it === intended) failed else it },
            valid = { it.valid }, ready = { it.ready })
        assertSame(backup, choice.chosen); assertTrue(choice.substituted); assertEquals(listOf(failed), choice.dropped)
        choice.dropped.forEach { assertTrue(reserve.remove(intended)) } // the caller releases dropped entries
        assertTrue(reserve.remove(backup))
        assertEquals(0, cadence.fallbackPhotos) // no boundary was missed: the backup took the slot in time
        assertTrue(cadence.due(1))
        cadence.reset() // the backup is presented at the boundary
        assertTrue(reserve.isEmpty())
    }

    @Test fun emptyReserveFallsBackToPhotosUntilAVideoBecomesReady() {
        val cadence = VideoCadence()
        val reserve = VideoReserve<Slot>()
        cadence.beginPhotoDisplay(); cadence.visible("p1", true)
        var boundaries = 0
        while (reserve.isEmpty() && boundaries < 3) {
            // No prepared video: the boundary shows another photo and the video stays due.
            cadence.boundaryMissed(); boundaries++
            assertTrue(cadence.due(1))
            cadence.beginPhotoDisplay(); cadence.visible("wait-$boundaries", true)
        }
        assertEquals(3, boundaries); assertEquals(3, cadence.fallbackPhotos)
        assertTrue(reserve.add(Slot("late", ready = false)))
        // Delayed completion: the in-progress entry is adopted when it finishes; the video presents
        // at the next boundary and normal alternation resumes.
        assertTrue(reserve.remove(reserve.list().first()))
        cadence.reset()
        cadence.beginPhotoDisplay(); cadence.visible("after", true)
        assertTrue(cadence.due(1))
    }

    @Test fun rotationHistoryCommitsOnlyThePresentedReservation() {
        val rotation = VideoRotation()
        val eligible = setOf("a", "b", "c")
        val first = rotation.select(eligible, emptySet(), emptySet(), Random(7), true)!!
        val second = rotation.select(eligible, emptySet(), setOf(first.asset), Random(7), true)!!
        assertFalse(first.asset == second.asset)
        // The intended video is replaced before presentation: only the presented one is committed.
        rotation.present(second)
        assertEquals(setOf(second.asset), rotation.seen)
        assertFalse(rotation.select(eligible, emptySet(), emptySet(), Random(7), true)!!.asset == second.asset)
    }

    // --- FR-02: stable segment identity across preparation and playback ---

    @Test fun relocatedAutomaticSegmentIsAcceptedWithItsActualStart() {
        // Observed on R6-R13: requested 24560 ms, the service measured a shorter source and returned
        // start 0 (Pi job 6f384a4abb was ready in 10.055 s). The clip is valid and must be played.
        assertEquals(0L, VideoPrepClient.resolvedSegmentStart(24_560L, 0L, replay = false, fixture = false))
        assertEquals(14_280L, VideoPrepClient.resolvedSegmentStart(14_280L, 14_280L, replay = false, fixture = false))
        // A random segment relocated the same way is accepted with the same rule.
        assertEquals(0L, VideoPrepClient.resolvedSegmentStart(33_604L, 0L, replay = false, fixture = false))
        // A derivative that still fits is used as requested.
        assertEquals(10_000L, VideoPrepClient.resolvedSegmentStart(10_000L, 10_000L, replay = false, fixture = false))
    }

    @Test fun replayStillRequiresTheSavedStartAndFixturesKeepTheServiceStart() {
        assertEquals(31_000L, VideoPrepClient.resolvedSegmentStart(31_000L, 31_000L, replay = true, fixture = false))
        try {
            VideoPrepClient.resolvedSegmentStart(31_000L, 0L, replay = true, fixture = false)
            fail("replay must not accept a relocated start")
        } catch (expected: VideoPrepException) {
            assertEquals("saved_segment_unavailable", expected.reason)
        }
        assertEquals(5_000L, VideoPrepClient.resolvedSegmentStart(1_000L, 5_000L, replay = false, fixture = true))
    }

    @Test fun intelligentSpansFitTheLearnedServerDurationAfterARelocation() {
        // Immich metadata reported a length longer than the measured source duration; an intelligent
        // span then ends beyond the real duration and the service relocates it. Once the measured
        // duration is learned every new span fits.
        val believed = 34_560L; val measured = 34_460L; val cap = 10_000L
        val history = listOf(SourceSpan(0, 13_000), SourceSpan(13_000, 11_560))
        val stale = (1..50).map { chooseVideoSpan(believed, cap, slow, VideoClipStart.INTELLIGENT, history, Random(it)) }
        assertTrue("the stale duration can pick a window beyond the measured source", stale.any { it.start + it.length > measured })
        repeat(200) { seed ->
            val span = chooseVideoSpan(measured, cap, slow, VideoClipStart.INTELLIGENT, history, Random(seed))
            assertTrue("seed=$seed start=${span.start} length=${span.length} fits $measured", span.start + span.length <= measured)
        }
    }

    // --- preserved behaviour ---

    @Test fun slowMotionEndingIsPreserved() {
        // Observed R6-R13 short clip: source 7473 ms with a 10 s cap ran at ~0.747x for 10 s visible.
        val speed = slow.speed(7_473L, 10_000L)
        assertEquals(0.7473f, speed, 0.001f)
        assertEquals(10_000L, intendedVisibleTime(7_473L, 10_000L, speed))
        assertEquals(2_000L, CinematicEnding.duration(true, 2_000, 10_000L))
        assertEquals(0L, CinematicEnding.duration(false, 2_000, 10_000L))
        assertEquals(1f, VideoShortPolicy(ShortVideoHandling.NORMAL, 2).speed(7_473L, 10_000L), 0f)
        val span = chooseVideoSpan(7_473L, 10_000L, slow, VideoClipStart.INTELLIGENT, emptyList(), Random(3))
        assertEquals(SourceSpan(0L, 7_473L), span)
    }

    @Test fun rotationDiagnosticsExposeReserveSubstitutionsAndRelocations() {
        val now = 1_800_000_000_000L
        val live = RotationStats("scope", "People", 20, 0, 5, 2, 2, 3, 1, 4, 1, 1, now, true, now,
            reserveReady = 2, reservePreparing = 1, substitutions = 3, relocations = 1)
        val detail = live.detail(now)
        assertEquals("2 ready · 1 preparing · capacity 2 ahead", detail["Prepared video reserve"])
        assertEquals("3", detail["Prepared-video substitutions (session)"])
        assertEquals("1", detail["Relocated segments (session)"])
        val snapshot = VideoRotationSnapshot(configured = true, sessionAvailable = true, sessionAttempts = 10,
            reserveReady = 2, reservePreparing = 1, substitutions = 3, relocations = 1)
        val fields = RotationDiagnostics.videoFields(snapshot, CumulativeMediaStats(), now)
        assertEquals("2 ready - 1 preparing - capacity 2 ahead", fields["Prepared video reserve (session)"])
        assertEquals("3", fields["Prepared-video substitutions (session)"])
        assertEquals("1", fields["Relocated segments (session)"])
        val unavailable = RotationDiagnostics.videoFields(VideoRotationSnapshot(configured = true), CumulativeMediaStats(), now)
        assertEquals("Unavailable - session data is not retained", unavailable["Prepared video reserve (session)"])
        assertEquals("Unavailable - session data is not retained", unavailable["Prepared-video substitutions (session)"])
        assertEquals("Unavailable - session data is not retained", unavailable["Relocated segments (session)"])
    }
}
