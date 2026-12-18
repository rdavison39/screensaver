# SPRINT_010_BUILD_001_R6_R8 — traceability

Version **2.10.0-dev1-r6-r8 (49)**, final authorized startup volume
simplification. Defect: DEF-023. Single actual TV volume index maximum
(default 35), `target = minOf(current, configuredMaximum)`.

## Acceptance criteria

| Criterion | Evidence | Status |
| --- | --- | --- |
| Default maximum is actual index 35 | `StartupVolumePolicyTest.defaultMaximumIs35` | Host verified |
| Actual indices 70/50/40 -> 35; 35 ->35; 25/10/0 unchanged | `StartupVolumePolicyTest.targetIsMinimumOfCurrentAndConfiguredMaximum`; `StartupVolumeControllerTest.reducesActualVolumeAboveMaximumAndLeavesAtOrBelowUnchanged` | Host verified; physical TV pending |
| Changed maximum applies next launch | `StartupVolumePolicyTest.changedMaximumAppliesActualVolumeIndices`; `StartupVolumeControllerTest.changedMaximumAndNon100DeviceRangeUseActualIndices` | Host verified; physical TV pending |
| Maximum is actual index, not percentage | `StartupVolumePolicyTest.maximumIsActualVolumeIndexNotPercentage`; controller non-100 device range test (maximum index 60 -> 35) | Host verified |
| Nonzero device minimum without raising | `StartupVolumePolicyTest.nonzeroMinimumRespectsSupportedRangeWithoutRaising`; `StartupVolumeControllerTest.nonzeroMinimumRespectsRangeWithoutRaising` | Host verified; physical TV pending |
| Never increase automatically | `StartupVolumePolicyTest.targetNeverExceedsCurrentAcrossBounds`; controller at/below-maximum cases | Host verified; physical TV pending |
| Explicit mute preserved | `StartupVolumeControllerTest.explicitMuteIsPreserved` | Host verified; physical TV pending |
| Manual adjustments preserved | `StartupVolumeControllerTest.manualVolumeAdjustmentIsPreservedAtRestore`; guard test | Host verified; physical TV pending |
| Restoration safeguards preserved | `StartupVolumeControllerTest.restorationSafeguardsSkipUncertainOrExternallyChangedVolume`; guard test | Host verified |
| Stale owner superseded | `StartupVolumeControllerTest.staleOwnerIsSupersededAndOldRestoreCannotOverwrite` | Host verified |
| Preparation failure releases ownership | `StartupVolumeControllerTest.preparationFailureReleasesOwnershipForNextLaunch`; `policyReadFailureReleasesOwnershipForNextLaunch` | Host verified |
| One-time migration; TV record to 35; lower device max; later changes persist | `R6R6ReviewTest.legacyTvPolicyMigratesOnceToSingleMaximum35`, `migrationUsesDeviceMaximumWhenLowerThan35`, `subsequentMaximumChangesPersistAcrossRestartAndDoNotRemigrate`, `oldCustomModesMigrateOnceToSingleDefault35` | Host verified; physical migration pending |
| Single UI setting and approved help text | `SpotifyMusicSettings.kt` source inspection | Source verified; physical UI pending |
| Existing functionality preserved | Full Android host regression: 36 suites, 215 tests, 214 passed, 1 known skip, 0 failures, 0 errors | Host verified |

## Test execution

- Targeted: `StartupVolumePolicyTest` (6), `StartupVolumeControllerTest` (9),
  `R6R6ReviewTest` (7) passed: 22 tests, exit 0.
- Full host: `:app:testDebugUnitTest --rerun` passed: 36 suites, 215 tests,
  214 passed, 1 skipped (`SmartReplayTest.compareAnonymousPeopleReplay`),
  0 failures, 0 errors, exit 0.
- Build: `:app:assembleDebug` passed, exit 0. APK
  `R6_R8_WORK/app/build/outputs/apk/debug/app-debug.apk`, 24,426,573 bytes,
  2026-12-16 23:57:09 -05:00, SHA-256
  `9264338B2144BCCAF7A9817CD3C52E88DFD59019C6C6414B574DAFC0FF9578BC`.
- Environment: Windows PowerShell; Android Studio JBR 21.0.10; Android SDK
  compileSdk 36.1; owner-approved temporary 1,024 MB heap/no-daemon override.

## Not executed

Physical TV deployment/volume acceptance, Android emulator smoke test,
instrumentation tests and Pi/VideoPrep tests. Physical deployment requires
separate owner approval. No commit, push or tag was performed.

## Review follow-up and working_files disposition

- Mode-based startup calculations and controls removed; single actual-index
  maximum implemented with one-time migration to 35 or lower device maximum.
- Controller ownership/preparation-failure paths remain host-tested.
- Root cause remains documented as probable, not proven; physical acceptance
  should capture `adb logcat -s ScreenSaverVolume` during a launch.
- `working_files/` discrepancy with draft V6.1 vs authoritative V6.0 remains
  recorded in the investigation; no structure created without owner approval.
