# Ron's ScreenSaver

Native Android TV photo and video screensaver backed by Immich. The installed and owner-accepted operational release is **2.10.4-r6-r14 (versionCode 55)** on the Sony Bravia. The reviewed APK is retained under `working_files/candidates/R6_R14_55_CANDIDATE-20261222-142641/` (24,623,181 bytes, SHA-256 `a0da37db4d710f67cec4a22c1a52b852a7b8e8898a0b00040b76088617a9de5a`). Installation and version verification passed on 2026-12-22; the owner granted operational acceptance (videos playing every other photo as configured, video playback, sound and volume control working). The independent review remains a CONDITIONAL PASS, and the formal 30-minute diagnostic run, the ≥95% scheduled video opportunity target and individual Spotify acceptance scenarios are recorded as unmeasured. See the [release record](docs/testing/R6_R14_55_RELEASE.md) for verified results, accepted limitations and rollback information.

## Start here

- [Release record](docs/testing/R6_R14_55_RELEASE.md): current release identity, version history, verification, defect closeout, owner operational acceptance, accepted limitations and recovery.
- [R6-R12 (53) record](docs/testing/R6_R12_53_RELEASE.md) and [R6-R10 (51) record](docs/testing/R6_R10_51_RELEASE.md): previous milestone release evidence.
- [Current status](working_files/CURRENT_STATUS.md): local operational handoff (excluded from Git).
- [FOR-NEXT-SPRINT.md](FOR-NEXT-SPRINT.md): historical handover; its older baseline is superseded by the release record.
- [AGENTS.md](AGENTS.md): mandatory development rules.
- [Architecture](docs/architecture/CURRENT_ARCHITECTURE.md): historical baseline and subsequent build changes.
- [Installation and rollback](docs/deployment/SONY_BRAVIA_INSTALLATION.md).
- [Historical picture-frame acceptance](docs/testing/SPRINT_004_BUILD_001C_ACCEPTANCE.md).
- [Historical Sprint 003 acceptance](docs/testing/SPRINT_003_BUILD_006_ACCEPTANCE.md).
- [R6-R14 requirements](docs/requirements/SPRINT_014_BUILD_001_R6_R14.md), [R6-R13 requirements](docs/requirements/SPRINT_013_BUILD_001_R6_R13.md), [R6-R12 requirements](docs/requirements/SPRINT_012_BUILD_001_R6_R12.md) and [R6-R10 recovery requirements](docs/requirements/SPRINT_010_BUILD_001_R6_R10.md).
- [NASWatchdog](NASWatchdog/README.md): separately maintained Pi/NAS monitoring and recovery component.

## Features

Selected albums, all eligible timeline photos or photos containing people; complete inventory pagination, fixed/shuffle/Smart Rotation, transitions, companion photos, motion and frames, persistent offline photo cache, recovery and diagnostics. Optional automatic muted video uses a separate Pi VideoPrep service. Spotify music uses the native TV app. Startup volume is a bounded best-effort reduction to one non-raising maximum: it accepts downward HDMI ARC/CEC feedback, shows a transient target/current overlay, and never withholds photos, video or Spotify playback. See the [current architecture](docs/architecture/CURRENT_ARCHITECTURE.md) and [release record](docs/testing/R6_R14_55_RELEASE.md).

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
