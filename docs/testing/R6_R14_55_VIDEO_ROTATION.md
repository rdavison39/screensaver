# R6-R14 (55) — video rotation reliability: correction and evidence

Release identity: **R6-R14**, versionCode **55**, versionName **`2.10.4-r6-r14`**. Defect:
**DEF-031** ([investigation](../investigations/DEF_031_VIDEO_ROTATION_RELIABILITY_20261222.md)).
Baseline: R6-R13 Correction R2 (54) on the physical Sony Bravia; release baseline commit
`0addefe6f42ab2858f1c4779b8d6e5e1167f00b7`. Android-only change; no Pi source or deployment change.

## Root causes corrected

1. A missed due boundary (`slideshowRunnable`) and a failed attempt (`videoFinished`) cleared the
   photo cadence, and `prepareUpcomingVideo` required a visible photo before a new selection, so one
   failure cost at least two full photo intervals.
2. Only one prefetch existed, started at `rotation_presented` (~9.4 s before the video's cap); with
   a median 10.06 s preparation, 8 of 11 selections adopted an in-progress job and nothing was in
   reserve when a preparation was slow or failed.
3. `segment_changed` rejected a valid clip the Pi had prepared whenever the service relocated the
   start because the requested window exceeded the measured source duration (three of four failures
   in the sample); the client duration inventory came from Immich metadata.
4. A single 40 s server job timeout blocked every opportunity for 12 photos (no reserve, cadence
   reset, 5 s back-off, new selections).

## Implemented correction

- `VideoReserve.kt` (new): `VIDEO_RESERVE_AHEAD = 2`, bounded ordered `VideoReserve<T>`, and
  `chooseReserve(entries, valid, ready)` preferring a ready entry, reporting dropped invalid
  entries and whether a substitution occurred.
- `VideoPolicy.kt` `VideoCadence`: `boundaryMissed()` keeps the video due across fallback photos
  and counts `fallbackPhotos`; `reset()` (presented video, settings/source change, teardown) clears.
- `MyDreamService.kt`: `videoReserve` replaces the single automatic `aheadVideo` (test modes keep
  their own single ahead path); `fillVideoReserve` keeps up to two prepared videos ahead with one job
  at a time (during videos, on photo visibility, after job completion and at boundaries);
  `adoptReserve` adopts ready-first without redrawing the plan's window; `adoptDueReadyReserve` and
  `substituteSlowPlan` promote a ready entry in the current due slot (after a failure and at a
  boundary where the intended plan is still preparing, keeping the slow plan in the reserve);
  the due-boundary and failure cadence resets are replaced by `boundaryMissed()`; `stopVideo`,
  inventory change, source change and teardown release every reserve entry; held sets include the
  reserve so rotation variety is preserved.
- `VideoPrepClient.kt`: `resolvedSegmentStart` accepts a relocated automatic segment with its
  actual start (saved replay still requires its start, fixtures keep the service start);
  `PreparedMedia.relocated`; `segment_relocated` event; stale clip cleanup and reserve-aware clip
  cache allowance; `requireExactWindow` removed.
- Diagnostics: `preparation_requested` logs the plan's actual span and `adopted=prefetch|new`;
  `prefetch_started`/`prefetch_ready`/`prefetch_selected` include asset/`reserve=`; new
  `opportunity_fallback`, `reserve_dropped`, `reserve_substituted`, `reserve_promoted`,
  `segment_relocated`; `RotationStats`/`VideoRotationSnapshot`/`RotationDiagnostics.videoFields`
  add "Prepared video reserve (session)", "Prepared-video substitutions (session)" and
  "Relocated segments (session)".
- Not changed: `Spotify*.kt`, `StartupVolume*.kt`, `SystemHealthSettings.kt`, photo/smart/shuffle
  rotation, `VideoRotation`/`VideoSpanStore` semantics, `VideoShortPolicy`/`CinematicEnding`,
  `VideoPrep/` (Pi), settings schema.

## Automated evidence (executed 2026-12-22)

- New `R6R14VideoRotationTest` (17 tests): one-photo alternation over 12 cycles; ratios 1–5 and
  lookahead; missed boundary keeps due and counts fallback photos; fallback photos do not consume
  the ratio; bounded ordered reserve with single release; ready-before-in-progress adoption;
  intended ready/in-progress adoption; invalid entry drop with substitution; failed intended video
  replaced by ready reserve in the same photo slot; empty reserve fallback until ready; rotation
  history commits only the presented reservation; relocated automatic segment accepted with its
  actual start; replay still requires the saved start; fixtures keep the service start; intelligent
  spans fit the learned server duration after relocation; slow-motion ending and short-clip span
  preserved; System Health/detail rows for reserve, substitutions and relocations.
- **Initial failure evidence (retained):** the R6-R13 physical diagnostic sample
  (`working_files/reports/R6_R14_VIDEO_ROTATION_DIAGNOSTICS_20261222/`) is the device reproduction
  (12 videos, 12 consecutive photos, 3 `segment_changed` discards, 1 timeout). The first host test
  run against the pre-correction code (extracted `resolvedSegmentStart` with the old exact-window
  rule) failed `relocatedAutomaticSegmentIsAcceptedWithItsActualStart` with
  `VideoPrepException: segment_changed`; the log and initial test snapshot are retained in
  `working_files/reports/R6_R14_VIDEO_ROTATION_20261222/initial/`.
- **Focused:** `R6R14VideoRotationTest` **17 tests, 0 failures**. **Full host regression:** 48
  suites / **367 tests, 366 passed, 1 known skip** (`SmartReplayTest.compareAnonymousPeopleReplay`),
  0 failures/errors. Existing R6-R13 suites (22 + 6 + 16 + 12) unchanged and passing.
- APK: `app-debug.apk`, versionCode 55, `2.10.4-r6-r14`; identity, checksum, signer and emulator
  smoke are recorded in the candidate `review/BUILD_REPORT.md`.

## DEF-032 (observed during R6-R14 regression)

During the R6-R14 full regression the existing R6-R13 `R6R13CorrectionR2Test.musicOffRaceAtDispatchBoundaryIsSerialized`
failed intermittently (`persisted monitor state expected suspended_music_off but was recovering`;
observed twice, passed in other runs). Cause: `SpotifyPlaybackMonitor.persist` took its watchdog
snapshot and wrote the monitor record outside `dispatchGate`, so a snapshot taken before a
concurrent pause/music-off/account-change/session-end transition could be submitted after that
transition's own status write and overwrite it with the stale `recovering` state. Correction:
`persist` now takes the snapshot and submits the monitor record and overlay text under the same
dispatch gate (the sink only enqueues; no I/O under the gate). The command-dispatch boundary, the
progress-confirmed recovery, the 120 s ownership window, the terminal recovery-summary guards and
the ended-session display are unchanged. After the correction the suite passed (12/12) and the full
host regression passed (48 suites / 367 tests, 366 passed, 1 known skip, 0 failures).

## Owner operational acceptance and release closeout (2026-12-22)

R6-R14 (55) `2.10.4-r6-r14` was installed in place on the Sony Bravia on 2026-12-22; installation and
version verification passed. The independent review remains a **CONDITIONAL PASS** with no
demonstrated installation blocker (not an unconditional independent pass). The owner granted
**operational acceptance** and authorized release closeout, confirming videos playing every other
photo as configured, video playback, sound and volume control working, and satisfactory screensaver
operation. **Not independently measured / not individually tested**: the formal 30-minute diagnostic
run, the ≥95% scheduled video opportunity target, Pi resource observation over an extended run, and
individual Spotify acceptance scenarios. Release record: [R6_R14_55_RELEASE.md](R6_R14_55_RELEASE.md).

## Limitations

- The reason one Pi job exceeded its 40 s budget is not established; the reserve bounds its effect.
  Retained as a known limitation, not a resolved root cause.
- Immich metadata duration may exceed the measured stream duration; the first occurrence of an
  asset may be relocated to the source start (accepted and then learned).
- Physical 30-minute acceptance, the ≥95% opportunity target, Pi resource observation and individual
  R6-R13 Spotify acceptance scenarios were **not independently measured**; operational acceptance was
  granted by the owner (2026-12-22, see above).

