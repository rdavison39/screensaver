# Ron's ScreenSaver

Native Android TV photo and video screensaver backed by Immich. The installed and owner-accepted final release is **2.10.2-r6-r12 (versionCode 53)** on the Sony Bravia. The reviewed APK is retained under `working_files/candidates/R6_R12_CANDIDATE-20261220-151946/` (24,557,645 bytes, SHA-256 `6D60F10ECB5FC16E135B611F39EF634AE1D49BA450E732AC0A2F3A9A5EF12326`). Installation, natural automatic startup and playback are evidenced; the owner accepted the one-point startup-volume discrepancy (settled 36 against target 35) and waived the remaining qualification cycles and the two-hour monitoring. See the [release record](docs/testing/R6_R12_53_RELEASE.md) for verified results, accepted limitations and rollback information.

## Start here

- [Release record](docs/testing/R6_R12_53_RELEASE.md): final release identity, version history, verification, physical acceptance outcome, accepted limitations and recovery.
- [R6-R10 (51) record](docs/testing/R6_R10_51_RELEASE.md): previous milestone release evidence.
- [Current status](working_files/CURRENT_STATUS.md): local operational handoff (excluded from Git).
- [FOR-NEXT-SPRINT.md](FOR-NEXT-SPRINT.md): historical handover; its older baseline is superseded by the release record.
- [AGENTS.md](AGENTS.md): mandatory development rules.
- [Architecture](docs/architecture/CURRENT_ARCHITECTURE.md): historical baseline and subsequent build changes.
- [Installation and rollback](docs/deployment/SONY_BRAVIA_INSTALLATION.md).
- [Historical picture-frame acceptance](docs/testing/SPRINT_004_BUILD_001C_ACCEPTANCE.md).
- [Historical Sprint 003 acceptance](docs/testing/SPRINT_003_BUILD_006_ACCEPTANCE.md).
- [R6-R12 requirements](docs/requirements/SPRINT_012_BUILD_001_R6_R12.md) and [R6-R10 recovery requirements](docs/requirements/SPRINT_010_BUILD_001_R6_R10.md).
- [NASWatchdog](NASWatchdog/README.md): separately maintained Pi/NAS monitoring and recovery component.

## Features

Selected albums, all eligible timeline photos or photos containing people; complete inventory pagination, fixed/shuffle/Smart Rotation, transitions, companion photos, motion and frames, persistent offline photo cache, recovery and diagnostics. Optional automatic muted video uses a separate Pi VideoPrep service. Spotify music uses the native TV app. Startup volume is a bounded best-effort reduction to one non-raising maximum: it accepts downward HDMI ARC/CEC feedback, shows a transient target/current overlay, and never withholds photos, video or Spotify playback. See the [current architecture](docs/architecture/CURRENT_ARCHITECTURE.md) and [release record](docs/testing/R6_R12_53_RELEASE.md).

## Build on Windows

Use Android Studio, the checked-in Gradle wrapper, JDK 21 and the SDK specified by the current Gradle configuration. From repository root:

```powershell
Clear-Host
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain
```

APK: `app/build/outputs/apk/debug/app-debug.apk`. Package: `ca.thedavisons.screensaver`. The retained release APK is in `working_files/candidates/`; local rebuilds are not the reviewed artifact until independently verified. Follow the [installation runbook](docs/deployment/SONY_BRAVIA_INSTALLATION.md) for an approved same-signer upgrade. Keep credentials and signing material private.

## Picture frame functionality

The accepted Sprint 004 prototype adds a stationary walnut
frame, full-size blurred background, improved photo coverage,
unified companion backgrounds, and expanding, shrinking
and multidirectional panning motion.

This section records the accepted Sprint 004 picture-frame milestone; later R6 settings and behavior are described in the release record and current source.
