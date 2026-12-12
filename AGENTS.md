# ScreenSaver development rules

1. Obtain explicit approval before removing, disabling or deprecating functionality or changing the UI.
2. Implement only approved build requirements. Keep changes focused and avoid unnecessary architecture or dependency changes.
3. Preserve compatibility with the Sony Bravia television and Android TV emulator.
4. Add appropriate automated tests for all functional changes. Run applicable regressions before and after implementation.
5. Keep credentials, API keys, tokens and sensitive URLs out of logs, documentation and shared output.
6. Obtain explicit approval before deploying to a physical device, committing or pushing.
7. Preserve unrelated worktree changes and backward compatibility with existing settings unless explicitly authorized otherwise.
8. Preserve slideshow modes, rendering, companion photos, album selection, timing and configuration options.
9. Maintain version-controlled requirements, architecture and investigation records. Give each implementation build an identifiable application version and build number.
10. Report acceptance criteria individually. Distinguish verified results, assumptions, and unverified or unexecuted tests.
11. Stop after the authorized build and present the results. Begin the next build only with approval.
12. Provide complete changes rather than requiring manual assembly of partial code snippets. The historical `AI commandments` and device readme record earlier milestones and setup procedures.

## Risk-Based Testing and Emulator Usage

- Run compilation and targeted automated tests for each build.
- Run full regression tests for major changes and final acceptance.
- Limit Android TV emulator smoke tests to 2-3 minutes where practical.
- Shut down the emulator when testing is complete.
- Perform extended playback, scheduled refresh, memory and performance testing on the physical Sony Bravia.
- Defer emulator-specific graphics troubleshooting unless it blocks development.
- Record deferred tests explicitly. Never report unexecuted tests as passed.
- Whenever providing instructions requiring the ScreenSaver settings screen, include standalone PowerShell ADB commands to open MainActivity.
- Begin all PowerShell command blocks with Clear-Host.

## Handover and release checkpoints

- Read `FOR-NEXT-SPRINT.md` and current build records before resuming a paused project. No new sprint or build is implied by closeout.
- Record APK version, size, timestamp, SHA-256, actual deployment and test status; distinguish development closeout from full physical acceptance.
- Preserve compatible signing material and release APKs privately outside Git. Review staged content for secrets and unrelated changes; obtain explicit approval before tagging as well as committing or pushing.

## Resource-constrained development

- Use targeted tests for routine changes and full host
  regression at major changes and release acceptance.
- Separate source installation, compilation and deployment.
- Avoid unnecessary baseline recompilation.
- Prefer one Gradle worker, disabled parallel execution,
  a 1536 MB Gradle heap and in-process Kotlin compilation
  on the current memory-constrained laptop.
- Default to at least 2 GB available RAM before building.
  Temporary overrides require owner approval and must not
  permanently weaken the safeguard.
- Diagnostic scripts must display complete output, save it
  to Downloads and copy it to the Windows clipboard.
- Begin PowerShell command blocks with Clear-Host.
- Provide complete replacement scripts instead of asking
  the owner to edit previously pasted commands.
- Keep generated .kotlin/ files out of version control.
- Current workflow uses ZIP source packages and PowerShell
  without Codex.

- Routine diagnostic and source exports must automatically copy text or actual files (Windows FileDropList) to the clipboard, verify success and show green confirmation. No routine YES prompts. Keep confirmation for destructive/high-risk actions.
