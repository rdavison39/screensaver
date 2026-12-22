# R6-R14 (55) traceability

Release R6-R14, versionCode 55, `2.10.4-r6-r14`; defect DEF-031; requirements
[SPRINT_014_BUILD_001_R6_R14](../requirements/SPRINT_014_BUILD_001_R6_R14.md); investigation
[DEF-031](../investigations/DEF_031_VIDEO_ROTATION_RELIABILITY_20261222.md); correction record
[R6_R14_55_VIDEO_ROTATION](R6_R14_55_VIDEO_ROTATION.md).

| Requirement | Implementation | Evidence |
| --- | --- | --- |
| FR-01 reliable configured rotation; a failure or miss does not postpone the next opportunity | `MyDreamService.slideshowRunnable` due branch uses `videoCadence.boundaryMissed()` (no reset); `videoFinished` no longer resets the cadence; `VideoPolicy.kt` `VideoCadence.boundaryMissed()`/`fallbackPhotos` | `R6R14VideoRotationTest.onePhotoBetweenVideosAlternatesPhotoAndVideo`, `configuredRatiosRespectPhotoCounts`, `missedBoundaryKeepsTheVideoDueAndCountsFallbackPhotos`, `fallbackPhotosDoNotConsumeTheConfiguredRatioOrResetTheDueState`, `failedIntendedVideoIsReplacedByTheReadyReserveInTheSamePhotoSlot`; R6-R13 device sample analysis |
| FR-02 stable segment identity; no unnecessary recalculation/invalidation; variety preserved | `MyDreamService.startVideo` adopts `adopted.span` (window drawn only for a new plan); `adoptReserve`/`adoptDueReadyReserve`/`substituteSlowPlan`; `preparation_requested` logs `plan.span` and `adopted=`; `VideoPrepClient.resolvedSegmentStart` accepts relocated automatic segments and keeps replay exact; `learnVideoDuration` on success | `relocatedAutomaticSegmentIsAcceptedWithItsActualStart`, `replayStillRequiresTheSavedStartAndFixturesKeepTheServiceStart`, `intelligentSpansFitTheLearnedServerDurationAfterARelocation`; `rotationHistoryCommitsOnlyThePresentedReservation`; Pi log job ids matched to Android requests |
| FR-03 bounded ready reserve prepared in advance | `VideoReserve.kt` (`VIDEO_RESERVE_AHEAD = 2`, `chooseReserve`); `MyDreamService.fillVideoReserve` called from `videoQualified`, `recordVideoCadence`, `prepareUpcomingVideo`, slideshow tick, job completion (`handler.post`) | `readyReserveEntryIsAdoptedBeforeTheIntendedInProgressEntry`, `intendedEntryIsAdoptedWhenItIsReady`, `intendedInProgressEntryIsAdoptedWhenNothingIsReady` |
| FR-04 ready-video substitution before a photo fallback | `chooseReserve` ready-first; `adoptReserve` (dropped-invalid release, substitution counter); `adoptDueReadyReserve` after failure/ready; `substituteSlowPlan` at a due boundary | `invalidEntryIsDroppedAndAnotherPreparedVideoTakesItsPlace`, `failedIntendedVideoIsReplacedByTheReadyReserveInTheSamePhotoSlot`, `readyReserveEntryIsAdoptedBeforeTheIntendedInProgressEntry` |
| FR-05 graceful fallback, bounded retry, no repeated permanent failure | Due state persists; photographs continue; `VideoFailures`/`VideoRotationRecovery` back-off and deferral unchanged; reserve entries dropped when invalid/deferred | `emptyReserveFallsBackToPhotosUntilAVideoBecomesReady`, `invalidEntryIsDroppedAndAnotherPreparedVideoTakesItsPlace`; existing `R6R5RotationTest`, `R6R7VideoRecoveryTest`, `R6R10VideoRecoveryTest` |
| FR-06 bounded resources | reserve capacity 2; one job at a time (`videoPrepareJob`/reserve job checks, Pi single job); `releaseReserve`; `clearPrefetchVideo` on stop/inventory/source/teardown; clip cache `CLIP_LIMIT * (VIDEO_RESERVE_AHEAD + 2)` with stale clip cleanup | `reserveIsBoundedOrderedAndReleasesEveryEntryOnce`; code inspection of `stopVideo`, `updateVideoInventory`, `clearVideoState`, `stopDiscovery` |
| FR-07 diagnostics and System Health | new events (`opportunity_fallback`, `reserve_dropped`, `reserve_substituted`, `reserve_promoted`, `segment_relocated`); asset/`reserve=` details; `RotationStats.reserveReady/reservePreparing/substitutions/relocations`; `VideoRotationSnapshot`; `RotationDiagnostics.videoFields`/`RotationDiagnosticsReader` | `rotationDiagnosticsExposeReserveSubstitutionsAndRelocations`; `R6R11RotationDiagnosticsTest` unchanged and passing |
| Regression protection | no changes to `Spotify*.kt`, `StartupVolume*.kt`, `SystemHealthSettings.kt`, `VideoRotation.kt` selection, `VideoSpanStore.kt`, `VideoPlayback.kt`, `VideoShortPolicy.kt`, `VideoPreparation.kt`, settings, `VideoPrep/` | full host regression 48 suites / 367 tests (366 passed, 1 known skip, 0 failures); `slowMotionEndingIsPreserved` |

## Release outcome (2026-12-22)

Installed on the Sony Bravia on 2026-12-22 with installation and version verification PASS
(versionCode 55, `2.10.4-r6-r14`); independent review CONDITIONAL PASS; owner operational acceptance
granted (videos every other photo, video playback, sound and volume control confirmed working). The
formal 30-minute diagnostic run, the ≥95% opportunity target and individual Spotify acceptance
scenarios remain unmeasured. See the [release record](R6_R14_55_RELEASE.md).

## Candidate evidence

- APK identity, SHA-256, signer and emulator smoke: candidate `review/BUILD_REPORT.md`.
- Initial failure evidence and device sample analysis:
  `working_files/reports/R6_R14_VIDEO_ROTATION_DIAGNOSTICS_20261222/` (initial) and
  `working_files/reports/R6_R14_VIDEO_ROTATION_20261222_BUILD_*` (build).
