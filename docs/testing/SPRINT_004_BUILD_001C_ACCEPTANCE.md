# SPRINT_004 BUILD_001C - Acceptance Record

## Release identity

- Version: 2.4.3
- Android versionCode: 24
- Acceptance date: December 1, 2026
- Baseline: 209f9cd / SPRINT_003-complete
- Proposed tag: SPRINT_004_BUILD_001C-complete
- Sprint 004 remains open.
- Codex usage: zero.

## Implementation history

| Build | Version | Scope |
|---|---|---|
| 001 | 2.4.0 | Walnut frame and blurred background |
| 001A | 2.4.1 | Independent stationary background and photo motion |
| 001B | 2.4.2 | Improved coverage and unified companion background |
| 001C | 2.4.3 | Improved multidirectional panning |

## Accepted behavior

- Stationary walnut perimeter frame.
- Independent full-size blurred background.
- Improved photograph coverage with limited cropping.
- Preservation of photograph aspect ratio.
- Unified companion photograph background.
- Removal of nested companion blur effects.
- Expanding, shrinking and multidirectional panning.
- Target motion distribution: 35% expand, 35% shrink,
  30% pan.
- Constant scale during panning.
- Existing slideshow selection and transitions retained.

## Automated regression

Full host unit regression executed December 1, 2026.

- 13 test suites.
- 48 tests passed.
- Zero failures, errors or skipped tests.
- Gradle exit code: 0.
- Execution time: 1 minute 20 seconds.

| Suite | Passed |
|---|---:|
| FrameBlurTest | 3 |
| FrameFitTest | 3 |
| AlbumDiscoveryTest | 12 |
| ConnectionSecurityTest | 2 |
| DiscoveryRefreshTest | 4 |
| MetadataDiscoveryTest | 1 |
| OfflinePlaybackTest | 6 |
| PhotoCacheTest | 5 |
| PhotoLayoutTest | 2 |
| PhotoMotionTest | 3 |
| ServerContactHistoryTest | 2 |
| ShuffleRotationTest | 4 |
| ExampleUnitTest | 1 |
| Total | 48 |

## Physical deployment

- Sony Bravia BRAVIA 4K UR2.
- ADB endpoint: 192.168.0.38:5555.
- APK checksum verified before installation.
- In-place installation succeeded.
- Installed version validation passed.
- MainActivity launched successfully.
- Owner visual acceptance: "everything looks good now".

## Limitations

- Exact physical motion frequency was not measured.
- Extended playback and memory endurance were not tested
  during this build.
- Android instrumentation tests were not executed.
- Outstanding Sprint 003 physical acceptance checks
  remain outstanding unless separately verified.
- The deployment script validated version numbers but
  did not display them correctly.
- Full host regression passed; this is not a claim of
  exhaustive physical-device acceptance.

## Next development

BUILD_002 configuration work is deferred.
No further implementation is authorized by this closeout.

## APK recovery metadata

- Filename: ScreenSaver_2.4.3_BUILD_001C.apk
- Size: 21123101 bytes
- Local timestamp: 2026-12-01 22:07:43
- SHA-256: 3D3D8B29842D08D4D36A7278DFD09369286D1FD564C5E3FA5503082B87DE6D8A
- Preserve APK and compatible signing material privately outside Git.
