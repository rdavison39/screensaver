# Sprint 013 BUILD_001 — R6-R13 (54) traceability and verification record

Candidate (not installed, not released, awaiting independent review): versionCode **54**, versionName
**`2.10.3-r6-r13`**; baseline R6-R12 commit `0addefe6f42ab2858f1c4779b8d6e5e1167f00b7`. Requirements:
[SPRINT_013_BUILD_001_R6_R13.md](../requirements/SPRINT_013_BUILD_001_R6_R13.md). Defect: **DEF-030**.

> **Correction R1 (2026-12-22).** The independent review of the original R6-R13 candidate returned
> FAIL; Correction R1 corrects the four findings and the test-coverage gaps on the same release
> identity. The Correction R1 record is [R6_R13_54_CORRECTION_R1.md](R6_R13_54_CORRECTION_R1.md)
> (correction, source references and test evidence for each finding). The sections below marked
> "original candidate" describe the first candidate; the Correction R1 sections describe the current
> candidate. Correction R1 evidence:
> `working_files/reports/R6_R13_54_CORRECTION_R1_BUILD_20261222-084619/` and the Correction R1
> candidate under `working_files/candidates/`.
>
> **Correction R2 (2026-12-22).** The independent re-review of Correction R1 returned FAIL: original
> findings 2, 3 and 4 closed; finding 1 partially closed; new HIGH (local lifecycle change between
> the final check and the automatic command), new MEDIUM (late recovery-summary writes after a
> terminal session) and new LOW (manifest count prose). Correction R2 record:
> [R6_R13_54_CORRECTION_R2.md](R6_R13_54_CORRECTION_R2.md). Candidate:
> `working_files/candidates/R6_R13_CORRECTION_R2-*`; build evidence:
> `working_files/reports/R6_R13_54_CORRECTION_R2_BUILD_*`; initial race-failure evidence:
> `working_files/reports/R6_R13_54_CORRECTION_R2_INITIAL_RACE_*`.

## Correction R2 changes (vs Correction R1)

| File | Change |
|---|---|
| `app/src/main/java/ca/thedavisons/screensaver/SpotifyPlaybackMonitor.kt` | `dispatchGate` (162) and `lifecycle()` (169); command commit critical section (429: final state check, eligibility, `beginRecoveryAttempt`, `sink.recoveryAttempt`, committed `persist`) with no I/O under the gate; lifecycle methods gated (495–552: `notePlaying`, `ownerPaused`, `musicSwitchedOff`, `accountChanged`, `invalidatePending`, `ended`). |
| `app/src/main/java/ca/thedavisons/screensaver/SpotifyMusicSession.kt` | Local lifecycle transitions run inside `monitor.lifecycle { ... }`: renewal start (105), playlist start (250), session end (335), account switch (370), music off (407), intentional pause (415), manual play/resume (416). |
| `app/src/main/java/ca/thedavisons/screensaver/MyDreamService.kt` | `startupRecorder?.recordEnded(...)` moved after `session.end()` (1650/1658) so the gate-protected terminal `stopped` transition precedes the session-end marker. |
| `app/src/main/java/ca/thedavisons/screensaver/StartupMusicDiagnostics.kt` | Terminal guards on `recordRecoveryAttempt` (438) and `recordRecoveryResult` (447); `watchRecoveryText` (776–780) qualifies a `requested` recovery in an ended/stopped session as "session ended before confirmation". |
| `app/src/test/java/ca/thedavisons/screensaver/R6R13CorrectionR2Test.kt` (new) | 12 integration tests: four two-thread dispatch-boundary races (termination, intentional pause, music off, account change), lifecycle-wins-boundary suppression, four `onCommand` command-boundary tests, late recovery-summary writes, ended-session display, two-attempt/five-minute-spacing orchestration. |

Correction R2 race semantics (documented, no atomicity claimed): preventable local races are closed by
the gate; a lifecycle change after the commit is a command already dispatched (cannot be recalled,
attempt preserved, verification cancelled, no late terminal mutation); external Spotify API races
remain unavoidable.

## Correction R2 verification evidence (executed 2026-12-22)

- **Focused tests:** 4 suites / 56 tests passed (22 + 6 + 16 + 12), 0 failures/errors, exit 0.
- **Initial failure evidence:** `R6R13CorrectionR2Test` run against the Correction R1 code — 12
  tests, 6 failed (four boundary races, late summary write, ended-session display); retained with
  the initial test source snapshot; all 12 pass after the correction.
- **Full host regression:** 47 suites / 350 tests, 349 passed, 1 known skip
  (`SmartReplayTest.compareAnonymousPeopleReplay`), 0 failures/errors, exit 0.
- **Combined command:** BUILD SUCCESSFUL, exit 0.
- **APK:** 25,334,631 bytes, 2026-12-22 10:49:57 -05:00, SHA-256
  `61AA3CE11DB8674A44C2545575BE86B7738892772A44FB92A1A71759DC34BEE8`; versionCode 54,
  `2.10.3-r6-r13`; v2 signer `a4209209ae31461cfca8cae3d6493998a583afb9346e946d3ca5910f23ffc564`.
- **Emulator smoke:** isolated read-only AVD; install, cold start (PID 2794), header and startup log
  verified, Diagnostics → System overview & health → Spotify node opened; 0 ScreenSaver crash lines;
  new rows below the fold not visually verified; emulator killed; production TV unchanged
  (versionCode 53 / `2.10.2-r6-r12`).

## Correction R1 source changes (vs the original R6-R13 candidate)

| File | Change |
|---|---|
| `app/src/main/java/ca/thedavisons/screensaver/SpotifyPlaybackMonitor.kt` (new) | Production recovery orchestration: `SpotifyMonitorState` (62), `SpotifyRecoveryRevalidation` (61–102: `forResume`/`forRestart`/`forDevices`/`stillStalled`), ports (`SpotifyMonitorActions`, `SpotifyMonitorSink`), `SpotifyPlaybackMonitor` (131): `begin` 170, `onTick` 178, `statusOnly` 192, `tick` 228, `performRecovery` 285 (fresh playback read, resume/restart verdicts, device list, second fresh read, ownership-window recheck, final lifecycle revalidation, attempt consumption, command, verify scheduling), `eligible` 426, `staleAbort` 431, `notePlaying` 454, `ownerPaused` 457, `musicSwitchedOff` 468, `accountChanged` 479, `invalidatePending` 490, `ended` 497. |
| `app/src/main/java/ca/thedavisons/screensaver/SpotifyWatchdog.kt` | `OWNERSHIP_WINDOW_MS` 120 s (114), `RECOVERY_CONFIRM_INTERVAL_MS` 15 s (116), `RECOVERY_CONFIRM_WINDOW_MS` 90 s (118); `record` (209) resolves a pending attempt only by advancing progress or a track transition and marks expiry/conflict unconfirmed; `verificationConfirms` (334); `handleInterruption` (395) no longer consumes attempts and suppresses while pending; `beginRecoveryAttempt` (502); `abortAttempt` (541) consumes nothing; `invalidateOwnership` (563), `suspend` (573), `markStopped` (584) clear ownership; `MonitorTickKind` + `MonitorLoop` (603) with NORMAL/CONFIRMATION/RECOVERY_VERIFY (verification ticks do not move the 60 s cadence); `verifyRecovery` removed. |
| `app/src/main/java/ca/thedavisons/screensaver/SpotifyMusicSession.kt` | Monitor wiring replaced by the orchestration ports (54–82); `lifecycle` generation counter (49); `scheduleTick`/`cancelTick` for the three timer kinds (147–157); `begin` 158; `monitorBody` 172 (`onTick` + `work` → `monitor.tick`); `requestRepeatPreference` 180; `start` bumps lifecycle and invalidates pending (250); `end` calls `monitor.ended` (330); account switch (367), music off (401), owner pause (407), manual play (408) and renewal start (105) update the orchestration lifecycle state. |
| `app/src/main/java/ca/thedavisons/screensaver/StartupMusicDiagnostics.kt` | `monitorStateAt` field (96) encoded/decoded; recorder terminal guards and `monitorStateAt` in `recordMonitor` (458), `recordWatchStatus` (485), `recordMonitorException` (502), `recordObservation` (409) via `terminal` (450); `MonitorFreshness` (682), `MONITOR_FRESH_MS` 75 s (695), `monitorFreshness` (697), `freshnessText` (708), `monitorStatusText` (722), `playbackStateText` (738), `monitorFields` (781, new `Monitoring freshness` row), `exportLines` now-aware; new suppression event labels. |
| `app/src/main/java/ca/thedavisons/screensaver/SystemHealthSettings.kt` | Spotify detail passes `clock()` to `monitorFields` (273). |
| `app/src/test/java/ca/thedavisons/screensaver/R6R13SpotifyWatchdogTest.kt` | Policy tests updated for attempt consumption at command time, progress/track-transition confirmation, 120 s window, ownership invalidation and the three timer kinds. |
| `app/src/test/java/ca/thedavisons/screensaver/R6R13MonitorDiagnosticsTest.kt` | Added freshness (current/stale/stopped/ended/unavailable) and terminal-status write-protection tests; legacy-record expectations updated for the terminal guard. |
| `app/src/test/java/ca/thedavisons/screensaver/R6R13CorrectionR1Test.kt` (new) | 16 integration-level orchestration/lifecycle tests with mocked Spotify responses, controlled clock/timers and the real persisted recorder behind a queued dispatcher. |


Correction R1 decision-rule changes: normal 60 s cadence and 15 s interruption confirmation unchanged;
recovery verification uses separate 15 s follow-up reads for up to 90 s; attempts are consumed only
when a command is issued and only after fresh revalidation; ownership evidence is valid for 120 s and
invalidated by conflicting playback, owner pause, music off, account change and session end; System
Health shows `Monitoring freshness` and `Stale · ` prefixes; the recorder ignores late monitor writes
after the terminal `stopped` status or the session end.

## Correction R1 verification evidence (executed 2026-12-22)

- **Focused tests:** 3 suites / 44 tests (`R6R13SpotifyWatchdogTest` 22, `R6R13MonitorDiagnosticsTest` 6,
  `R6R13CorrectionR1Test` 16), 0 failures/errors, exit 0. Initial runs failed 11 then 1 of 44 tests;
  logs retained (`focused-test-run-1.log`, `focused-test-run-2.log`, `focused-test-run-3.log`).
- **Full host regression:** 46 suites / 338 tests, 337 passed, 1 known skip
  (`SmartReplayTest.compareAnonymousPeopleReplay`), 0 failures/errors, exit 0.
- **Combined command:** BUILD SUCCESSFUL, exit 0.
- **APK:** 25,332,821 bytes, 2026-12-22 09:00:48 -05:00, SHA-256
  `D1804E03B6D38C7BF8643E87C181D31A1F83C6E652B66C15C5DE68CEF544A1CB`; versionCode 54,
  `2.10.3-r6-r13`; v2 signer `a4209209ae31461cfca8cae3d6493998a583afb9346e946d3ca5910f23ffc564`.
- **Emulator smoke:** isolated read-only AVD; install, cold start (PID 2626), header and startup log
  verified, Diagnostics → System overview & health → Spotify node opened; 0 ScreenSaver crash lines;
  monitor rows below the fold not visually verified; emulator killed; production TV unchanged
  (versionCode 53 / `2.10.2-r6-r12`).

## Original candidate (historical) — working build evidence

`working_files/reports/R6_R13_54_BUILD_20261221-181620/` (original candidate only; do not install).

## Original candidate — source changes

| File | Change |
|---|---|
| `app/src/main/java/ca/thedavisons/screensaver/SpotifyWatchdog.kt` (new) | Pure policy: `SpotifyWatchClass` (9), `SpotifyWatchStatus` (27), `SpotifyRecoveryAction` (58), input/decision/snapshot (62–90), `SpotifyWatchdog` (92–458): `snapshot` 140, `notePlaying` 147, `observe` 159 (ownership, context, progress stall), `record` 177, `recordFailure` 263, `handleInterruption` 290, `verifyRecovery` 391, `finalizeRecoveryFailure` 409, `abortAttempt` 424, `invalidatePending` 441, `markStopped` 449; `MonitorLoop` (464–502): `start` 473, `stop` 478, `runTick` 491. |
| `app/src/main/java/ca/thedavisons/screensaver/SpotifyRules.kt` | `SpotifyPlayback` (7) gains optional `progressMs`, `durationMs`. `owns`/`canRecover` retained unchanged. |
| `app/src/main/java/ca/thedavisons/screensaver/SpotifyAudio.kt` | `readPlayback` (387–389) parses `progress_ms` and `item.duration_ms`. |
| `app/src/main/java/ca/thedavisons/screensaver/SpotifyMusicSession.kt` | `monitorLoop` 54, `begin` 121, scheduling helpers, `recordStatusOnly` 137, `recordMonitorException` 143, `monitorTick` 149, `monitorBody` 153, `monitorPlayback` 179, `persistWatch` 205, `performRecovery` 215, `start` verification `notePlaying`, `end` 387, owner pause / music off / account change status events; manual resume otherwise unchanged. |
| `app/src/main/java/ca/thedavisons/screensaver/StartupMusicDiagnostics.kt` | `StartupMusicSession` monitor fields (93–108); `MonitorUpdate` 112; legacy-safe encode/decode, `MAX_MONITOR_EVENTS` 10; `recordMonitor` 447, `recordWatchStatus` 469, `recordMonitorException` 480; helpers 616–719 (`eventLabel` 618, `monitorStatusText` 653, `playbackStateText` 659, `sessionDurationText` 673, `watchRecoveryText` 687, `monitorFields` 700); `exportLines` includes monitor fields and multi-line events. Existing startup fields/limits unchanged. |
| `app/src/main/java/ca/thedavisons/screensaver/SystemHealthSettings.kt` | Spotify detail adds `Playback device` (272) and `StartupMusicDiagnostics.monitorFields` rows (273); diagram, navigation, styling and health semantics unchanged. |
| `app/build.gradle.kts` | versionCode 54, versionName `2.10.3-r6-r13`. |
| `app/src/test/java/ca/thedavisons/screensaver/R6R13SpotifyWatchdogTest.kt` (new) | 22 focused policy/loop tests (synthetic readings only). |
| `app/src/test/java/ca/thedavisons/screensaver/R6R13MonitorDiagnosticsTest.kt` (new) | 4 focused persistence/compatibility/bounds/health-text tests. |

No changes to MyDreamService, startup volume, video playback/slow motion, photo rotation, settings
schema, Spotify account/renewal flows, Pi, Nginx or swap configuration.

## Final monitoring and recovery decision rules

- **Cadence:** normal check every 60 s (existing `Handler`); a suspected interruption schedules one
  confirmation check 15 s later. A busy operation retries the tick after 5 s without overlapping
  requests. Ticks never re-enter and the next normal tick is always scheduled unless the loop is
  stopped.
- **Classification (successful read):** owned device+context and `is_playing=true` → PLAYING, or
  STALLED when the same track's `progress_ms` did not advance (within tolerance, not a reset) on
  consecutive samples; owned device+context and `is_playing=false` → PAUSED; no player → NO_PLAYER;
  different device → OTHER_DEVICE; different context → OTHER_CONTEXT. Failure classes: AUTH,
  RATE_LIMIT, UNREACHABLE (timeout/network/TLS), API_ERROR (other). Failures never confirm an
  interruption and never consume a recovery attempt.
- **Normal transitions:** a single non-playing or stalled sample only schedules confirmation; if the
  confirmation shows PLAYING, no interruption is recorded (buffering, track changes, repeat reset).
- **Confirmation:** PAUSED/NO_PLAYER/STALLED on the confirmation check, or any later sample of the
  same open episode, confirms the interruption (counted once per episode).
- **Owner/control states:** when music is switched off or the session does not request playback
  (overlay Pause, account change, session end), the state is reported as intentionally paused /
  music off / stopped; no interruption is counted and no command is issued. Monitoring continues
  passively while the session exists.
- **Suspension:** OTHER_DEVICE and OTHER_CONTEXT suspend recovery eligibility, close any open
  episode, never send commands and never disable monitoring. Watching resumes if the owned device
  and context return.
- **Recovery eligibility at confirmation:** requires music enabled, playback wanted, device and
  context known, automatic recovery not disabled, fewer than two attempts used, and ≥300 s since the
  last attempt. NO_PLAYER additionally requires recent owned playback (within 30 minutes, refreshed
  by each PLAYING check or confirmed start); otherwise the result is ambiguous and no command is
  sent. PAUSED/STALLED → one `PUT /me/player/play?device_id=<owned>` (resume). NO_PLAYER → before a
  context restart the session queries `/me/player/devices`, refuses if any other device is active or
  the intended TV is missing/changed (attempt not consumed), then issues one context `play` with the
  owned playlist URI.
- **Result:** an immediate advisory read confirms recovery (`recovered`); otherwise the next
  observation confirms PLAYING (`recovered`) or finalises `unconfirmed` and disables further
  automatic recovery for the session. A rejected command records `failed` and disables further
  automatic recovery. Monitoring continues in every case.
- **Limitation:** Spotify's API cannot distinguish an intentional external pause (another Spotify
  client on the same device and playlist) from an unexpected interruption; the conservative
  two-attempt/one-confirmation design bounds any such override.

## Requirement traceability

| Requirement | Implementation | Focused tests |
|---|---|---|
| SPOT-01 60 s + 15 s confirmation, continue monitoring, no permanent stop, no duplicate/overlap, stop on end | `MonitorLoop`; `monitorTick`/`monitorBody`; `record` OTHER_DEVICE/OTHER_CONTEXT branches; scheduling helpers | `monitorLoopSurvivesRecoverableExceptionsAndDoesNotOverlap`, `monitoringStopsCleanlyWhenTheDreamEnds`, `duplicateMonitoringLoopsArePrevented`, `singleTransientPausedObservationDoesNotTriggerRecovery` |
| SPOT-02 classifications, progress/duration, transition/repeat tolerance | `SpotifyWatchClass`; `observe`; `recordFailure`; `SpotifyAudio.readPlayback` | `normalPlaybackRequiresNoRecovery`, `normalSongTransitionsDoNotTriggerRecovery`, `advancingPlaybackProgressIsRecognized`, `confirmedFrozenPlaybackIsDetected`, `authenticationFailuresAndRateLimitsAreHandledCorrectly`, `temporaryNetworkFailuresDoNotConsumeRecoveryAttempts` |
| SPOT-03 eligibility and verified recovery | `handleInterruption`; `verifyRecovery`; `performRecovery` (resume; device-checked context restart) | `confirmedUnexpectedPauseIsHandledAccordingToPolicy`, `noActivePlayerWithSufficientOwnershipPermitsBoundedRecovery`, `noActivePlayerWithAmbiguousOwnershipDoesNotRecover`, `playbackOnAnotherDeviceNeverTriggersTakeover`, `differentPlaylistContextNeverTriggersTakeover` |
| SPOT-04 limits (2 attempts, 5 min, disable after failure) | `handleInterruption` counters/spacing; `verifyRecovery`; `finalizeRecoveryFailure`; `abortAttempt` | `recoveryAttemptsAreLimitedToTwoPerSession`, `minimumRecoverySpacingIsEnforced`, `failedOrUnconfirmedRecoveryPreventsAdditionalAutomaticAttempts` |
| SPOT-05 owner actions respected | owner-paused/music-off branch in `record`; `end`/account-switch events; OTHER_DEVICE/OTHER_CONTEXT | `intentionalScreenSaverPausesAreRespected`, `musicSwitchedOffPreventsRecovery`, `accountChangesInvalidatePendingRecoveryOperations`, `playbackOnAnotherDeviceNeverTriggersTakeover`, `differentPlaylistContextNeverTriggersTakeover` |
| SPOT-06 reliability | `MonitorLoop` exception capture; `recordMonitorException`; `busy` retry; serialized `work()`; `invalidatePending`; failure classes without attempt consumption | `monitorLoopSurvivesRecoverableExceptionsAndDoesNotOverlap`, `recoverableMonitoringExceptionsDoNotTerminateMonitoring`, `accountChangesInvalidatePendingRecoveryOperations`, `authenticationFailuresAndRateLimitsAreHandledCorrectly`, `temporaryNetworkFailuresDoNotConsumeRecoveryAttempts` |
| Diagnostics persistence, compatibility, bounds | `StartupMusicSession` fields; `MonitorUpdate`; `recordMonitor`/`recordWatchStatus`/`recordMonitorException`; `monitorEvents` | `diagnosticRecordsPersistCorrectly`, `existingDiagnosticRecordsRemainReadable`, `diagnosticStorageRemainsBounded` |
| System Health and export | `monitorFields`; `SystemHealthSettings` Spotify rows; `exportLines` | `systemHealthPresentsAccuratePlaybackAndRecoveryInformation` |

## Verification evidence (executed 2026-12-21)

- **Focused tests:** `.\gradlew.bat :app:testDebugUnitTest --tests "ca.thedavisons.screensaver.R6R13SpotifyWatchdogTest" --tests "ca.thedavisons.screensaver.R6R13MonitorDiagnosticsTest" --console=plain` — 26 tests (22 + 4), 0 failures/errors, exit 0. The first run had three test-expectation mistakes in the new tests (omitted first event, timestamp grouping, check count), corrected; no production-code defect was found.
- **Full host regression:** `.\gradlew.bat :app:testDebugUnitTest --console=plain` — 45 suites / 320 tests, 319 passed, 1 known skip (`SmartReplayTest.compareAnonymousPeopleReplay`), 0 failures/errors, exit 0.
- **Combined documented command:** `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain` — BUILD SUCCESSFUL (tests up-to-date from the immediately preceding run), exit 0. Free RAM at build start 1.37–1.76 GB (below the documented 2 GB default; reduced-memory `gradle.properties` unchanged, no override was written).
- **APK:** `app/build/outputs/apk/debug/app-debug.apk`, **24,590,413 bytes**, 2026-12-21 18:18:16 -05:00, SHA-256 `98ABB7A5A2515C97822C43A7E4D697B114F7E79AD6392CDA86F1DDECA4353D99`; `aapt`: package `ca.thedavisons.screensaver`, versionCode 54, versionName `2.10.3-r6-r13`, label `Ron's ScreenSaver`, minSdk 24, targetSdk 36; `apksigner`: Verifies, v2 true, signer certificate SHA-256 `a4209209ae31461cfca8cae3d6493998a583afb9346e946d3ca5910f23ffc564` (same as R6-R12).
- **Emulator smoke (isolated, read-only overlay, AVD `Television_1080p`, `-s emulator-5554` only; production TV untouched):** installed candidate, `MainActivity` launched cold (TotalTime 7889 ms), header `2.10.3-r6-r13 (54) · SPRINT_010_BUILD_001`, `ScreenSaverDiscovery event=startup appVersion=2.10.3-r6-r13 buildCode=54`, process alive, no ScreenSaver crash (crash buffer had only the emulator image's own `com.google.android.tv` failure); navigated Diagnostics → System overview & health → Spotify node: detail pane opened (Status/Reason/Active account/Selected playlist/Configured player/Authorization / renewal/Playback observation/Track controls/Playback device) with existing styling. **Not visually verified on the emulator:** the new monitor rows below the fold and an end-to-end dream/Spotify flow (no Spotify account configured in the emulator; host tests cover the new text). Emulator killed and processes confirmed gone; screenshots/UI dumps retained in the build evidence folder.
- **Not executed:** physical Sony Bravia installation/acceptance, live Spotify playback or recovery, real dream-write diagnostics on the device, extended playback/memory, Pi checks. No install, data change, commit or push was performed.

## Release status (2026-12-22)

The original R6-R13 candidate failed independent review (do not install). Correction R1 (traceability above) also failed re-review. Correction R2 was independently reviewed PASS and installed; R6-R14 (55) `2.10.4-r6-r14` carries the same monitoring/recovery source with the DEF-032 diagnostic-ordering correction and is the installed, owner-accepted operational release. R6-R14 full regression re-verified the R6-R13 suites (48 suites / 367 tests, 366 passed, one known skip, zero failures). Individual Spotify acceptance scenarios were not individually tested; operational acceptance was granted by the owner. See the [R6-R14 release record](R6_R14_55_RELEASE.md).



