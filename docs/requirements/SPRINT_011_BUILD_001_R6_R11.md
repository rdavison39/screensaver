# SPRINT_011_BUILD_001_R6_R11 - expanded rotation and startup diagnostics (R6-R11, 52)

Approved by the owner 2026-12-18 following the interactive prototype
(`working_files/prototypes/R6_R11_ROTATION_DIAGNOSTICS.html`), the proposed
scope (`working_files/plans/R6_R11_ROTATION_DIAGNOSTICS_SCOPE.md`) and the
DEF-027 investigation (`docs/investigations/SPRINT_010_DEF_027_DIAGNOSTICS.md`).
No further prototype or requirements approval was required. Development Rules
V6.2.

Version identity: versionCode **52**, versionName **2.10.2-r6-r11**.
Baseline: R6-R10 (51) `2.10.1-r6-r10`, HEAD `2577d665b98cba0660ee2f16499049a057d7cc3e`.

## Scope (approved)

- **M1** Read-only rotation diagnostics integrated into the existing System
  Health screen (Immich details and Media rotation pane) and the diagnostic
  report: photo rotation, video rotation, duplicate groups, explicit
  Unknown/Unavailable states.
- **M2 / D1 / D2** Persistent Spotify startup diagnostics and the related
  System Health and diagnostic-report rows.
- **M3** Persistent recent media history, **increased to 500 presentations**
  with the **seven-day age limit** and a proportionate storage cap; larger
  recognizable photo thumbnails using existing local cached images only.
- **M4** Expanded diagnostic export and focused host tests.
- **D3** Maintained read-only PowerShell diagnostic retrieval script with
  automatic report saving, clipboard copying and a green completion
  confirmation.

## Approved refinements (owner, 2026-12-18)

1. Spotify startup diagnostics retain **20 sessions, 24 KB maximum, 30-day
   age limit**.
2. **Preserve the original startup failure separately from subsequent
   recovery**: the first automatic-start result/reason is recorded once and
   never overwritten by later attempts or by a later successful observation.
3. Photo and video rotation diagnostics are integrated into the existing
   System Health interface and the existing diagnostic export; no new screen.
4. **Prominent unexpected repeat counts and percentages**, each with an
   accurate accounting period and denominator (Smart Rotation counters since
   R5 with their presentation denominator; R6-R11 classified counters with
   their own first-recorded time and counted-presentation denominator).
5. Distinguish **same-cycle, cross-cycle, offline, manual and test**
   presentations.
6. Distinguish **repeated video assets**, **repeated footage**, **partially
   overlapping footage** and **previously unseen footage** (and unmeasured
   footage).
7. **Cumulative repeat statistics remain meaningful after recent history
   entries expire**: classified counters are persisted separately from the
   bounded history entries.
8. Recent media history increased to **500 presentations**, seven-day age
   limit; proportionate storage cap (**256 KB**); efficient persistence
   strategy (append-only NDJSON with atomic compaction; separate small atomic
   cumulative-stats file).
9. **Larger recognizable photo thumbnails** using existing local cached images
   only (`no_backup/playback-v1`, direct file check and decode; never
   `PhotoCache.acquire()`, no Immich request). Videos use a type badge.
10. **Correct Spotify selected-session heading**: the detail area is labelled
    as the selected music startup (most recent record), and the prototype
    heading changes when a different retained session is selected.
11. **Accurate Immich duplicate-group terminology**: "Immich duplicate groups
    (assets sharing one Immich `duplicateId`)", never described as visual
    similarity; no visual-similarity data exists or is introduced.
12. Explicit **Unknown** (evidence incomplete/stale) and **Unavailable**
    (not stored in the current mode) states; no estimation.
13. TV-friendly layout, readable text, remote D-pad navigation and scrolling
    in the System Health rotation pane, with focusable recent-history rows.
14. Maintained read-only PowerShell script: `tools/diagnostics/Get-ScreenSaverDiagnostics.ps1`
    (see below).

## Preservation requirements

- Preserve all R6-R10 functionality, settings, rotation history, startup
  volume handling, Spotify behaviour and video recovery.
- Diagnostics must not influence media selection, rotation accounting, cache
  eviction (no `PhotoCache.acquire`), playback timing or normal screensaver
  operation. History writes are asynchronous and best-effort; failures are
  swallowed and never block or delay presentation.
- No new rotation algorithms, visual similarity processing, video
  fingerprinting, additional Immich processing or speculative Spotify
  corrections.
- Existing database schemas are opened read-only by diagnostics; no schema or
  preference-format change. Existing retained data remains readable.
- DEF-027 remains intermittent with an unconfirmed root cause; this release
  improves the ability to diagnose it.

## Implementation summary

- Pure JVM-testable core: `StartupMusicDiagnostics.kt`,
  `RecentMediaDiagnostics.kt`, `RotationDiagnostics.kt`.
- Android readers/writers: `RotationDiagnosticsReader.kt` (read-only SQLite
  via `OPEN_READONLY`, read-only preference parsing, live-session overlay,
  local thumbnail lookup) and `MediaDiagnostics.kt` (single background writer,
  flush for exports).
- Hooks: `MyDreamService.kt`, `SpotifyMusicSession.kt`, `MainActivity.kt`
  ("Settings Start now" marker), `SmartRotation.kt` (`previouslyExposed`).
  `SystemHealthSettings.kt` renders the integrated rows and recent list;
  `DiagnosticReport.kt` exports the expanded sections.
- Read-only retrieval script (D3): verifies ADB/package, reads only package
  identity, `no_backup/startup-music-history.json`,
  `no_backup/recent-media-history.ndjson`, `no_backup/recent-media-stats.json`
  and `no_backup/screensaver-diagnostics.txt` (whitelist), plus existing
  logcat tags (never `-c`) and a `STREAM_MUSIC` excerpt; writes a timestamped
  report automatically, copies it to the clipboard, prints a green completion
  message; never reads token/relay/pref credential files.

## Out of scope / deferred

Immich-served thumbnails or video posters, visual similarity/image analysis,
video fingerprinting, extra lifetime tables beyond the bounded summaries,
installation on the physical TV, Pi deployment, history reset, commit/push.

## Acceptance criteria

1. All twelve approved diagnostics are readable from System Health and the
   diagnostic report, with correct accounting periods, denominators and
   Unknown/Unavailable labels.
2. Repeat counts remain meaningful after history entries age out; history is
   bounded by 500 entries, 256 KB and 7 days; startup history by 20 sessions,
   24 KB and 30 days.
3. Original startup failures remain separate from later recovery in the
   startup history, System Health and export.
4. Reading diagnostics does not modify rotation databases, preferences, cache
   LRU order or media selection (host tests).
5. Read-only retrieval script saves a report, copies it to the clipboard and
   prints green completion confirmation; excludes sensitive files.
6. Targeted tests and the full host regression pass; emulator TV layout check
   is performed where facilities allow and reported honestly; candidate APK
   and evidence prepared for independent review without install/deploy/commit.
