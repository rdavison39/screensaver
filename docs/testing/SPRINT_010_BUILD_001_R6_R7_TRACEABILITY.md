# R6-R7 test and acceptance traceability

| Acceptance item | Automated evidence | Physical status |
| --- | --- | --- |
| 1,104 seen, seven incompatible, three failing | `R6R7VideoRecoveryTest.productionTailDefersWithoutCountingFailedVideosAsSeen` | Pending: preserve the installed history and observe automatic rollover. |
| Strict no-repeat and service outage | `productionTailDefersWithoutCountingFailedVideosAsSeen`, `temporaryUnavailabilityRecoversBeforeAnyRepeat`, existing `VideoRotationR3Test` | Pending long playback. |
| Quarantine and retry | Existing `R6R6ReviewTest.quarantineSurvivesLargeLibraryRestartAndExpires`; R7 capability response gate | Pending R7 Pi activation and six-hour retry behavior. |
| Automatic prepared handoff | `preparedAutomaticClipRemainsEligibleForFirstPhotoHandoff` tests reservation and cadence; `preparedBelowMinimum` requires measured original source duration | Exact R6-R6 handoff cause remains unconfirmed; player and visual handoff require Sony acceptance. |
| Intelligent footage and cinematic source time | `intelligentFootageCoversLongSourceBeforeReusingIt`, `mergedHistoryRetainsOldCoverageAndMeasuredSlowMotionProgress` | Pending cinematic display and footage comparison. |
| Footage migration and >1,024 records | `existingFootageHistoryAbove1024AndDeferredStateSurviveRestart` | Existing device data must be preserved on installation. |
| Legacy preparation | `VideoPrep.test_service.test_legacy_container_headers_and_bounded_conversion` uses synthetic ASF and MPEG-PS originals | Real WMV/ASF and MPEG-PS assets require Pi/TV acceptance. |
| R6-R6 volume | Existing `StartupVolumePolicyTest` and `R6R6ReviewTest` in full regression | Previously accepted settings preserved; physical checks remain open. |

Full Android XML and VideoPrep transcripts are in the candidate handback. A Windows direct route to the production prep service was unavailable during development; the three remaining production assets were not probed by this candidate's new diagnostics.

## Independent review correction evidence

`R6R7ReviewRecoveryTest` drives the same `VideoRecoveryPolicy.select` used by `MyDreamService.pickRotation`: the production 1,104/7/3 tail, restart without proof, three timeout failures, expired proof, general service outage, successful probe, cycle commitment only after presentation, and a deferred video rejoining as unseen. `R6R7VideoRecoveryTest` round trips merged three-minute footage, a 190-second merged range, disjoint partial ranges and interval extension across store restarts; malformed out-of-bound ranges are rejected without discarding valid coverage. Physical probe, Sony playback and Pi deployment remain unexecuted.
