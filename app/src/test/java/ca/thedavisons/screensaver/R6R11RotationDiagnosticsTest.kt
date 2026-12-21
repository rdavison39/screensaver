package ca.thedavisons.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class R6R11RotationDiagnosticsTest {
    private val now = 1_800_000_000_000L

    private fun smartDisplay(premature: Boolean = false, offline: Boolean = false, exposed: Boolean = false,
                             cycle: Int = 1) = SmartDisplay(10L, offline, null, false, false, null,
        cycle, 0L, offline && premature, !offline && premature, exposed)

    @Test fun photoClassificationsDistinguishSameCycleCrossCycleOffline() {
        assertEquals(PhotoRepeat.SAME_CYCLE_AUTOMATIC, MediaClassification.smartPhoto(smartDisplay(premature = true), false))
        assertEquals(PhotoRepeat.SAME_CYCLE_OFFLINE, MediaClassification.smartPhoto(smartDisplay(premature = true, offline = true), false))
        assertEquals(PhotoRepeat.CROSS_CYCLE, MediaClassification.smartPhoto(smartDisplay(exposed = true), false))
        assertEquals(PhotoRepeat.CROSS_CYCLE, MediaClassification.smartPhoto(smartDisplay(exposed = true), true))
        assertEquals(PhotoRepeat.NEW_IN_CYCLE, MediaClassification.smartPhoto(smartDisplay(), false))
        assertEquals(PhotoRepeat.NEW_IN_CYCLE, MediaClassification.smartPhoto(smartDisplay(), true))
        assertEquals(PhotoRepeat.NOT_APPLICABLE, MediaClassification.shufflePhoto(false, false, false))
        assertEquals(PhotoRepeat.NEW_IN_CYCLE, MediaClassification.shufflePhoto(false, false, true))
        assertEquals(PhotoRepeat.NEW_IN_CYCLE, MediaClassification.shufflePhoto(true, false, true))
        assertEquals(PhotoRepeat.SAME_CYCLE_OFFLINE, MediaClassification.shufflePhoto(true, true, true))
        assertEquals(PhotoRepeat.SAME_CYCLE_AUTOMATIC, MediaClassification.shufflePhoto(false, true, true))
    }

    @Test fun videoClassificationSeparatesAssetsAndFootage() {
        val empty = MediaClassification.video(true, false, false, false, SourceSpan(0, 10_000), emptyList())
        assertEquals(VideoAssetClass.NEW_ASSET_IN_CYCLE, empty.asset)
        assertEquals(VideoFootageClass.FIRST_FOOTAGE, empty.footage)
        assertEquals(0L, empty.overlapMs); assertEquals(0L, empty.priorCoveredMs); assertEquals(10_000L, empty.coverageAfterMs)

        val prior = listOf(SourceSpan(0, 10_000))
        val cross = MediaClassification.video(true, false, true, false, SourceSpan(20_000, 10_000), prior)
        assertEquals(VideoAssetClass.CROSS_CYCLE_ASSET_REPEAT, cross.asset)
        assertEquals(VideoFootageClass.NEW_FOOTAGE, cross.footage)
        assertEquals(0L, cross.overlapMs); assertEquals(10_000L, cross.priorCoveredMs); assertEquals(20_000L, cross.coverageAfterMs)

        val newCycle = MediaClassification.video(true, true, true, true, SourceSpan(20_000, 10_000), prior)
        assertEquals(VideoAssetClass.CROSS_CYCLE_ASSET_REPEAT, newCycle.asset)

        val same = MediaClassification.video(true, true, true, false, SourceSpan(20_000, 10_000), prior)
        assertEquals(VideoAssetClass.SAME_CYCLE_ASSET_REPEAT, same.asset)

        val partial = MediaClassification.video(true, true, true, false, SourceSpan(5_000, 10_000), prior)
        assertEquals(VideoFootageClass.PARTIAL_OVERLAP, partial.footage)
        assertEquals(5_000L, partial.overlapMs); assertEquals(15_000L, partial.coverageAfterMs)

        val repeated = MediaClassification.video(true, true, true, false, SourceSpan(2_000, 6_000), prior)
        assertEquals(VideoFootageClass.REPEATED_FOOTAGE, repeated.footage)
        assertEquals(6_000L, repeated.overlapMs); assertEquals(10_000L, repeated.coverageAfterMs)

        val merged = MediaClassification.video(true, true, true, false, SourceSpan(3_000, 4_000),
            listOf(SourceSpan(0, 4_000), SourceSpan(6_000, 4_000)))
        assertEquals(VideoFootageClass.PARTIAL_OVERLAP, merged.footage)
        assertEquals(2_000L, merged.overlapMs); assertEquals(8_000L, merged.priorCoveredMs); assertEquals(10_000L, merged.coverageAfterMs)

        val unmeasured = MediaClassification.video(true, false, false, false, null, emptyList())
        assertEquals(VideoAssetClass.NEW_ASSET_IN_CYCLE, unmeasured.asset)
        assertEquals(VideoFootageClass.UNMEASURED, unmeasured.footage)
        assertEquals(null, unmeasured.overlapMs)

        val unknown = MediaClassification.video(false, false, false, false, SourceSpan(0, 1_000), emptyList())
        assertEquals(VideoAssetClass.UNKNOWN, unknown.asset)
    }

    @Test fun uncertainOlderVideoAndShuffleAssetsStayUnknown() {
        assertEquals(PhotoRepeat.UNKNOWN, MediaClassification.shufflePhoto(false, false, true, cycle = 2))
        assertEquals(VideoAssetClass.UNKNOWN, MediaClassification.video(true, false, false, false,
            SourceSpan(0, 10_000), emptyList(), cycleNumber = 3).asset)
    }

    @Test fun photoAndVideoPeriodsUseTheirOwnCountedFirstPresentation() {
        val t0 = now - 86_400_000L
        val t1 = now - 3_600_000L
        val accumulated = CumulativeMediaStats()
            .add(RecentMediaEntry(t0, MediaKind.VIDEO, "v", mode = PresentationMode.AUTOMATIC,
                counted = true, videoAsset = VideoAssetClass.NEW_ASSET_IN_CYCLE,
                videoFootage = VideoFootageClass.FIRST_FOOTAGE), t0)
            .add(RecentMediaEntry(t1, MediaKind.PHOTO, "p", mode = PresentationMode.AUTOMATIC,
                counted = true, photoRepeat = PhotoRepeat.NEW_IN_CYCLE), t1)
        val photo = RotationDiagnostics.photoFields(PhotoRotationSnapshot(PhotoRotationMode.SMART), accumulated, now)
        val video = RotationDiagnostics.videoFields(VideoRotationSnapshot(configured = true), accumulated, now)
        assertTrue(photo.getValue("Cross-cycle repeats (R6-R11 history)").contains(DiagnosticTime.format(t1)))
        assertTrue(video.getValue("Repeated video assets - cross-cycle (R6-R11 history)").contains(DiagnosticTime.format(t0)))
        assertEquals(1L, accumulated.photoCounted)
        assertEquals(1L, accumulated.videoCounted)
    }

    @Test fun incompleteCumulativeStatsAreUnknownRatherThanFalseZero() {
        val incomplete = CumulativeMediaStats(complete = false, photoCounted = 1, videoCounted = 1)
        val photo = RotationDiagnostics.photoFields(PhotoRotationSnapshot(PhotoRotationMode.SMART), incomplete, now)
        val video = RotationDiagnostics.videoFields(VideoRotationSnapshot(configured = true), incomplete, now)
        assertTrue(photo.getValue("Cross-cycle repeats (R6-R11 history)").startsWith("Unknown"))
        assertTrue(video.getValue("Repeated footage - same range (R6-R11 history)").startsWith("Unknown"))
    }

    @Test fun cumulativeStatsCountClassificationsAndRoundTrip() {
        val entries = listOf(
            RecentMediaEntry(now - 9, MediaKind.PHOTO, "p1", mode = PresentationMode.AUTOMATIC, counted = true,
                companion = true, cycle = 2, photoRepeat = PhotoRepeat.CROSS_CYCLE),
            RecentMediaEntry(now - 8, MediaKind.PHOTO, "p2", mode = PresentationMode.AUTOMATIC, counted = true,
                cycle = 2, photoRepeat = PhotoRepeat.NEW_IN_CYCLE),
            RecentMediaEntry(now - 7, MediaKind.PHOTO, "p1", mode = PresentationMode.MANUAL_NEXT, counted = true,
                cycle = 2, photoRepeat = PhotoRepeat.SAME_CYCLE_AUTOMATIC),
            RecentMediaEntry(now - 6, MediaKind.PHOTO, "p3", mode = PresentationMode.OFFLINE, counted = true,
                cycle = 2, photoRepeat = PhotoRepeat.SAME_CYCLE_OFFLINE),
            RecentMediaEntry(now - 5, MediaKind.PHOTO, "p1", mode = PresentationMode.HISTORY_REPLAY, counted = false,
                photoRepeat = PhotoRepeat.NOT_APPLICABLE),
            RecentMediaEntry(now - 4, MediaKind.VIDEO, "v1", mode = PresentationMode.AUTOMATIC, counted = true,
                cycle = 1, videoAsset = VideoAssetClass.CROSS_CYCLE_ASSET_REPEAT, videoFootage = VideoFootageClass.PARTIAL_OVERLAP),
            RecentMediaEntry(now - 3, MediaKind.VIDEO, "v2", mode = PresentationMode.FORCED_VIDEO, counted = false,
                videoAsset = VideoAssetClass.NEW_ASSET_IN_CYCLE, videoFootage = VideoFootageClass.FIRST_FOOTAGE),
            RecentMediaEntry(now - 2, MediaKind.VIDEO, "v1", mode = PresentationMode.CONTINUOUS_TEST, counted = false),
            RecentMediaEntry(now - 1, MediaKind.VIDEO, "v1", mode = PresentationMode.HISTORY_REPLAY, counted = false)
        )
        var stats = CumulativeMediaStats()
        entries.forEachIndexed { i, e -> stats = stats.add(e, now - 10 + i) }
        assertEquals(9, stats.presentations)
        assertEquals(4, stats.photoCounted)
        assertEquals(1, stats.photoCrossCycleRepeats)
        assertEquals(1, stats.photoNewInCycle)
        assertEquals(1, stats.photoSameCycleAutomaticRepeats)
        assertEquals(1, stats.photoSameCycleOfflineRepeats)
        assertEquals(2, stats.photoSameCycleClassified)
        assertEquals(1, stats.photoManualRecorded)
        assertEquals(1, stats.photoCompanionDisplays)
        assertEquals(1, stats.photoOfflineCounted)
        assertEquals(1, stats.photoHistoryReplaysNotCounted)
        assertEquals(4, stats.photoClassifiedTotal)
        assertEquals(1, stats.videoCounted)
        assertEquals(1, stats.videoCrossCycleAssetRepeats)
        assertEquals(1, stats.videoPartialOverlap)
        assertEquals(1, stats.videoFootageClassified)
        assertEquals(1, stats.videoForcedNotCounted)
        assertEquals(1, stats.videoTestNotCounted)
        assertEquals(1, stats.videoHistoryReplaysNotCounted)
        assertEquals(4, stats.notCounted)
        assertEquals(now - 9, stats.firstAt)
        assertEquals(stats, CumulativeMediaStats.fromJson(stats.toJson()))
    }

    private val stats = CumulativeMediaStats(
        schema = 2, firstAt = now - 86_400_000L, updatedAt = now,
        firstPhotoAt = now - 86_400_000L, firstVideoAt = now - 43_200_000L,
        photoCounted = 100, photoNewInCycle = 60, photoCrossCycleRepeats = 30,
        photoSameCycleAutomaticRepeats = 1, photoSameCycleOfflineRepeats = 5,
        photoCompanionDisplays = 4, photoManualRecorded = 2, photoHistoryReplaysNotCounted = 3,
        videoCounted = 50, videoNewAssetInCycle = 20, videoCrossCycleAssetRepeats = 25,
        videoSameCycleAssetRepeats = 5, videoFirstFootage = 30, videoNewFootage = 10,
        videoPartialOverlap = 6, videoRepeatedFootage = 3, videoUnmeasuredFootage = 1,
        videoForcedNotCounted = 2, videoTestNotCounted = 7, videoHistoryReplaysNotCounted = 1
    )

    @Test fun photoFieldsReportAccuratePeriodsAndDenominators() {
        val snapshot = PhotoRotationSnapshot(
            mode = PhotoRotationMode.SMART, inventoryEligible = 1000, inventorySavedAt = now - 3_600_000L,
            cycleNumber = 3, uniqueInCycle = 250, remainingInCycle = 750, completionPercent = 25.0,
            presentationsSinceR5 = 1000, lifetimeUniqueDisplayed = 900, eligibleShownAtLeastOnce = 800,
            sameCycleAutomaticSinceR5 = 0, sameCycleOfflineSinceR5 = 2, metricsRepeatedSinceR5 = 880,
            pairedDisplaysSinceR5 = 50, duplicateWindowShort = 0, duplicateWindowLong = 0,
            eventCooldownOverrides = 1, frequencyOverrides = 3, offlineDisplaysSinceR5 = 4,
            parentEvents = 100, childGroups = 120, eventCoveragePercent = 96.5,
            duplicateGroups = DuplicateGroupSummary(3, 7, true), metadataCheckedAt = now - 7_200_000L,
            metadataFullAt = now - 3_600_000L
        )
        val fields = RotationDiagnostics.photoFields(snapshot, stats, now)
        assertEquals("250 of 1000", fields["Photo rotation · cycle 3"])
        assertEquals("250 of 1000", fields["Rotation progress"])
        assertEquals("750", fields["Photos remaining in current inventory"])
        assertEquals("25.0% of eligible", fields["Cycle completion"])
        assertEquals("0 of 1000 recorded presentations (0.0%)", fields["Unexpected automatic same-cycle repeats (Smart Rotation, since R5)"])
        assertEquals("2 of 1000 recorded presentations (0.2%)", fields["Offline same-cycle repeats (since R5)"])
        assertTrue(fields.getValue("Cross-cycle repeats (R6-R11 history)").contains("30 of 100 counted presentations since"))
        assertTrue(fields.getValue("Cross-cycle repeats (R6-R11 history)").endsWith("(30.0%)"))
        assertTrue(fields.getValue("Same-cycle repeats (R6-R11 history)").contains("1 automatic + 5 offline of 100 counted presentations"))
        assertTrue(fields.getValue("Unexpected same-cycle automatic repeats (R6-R11 history)").contains("1 of 100 counted presentations"))
        assertTrue(fields.getValue("Unexpected same-cycle automatic repeats (R6-R11 history)").endsWith("(1.0%)"))
        assertTrue(fields.getValue("Manual photo presentations recorded (R6-R11 history)").contains("2 of 100"))
        assertTrue(fields.getValue("Immich duplicate groups").contains("3 group(s); 7 eligible asset(s)"))
        assertTrue(fields.getValue("Immich duplicate groups").contains("duplicateId"))
        assertTrue(fields.getValue("Immich duplicate groups").contains("not visual similarity"))
        assertTrue(fields.getValue("Visually similar groups").startsWith("Unavailable"))
        assertEquals("100 / 120", fields["Parent events / child groups"])
        assertEquals("96.5%", fields["Event coverage (since R5)"])
    }

    @Test fun shuffleAndFixedModesReportUnavailableInsteadOfEstimating() {
        val shuffle = PhotoRotationSnapshot(PhotoRotationMode.SHUFFLE, inventoryEligible = 500,
            inventorySavedAt = now - 60_000L, cycleNumber = 2, uniqueInCycle = 125, remainingInCycle = 375,
            completionPercent = 25.0)
        val fields = RotationDiagnostics.photoFields(shuffle, CumulativeMediaStats(), now)
        assertEquals("Standard shuffle", fields["Rotation mode"])
        assertEquals("125 of 500", fields["Photo rotation · cycle 2"])
        assertTrue(fields.getValue("Unexpected automatic same-cycle repeats (since R5)").startsWith("Unavailable"))
        assertTrue(fields.getValue("Lifetime unique displayed (Smart Rotation, since R5)").startsWith("Unavailable"))
        assertTrue(fields.getValue("Immich duplicate groups").startsWith("Unavailable"))
        assertTrue(fields.getValue("Total presentations (since R5)").startsWith("Unavailable"))
        assertTrue(fields.getValue("Cross-cycle repeats (R6-R11 history)").contains("0 of 0 counted presentations"))
        assertTrue(fields.getValue("Cross-cycle repeats (R6-R11 history)").contains("Unavailable - no counted presentations"))
        val fixed = PhotoRotationSnapshot(PhotoRotationMode.FIXED, inventoryEligible = 500, inventorySavedAt = now)
        val fixedFields = RotationDiagnostics.photoFields(fixed, CumulativeMediaStats(), now)
        assertTrue(fixedFields.getValue("Photo rotation · current cycle").startsWith("Unavailable - fixed order"))
        assertEquals("Unknown - requires current inventory and rotation state", fixedFields["Cycle completion"])
        assertTrue(RotationDiagnostics.photoFields(null, CumulativeMediaStats(), now).getValue("Photo rotation").startsWith("Unknown"))
    }

    @Test fun videoFieldsReportPersistedValuesAndUnknownInventory() {
        val restarted = VideoRotationSnapshot(
            configured = true, cycleNumber = 3, persistedSeen = 412, deferredActive = 5, deferredStored = 6,
            quarantineActive = 4, quarantineStored = 4, footageAssets = 498, footageIntervals = 1262,
            footageMs = 9_844_000L, recentAssets = 498, opportunitiesPlayed = 1903, opportunitiesDeferred = 611,
            opportunitiesFailed = 400, opportunityPending = false, sessionAvailable = false,
            persistedStateAvailable = true
        )
        val fields = RotationDiagnostics.videoFields(restarted, stats, now)
        val unknown = "Unknown - no verified inventory in this process"
        assertEquals(unknown, fields["Total discovered videos"])
        assertEquals(unknown, fields["Duration-qualified videos"])
        assertEquals(unknown, fields["Excluded (short or incompatible)"])
        assertEquals("3", fields["Current cycle"])
        assertEquals("Unknown - requires current inventory (seen persisted: 412)", fields["Unique presented in cycle 3"])
        assertEquals("412", fields["Seen this cycle (persisted)"])
        assertEquals("Unknown - requires complete current inventory", fields["Cycle completion"])
        assertTrue(fields.getValue("Remaining in cycle").startsWith("Unknown"))
        assertEquals("5 active - 6 stored", fields["Deferred until retry (30 min)"])
        assertEquals("4 active - 4 stored", fields["Quarantined, retry after six hours"])
        assertEquals("498", fields["Assets with measured footage recorded"])
        assertEquals("1262", fields["Merged footage intervals"])
        assertEquals("9844.0 s", fields["Covered source seconds"])
        assertTrue(fields.getValue("Repeated video assets - cross-cycle (R6-R11 history)").contains("25 of 50 counted presentations since"))
        assertTrue(fields.getValue("Repeated video assets - cross-cycle (R6-R11 history)").endsWith("(50.0%)"))
        assertTrue(fields.getValue("First measured footage - new video (R6-R11 history)").endsWith("(60.0%)"))
        assertTrue(fields.getValue("Previously unseen footage of a shown video (R6-R11 history)").endsWith("(20.0%)"))
        assertTrue(fields.getValue("Partly overlapping footage (R6-R11 history)").endsWith("(12.0%)"))
        assertTrue(fields.getValue("Repeated footage - same range (R6-R11 history)").endsWith("(6.0%)"))
        assertTrue(fields.getValue("Not-counted video presentations (R6-R11 history)").contains("manual/forced 2 - continuous/suite tests 7 - history replays 1"))
        assertEquals("1903", fields["Successfully played"])
        assertEquals("65.3%", fields["Successful opportunities"])
        assertTrue(fields.getValue("Preparation failures by reason (session)").startsWith("Unavailable"))
        assertTrue(fields.getValue("Session outcomes (this process)").startsWith("Unavailable"))
        assertEquals("Unavailable", fields["Video rotation updated"])
        val live = restarted.copy(discovered = 640, qualified = 612, pending = 0, excluded = 28,
            inventoryAt = now - 60_000L, rotationUpdatedAt = now - 30_000L, completeInventory = true,
            presentedInCycle = 412, remainingInCycle = 200, completionPercent = 412 * 100.0 / 612, unavailable = 7,
            sessionAvailable = true, sessionAttempts = 37, sessionDecoderReady = 35, sessionComplete = 214,
            sessionPartial = 9, sessionUnknown = 3, sessionFallback = 6,
            preparationReasons = mapOf("below_minimum" to 12))
        val liveFields = RotationDiagnostics.videoFields(live, stats, now)
        assertEquals("640", liveFields["Total discovered videos"])
        assertEquals("612", liveFields["Duration-qualified videos"])
        assertEquals("28", liveFields["Excluded (short or incompatible)"])
        assertEquals("412 of 612", liveFields["Unique presented in cycle 3"])
        assertEquals("67.3% of qualified", liveFields["Cycle completion"])
        assertEquals("200", liveFields["Remaining in cycle"])
        assertEquals("412 of 612", liveFields["Rotation progress"])
        assertTrue(liveFields.getValue("Session outcomes (this process)").contains("attempts 37 - decoder ready 35 - complete 214"))
        assertTrue(liveFields.getValue("Preparation failures by reason (session)").contains("below_minimum: 12"))
        val disabled = RotationDiagnostics.videoFields(VideoRotationSnapshot(configured = false), stats, now)
        assertEquals("Not configured for this source", disabled["Video rotation"])
        val snapshot = RotationDiagnosticsSnapshot(
            PhotoRotationSnapshot(PhotoRotationMode.SMART, inventoryEligible = 10, inventorySavedAt = now,
                cycleNumber = 1, uniqueInCycle = 5, completionPercent = 50.0, sameCycleAutomaticSinceR5 = 0,
                presentationsSinceR5 = 10),
            live, now
        )
        val summary = RotationDiagnostics.summaryFields(snapshot, stats)
        assertTrue(summary.getValue("Photo cycle").contains("5 of 10 eligible"))
        assertTrue(summary.getValue("Rotation diagnostics").contains("Media rotation"))
        assertTrue(summary.getValue("Cross-cycle repeats (R6-R11 history)").contains("30 of 100"))
        val exports = RotationDiagnostics.exportLines(snapshot, stats, listOf(RecentMediaEntry(now - 5, MediaKind.PHOTO, "p1",
            mode = PresentationMode.AUTOMATIC, counted = true, cycle = 1, photoRepeat = PhotoRepeat.NEW_IN_CYCLE)), now)
        assertTrue(exports.any { it == "Photo rotation diagnostics" })
        assertTrue(exports.any { it == "Video rotation diagnostics" })
        assertTrue(exports.any { it.startsWith("Recent media history (1 retained of 500") })
    }

    @Test fun smartRotationExposesPreviouslyExposedWithoutChangingSelection() {
        val pair = listOf(SmartPhoto("p0", "e0", 0, null), SmartPhoto("p1", "e1", 0, null))
        val covered = SmartRotation(pair, mapOf("p0" to 1L, "p1" to 2L), initialSequence = 2, initialCycle = 1, initialCycleStart = 0)
        val roll = requireNotNull(covered.choose(SmartSettings(), emptySet()))
        assertTrue(roll.nextCycle)
        val rollover = covered.displayed(roll, false, null)
        assertEquals(2, rollover.cycle)
        assertTrue(rollover.previouslyExposed)
        assertFalse(rollover.prematureRepeat)
        assertEquals(PhotoRepeat.CROSS_CYCLE, MediaClassification.smartPhoto(rollover, false))
        val freshEngine = SmartRotation(listOf(SmartPhoto("p2", "e2", 0, null)), emptyMap(), initialSequence = 0)
        val fresh = requireNotNull(freshEngine.choose(SmartSettings(), emptySet()))
        assertEquals("p2", fresh.photo.id)
        val display = freshEngine.displayed(fresh, false, null)
        assertFalse(display.previouslyExposed)
        assertFalse(display.prematureRepeat)
        assertEquals(PhotoRepeat.NEW_IN_CYCLE, MediaClassification.smartPhoto(display, false))
    }

    @Test fun diagnosticRenderingDoesNotChangeRotationChoices() {
        val photos = (0 until 40).map { SmartPhoto("asset-$it", "event-${it / 5}", it / 10, null) }
        fun sequence(withDiagnostics: Boolean): List<String> {
            val engine = SmartRotation(photos, emptyMap(), initialSequence = 0, seed = 11)
            val chosen = mutableListOf<String>()
            var stats = CumulativeMediaStats()
            repeat(60) { i ->
                val choice = requireNotNull(engine.choose(SmartSettings(), emptySet()))
                val display = engine.displayed(choice, false, null)
                chosen += choice.photo.id
                if (withDiagnostics) {
                    val entry = RecentMediaEntry(now + i, MediaKind.PHOTO, choice.photo.id, mode = PresentationMode.AUTOMATIC,
                        counted = true, cycle = display.cycle, photoRepeat = MediaClassification.smartPhoto(display, false))
                    stats = stats.add(entry, now + i)
                    RotationDiagnostics.photoFields(PhotoRotationSnapshot(PhotoRotationMode.SMART, inventoryEligible = 40,
                        cycleNumber = display.cycle, uniqueInCycle = engine.progress().seen, completionPercent = 10.0), stats, now + i)
                    RecentMediaDiagnostics.fields(listOf(entry), 0)
                    RecentMediaDiagnostics.exportLines(listOf(entry))
                    StartupMusicDiagnostics.fields(emptyList(), 0)
                }
            }
            return chosen
        }
        assertEquals(sequence(false), sequence(true))
        fun videoSequence(render: Boolean): List<String> {
            val ids = (0 until 30).map { "v$it" }.toSet()
            val rotation = VideoRotation()
            val picked = mutableListOf<String>()
            var stats = CumulativeMediaStats()
            repeat(45) { i ->
                val reservation = requireNotNull(rotation.select(ids, emptySet(), emptySet(), Random(7 + i)))
                picked += reservation.asset
                if (render) RotationDiagnostics.videoFields(VideoRotationSnapshot(configured = true,
                    cycleNumber = rotation.cycle, persistedSeen = rotation.seen.size, qualified = ids.size), stats, now)
                rotation.present(reservation)
                if (render) {
                    val entry = RecentMediaEntry(now + i, MediaKind.VIDEO, reservation.asset, mode = PresentationMode.AUTOMATIC,
                        counted = true, cycle = rotation.cycle, videoAsset = VideoAssetClass.NEW_ASSET_IN_CYCLE,
                        videoFootage = VideoFootageClass.FIRST_FOOTAGE)
                    stats = stats.add(entry, now + i)
                    RecentMediaDiagnostics.exportLines(listOf(entry))
                }
            }
            return picked
        }
        assertEquals(videoSequence(false), videoSequence(true))
    }
}
