# SPRINT_010_BUILD_001_R6_R9 — traceability

Version **2.10.1-r6-r9 (50)**, CEC-aware startup volume limiter for DEF-023.
Baseline: R6-R8 (49) `2.10.0-dev1-r6-r8`. Scope approved 2026-12-17 including
interrupted-build recovery plan, reduced-memory compilation configuration and
guarded stepwise HDMI-CEC restoration.

## Acceptance criteria and evidence

| Criterion | Evidence | Status |
| --- | --- | --- |
| Normal/non-CEC fast path applies target and verifies settled volume before success | `R6R9CecVolumeTest.normalTvFastPathVerifiesSettledAndAllowsPlayback`; `volumeAlreadyBelowMaximumIsUnchangedAndSafe` | Host verified; physical TV pending |
| CEC override detected and bounded stepwise reduction converges 50→35 without raising | `R6R9CecVolumeTest.cecSingleStepOverrideConvergesReliablyFrom50To35` (14 steps, 600 ms spacing, 9,800 ms) | Host verified; physical TV pending |
| Delayed CEC responses handled; no false success on late receiver snap-back | `delayedCecResponseWithinVerificationWindowsIsHandled`; `delayedReceiverResponseBeyondStepWindowDoesNotReportFalseSuccess` | Host verified |
| Manual and unexpected volume changes abort safely; manual value not restored over | `manualVolumeInterventionDuringCecLoopAbortsAndPreservesManualVolume`; `unexpectedDownwardChangeAbortsSafely`; `unexpectedUpwardChangeAbortsWithoutAllowingLoudPlayback` | Host verified; physical TV pending |
| No-progress retry once then abort; attempt cap/timeout bounded | `noProgressRetriesOnceThenAborts`; `excessiveReductionTimesOutWithoutSuccess` | Host verified |
| Dream stop/ownership loss cancel loop and invalidate old callbacks | `dreamTerminationCancelsStartupAdjustmentAndDelayedCallbacks`; `ownershipChangeSupersedesCecLoopAndOldCallbacksCannotAffectNewSession` | Host verified; physical TV pending |
| Mute preserved; never increase startup; existing policy/migration/guard tests green | `R6R9CecVolumeTest.mutedStartupIsPreservedAndAllowsPlayback`; `StartupVolumePolicyTest`; `StartupVolumeControllerTest`; `R6R6ReviewTest` | Host verified; physical TV pending |
| Playback gate blocks automatic music/video until resolved; failed adjustment denies automatic loud playback with diagnostic; stop releases gate | `audioPlaybackGateBlocksAutomaticAudioUntilResolved`; `failedAdjustmentGateSkipsAutomaticLoudPlaybackWithDiagnostic`; `timedOutAdjustmentGateSkipsAutomaticLoudPlaybackWithDiagnostic`; source inspection `MyDreamService.kt` | Host verified; source reviewed; physical TV pending |
| Guarded stepwise CEC restoration raises one step at a time and is bounded | `cecExitRestorationRaisesOneStepAtATime`; source constant `MAX_RESTORE_STEPS=20`, `RESTORE_DEADLINE_MS=12_000` | Host verified; source reviewed; physical TV pending |
| Restoration cancelled on manual/external change; departure leaves volume reduced rather than fighting/raising unexpectedly | `manualVolumeDuringCecRestorationCancelsRemainingSteps`; `externalVolumeChangeDuringCecRestorationSkipsRestore`; `newSessionSupersedesInFlightCecRestoration`; source review `issueRestoreStepLocked`/`onRestoreStepSettled` | Host verified; source reviewed; physical TV pending |
| Existing R6-R8 startup behavior and settings compatibility preserved | `StartupVolumeControllerTest` (adapted async); `StartupVolumePolicyTest`; `R6R6ReviewTest`; full host regression | Host verified |
| Build/candidate identity 50, `2.10.1-r6-r9`; APK and checksums | `:app:assembleDebug`; replacement candidate packaging under `working_files/candidates` | Host verified; replacement candidate prepared; physical acceptance pending |

## DEF-024 correction evidence (owner-approved 2026-12-17)

| Criterion | Evidence | Status |
| --- | --- | --- |
| Receiver-override mode only on exact expected single CEC step (`orig - 1`, clamped to allowed maximum, above maximum) | `R6R9CecVolumeTest.singleCecStep49IsRecognizedAsReceiverOverride`; `cecSingleStepOverrideConvergesReliablyFrom50To35`; source inspection `StartupVolumeController.onInitialSettled` | Host verified; physical TV pending |
| Partial decrease 50→40 during initial wait treated as ambiguous/external; aborts without another set call; manual protection set; playback denied while above 35 | `R6R9CecVolumeTest.partialDecreaseDuringInitialWaitIsAmbiguousAndAborts` | Host verified; physical TV pending |
| Unchanged initial settle 50→50 treated as ambiguous/external; aborts without another set call; manual protection set; playback denied while above 35 | `R6R9CecVolumeTest.unchangedInitialSettleIsAmbiguousAndDeniesPlayback` | Host verified; physical TV pending |
| No-progress retry remains on a legitimate single CEC step followed by stalled steps | `R6R9CecVolumeTest.noProgressRetriesOnceThenAborts` (`NoProgressCecPort`) | Host verified |
| Approved volume limits, playback gating, cancellation, ownership and restoration safeguards preserved | Targeted 45 tests (existing 42 + 3 new); full host regression 37 suites / 238 tests | Host verified; physical TV pending |

## Test execution (replacement candidate after DEF-024 correction)

- Environment: Windows PowerShell 5.1; Android Studio JBR 21; Android SDK
  compileSdk 36.1. Owner-approved reduced-memory configuration:
  `org.gradle.jvmargs=-Xmx1536m -Dfile.encoding=UTF-8`, `org.gradle.daemon=false`,
  `org.gradle.parallel=false`, `org.gradle.workers.max=1`,
  `kotlin.compiler.execution.strategy=in-process`; Gradle launched with
  `--no-daemon --max-workers=1 --console=plain`.
- Build: `:app:assembleDebug` passed, exit 0, 38 actionable tasks (3 executed,
  35 up-to-date), 66.0 s (BUILD SUCCESSFUL in 1m 4s). APK:
  `R6_R9_WORK/app/build/outputs/apk/debug/app-debug.apk`, 25,016,165 bytes,
  timestamp 2026-12-17 19:34:37 -05:00, SHA-256
  `0C03FBE7130FE26CCFF6DEF427C4C0CFE809DD1C1E2775318B97A8F1BDCB8B5C`.
  `aapt`: package `ca.thedavisons.screensaver`, versionCode 50, versionName
  `2.10.1-r6-r9`, minSdk 24, targetSdk 36, compileSdk 36; ZIP entries 966;
  `apksigner verify`: v2 scheme verified, Android Debug certificate.
  Memory monitor: minimum free physical 0.62 GB; max Java working set 701 MB /
  private 799 MB.
- Targeted tests: `StartupVolumePolicyTest` (6), `StartupVolumeControllerTest` (9),
  `R6R9CecVolumeTest` (23), `R6R6ReviewTest` (7) = 4 suites, 45 tests, all passed,
  exit 0, 183.1 s. Memory: minimum free physical 0.69 GB; max Java working set
  1,452 MB / private 1,978 MB.
- Full host regression: `:app:testDebugUnitTest --rerun` passed: 37 suites,
  238 tests, 237 passed, 1 known skip (`SmartReplayTest.compareAnonymousPeopleReplay`),
  0 failures, 0 errors, exit 0, 42.7 s. Memory: minimum free physical 1.06 GB;
  max Java working set 854 MB / private 1,073 MB.
- Evidence: `working_files/reports/R6_R9_DEF024_BUILD_20261217/` contains Gradle
  logs, memory samples/summaries and baseline; replacement candidate copies include
  test-result XML. Original candidate evidence remains preserved under
  `working_files/reports/R6_R9_BUILD_20261217/` and its candidate directory (superseded).

## Not executed

Physical TV deployment/volume acceptance, Android emulator smoke test,
instrumentation tests and Pi/VideoPrep tests. Physical deployment requires
separate owner approval. No commit, push or tag is authorized.
