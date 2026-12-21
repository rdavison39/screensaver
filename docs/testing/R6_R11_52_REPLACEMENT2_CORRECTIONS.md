# R6-R11 (52) second replacement candidate — independent-review corrections

Baseline R6-R10 (51) commit `2577d665b98cba0660ee2f16499049a057d7cc3e`. Version
identity remains approved `2.10.2-r6-r11` / versionCode **52**. Both previously
rejected candidates remain unchanged and must not be installed:
`working_files/candidates/R6_R11_CANDIDATE-20261218-200737332/` and
`working_files/candidates/R6_R11_REPLACEMENT-20261218-225101219/`.

This correction addresses `working_files/reviews/R6_R11_52_REPLACEMENT_FOCUSED_REREVIEW-20261218.md`
and retains the first replacement's corrections recorded in
`R6_R11_52_REPLACEMENT_CORRECTIONS.md`. No production device or Pi change,
installation, deployment, history reset, commit, push or tag was performed.

## Second focused re-review — finding-by-finding matrix

| Finding / required correction | Original production defect | Correction in this candidate | Production-path evidence |
|---|---|---|---|
| **IR-01 / IR-10** Nonautomatic video history | `MyDreamService.recordVideoPresentation` returned at `plan.reservation ?: return`; forced, continuous and history-replay plans never emitted terminal history, and suite plans (`scope == null`) returned at the scope guard. | `MyDreamService.recordVideoPresentation` now always builds the plan and invokes the production `VideoPresentationHistory.record` entry point. Scope mismatch is evaluated inside that coordinator (`scopeMatches`); a null scope (suite) is tracked without rotation evidence; nonautomatic plans pass no rotation-present callback and emit one terminal entry with `counted=false`. Rotation `videoSpanStore.present`/outcome accounting remains gated on an accepted reservation and automatic intent only. | `R6R11CorrectionTest.nonAutomaticVideoPlansAreRecordedWithoutRotationAccounting`: exercises forced, continuous, suite and history-replay terminal callbacks through `VideoPresentationHistory.record`, records real `RecentMediaHistoryStore` entries, verifies modes `FORCED_VIDEO`/`CONTINUOUS_TEST`/`SUITE_TEST`/`HISTORY_REPLAY`, `counted=false`, `cycle=null`, zero `videoCounted`, exact `notCounted` counters, and unchanged real `VideoRotation` state. |
| **IR-01 rollover** Video cycle attribution | `recordVideoHistory` read `rotation.cycle` after `videoSpanStore.present` had already incremented it, then added one more for `newCycle`, producing cycle `N+2` instead of the committed cycle. | `VideoPresentationHistory.record` captures `source.rotationCycle()` immediately after the acceptance callback succeeds (`attemptPresent` → `videoSpanStore.present`), stores it as `VideoHistoryState.committedCycle`, and uses that actual committed value for the counted entry. The old `rotation.cycle + 1` expression is removed. | `R6R11CorrectionTest.rolloverVideoUsesCommittedCycleThroughProductionOrchestration`: real `VideoRotation` at cycle 1 selects a `newCycle` reservation, production coordinator runs threshold capture/present then terminal callback with real prior footage; `rotation.present` advances to cycle 2; emitted/stored entry asserts `cycle == 2` (not 3), `CROSS_CYCLE_ASSET_REPEAT`, `PARTIAL_OVERLAP`, overlap 5000 ms and matching cumulative counters. |
| **IR-04 / IR-09** Interrupted compaction recovery | `RecentMediaHistoryStore.loadEntries` read only the target NDJSON. `writeAtomic` moves target to `.bak` before renaming `.tmp`; a restart between those renames loaded empty history despite a valid backup. | `loadEntries` now parses candidate history files in order (`target`, `.bak`, `.bak2`, `.tmp`) and selects the first readable candidate with valid entries, ignoring partial/corrupt candidates. `append` detects recovery from a non-target backup and restores the recovered entries into the target via atomic replacement before appending, so a later restart sees the recovered rows and new rows. Reads remain read-only; restoration occurs only on append/compaction. | `R6R11CorrectionTest.interruptedCompactionRecoversValidBackupAndContinuesAppending`: real store writes five entries, target is moved to `.bak` and a partial `.tmp` is left; new store recovers all five with complete cumulative stats; appending a sixth repairs target and a subsequent restart reads all six. |
| **IR-05 / IR-07** Missing cumulative statistics after expiry | When all stats copies were missing after retained rows expired, `stats()` initialized `CumulativeMediaStats(complete = rows.isEmpty())`, yielding a complete zero. Rendering then showed misleading zero periods/denominators. | `RecentMediaHistoryStore` tracks whether any history file existed (`historyFilePresent`). A missing/corrupt stats copy initializes `complete = !historyFilePresent && rows.isEmpty()`: only a genuinely fresh store with no history file is a complete zero. All `(R6-R11 history)` rows in `photoFields`, `videoFields` and `summaryFields` already render `Unknown - cumulative statistics could not be fully recovered` when `complete == false`; this path is now reachable from the actual reader condition. | `R6R11CorrectionTest.missingCumulativeStatsAfterExpiryRenderUnknown`: real store appends a counted entry, all stats copies are removed, clock advances past 7 days, fresh store `read()` is empty and actual `stats()` returns `complete=false`; asserts every `(R6-R11 history)` row in rendered photo/video fields is Unknown and summary rows start `Unknown`; confirms a genuinely fresh store still reports complete zero. Existing `incompleteCumulativeStatsAreUnknownRatherThanFalseZero` remains. |
| **IR-08 minor** Recovery-attempt accounting | `StartupMusicRecorder.recordObservation` incremented `recoveryAttempts` when playback was merely observed later, without an actual recovery request. | `recordObservation` now records later playback evidence (`playing_observed_later` / recovery detail / observation fields) without changing `recoveryAttempts`. Only `recordRecoveryAttempt` (actual monitor/manual resume request) and later `recordAttempt` start requests increment attempts; `recordRecoveryResult` and observations do not. | `R6R11CorrectionTest.laterPlaybackObservationDoesNotCountAsRecoveryAttempt`: recorder sequence matching `SpotifyMusicSession` (initial accepted attempt, unconfirmed initial verification, later monitor observation) yields `recoveryAttempts == 0`; after `recordRecoveryAttempt` + result + observation it is exactly 1 with `resume_accepted`. Updated `R6R11StartupDiagnosticsTest` assertions cover the same paths. |

## Retained prior corrections (IR-01–IR-12 from the first replacement)

| Prior finding | Status in this candidate |
|---|---|
| IR-01 terminal watch / measured range | Retained; `completedVideoHookUsesTerminalRangeRatherThanThresholdRange` still passes; new rollover test adds actual committed-cycle evidence. |
| IR-02 online shuffle companion | Retained; `onlineShufflePairCommitsAndRecordsTheVisibleCompanion` passes; physical pair audit pending. |
| IR-03 shuffle/video cycle proof and Unknown evidence | Retained; `shuffleCrossCycleUsesRetainedEvidenceOrReportsUnknown`, `uncertainOlderVideoAndShuffleAssetsStayUnknown`; rollover cycle metadata now correct by the row above. |
| IR-04 bounded history / compaction bounds | Retained; `freshProcessReadsLatestAfterMoreThanOneThousandSmallPresentations`, `compactionKeepsFileWithinByteCap`; interrupted backup recovery added. |
| IR-05 reconciliation / interrupted writes | Retained; `interruptedStatsWriteReplaysOnceAndDuplicateEventDoesNotCountTwice`, `interruptedReplacementReadsLastValidStatsBackup`; NDJSON backup recovery and production missing-stats Unknown added. |
| IR-06 sanitized read-only PowerShell report | Retained unchanged; parser 0 errors and sanitized mock regression passed on 2026-12-19; live TV execution unverified. |
| IR-07 separate photo/video periods | Retained; `photoAndVideoPeriodsUseTheirOwnCountedFirstPresentation` passes; incomplete rendering now triggered by real reader condition. |
| IR-08 original Spotify outcome | Retained; only immediate verification promotes Unconfirmed; minor recovery-attempt accounting corrected above. |
| IR-09 rolling backups | Retained for startup and stats; NDJSON reader now consumes those backups as well. |
| IR-10 counted only after accepted commit | Retained; accepted automatic reservation is required in `VideoPresentationHistory`; nonautomatic terminal entries now reach history as explicitly uncounted. |
| IR-11 thumbnail IO | Unchanged; host compiled; physical TV performance remains pending. |
| IR-12 artifact completeness | This candidate package includes final logs, JUnit XMLs, exact source ZIP, checksum manifests and this matrix. |


## Verification executed (actual)

- **Focused R6-R11 correction run:** `:app:testDebugUnitTest --tests '*R6R11*'`
  **exit 0, 5 suites / 38 tests passed** — `R6R11CorrectionTest` 5,
  `R6R11PresentationHooksTest` 2, `R6R11RecentMediaTest` 10,
  `R6R11RotationDiagnosticsTest` 11, `R6R11StartupDiagnosticsTest` 10.
  Log: `working_files/reports/R6_R11_CORRECTION2_20261218/focused-attempt1.log`.
- **Full host regression:** `:app:testDebugUnitTest --rerun` **exit 0,
  43 suites / 291 tests: 290 passed, 1 known skip**
  (`SmartReplayTest.compareAnonymousPeopleReplay`), 0 failures/errors.
  Log: `working_files/reports/R6_R11_CORRECTION2_20261218/full-regression.log`;
  all 43 JUnit XMLs retained.
- **Build:** `:app:assembleDebug` **exit 0** using the approved reduced-memory
  configuration (`-Xmx1536m`, daemon disabled, parallel disabled, one worker,
  in-process Kotlin).
- **PowerShell:** parser 0 errors; `Test-Get-ScreenSaverDiagnostics.ps1`
  sanitized mock regression passed (secrets/URL/name/full ID excluded; eight
  read-only ADB calls; saved report equals clipboard). No production TV run.
- **APK:** 25,229,293 bytes; timestamp 2026-12-19 08:38:13 -05:00; SHA-256
  `53BCE815304B2927D451FD036560E1659E3F74246DE9D8A22B8CB35F1C3F0C8B`;
  `aapt`: `ca.thedavisons.screensaver`, versionCode 52, versionName
  `2.10.2-r6-r11`, label `Ron's ScreenSaver`, minSdk 24, targetSdk 36;
  `apksigner verify`: Verifies, v2 true, signer certificate SHA-256
  `a4209209ae31461cfca8cae3d6493998a583afb9346e946d3ca5910f23ffc564`
  (matches R6-R8/R6-R9/R6-R10).
- **Candidate directory:** `working_files/candidates/R6_R11_CORRECTION2-20261219-084051/`.
- **Source archive:** `private/R6_R11_CORRECTION2_EXACT_SOURCE.zip` — entry count and SHA-256 are recorded in the candidate `review/BUILD_REPORT.md` and `SHA256SUMS.txt`.

## Limits and release boundary

No emulator, Sony Bravia installation or physical acceptance was executed for
this candidate. Live Spotify startup/recovery, populated TV recent-history
navigation/thumbnails, extended playback/memory and Pi/VideoPrep checks remain
unverified acceptance items. No history/settings were reset or migrated; no
commit, push, tag, installation or deployment was performed. Independent Codex
re-review is the next gate before any owner-authorized physical installation.
