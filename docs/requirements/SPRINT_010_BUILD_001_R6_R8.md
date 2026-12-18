# SPRINT_010_BUILD_001_R6_R8 — final authorized startup volume simplification

Version **2.10.0-dev1-r6-r8 (49)** remains the single candidate build.
Baseline is SPRINT_010_BUILD_001_R6_R7 (48); earlier R6-R8 candidate bundles
are preserved but superseded. Owner approved replacing all startup volume modes
with one configurable maximum TV volume setting.

## Approved requirements

- Default maximum startup volume: 35, as the actual TV volume index displayed
  on the Sony TV, not a percentage.
- If TV volume exceeds the configured maximum, reduce it to that maximum.
- If TV volume is at or below the configured maximum, leave it unchanged.
- `targetVolume = minOf(currentTvVolume, configuredMaximum)`.
- Never automatically increase volume at startup.
- Preserve explicit mute.
- Apply the startup adjustment once per screensaver launch.
- Do not override subsequent manual remote-control volume adjustments.
- Preserve existing volume restoration safeguards.
- Respect the device's supported volume range without introducing a raise.

## Authorized implementation

| Area | Implementation |
| --- | --- |
| Policy | `StartupVolumePolicy(maximum=35)` with `target(current, max, min) = minOf(current, allowedMaximum)` where allowed maximum is clamped to the device range. Match, Relative, Fixed and Last modes, percentage/relative/fixed calculations and last-volume/fade settings were removed. |
| UI | Single `Maximum startup volume: N` control using actual volume numbers; obsolete mode/relative/fixed/reset controls removed; approved help text added; existing button style preserved. |
| Migration | One-time migration marker `single_maximum_migrated`. Any unmigrated legacy policy is replaced by maximum 35, or the device maximum if lower. Old keys are cleared. The TV's RELATIVE=15, maximum=25 record therefore migrates to 35. Subsequent owner changes persist across restarts and upgrades and do not re-migrate. |
| Safeguards | StartupVolumeOwnership stale-owner takeover, preparation-failure release, explicit mute preservation, one-time prepare, manual remote adjustment protection and safe restoration retained. |
| Diagnostics | `ScreenSaverVolume` logs configured maximum, current/muted/min/max/target, applied/no-reduction, mute, manual, supersession, preparation failure and restoration reasons. |
| Compatibility | Spotify, photo and video functionality unchanged apart from removing the obsolete volume playback indicator hook. |

## Acceptance criteria

- Actual volume indices 70, 50, 40 reduce to 35; 35 remains 35; 25, 10 and 0
  remain unchanged.
- Changed maximum applies on the next launch (for example maximum 40: 70->40,
  50->40, 40->40, 35->35, 25->25).
- A non-0..100 device range (for example maximum index 60) proves the setting
  is an actual index: current 50 with maximum 35 -> 35, not 21 (35%).
- Nonzero device minimum is respected without raising current volume.
- Explicit mute, manual adjustment, stale ownership, preparation failures and
  restoration safeguards pass focused tests.
- Migration occurs once; TV legacy record migrates to 35; lowered device maximum
  initializes to that maximum; subsequent changes persist.

## Scope exclusions

No physical TV deployment, commit, push, tag or Pi service change without
separate owner approval.
