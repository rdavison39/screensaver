# R6-R13 (54) Correction R1 — independent review findings corrected

Release identity retained: **R6-R13**, versionCode **54**, versionName **`2.10.3-r6-r13`**.
Correction R1 corrects the four findings and the test-coverage gaps of the independent Codex review of
the original candidate `R6_R13_CANDIDATE-20261221-182436` (FAIL — do not install; findings record
`working_files/reviews/R6_R13_54_INDEPENDENT_REVIEW_FINDINGS-20261221.md`). Baseline is the accepted
R6-R12 release, commit `0addefe6f42ab2858f1c4779b8d6e5e1167f00b7`. Requirements:
[SPRINT_013_BUILD_001_R6_R13.md](../requirements/SPRINT_013_BUILD_001_R6_R13.md) (Correction R1 section).

## Finding 1 (HIGH) — stale evidence could issue an unwanted play command

**Correction.**

- The recovery orchestration moved out of the Android session into a JVM-testable production class,
  `SpotifyPlaybackMonitor` (`app/src/main/java/ca/thedavisons/screensaver/SpotifyPlaybackMonitor.kt`,
  class at 131; `performRecovery` at 285). `SpotifyMusicSession` only adapts its Handler, volatile
  state and `SpotifyAudio` calls (`SpotifyMusicSession.kt:54` port object, `:172` `monitorBody`).
- `performRecovery` revalidates immediately before any command: the active session (`closed`), its
  lifecycle generation (`lifecycle`, incremented on session end, account change, music off, owner
  pause, manual play/resume, playlist change and renewal start), the Spotify account, music-enabled
  and playback-requested states, and the owned TV device id and playlist URI
  (`eligible` at 426; `staleAbort` at 431 records the precise suppression).
- It then obtains **fresh playback evidence** (`GET /me/player`):
  - resume (`RESUME_PLAY`): `SpotifyRecoveryRevalidation.forResume` (61) accepts only owned TV +
    playlist still not playing, confirms a stalled interruption is still frozen on the same track,
    and suppresses the command when playback is already active/progressing, another device or
    context is playing, the TV player disappeared, or progress evidence is insufficient;
  - context restart (`RESTART_CONTEXT`): `forRestart` requires playback still reporting no player,
    `forDevices` requires a fresh `/me/player/devices` response with the intended TV available and no
    other active device, a **second fresh playback read** confirms no active player has appeared,
    and `ownershipValidAt` re-checks the 120-second ownership window; a non-playlist context is
    refused.
- Stale asynchronous responses are discarded: `tick` (228) drops an observation or command when the
  session ended or the lifecycle/account/music/device state changed while the read was in flight;
  the final revalidation immediately before the command is repeated after the evidence reads.
- Attempts are only consumed by `SpotifyWatchdog.beginRecoveryAttempt` (502) at the moment of the
  command; suppressed commands call `abortAttempt` (541) and consume nothing.
- Local lifecycle races are mitigated with volatile reads and a lifecycle generation only; the main
  UI thread is never blocked by the recovery orchestration.
- **Residual race (documented limitation):** Spotify's Web API has no atomic compare-and-set on
  playback ownership. An external Spotify client can change playback between the fresh revalidation
  read and Spotify accepting the command. The application serializes its own requests and
  revalidates as late as possible; it does not claim atomic ownership verification.

**Test evidence:** `R6R13CorrectionR1Test.ownershipChangeBeforeCommandSuppressesRecovery` (fresh read
reports other device / other context / already playing / no player),
`anotherDeviceActiveDuringNoPlayerRecoverySuppressesRestart` (device list other active, player appears
after the device check, TV missing, TV id changed),
`dreamTerminationDuringOutstandingRequestIssuesNoCommand`,
`accountChangeDuringOutstandingRequestSuppressesCommand`,
`staleAsynchronousResponseCannotTriggerRecovery`,
`ownershipInvalidatedByConflictingPlaybackAndOwnerActions`; policy checks in
`R6R13SpotifyWatchdogTest.confirmedFrozenPlaybackIsDetected` and
`noActivePlayerWithSufficientOwnershipPermitsBoundedRecovery`.

## Finding 2 (HIGH) — recovery was recorded successful before playback progressed

**Correction.**

- The immediate "advisory read confirms" path (`verifyRecovery`) is removed. A pending attempt is
  resolved only in `SpotifyWatchdog.record` (209) by bounded follow-up observations:
  `verificationConfirms` (334) confirms recovery only when the owned TV and playlist show playing
  playback with **advancing progress** (more than the 1 s tolerance), a progress wrap/restart, or a
  **valid track transition**; after a context restart the first owned playing observation becomes
  the reference and a later advancing observation or track change confirms.
- Follow-up reads are scheduled by `SpotifyPlaybackMonitor` as a separate `RECOVERY_VERIFY` timer
  every `RECOVERY_CONFIRM_INTERVAL_MS` = 15 s (`SpotifyWatchdog.kt:116`) for at most
  `RECOVERY_CONFIRM_WINDOW_MS` = 90 s (`:118`). The normal 60 s cadence and the existing 15 s
  interruption confirmation policy are unchanged (verification ticks never move the normal timer;
  `MonitorLoop` at 603).
- On expiry, conflict (another device/playlist becomes active) or rejection: `lastRecoveryResult`
  is `unconfirmed`/`failed`, automatic recovery is disabled for the session, the status is
  `RECOVERY_FAILED` and passive monitoring continues. The maximum of two attempts per session and the
  minimum five-minute spacing are preserved; `beginRecoveryAttempt` re-checks both.

**Test evidence:** `commandAcceptedWithoutAdvancingPlaybackIsNotRecovered`,
`recoveryConfirmedByAdvancingPlayback`, `validTrackTransitionConfirmsRecovery`,
`recoveryConfirmationTimesOutAfterBoundedPeriod`, `monitoringContinuesAfterUnsuccessfulRecovery`;
policy checks in `R6R13SpotifyWatchdogTest.confirmedUnexpectedPauseIsHandledAccordingToPolicy`,
`failedOrUnconfirmedRecoveryPreventsAdditionalAutomaticAttempts`,
`recoveryAttemptsAreLimitedToTwoPerSession`, `minimumRecoverySpacingIsEnforced`.

## Finding 3 (MEDIUM) — the 30-minute no-player ownership window was too generous

**Correction.**

- `SpotifyWatchdog.OWNERSHIP_WINDOW_MS` is **120_000L** (`SpotifyWatchdog.kt:114`); the no-player
  restart requires verified owned playback inside that window (`handleInterruption` at 395; rechecked
  by `ownershipValidAt` immediately before the restart).
- Previous ownership evidence (`lastPlayingAt`) is invalidated immediately by conflicting playback
  device or playlist context (`record`), owner pause, music switched off, account change and session
  termination (`invalidateOwnership` at 563, `markStopped` at 584, `suspend` at 573, and the
  orchestration's `ownerPaused`/`musicSwitchedOff`/`accountChanged` at 457/468/479).
- A context restart still requires the fresh device list and fresh playback verification described in
  Finding 1.

**Test evidence:** `R6R13CorrectionR1Test.noPlayerOwnershipExpiresAt120Seconds`,
`ownershipInvalidatedByConflictingPlaybackAndOwnerActions`,
`musicSwitchedOffWhileRecoveryIsPendingStopsRecovery`,
`intentionalPauseWhileRecoveryIsPendingStopsRecoveryWithoutDisabling`, and
`R6R13SpotifyWatchdogTest.noActivePlayerWithAmbiguousOwnershipDoesNotRecover` (120 s constant and
boundary), `playbackOnAnotherDeviceNeverTriggersTakeover`,
`differentPlaylistContextNeverTriggersTakeover`, `intentionalScreenSaverPausesAreRespected`,
`musicSwitchedOffPreventsRecovery`, `monitoringStopsCleanlyWhenTheDreamEnds`.

## Finding 4 (MEDIUM) — System Health could present old monitoring status as current

**Correction.**

- `StartupMusicDiagnostics.monitorFreshness` (`StartupMusicDiagnostics.kt:697`) classifies the
  persisted monitoring information as **Current**, **Stale**, **Monitoring stopped**,
  **Screensaver session ended** or **Unavailable** (enum at 682), using the existing 75 s evidence
  convention (`MONITOR_FRESH_MS` at 695, the same 60 s cadence + 15 s grace as
  `SpotifyReading.recent`). The reference is the latest monitoring activity (`lastCheckAt`,
  `lastSuccessAt`, `monitorStateAt`), so status-only monitoring while music is off stays current
  while an unclean stop goes stale.
- `freshnessText` (708), `monitorStatusText` (722, prefixes `Stale · `), `playbackStateText` (738,
  `Stale · ` for old observations) and `monitorFields` (781, new `Monitoring freshness` row) feed the
  existing Spotify detail pane (`SystemHealthSettings.kt:273` passes `clock()`) and the diagnostic
  export (`exportLines`).
- Late asynchronous writes cannot overwrite the terminal status: `StartupMusicRecorder` records
  `monitorStateAt` and guards `recordMonitor` (458), `recordWatchStatus` (485),
  `recordMonitorException` (502) and `recordObservation` (409) with `terminal` (450) — after the
  terminal `stopped` status no further monitor write is accepted, and after the session ended only
  the `stopped` transition itself. Storage limits (20 sessions / 24 KB / 30 days / 10 events) and
  legacy record decoding are unchanged; `monitorStateAt` is an optional backward-compatible field.

**Test evidence:** `R6R13CorrectionR1Test.lateDiagnosticWritesAfterSessionEndCannotOverwriteStopped`,
`systemHealthReportsStaleMonitoringAfterUncleanStop`;
`R6R13MonitorDiagnosticsTest.systemHealthDistinguishesStaleStoppedEndedAndUnavailableMonitoring`,
`lateDiagnosticWritesCannotOverwriteTerminalStatus`,
`systemHealthPresentsAccuratePlaybackAndRecoveryInformation`,
`existingDiagnosticRecordsRemainReadable`, `diagnosticRecordsPersistCorrectly`,
`diagnosticStorageRemainsBounded`.

## Test coverage findings

The review required integration-level tests that exercise the actual recovery orchestration and
session lifecycle with mocked Spotify responses and controlled scheduling, and retention of initial
test-failure evidence. `R6R13CorrectionR1Test` drives the production `SpotifyPlaybackMonitor` through
its real main-thread tick entry (`onTick`/`runTick`), worker tick (`tick`), recovery orchestration and
lifecycle methods, with a controlled clock and timer map, mocked Spotify playback / device-list /
command responses and the real `StartupMusicRecorder`/`StartupMusicStore` behind a queued
single-thread dispatcher. The initial focused runs failed 11 and then 1 of 44 tests; the failures
and corrections are retained in the build evidence and summarised in the candidate build report (two
production refinements: the freshness reference for status-only ticks and the `RECOVERY_FAILED`
status on the expiring observation; the rest were test expectation/harness mistakes).

## Verification evidence (executed 2026-12-22)

- **Focused tests:** `R6R13SpotifyWatchdogTest` 22, `R6R13MonitorDiagnosticsTest` 6,
  `R6R13CorrectionR1Test` 16 — **44 tests, 0 failures/errors, exit 0** (third run; runs 1 and 2 are
  retained as failure evidence).
- **Full host regression:** 46 suites / **338 tests, 337 passed, 1 known skip**
  (`SmartReplayTest.compareAnonymousPeopleReplay`), 0 failures/errors, exit 0.
- **Combined command:** `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain` —
  BUILD SUCCESSFUL, exit 0.
- **APK:** `app-debug.apk`, **25,332,821 bytes**, 2026-12-22 09:00:48 -05:00, SHA-256
  `D1804E03B6D38C7BF8643E87C181D31A1F83C6E652B66C15C5DE68CEF544A1CB`; `aapt` package
  `ca.thedavisons.screensaver`, versionCode 54, versionName `2.10.3-r6-r13`, minSdk 24, targetSdk 36;
  `apksigner` Verifies, v2 true, signer certificate SHA-256
  `a4209209ae31461cfca8cae3d6493998a583afb9346e946d3ca5910f23ffc564` (same as R6-R12).
- **Emulator smoke (isolated read-only AVD `Television_1080p`, `-s emulator-5554` only):** installed
  the candidate; `MainActivity` started cold (PID 2626); header `2.10.3-r6-r13 (54) ·
  SPRINT_010_BUILD_001`; logcat `ScreenSaverDiscovery event=startup appVersion=2.10.3-r6-r13
  buildCode=54`; navigated Diagnostics → System overview & health → Spotify node (detail pane opened
  with existing styling: Status / Reason / Active account / Selected playlist / Configured player /
  Authorization / renewal / Playback observation / Track controls / Playback device); 0 ScreenSaver
  crash-buffer lines; the new monitor rows below the fold were not visually verified on the emulator
  (host tests assert the texts); emulator killed and processes confirmed gone. Production TV
  read-only check after the smoke: versionCode 53 / `2.10.2-r6-r12` (unchanged).
- **Not executed:** physical Sony Bravia installation/acceptance, live Spotify playback or recovery,
  real dream-write diagnostics on the device, extended playback/memory, Pi checks. No install, data
  change, commit or push was performed.

## Superseded

This candidate failed independent re-review (see
`working_files/reviews/R6_R13_54_CORRECTION_R1_INDEPENDENT_REVIEW-20261222.md`) and must not be
installed. Correction R2 superseded it; R6-R14 (55) `2.10.4-r6-r14` is the installed, owner-accepted
operational release. See the [R6-R14 release record](R6_R14_55_RELEASE.md).



