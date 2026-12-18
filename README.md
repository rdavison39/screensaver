# Ron's ScreenSaver

Native Android TV photo and video screensaver backed by Immich. The installed release is **2.10.1-r6-r10 (versionCode 51)** on the Sony Bravia. The reviewed replacement APK is retained under `working_files/candidates/R6_R10_CANDIDATE-20261217-234242-288/` (SHA-256 `622DC6AE05722A79A962BE87CE70DA72114D5D4EC0965064808E01288C70F113`). Installation, startup-volume reduction and automatic video cycle recovery are evidenced; remaining acceptance items are listed in the [release record](docs/testing/R6_R10_51_RELEASE.md).

## Start here

- [Release record](docs/testing/R6_R10_51_RELEASE.md): version, verification, physical evidence and remaining checks.
- [Current status](working_files/CURRENT_STATUS.md): local operational handoff (excluded from Git).
- [FOR-NEXT-SPRINT.md](FOR-NEXT-SPRINT.md): historical handover; its older baseline is superseded by the release record.
- [AGENTS.md](AGENTS.md): mandatory development rules.
- [Architecture](docs/architecture/CURRENT_ARCHITECTURE.md): historical baseline and subsequent build changes.
- [Installation and rollback](docs/deployment/SONY_BRAVIA_INSTALLATION.md).
- [Historical picture-frame acceptance](docs/testing/SPRINT_004_BUILD_001C_ACCEPTANCE.md).
- [Historical Sprint 003 acceptance](docs/testing/SPRINT_003_BUILD_006_ACCEPTANCE.md).
- [R6-R10 recovery requirements](docs/requirements/SPRINT_010_BUILD_001_R6_R10.md).
- [NASWatchdog](NASWatchdog/README.md): separately maintained Pi/NAS monitoring and recovery component.

## Features

Selected albums, all eligible timeline photos or photos containing people; complete inventory pagination, fixed/shuffle/Smart Rotation, transitions, companion photos, motion and frames, persistent offline photo cache, recovery and diagnostics. Optional automatic muted video uses a separate Pi VideoPrep service. Spotify music uses the native TV app. Startup volume has one non-raising maximum with guarded HDMI ARC/CEC handling. See the [current architecture](docs/architecture/CURRENT_ARCHITECTURE.md) and [release record](docs/testing/R6_R10_51_RELEASE.md).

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
