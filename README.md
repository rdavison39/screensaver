# Ron's ScreenSaver

Native Android TV photo screensaver backed by Immich. The Sprint 3 software baseline is **2.3.1 (build 20)**; physical build 20 acceptance remains pending. No next build is authorized.

## Start here

- [FOR-NEXT-SPRINT.md](FOR-NEXT-SPRINT.md): handover, release metadata, deferred work and recovery.
- [AGENTS.md](AGENTS.md): mandatory development rules.
- [Architecture](docs/architecture/CURRENT_ARCHITECTURE.md): historical baseline and subsequent build changes.
- [Installation and rollback](docs/deployment/SONY_BRAVIA_INSTALLATION.md).
- [Acceptance record](docs/testing/SPRINT_003_BUILD_006_ACCEPTANCE.md).
- [Latest build](docs/requirements/SPRINT_003_BUILD_006B.md).
- [NASWatchdog](NASWatchdog/README.md): separately maintained Pi/NAS monitoring and recovery component.

## Features

Selected albums, all eligible timeline photos or photos containing people; complete inventory pagination, persistent shuffle, fixed order, transitions, companion photos, bounded prefetch, persistent offline photo cache, recovery and diagnostics. No direct NAS access from the TV.

## Build on Windows

Use Android Studio, the checked-in Gradle wrapper, JDK 21 and the SDK specified by the current Gradle configuration. From repository root:

```powershell
Clear-Host
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain
```

APK: `app/build/outputs/apk/debug/app-debug.apk`. Package: `ca.thedavisons.screensaver`. Follow the installation runbook for an approved same-signer upgrade. Do not clear data or uninstall routinely. Keep credentials and signing material private. See the handover for the final recorded checksum and verification limitations.
