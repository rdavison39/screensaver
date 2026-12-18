# R6-R8 startup volume investigation (DEF-023)

Date: 2026-12-16. Baseline: SPRINT_010_BUILD_001_R6_R7 (48), source copy
`R6_R7_WORK`. Final authorized simplification remains R6-R8 (49) in `R6_R8_WORK`.

## Final approved requirements

The startup volume setting is a single actual TV volume maximum (default 35,
not a percentage): `targetVolume = minOf(currentTvVolume, configuredMaximum)`.
Reduce only above the maximum; leave at/below unchanged; never automatically
increase; preserve explicit mute; apply once per launch; leave subsequent
manual remote adjustments alone; preserve restoration safeguards and device
range.

## Read-only physical evidence

- Sony TV reported installed version `2.10.0-dev1-r6-r7 (48)`.
- `dumpsys audio`: `STREAM_MUSIC` range 0..100, HDMI ARC route active,
  `mUseFixedVolume=false`, `Muted: false`. `MODIFY_AUDIO_SETTINGS` granted true.
- TV app-data snapshot and live `spotify_startup_volume.xml` contained the old
  R5 record: `mode=RELATIVE`, `relative=15`, `fixed=15`, `maximum=25`,
  `fade=true`, `respectMute=true`; it had no `r6_volume_migrated` marker.
- The Android `AudioService` volume event log around the R6-R7 dream launch had
  no `setStreamVolume` event from `ca.thedavisons.screensaver`. The app log
  buffer had rotated, so the specific `ScreenSaverVolume` log line could not be
  captured.

## Probable root causes (not proven on the physical TV)

The exact live branch that produced the reported inherited volume is
**unconfirmed** because the app log buffer had rotated. The following are
probable causes found by code inspection and read-only evidence:

1. **Stale process-wide volume ownership could reject a new dream launch.**
   `SpotifyVolumeController` refused `prepare()` whenever a different static
   `owner` existed. Ownership was cleared only by asynchronous `restore()` at
   dream termination, and a `prepare()` failure after assignment could also
   leave the owner set. A later launch could return without writing volume.
2. **Legacy preference shape retained an old maximum.** The TV's R5 record
   carries `maximum=25` and `relative=15`; the earlier narrow migration treated
   it as a deliberate customization and preserved it. The final approved
   migration now replaces all legacy policies once with maximum 35, so this old
   record can no longer suppress the default.
3. **The initial R6-R8 correction was wrong in direction.** It changed the
   configured maximum into an exact target and raised volume below the maximum.
   Independent review and the final authorization restored the non-raising
   maximum contract with a single actual-index setting.

### Evidence gap in root cause 1 (review, 2026-12-16)

Root cause 1 is probable, not observed; the rotated log means no launch-time
`ScreenSaverVolume` line exists as evidence. Cause 2 alone does not explain the
observed data: with the TV record (`RELATIVE`, `relative=15`, `maximum=25`) and
TV volume 50, the R6-R7 target was `(50*15+50)/100 = 8`, which would have
called `setStreamVolume` and changed the TV volume, yet AudioService logged no
app `setStreamVolume` event in the dream window. A missing write means
`prepare()` most likely returned before `set()` ran (stale owner rejection or
an exception in preparation), which is exactly the path corrected here, but
this was inferred rather than captured.

Physical acceptance should capture `adb logcat -s ScreenSaverVolume` during a
dream launch and look for `Prepared:`, `Superseded previous volume session` or
`Preparation failed:` before concluding the fix took effect.

## Final authorized implementation

- `StartupVolumePolicy(maximum=35)` applies the actual-index formula
  `target = minOf(current, configuredMaximum)` after clamping the configured
  maximum to the device's supported range. All obsolete mode/percentage/fixed/
  last/fade calculations and settings were removed.
- `StartupVolumeSettings` uses one `maximum` value and one
  `single_maximum_migrated` marker. Any unmigrated legacy record (including the
  TV's RELATIVE=15, maximum=25 record) is migrated once to 35, or the device
  maximum if lower; obsolete keys are cleared. Subsequent owner changes persist
  across restarts and upgrades without re-migration.
- The settings UI has one `Maximum startup volume: N` control using actual
  volume numbers and the approved help text. Mode, relative, fixed and reset
  controls were removed while preserving the existing visual style.
- `SpotifyVolumeController` retains stale-owner takeover, preparation-failure
  ownership release, explicit mute preservation, single application per launch,
  manual remote adjustment protection, safe restoration and diagnostic
  `ScreenSaverVolume` logging for physical acceptance.
- A testable `StartupVolumePort` / `StartupVolumeOwnership` seam supports
  focused host tests, including actual indices 70, 50, 40, 35, 25, 10 and 0,
  changed maximum, a non-0..100 device range (maximum 60), nonzero device
  minimum, migration/persistence, mute, manual adjustments, stale ownership,
  preparation failures and restoration.

## Superseded intermediate correction

The earlier R6-R8 mode-based correction (fixed target then capped modes) is
superseded by the owner-approved single actual-index maximum above. Earlier
candidate bundles are preserved but not current.

## TV legacy record outcome

The physical TV record (`RELATIVE=15`, `maximum=25`) is no longer preserved as
a customization: the one-time migration replaces it with maximum 35 (Sony
device maximum 100), satisfying the approved migration requirement.

## Working files convention check

- Authoritative `Development_Rules_V6.0.md` contains no `working_files/`
  requirement.
- `Development_Rules_V6.1.md` is marked draft pending owner approval and
  proposes `working_files/` with `CURRENT_STATUS.md`, `plans/`, `prototypes/`,
  `handover/`, `reviews/`, `reports/` and `archive/`.
- The `screenSaver` repository has no `working_files/` directory. Project
  instructions (`AGENTS.md`, `FOR-NEXT-SPRINT.md`) and the established
  SPRINT_010 workflow use source/ZIP handoffs under AppData/Downloads instead.
- Discrepancy reported; no `working_files/` structure was created without
  owner approval while V6.1 remains a draft and project-specific handover
  instructions remain in force.

## Remaining verification

Host compilation/regression results are recorded in the R6-R8 traceability
record. Physical deployment, TV volume display confirmation and remote-volume
acceptance remain deferred pending owner approval. Physical acceptance should
capture `adb logcat -s ScreenSaverVolume` during a dream launch and look for
the new prepare/apply/no-change/supersession/failure reports.
