# SPRINT_011_BUILD_001_R6_R11 - traceability and candidate evidence

Version **2.10.2-r6-r11 (52)**; baseline R6-R10 (51) `2.10.1-r6-r10`,
HEAD `2577d665b98cba0660ee2f16499049a057d7cc3e`. Requirements:
[SPRINT_011_BUILD_001_R6_R11](../requirements/SPRINT_011_BUILD_001_R6_R11.md).
Candidate prepared for independent review and owner physical acceptance; **not
installed on the production TV**, no Pi deployment, no history reset, no
commit/push.

## Requirement traceability

| Requirement | Implementation | Verification |
|---|---|---|
| R6-R11 version identity 52 / `2.10.2-r6-r11` | `app/build.gradle.kts` | APK `aapt dump badging` (versionCode 52, versionName `2.10.2-r6-r11`) |
| M1 read-only rotation diagnostics in System Health + export | `RotationDiagnostics.kt` (model/format), `RotationDiagnosticsReader.kt` (OPEN_READONLY SQLite, read-only prefs, live overlay), `SystemHealthSettings.kt` (Immich summary + Media rotation pane), `DiagnosticReport.kt` | `R6R11RotationDiagnosticsTest` (8 tests), full regression |
| Photo: eligible, unique in cycle, presentations, remaining, cycle, completion, repeats, lifetime, duplicates | `PhotoRotationSnapshot`, `RotationDiagnostics.photoFields`; reader queries inventory/smart_rotation/photo_rotation read-only | `photoFieldsReportAccuratePeriodsAndDenominators`, `shuffleAndFixedModesReportUnavailableInsteadOfEstimating` |
| Video: eligible, cycle, deferred, quarantine, footage vs assets, opportunities, session reasons | `VideoRotationSnapshot`, `RotationDiagnostics.videoFields`; persisted `video_rotation_v3` parsing + live `RotationStats` overlay | `videoFieldsReportPersistedValuesAndUnknownInventory` |
| Prominent repeat counts/percentages with accurate periods/denominators | Smart counters "since R5" with recorded-presentation denominator; R6-R11 classified counters with first-recorded period and counted-presentation denominator; coloured rows | `photoFieldsReportAccuratePeriodsAndDenominators`, `videoFieldsReportPersistedValuesAndUnknownInventory` |
| Same-cycle, cross-cycle, offline, manual, test distinction | `MediaClassification`, enums `PhotoRepeat`/`PresentationMode`/`VideoAssetClass`/`VideoFootageClass`; hooks in `MyDreamService.recordSmart/recordDisplayed/showRemembered/recordVideoHistory` | `photoClassificationsDistinguishSameCycleCrossCycleOffline`, `videoClassificationSeparatesAssetsAndFootage`, `smartRotationExposesPreviouslyExposedWithoutChangingSelection` |
| Video repeated asset vs repeated/partial/new/unmeasured footage | `MediaClassification.video` (overlap computed before span merge), `MyDreamService.recordVideoHistory` | `videoClassificationSeparatesAssetsAndFootage`, `videoFieldsReportPersistedValuesAndUnknownInventory` |
| Cumulative repeat statistics survive recent-history expiry | `CumulativeMediaStats` + `no_backup/recent-media-stats.json` written separately | `historyRetainsFiveHundredAndCumulativeStatsSurviveExpiry`, `cumulativeStatsCountClassificationsAndRoundTrip` |
| Recent media history 500 presentations, 7 days, proportionate cap, efficient persistence | `RecentMediaHistoryStore`: append-only NDJSON (500 entries, 256 KB cap, 7 days) + atomic compaction + atomic stats file; `MediaDiagnostics` single background writer | `historyRetainsFiveHundredAndCumulativeStatsSurviveExpiry`, `compactionKeepsFileWithinByteCap`, `previousPresentationIsFilledFromRetainedHistory`, `corruptExpiredAndUnwritableHistoryNeverThrows` |
| Larger recognizable photo thumbnails from local cache only | `SystemHealthSettings.recentRow` (120x80dp cached thumbnails), `RotationDiagnosticsReader.thumbnailFile/decodeThumbnail` direct file checks (no `PhotoCache.acquire`, no Immich request) | Code inspection; emulator layout screenshot; host tests verify no file changes on diagnostics reads |
| Spotify startup history 20 sessions / 24 KB / 30 days; original failure separate from recovery | `StartupMusicDiagnostics.kt` (`StartupMusicStore`, `StartupMusicRecorder` immutable initial result + recovery fields), hooks in `MyDreamService` and `SpotifyMusicSession` | `R6R11StartupDiagnosticsTest` (8 tests) |
| Correct Spotify selected-session heading | `StartupMusicDiagnostics.heading/fields`, `SystemHealthSettings` "Selected music startup" row; prototype heading updated | `exportUsesSelectedSessionHeadingAndEmptyStates`; prototype headless check |
| Accurate Immich duplicate-group terminology | "Immich duplicate groups ... share an Immich duplicateId (Immich duplicate detection, not visual similarity)"; no visual-similarity claim | `photoFieldsReportAccuratePeriodsAndDenominators` |
| Explicit Unknown/Unavailable states | `RotationDiagnostics` guards (`Unknown - ...`, `Unavailable - ...`), reader nullability, formatter branches | Photo/video field tests; `shuffleAndFixedModesReportUnavailableInsteadOfEstimating` |
| TV-friendly layout, D-pad navigation and scrolling | `SystemHealthSettings` scrollable detail pane; focusable markFocus rows; recent list rows focusable with onClick selection | Emulator (Television_1080p) screenshots `emulator-health.png`, `emulator-rotation.png`, `emulator-spotify-detail.png`; D-pad smoke limited as reported |
| Expanded diagnostic export | `DiagnosticReport.create` appends `StartupMusicDiagnostics.exportLines` and `RotationDiagnostics.exportLines` (last 20 presentations, truncated ids) | Code inspection; export formatter tests |
| Read-only retrieval script (D3) with report saving, clipboard, green completion | `tools/diagnostics/Get-ScreenSaverDiagnostics.ps1` (v1.0-r6-r11) | PowerShell parse OK; whitelist review; read-only by construction (no `logcat -c`, no edits) |
| Sanitization and no credential exposure | `DiagnosticsSanitize` (control chars/newlines stripped, bounded text, strict identifiers, truncated ids); history stores never write tokens/account ids/URLs | `startupTextIsSanitizedAndIdentifiersAreBounded`, `identifiersAreSanitizedAndExportsTruncateIds` |
| Failure isolation | All history writes wrapped in `runCatching`; async single background writer; recorder dispatch; store write failures leave prior file | `corruptExpiredAndUnwritableHistoryNeverThrows`, `storeTrimsToByteCapAndToleratesCorruptOrUnwritableFiles` |
| Non-interference with rotation/selection/cache | Read-only readers (`OPEN_READONLY`, no prefs edit, no `activate()`, no `PhotoCache.acquire`); diagnostics never call rotation mutation; history ring never read by selection | `diagnosticRenderingDoesNotChangeRotationChoices`, `readingDiagnosticsDoesNotRewriteFiles`, `readingHistoryAndExportsDoesNotModifyFiles`; full regression |
| Preserve R6-R10 functionality/settings/history/Spotify/video recovery | No changes to rotation algorithms, settings, schemas, startup volume, Spotify control or video recovery; additive default parameter on `SmartDisplay` and read-only accessors on `ShuffleRotation`/`VideoSpanStore` | Full host regression 41 suites / 275 tests (274 passed, 1 known skip `SmartReplayTest.compareAnonymousPeopleReplay`), exit 0 |
| Historical data compatibility | Existing SQLite schemas opened read-only; legacy shuffle `used` without `cycles` row treated as cycle 1 (matches existing `ShuffleProgress`); legacy files absent/corrupt tolerated | Reader code review; `corruptExpiredAndUnwritableHistoryNeverThrows`; emulator existing legacy app data displayed normally |

## Non-interference details

- Diagnostics are written only as best-effort background history appends from
  existing presentation callbacks; they never decide selection.
- `SmartRotation.displayed` only adds a computed `previouslyExposed` flag
  (default false) to `SmartDisplay`; scheduling, accounting and choices are
  unchanged (verified by the full regression and the diagnostic-rendering
  comparison test).
- `ShuffleRotation.cycleNumber`/`cycleUsed` and `VideoSpanStore.keyFor/hasSeen/
  hasRecent/footageFor` are read-only accessors; they do not write or mutate
  rotation state or preferences.
- `SystemHealthSettings` diagnostics reads run in Dispatchers.IO on explicit
  refresh; no cache `acquire()`, no SharedPreferences edit and no Immich call.

## Verification results (actual)

- Environment: Windows PowerShell 5.1; Android Studio JBR 21; Android SDK
  compileSdk 36.1; Gradle 9.4.1 wrapper; owner-approved reduced-memory
  configuration (`-Xmx1536m`, no daemon, one worker, no parallel, in-process
  Kotlin). No new physical-RAM threshold imposed (owner instruction); observed
  free physical memory during runs was low (see memory CSV/summary files);
  no Java/Gradle processes remained after runs.
- **Targeted R6-R11 tests:** 3 suites / 22 tests all passed (exit 0) in final
  targeted attempt (`R6R11RecentMediaTest` 6, `R6R11RotationDiagnosticsTest` 8,
  `R6R11StartupDiagnosticsTest` 8). Preliminary attempts 1 and 2 failed seven
  then one test assertions; causes were test expectations and three real
  defects corrected in source: shuffle cycle default when legacy `used` lacks a
  `cycles` row, history read age filtering from cache, and preserving an
  existing recovery result when playback is later observed.
- **Full host regression:** `:app:testDebugUnitTest --rerun` **exit 0**, 41
  suites / **275 tests, 274 passed, 1 known skip**
  (`SmartReplayTest.compareAnonymousPeopleReplay`), 0 failures/errors.
- **Build:** `:app:assembleDebug` **exit 0** (final incremental build 63.7 s).
- **APK:** 24,541,261 bytes; timestamp 2026-12-18 20:04:17 -05:00; SHA-256
  `2A284D96B60FCAE6752D64BC5EA53C8A7FD5089D349EF6B4056F7B6B24C8FFBC`;
  package `ca.thedavisons.screensaver`, versionCode 52, versionName
  `2.10.2-r6-r11`, label `Ron's ScreenSaver`, minSdk 24, targetSdk 36; v2
  signature verified; signer certificate SHA-256
  `a4209209ae31461cfca8cae3d6493998a583afb9346e946d3ca5910f23ffc564`
  (matches R6-R8/R6-R9/R6-R10 signing identity).
- **Emulator smoke (Television_1080p AVD, 1920x1080, debug APK installed on
  emulator only):** System Health screen opened at category 9; Spotify detail
  pane renders existing fields plus new music-startup rows below the fold;
  Media rotation pane opens and displays populated persisted rotation values
  (rotation mode, eligible photograph count, inventory snapshot age, cycle
  completion, remaining) when background reading completes; legible at 1080p.
  Focusable rows and scrollable detail pane confirmed in layout; D-pad focus
  movement inside the new recent-history rows and thumbnail rendering were not
  fully exercised because the emulator had no retained presentations with local
  cache files. One captured frame was taken while background rotation reading
  was still in progress ("Reading saved rotation diagnostics..."). Emulator
  shut down afterwards; no production TV interaction.
- **Deferred / not performed:** physical Sony Bravia install and acceptance,
  live Spotify music startup verification, live rotation history with populated
  new history files, Pi/VideoPrep checks, D-pad walkthrough of the recent
  history list with thumbnails on the TV.

## Limitations

- History files start empty on upgrade; existing rotation state still provides
  the R5-era counters and current cycle state. R6-R11 classified repeat counters
  begin at the first presentation recorded after installation.
- Spotify startup session history begins at the first screensaver start after
  installation; previous Spotify observations remain only in logcat/export.
- No visual-similarity grouping or additional Immich processing was added.

## Replacement candidate after failed independent review

The original candidate described above failed independent review and must not be installed. The finding-by-finding replacement correction matrix, final regression results and remaining limits are in [R6-R11 replacement corrections](R6_R11_52_REPLACEMENT_CORRECTIONS.md). Historical test and APK figures above describe the rejected candidate only.

## Second replacement after focused re-review failure

The first replacement (`R6_R11_REPLACEMENT-20261218-225101219`) also failed focused independent re-review and must not be installed. The final separately identifiable candidate `R6_R11_CORRECTION2-20261219-084051` corrects the four remaining blockers and minor recovery-accounting finding through production-path tests (5 suites / 38 focused tests; 43 suites / 291 full tests with 290 passed and one known skip; assemble exit 0). Full finding-by-finding matrix, APK/source identity and limits are in [R6-R11 second replacement corrections](R6_R11_52_REPLACEMENT2_CORRECTIONS.md). No physical acceptance, emulator smoke or live Spotify verification was performed for this candidate.
