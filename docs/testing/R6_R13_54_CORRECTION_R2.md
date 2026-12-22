# R6-R13 (54) Correction R2 — remaining lifecycle race and late recovery-summary persistence corrected

Release identity retained: **R6-R13**, versionCode **54**, versionName **`2.10.3-r6-r13`**.
Correction R2 addresses the independent re-review of Correction R1
(`working_files/reviews/R6_R13_54_CORRECTION_R1_INDEPENDENT_REVIEW-20261222.md`, verdict FAIL):

- Original findings 2 (progress-confirmed recovery), 3 (120 s ownership window) and 4 (System Health
  freshness / late monitor writes) are **CLOSED** by that review and are unchanged here.
- Original finding 1 (stale playback ownership) was **PARTIALLY CLOSED**: the final local state
  check and the command could still be interleaved by a local lifecycle change, and the attempt
  record was written in that interval (`SpotifyPlaybackMonitor.kt:401-415`).
- New **HIGH** finding: local state can change between the final eligibility check and the automatic
  command (same remainder).
- New **MEDIUM** finding: late recovery-summary writes (`recordRecoveryAttempt`,
  `recordRecoveryResult`) could still mutate an ended/terminal session.
- New **LOW** finding: the Correction R1 handover prose gave the root manifest count as 75 while the
  actual manifest had 76 entries.

## 1. Recovery command lifecycle race (finding 1 remainder / new HIGH)

**Correction.** A single local lifecycle / command-dispatch boundary (`dispatchGate`) now serializes
local lifecycle transitions with the automatic command commit. It is never held across a Spotify
request, so the main UI thread never waits for network I/O.

- **Dispatch boundary** — `SpotifyPlaybackMonitor.kt:162` (`dispatchGate`), `:169` (`lifecycle`), and
  the commit critical section at `:429`: the final local state read, the eligibility check, the
  attempt consumption (`watchdog.beginRecoveryAttempt`), the attempt diagnostic
  (`sink.recoveryAttempt`) and the committed monitor record (`persist`) are one `synchronized`
  block. The Spotify command is issued after the gate is released.
- **Local lifecycle transitions** run inside `monitor.lifecycle { ... }` so the session's volatile
  state mutation and the matching monitor notification are atomic with respect to that block:
  session end (`SpotifyMusicSession.kt:335`), account change (`:370`), music off (`:407`), intentional
  overlay pause (`:415`), manual play/resume (`:416`), playlist start (`:250`) and renewal start
  (`:105`). The monitor's own lifecycle methods take the same (reentrant) gate:
  `SpotifyPlaybackMonitor.kt:495-552` (`notePlaying`, `ownerPaused`, `musicSwitchedOff`,
  `accountChanged`, `invalidatePending`, `ended`).
- **Terminal write ordering** — `MyDreamService.kt:1650/1658`: `startupRecorder?.recordEnded(...)` now
  runs after `session.end()`, so the gate-protected terminal `stopped` transition is recorded before
  the session-end marker and a recovery attempt committed just before the end keeps its historical
  record ahead of the terminal marker.

**Distinction of races (documented, no atomicity claimed):**

| Race | Behaviour after Correction R2 |
|---|---|
| Preventable local race: lifecycle change between the final check and the commit | Closed. The transition either wins the gate (the worker re-reads the state inside the gate and suppresses the command without consuming an attempt) or the commit happens first. |
| Local lifecycle change after the commit | The command was **already dispatched** at the commit point and cannot be recalled. The attempt is recorded before the gate is released; verification is cancelled/ignored and terminal diagnostics are not modified afterwards. |
| External Spotify API race (another client changes playback between the fresh read and command acceptance) | Unavoidable with the Spotify Web API; no ownership compare-and-set exists. |

**Test evidence:** `R6R13CorrectionR2Test.terminationRaceAtDispatchBoundaryIsSerialized`,
`intentionalPauseRaceAtDispatchBoundaryIsSerialized`, `musicOffRaceAtDispatchBoundaryIsSerialized`,
`accountChangeRaceAtDispatchBoundaryIsSerialized` (real two-thread races: the lifecycle transition
begins while the worker is inside the attempt-diagnostic callback and must not complete inside the
boundary), `lifecycleChangeBeforeTheDispatchBoundarySuppressesTheCommand`, and the four
"already dispatched" tests `terminationAtCommandBoundaryKeepsTerminalDiagnosticsConsistent`,
`accountChangeAtCommandBoundaryKeepsDiagnosticsConsistent`,
`intentionalPauseAtCommandBoundaryKeepsDiagnosticsConsistent`,
`musicOffAtCommandBoundaryKeepsDiagnosticsConsistent` (the harness `onCommand` hook changes state at
the command boundary as the review requested).

## 2. Late recovery-summary persistence (new MEDIUM)

**Correction.**

- Terminal guards on the recovery summary: `StartupMusicDiagnostics.recordRecoveryAttempt`
  (`StartupMusicDiagnostics.kt:438`) and `recordRecoveryResult` (`:447`) now ignore writes once the
  session is terminal (`terminal(s)` = monitoring status `stopped` or the session-end marker set),
  matching `recordMonitor`, `recordWatchStatus`, `recordObservation` and `recordMonitorException`.
- Legitimate historical evidence is preserved: a command committed just before the end writes its
  attempt diagnostic and committed monitor record **inside** the dispatch gate, before any lifecycle
  transition can set the terminal state, and `MyDreamService` records the end marker afterwards
  (section 1). The recorded `recoveryAttempts`, `recoveryAt`, `recoveryResult` ("recovery_requested")
  and the monitor record's `watchRecoveryResult` stay as historical facts.
- Ended sessions are not presented as active: `watchRecoveryText` (`:776-780`) renders a pending
  `requested` recovery in an ended/stopped session as `Recovery requested - session ended before
  confirmation`.

**Test evidence:** `R6R13CorrectionR2Test.lateRecoverySummaryWritesCannotMutateTerminalSession`
(active result recorded; terminal state; late attempt/result ignored; historical summary intact),
`endedSessionDoesNotPresentARecoveryRequestAsActive`,
`terminationAtCommandBoundaryKeepsTerminalDiagnosticsConsistent`; and the existing
`R6R13MonitorDiagnosticsTest.lateDiagnosticWritesCannotOverwriteTerminalStatus`.

## 3. Initial failure evidence (tests run against the Correction R1 implementation)

`R6R13CorrectionR2Test` (12 tests) was first run against the Correction R1 production code (before
any Correction R2 production change; harness lifecycle transitions mirrored the R1 session without a
dispatch gate). Result: **12 tests, 6 failed**
(`working_files/reports/R6_R13_54_CORRECTION_R2_INITIAL_RACE_20261222-104126/initial-run-1.log`,
test source snapshot `R6R13CorrectionR2Test.initial.kt.txt`):

- `terminationRaceAtDispatchBoundaryIsSerialized` —
  "termination: lifecycle transition completed inside the dispatch boundary";
- `intentionalPauseRaceAtDispatchBoundaryIsSerialized` — same for intentional pause;
- `musicOffRaceAtDispatchBoundaryIsSerialized` — same for music off;
- `accountChangeRaceAtDispatchBoundaryIsSerialized` — same for the account change;
- `lateRecoverySummaryWritesCannotMutateTerminalSession` — the late write changed the terminal
  summary (expected 1 attempt, was 2);
- `endedSessionDoesNotPresentARecoveryRequestAsActive` — the ended session had neither the committed
  attempt evidence in the monitor record nor the ended-session qualifier.

After the Correction R2 production changes and the corrected harness transitions
(`monitor.lifecycle { ... }`, snapshot `R6R13CorrectionR2Test.final.kt.txt`), the same 12 tests pass
(`after-correction-run-1.log`), and the previously passing
`lifecycleChangeBeforeTheDispatchBoundarySuppressesTheCommand` and
`orchestrationPreservesTwoAttemptsAndFiveMinuteSpacing` still pass.

## 4. Manifest count discrepancy (new LOW)

Correction R1's actual root `SHA256SUMS.txt` had **76** entries (76/76 verified); one handover
summary said 75. The Correction R1 candidate files are untouched; Correction R2 records are generated
from the actual manifests and the completion/status documents state the verified counts.

## 5. Scope and preserved behaviour

No changes to progress-based recovery confirmation, the 120-second ownership window, System Health
freshness, two attempts maximum, five-minute spacing, continued passive monitoring, the 60-second
cadence or the 15-second interruption confirmation. The only files changed relative to Correction R1
are `SpotifyPlaybackMonitor.kt`, `SpotifyMusicSession.kt`, `MyDreamService.kt` (end-marker ordering
only), `StartupMusicDiagnostics.kt` (recovery-summary guards and ended qualifier), the new
`R6R13CorrectionR2Test.kt` and documentation. No new service, worker or settings change.

## 6. Verification evidence (executed 2026-12-22)

- **Focused tests:** 4 suites / **56 tests passed** (`R6R13SpotifyWatchdogTest` 22,
  `R6R13MonitorDiagnosticsTest` 6, `R6R13CorrectionR1Test` 16, `R6R13CorrectionR2Test` 12), 0
  failures/errors, exit 0.
- **Full host regression:** 47 suites / **350 tests, 349 passed, 1 known skip**
  (`SmartReplayTest.compareAnonymousPeopleReplay`), 0 failures/errors, exit 0.
- **Combined command:** `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain` —
  BUILD SUCCESSFUL, exit 0.
- **APK:** `app-debug.apk`, **25,334,631 bytes**, 2026-12-22 10:49:57 -05:00, SHA-256
  `61AA3CE11DB8674A44C2545575BE86B7738892772A44FB92A1A71759DC34BEE8`; `aapt` package
  `ca.thedavisons.screensaver`, versionCode 54, versionName `2.10.3-r6-r13`, minSdk 24, targetSdk 36;
  `apksigner` Verifies, v2 true, signer certificate SHA-256
  `a4209209ae31461cfca8cae3d6493998a583afb9346e946d3ca5910f23ffc564` (same as R6-R12 and Correction R1).
- **Emulator smoke (isolated read-only AVD `Television_1080p`, `-s emulator-5554` only):** installed
  the candidate; `MainActivity` cold start (TotalTime 9651 ms, PID 2794); header
  `2.10.3-r6-r13 (54) · SPRINT_010_BUILD_001`; logcat `ScreenSaverDiscovery event=startup
  appVersion=2.10.3-r6-r13 buildCode=54`; Diagnostics → System overview & health → Spotify node
  opened (rows through `Playback device`); 0 ScreenSaver crash-buffer lines; new rows below the fold
  not visually verified (host tests assert the text); emulator killed and processes confirmed gone;
  production TV read-only check: versionCode 53 / `2.10.2-r6-r12`.
- **Not executed:** physical Sony Bravia installation/acceptance, live Spotify playback or recovery,
  real dream-write diagnostics on the device, extended playback/memory, Pi checks. No install, data
  change, commit or push was performed.

## Release status and owner acceptance (2026-12-22)

Correction R2 passed independent re-review and was installed on the Sony Bravia. It is retained as
the recovery candidate (`working_files/candidates/R6_R13_CORRECTION_R2-20261222-105610/`, version
54 `2.10.3-r6-r13`). R6-R14 (55) `2.10.4-r6-r14` carries this monitoring/recovery source with the
DEF-032 diagnostic-ordering correction and is the installed, owner-accepted operational release.
R6-R14 full regression re-verified the R6-R13 suites (48 suites / 367 tests, 366 passed, one known
skip, zero failures). The owner confirmed sound and volume control working and granted operational
acceptance; individual Spotify acceptance scenarios were not individually tested. See the
[R6-R14 release record](R6_R14_55_RELEASE.md).


