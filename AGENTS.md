# ScreenSaver development rules

Before performing any development work, read and follow the authoritative common Development Rules at:
`C:\Rons Documents\Rons Personal Stuff\gitRepos\repo-programs\developmentRules\Development_Rules.md`
If that file is inaccessible, stop and inform the owner. This file contains only ScreenSaver-specific requirements; do not duplicate the common rules.

Start with `working_files/CURRENT_STATUS.md`; `FOR-NEXT-SPRINT.md`, the architecture, requirements and acceptance records retain historical project context.

## Application and platform

- Native Android TV photo screensaver backed by Immich. Preserve compatibility with the Sony Bravia television (BRAVIA_4K_UR2, Android 10 / SDK 29, last ADB endpoint `192.168.0.38:5555`) and Android TV emulator.
- Preserve slideshow modes, rendering, companion photos, album selection, timing and configuration options, and backward compatibility with existing settings.
- Package: `ca.thedavisons.screensaver`; settings activity: `.MainActivity`; screensaver service: `.MyDreamService`. Immich runs on Raspberry Pi 5 (SSH alias `RaspberryPi-Home`).
- Give each implementation build an identifiable application version and build number. Maintain version-controlled requirements, architecture and investigation records. Historical `AI commandments` and device readme record earlier milestones and setup procedures.
- NASWatchdog is separately maintained in `NASWatchdog/` with its own build/version; follow `NASWatchdog/AGENTS.md`.
- Provide complete changed files rather than requiring manual assembly of partial code snippets.

## Build, device and testing

- Build from the repository root with the Gradle wrapper, JDK 21 and the configured SDK:
  `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain`
  APK output: `app/build/outputs/apk/debug/app-debug.apk`.
- Use in-place upgrades (`adb install -r`) with compatible signing and increasing versionCode. Never uninstall or clear data as a routine upgrade step. Obtain explicit approval before deploying to a physical device, committing, pushing or tagging.
- Risk-based testing: compilation and targeted automated tests for each build; full host regression for major changes and final acceptance. Limit Android TV emulator smoke tests to 2-3 minutes where practical and shut down the emulator afterwards. Perform extended playback, scheduled refresh, memory and performance testing on the physical Sony Bravia. Defer emulator-specific graphics troubleshooting unless it blocks development. Record deferred tests explicitly; never report unexecuted tests as passed.
- Whenever instructions require the ScreenSaver settings screen, include standalone PowerShell ADB commands to open MainActivity. Begin PowerShell command blocks with `Clear-Host` and provide complete replacement scripts.
- Resource-constrained laptop: use targeted tests for routine changes and full host regression at major changes and release acceptance; separate source installation, compilation and deployment; avoid unnecessary baseline recompilation. Prefer one Gradle worker, disabled parallel execution, a 1536 MB Gradle heap and in-process Kotlin compilation. Default to at least 2 GB available RAM before building; temporary overrides require owner approval and must not permanently weaken the safeguard.
- Keep generated `.kotlin/` files out of version control.

## Handover and release checkpoints

- Read `FOR-NEXT-SPRINT.md`, `working_files/CURRENT_STATUS.md` and current build records before resuming. No new sprint or build is implied by closeout.
- Record APK version, size, timestamp, SHA-256, actual deployment and test status; distinguish development closeout from full physical acceptance.
- Preserve compatible signing material and release APKs privately outside Git; verify candidate manifests and checksums. Review staged content for secrets and unrelated changes.
- Report acceptance criteria individually. Distinguish verified results, assumptions, and unverified or unexecuted tests. Stop after the authorized build and present the results.
