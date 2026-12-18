# SPRINT_010_BUILD_001_R6_R9 — CEC-aware startup volume limiter (approved)

Version **2.10.1-r6-r9 (50)**. Baseline is SPRINT_010_BUILD_001_R6_R8 (49) SINGLE_MAX.
Defect: **DEF-023** — R6-R8 physical startup-volume acceptance failed because active
HDMI-CEC System Audio Control (Sony Bravia → Onkyo TX-NR616 via ARC) turns a single
multi-step `setStreamVolume` call into one CEC volume-down step, after which the AVR's
reported volume resets the TV stream.

Owner approved on 2026-12-17: the R6-R9 implementation scope, the interrupted-build
recovery plan, the reduced-memory compilation configuration, and guarded stepwise
HDMI-CEC volume restoration. The stepwise restore is an approved extension of the
earlier proposed scope (which had deferred restore redesign unless physical acceptance
showed a need). Baseline R6-R8 behavior and settings compatibility are preserved.

## Approved requirements

- Preserve HDMI-CEC, ARC and Onkyo functionality; do not change TV/AVR configuration from the app.
- Startup maximum applies to the screensaver only.
- Never increase volume during startup.
- Preserve manual remote volume control; do not fight user adjustments.
- Single `Maximum startup volume` setting, default 35, actual TV volume index; one-time
  migration `single_maximum_migrated` and obsolete-key clearing remain unchanged.
- `target = minOf(current, configuredMaximum)` clamped to the device range without raising.
- Preserve explicit mute, one-time apply per launch, stale-ownership/failure safeguards,
  restoration rules and sanitized diagnostics.
- Keep package `ca.thedavisons.screensaver`, settings activity `.MainActivity`, service
  `.MyDreamService`; no Raspberry Pi, PhotoMailer or NASWatchdog changes.
- Approved reduced-memory compilation configuration: 1536 MB Gradle heap, one worker,
  no parallel compilation, no-daemon mode, in-process Kotlin compilation; verify at least
  3 GB available physical RAM before compilation.

## Approved functional design

| Area | Implementation |
| --- | --- |
| Fast path | Read policy/current/mute/min/max; skip if muted; apply target; wait ~700 ms settle; verify settled actual before reporting completion. |
| CEC override detection | If settled actual exceeds maximum and matches a single CEC step result, log `ReceiverOverrideDetected` and enter bounded stepwise reduction; otherwise abort safely as external/manual. |
| Stepwise CEC reduction | Public `AudioManager.setStreamVolume(STREAM_MUSIC, step, 0)` with ~600 ms per step; continue while actual > maximum; stop at maximum; never raise; max 20 steps and 12 s deadline; one no-progress retry, then abort with reason. |
| Abort/safeguards | Manual/external volume interference, observed mute, dream stop, lost ownership, no progress, attempt cap or timeout aborts safely and leaves the last settled value; delayed callbacks are invalidated/cancelled. |
| Final verification | After loop completion wait at least ~700 ms, read actual and log final `Settled` values; never claim success solely from immediate synchronous read-back. |
| Playback gating | Startup adjustment is asynchronous; photos/UI start immediately; automatic Spotify music and automatic/presented audio-bearing video wait for adjustment resolution (bounded by cap/timeout); gate released on dream stop and denied playback reports an inline diagnostic. |
| Diagnostics | Sanitized `ScreenSaverVolume` logs: `Route` (audio outputs + `hdmi_system_audio_control_enabled` read-only best effort), `Prepare`, `ReceiverOverrideDetected`, `Step`, `StepRetry`, `FinalVerification`, `Settled`, `Aborted`, playback gate, mute/manual/restore lines. No privileged APIs or CEC commands. |
| Guarded stepwise restoration | Approved extension: when receiver override occurred and safe restoration conditions hold (ownership, changed by app, no manual interference, no mute, unchanged expected volume), restore original volume in bounded one-step increments (600 ms, max 20 steps/12 s), aborting/skipping on manual/mute/external/ownership changes; prefer leaving volume reduced over unexpectedly increasing it. Preserve existing restore-only-when-safe rules and never restore after manual/external interference or unbounded changes. |
| Compatibility | Preserve slideshow modes, rendering, companion photos, album selection, timing, configuration and settings backward compatibility; Spotify/photo/video behavior unchanged apart from startup gate and volume handling. |

## Acceptance criteria

- Host tests: existing `StartupVolumePolicyTest`, `StartupVolumeControllerTest`,
  `R6R6ReviewTest` remain green; new `R6R9CecVolumeTest` covers normal TV fast path,
  CEC 50→35 convergence (14 stepwise calls after initial), delayed CEC responses,
  manual/unexpected/no-progress/timeout/dream-stop/ownership aborts, playback gate
  ordering/denial, mute preservation, never-raise, bounded stepwise restore and
  restoration interference safeguards.
- Build: `:app:assembleDebug` succeeds with reduced-memory configuration; full host
  regression at release acceptance; actual test counts/exit codes recorded.
- Candidate: R6-R9 (50), versionName `2.10.1-r6-r9`, packaged with checksums/test evidence/
  handover under `working_files`; independent review prepared.
- Physical TV acceptance requires separate owner approval and in-place upgrade without
  data clear: TV/AVR at 50 with songs enabled launches without loud burst, settles to 35
  with `ReceiverOverrideDetected`, step and final `Settled actual=35` logs; photos visible
  immediately; remote volume during startup/playback respected with loop abort and no
  restore fight; mute preserved; safe exit restore leaves volume reduced rather than
  unexpectedly raising; new dream session works; optional non-CEC sanity on TV speakers/
  emulator fast path.

## Scope exclusions

No TV/AVR configuration changes, disabling CEC, AVR network/eISCP control or Pi changes;
no rework of Spotify playback beyond the startup gate; no obsolete mode/settings changes
or new user-facing settings. Do not install on the TV, modify the Raspberry Pi, commit
or push without separate owner approval.

## DEF-024 correction (owner-approved 2026-12-17)

Independent review verdict FAIL (`working_files/reviews/R6_R9_50_INDEPENDENT_CODE_REVIEW-20261217.md`):
DEF-024 High — initial CEC override detection accepted any settled value between
configured maximum and original, so an uncaptured manual/external decrease could be
misclassified as a CEC response and trigger further lowering.

Owner approved correction of DEF-024 and preparation of a replacement R6-R9 (50)
candidate. Correction requirements:

- Enter receiver-override mode only when the initial settled actual volume is exactly
  the expected single CEC step from the original volume (`orig - 1`, clamped to the
  device/configured allowed maximum), with the result still above the configured
  maximum; do not classify other partial decreases or unchanged values as confirmed
  HDMI-CEC responses.
- Treat other partial decreases (for example 50→40 with maximum 35) and unchanged
  values (50→50) as ambiguous/external: stop automatic adjustment immediately without
  issuing another set call, mark manual protection for the session, deny automatic
  loud playback while actual remains above maximum, and leave the volume unchanged.
- Where manual intervention cannot reliably be distinguished from receiver behavior,
  favour stopping automatic adjustment.
- Preserve all approved volume limits, playback gating, cancellation, ownership and
  restoration safeguards; make no unrelated changes.
- Add focused tests for 50→40 partial decrease, 50→50 unchanged settle (no
  `ReceiverOverrideDetected`, no step calls, playback denial while above 35, manual
  restoration protection), recheck the legitimate 50→49 single-step CEC path, and keep
  the no-progress retry test on a legitimate CEC initial response followed by stalled
  steps.
- Preserve the previous candidate, mark it superseded, and produce a replacement
  R6-R9 (50) candidate with fresh checksums and exact source evidence.
- No installation, deployment, commit or push without separate owner approval.


