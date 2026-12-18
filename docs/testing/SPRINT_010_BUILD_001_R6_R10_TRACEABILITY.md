# SPRINT_010_BUILD_001_R6_R10 — traceability

Version **2.10.1-r6-r10 (51)**, DEF-025 automatic video rotation correction.
Baseline: R6-R9 (50) `2.10.1-r6-r9` replacement candidate exact source archive.

## Acceptance criteria and evidence

| Requirement / verification item | Automated evidence (`R6R10VideoRecoveryTest` unless noted) | Status |
| --- | --- | --- |
| 1. Persistent `below_minimum` quarantine for automatic reservations | `belowMinimumQuarantinePersistsAcrossDreamSessionsAndDoesNotResetHistory`; source `MyDreamService.noteRotationFailure`, `VideoRecoveryPolicy.quarantineFailure` | Host verified |
| 2. `input_budget` bounded deferral threshold | `inputBudgetDefersOnlyAfterThreeFailuresAndExpires` | Host verified |
| 3. Strict no-repeat rotation and existing history preserved | `allSevenCurrentCycleTailAssetsResolveWithoutPrematureHistory`; `mixedQuarantinedAndDeferredTailRollsOverOnlyWithRecentProof`; `rotationHistoryRoundTripsAcrossFailureMarksAndRestarts`; existing `R6R7VideoRecoveryTest`, `R6R7ReviewRecoveryTest`, `VideoRotationR3Test`, `R6R5RotationTest` | Host verified |
| 4. Startup volume correction and DEF-024 safeguards preserved | Files unchanged; targeted `StartupVolumePolicyTest`, `StartupVolumeControllerTest`, `R6R9CecVolumeTest`, `R6R6ReviewTest`; `startupPlaybackGateAllowsAutomaticVideoOnlyAfterSafeResolution` | Host verified (physical TV pending) |
| 5. Quarantine/deferral expiry cannot recreate indefinite tail stall | `quarantineAndDeferralExpiryReEvaluatesWithoutIndefiniteStall`; `commingledTailAssetsResolve...` cases in `allSeven...` and `mixed...`; `inputBudgetDefersOnlyAfterThreeFailuresAndExpires` | Host verified |
| 6. Stale capability proof has no circular rollover dependency | `recentAndStaleCapabilityProofBreaksCircularDependencyWithoutPlayback`; existing `R6R7ReviewRecoveryTest.productionTailRestartAndProbeBreakCircularDependency` | Host verified |
| 7. All preparation/handoff failure reasons reviewed for blocking gaps | `reviewedFailureReasonsHaveCompleteRotationRecoveryClassification`; `SPRINT_010_BUILD_001_R6_R10_FAILURE_REVIEW.md` | Host verified; source reviewed |
| 8. Confirmed equivalent gaps handled within existing recovery architecture | `reviewedFailureReasonsHaveCompleteRotationRecoveryClassification`; `unavailablePreparationServiceHoldsRotationAndRecovers`; source `VideoRecoveryPolicy.kt`, `MyDreamService.kt` | Host verified; source reviewed |
| 9. Continuous testing preserved and does not alter rotation history | `continuousAndForcedTestPlansNeverAlterAutomaticRotationState`; source `MyDreamService.startVideo`/`prefetchDuringPlayback` (`videoTestMode` selects no rotation reservation); full host regression | Host verified; source reviewed |
| All seven current cycle-tail assets with representative failure conditions | `allSevenCurrentCycleTailAssetsResolveWithoutPrematureHistory` (4 `below_minimum`, `input_budget`, `segment_validation_failed`, `timeout`) | Host verified |
| Mixed quarantined and deferred tail assets | `mixedQuarantinedAndDeferredTailRollsOverOnlyWithRecentProof` | Host verified |
| Recent and stale capability proof | `recentAndStaleCapabilityProofBreaksCircularDependencyWithoutPlayback` | Host verified |
| Successful rollover into next cycle | `allSevenCurrentCycleTailAssetsResolveWithoutPrematureHistory`; `mixedQuarantinedAndDeferredTailRollsOverOnlyWithRecentProof`; `recentAndStaleCapabilityProofBreaksCircularDependencyWithoutPlayback` | Host verified |
| No premature repeats or falsely recorded presentations | `allSeven...`; `rotationHistoryRoundTripsAcrossFailureMarksAndRestarts`; existing `R6R7ReviewRecoveryTest` | Host verified |
| Preservation of existing rotation history | `belowMinimumQuarantinePersistsAcrossDreamSessionsAndDoesNotResetHistory`; `rotationHistoryRoundTripsAcrossFailureMarksAndRestarts` | Host verified |
| Unavailable VideoPrep service and subsequent recovery | `unavailablePreparationServiceHoldsRotationAndRecovers`; existing `R6R7ReviewRecoveryTest.prolongedStallAndServiceOutageNeverCommitWithoutPresentation` | Host verified |
| Startup volume and playback gating regression protection | `startupPlaybackGateAllowsAutomaticVideoOnlyAfterSafeResolution`; targeted R6-R9 volume suites (45 existing tests) | Host verified (physical TV pending) |
| Build/candidate identity 51, `2.10.1-r6-r10`; APK, checksums, exact source | `:app:assembleDebug`; candidate packaging under `working_files` | See execution results below |

## DEF-026 independent-review correction evidence (replacement candidate)

| Requirement / verification item | Automated evidence (`R6R10VideoRecoveryTest` unless noted) | Status |
| --- | --- | --- |
| Production transport-to-recovery classification corrected | `productionTransportResponseAndJobMappingDistinguishesInfrastructureFromAssetFailures`; source `VideoPrepClient.transportFailureReason`/`responseFailureReason`/`jobFailureReason`/`preparationWaitTimeoutReason`/`unexpectedFailureReason`, `VideoRotationRecovery.record`, `MyDreamService.noteRotationFailure`/`prepareVideoMedia` | Host verified; source reviewed |
| Socket timeout / interrupted timeout → global hold, not asset timeout | `productionTransportResponseAndJobMappingDistinguishesInfrastructureFromAssetFailures`; `repeatedTransportAndHttpFailuresUseGlobalHoldWithoutAssetPenalty` | Host verified |
| Generic HTTP 500 / 5xx / 408, protocol and clip download/IO failures → global hold | `productionTransportResponseAndJobMappingDistinguishesInfrastructureFromAssetFailures`; `repeatedTransportAndHttpFailuresUseGlobalHoldWithoutAssetPenalty` | Host verified |
| Transport/client timeout distinguished from confirmed server job `timeout` | `productionTransportResponseAndJobMappingDistinguishesInfrastructureFromAssetFailures`; `allSevenCurrentCycleTailAssetsResolveWithoutPrematureHistory` | Host verified |
| Infrastructure failures cannot defer/quarantine healthy assets or falsely advance history | `repeatedTransportAndHttpFailuresUseGlobalHoldWithoutAssetPenalty`; `mixedInfrastructureAndAssetFailuresPreserveStrictRotationAndRecover`; `infrastructureOutageWithDeferredTailCannotRollUntilRecoveryProof` | Host verified |
| Automatic playback resumes after infrastructure recovery | `repeatedTransportAndHttpFailuresUseGlobalHoldWithoutAssetPenalty`; `mixedInfrastructureAndAssetFailuresPreserveStrictRotationAndRecover`; `infrastructureOutageWithDeferredTailCannotRollUntilRecoveryProof` | Host verified |
| Repeated infrastructure, mixed infrastructure/asset failures, outage recovery, strict rotation | `repeatedTransportAndHttpFailuresUseGlobalHoldWithoutAssetPenalty`; `mixedInfrastructureAndAssetFailuresPreserveStrictRotationAndRecover`; `infrastructureOutageWithDeferredTailCannotRollUntilRecoveryProof`; existing `VideoRotationR3Test`, `R6R5RotationTest`, `R6R7ReviewRecoveryTest` | Host verified |
| Tests exercise actual production transport-to-recovery path | `Harness.fail` delegates to production `VideoRotationRecovery.record`; new tests call production `VideoPrepClient` mapping functions and `VideoEnd` codes before the shared recorder; existing store/rotation tests retained | Host verified; source reviewed |
| DEF-025 seven tail assets preserved | `allSevenCurrentCycleTailAssetsResolveWithoutPrematureHistory` (uses `VideoEnd.BELOW_MINIMUM.code` and production `jobFailureReason` for `input_budget`, `segment_validation_failed`, `timeout`); all prior DEF-025 tests | Host verified |
| Startup volume/DEF-024/Spotify/settings/history preserved | Targeted volume suites (`R6R9CecVolumeTest`, `StartupVolumeControllerTest`, `StartupVolumePolicyTest`, `R6R6ReviewTest`); unchanged source files; full regression | Host verified (physical TV pending) |

## Test execution results

Environment: Windows PowerShell 5.1; Android Studio JBR 21; Android SDK
compileSdk 36.1; Gradle 9.4.1 wrapper; existing reduced-memory configuration
(`org.gradle.jvmargs=-Xmx1536m -Dfile.encoding=UTF-8`, `org.gradle.daemon=false`,
`org.gradle.parallel=false`, `org.gradle.workers.max=1`,
`kotlin.compiler.execution.strategy=in-process`; `--no-daemon --max-workers=1 --console=plain`).
Free physical memory baseline before build: 1.70 GB. No Java/Gradle processes remained after runs.

- **Targeted tests (replacement candidate):** 10 suites / **103 tests, all passed,
  0 failures/errors/skips, exit 0**, 61.2 s. Suites: `R6R10VideoRecoveryTest` (15),
  `R6R7VideoRecoveryTest` (9), `R6R7ReviewRecoveryTest` (3), `VideoPreparationTest` (11),
  `VideoRotationR3Test` (7), `R6R5RotationTest` (13), `R6R9CecVolumeTest` (23),
  `StartupVolumeControllerTest` (9), `StartupVolumePolicyTest` (6), `R6R6ReviewTest` (7).
  Memory monitor: min free physical 1.77 GB; max Java working set 1,274 MB / private
  1,506 MB. Two preliminary replacement runs: attempt1 failed test compilation on an extra
  closing brace in the test file (no tests executed); attempt2 executed 103 tests with two
  failures caused by future-dated test clock marks in
  `inputBudgetDefersOnlyAfterThreeFailuresAndExpires` and
  `rotationHistoryRoundTripsAcrossFailureMarksAndRestarts` (test fixture timing, not
  production); clocks were moved slightly into the past and the final rerun passed.
- **Full host regression (replacement candidate):** `:app:testDebugUnitTest --rerun`
  **exit 0**, 38 suites / **253 tests (252 passed, 1 known skip
  `SmartReplayTest.compareAnonymousPeopleReplay`), 0 failures, 0 errors**, 36.3 s. Memory
  monitor: min free physical 1.99 GB; max Java working set 868 MB / private 1,009 MB.
- **Build (replacement candidate):** `:app:assembleDebug` **exit 0**, 38 actionable tasks
  (3 executed, 35 up-to-date), 38.4 s (BUILD SUCCESSFUL in 37s). Memory monitor: min free
  physical 2.30 GB; max Java working set 730 MB / private 830 MB. APK:
  `R6_R10_WORK/app/build/outputs/apk/debug/app-debug.apk`, **25,018,447 bytes**, timestamp
  2026-12-17 23:40:22 -05:00, SHA-256
  `622DC6AE05722A79A962BE87CE70DA72114D5D4EC0965064808E01288C70F113`.
  `aapt`: package `ca.thedavisons.screensaver`, versionCode 51, versionName
  `2.10.1-r6-r10`, label `Ron's ScreenSaver`, minSdk 24, targetSdk 36, compileSdk 36;
  ZIP entries 966; `apksigner verify`: v2 verifies with Android Debug certificate
  SHA-256 `a4209209ae31461cfca8cae3d6493998a583afb9346e946d3ca5910f23ffc564` (matches
  installed R6-R8/R6-R9 signing identity).
- **Evidence folder:** `working_files\reports\R6_R10_DEF026_BUILD_20261217-232937\`
  (targeted, full regression and assemble logs, memory CSV/summaries, memory baseline,
  monitoring script, `*-attempt1/2` preliminary logs). First candidate evidence remains at
  `working_files\reports\R6_R10_BUILD_20261217-225457\` (three preliminary attempts:
  one test compilation syntax failure and two test-model assertion runs; candidate
  superseded).
- **Not executed:** physical TV installation/acceptance, Android emulator smoke test,
  instrumentation tests, Pi/VideoPrep tests, commit, push or tag. Physical acceptance
  requires separate owner approval.
