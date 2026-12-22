# R6-R14 (55): video rotation reliability

Owner-assigned consolidated corrective release after the 2026-12-22 video rotation investigation
([DEF-031](../investigations/DEF_031_VIDEO_ROTATION_RELIABILITY_20261222.md)). Baseline: R6-R13
Correction R2 `2.10.3-r6-r13` (54), independently reviewed PASS, installed on the physical Sony
Bravia; release baseline commit `0addefe6f42ab2858f1c4779b8d6e5e1167f00b7` (R6-R12, 53). This
candidate is versionCode **55**, versionName **`2.10.4-r6-r14`**. The next defect identifier after
DEF-030 is **DEF-031**.

## Problem

With one photo between videos the screensaver frequently shows three or four (observed up to
twelve) consecutive photos. The owner reproduced it under R6-R13 (54) and saw no Pi CPU or memory
saturation. Occasional fallback photos when a video genuinely cannot be prepared are acceptable;
frequent fallback photos are not.

## Scope and constraints

Correct the Android dream's automatic video scheduling, preparation reserve and segment handling.
Do not change the Pi service, its deployment, hardware or resource allocation; do not increase Pi
load. Preserve Spotify monitoring and recovery (R6-R13), startup volume, Spotify account/playlist
behaviour, photo selection and smart rotation, video rotation history and variety, video duration,
slow-motion ending, photo layouts/transitions, remote navigation, settings persistence and dream
startup/exit. No unrelated redesign; no new service; one candidate build.

## Functional requirements

- **FR-01 Reliable configured rotation.** Respect the configured photo/video ratio (one photo
  between videos alternates Photo → Video). A failed or missed video must not postpone the next
  available video opportunity beyond the next photo boundary at which a prepared video exists.
- **FR-02 Stable segment identity.** Preparation and playback selection agree on the intended
  segment: an adopted prepared plan keeps its window and is never redrawn or invalidated
  unnecessarily; `Intelligent rotation`/`Random segment` variety is preserved.
- **FR-03 Prepare sufficiently in advance.** Maintain a small bounded reserve of ready videos
  (two ahead of the active plan) using the existing prefetch and clip cache, with one preparation
  job at a time.
- **FR-04 Ready-video substitution.** If the intended video is unavailable (failed, slower than the
  slot, or invalid), use another valid prepared video before falling back to a photo. Preserve
  held/reservation rules, duplicate avoidance, photo-source scope and rotation history (history is
  committed only by a measured presentation).
- **FR-05 Graceful fallback.** If no suitable video is ready, photographs continue without blank
  screens, freezes or excessive waiting; the video remains due and presents at the next boundary
  when prepared; a failing asset is backed off/deferred as before and not repeatedly selected.
- **FR-06 Bounded resources.** Reserve capacity 2, one preparation job, clip cache bounded
  (`CLIP_LIMIT * (VIDEO_RESERVE_AHEAD + 2)`), stale clips released, entries released on failure,
  settings change, source change and teardown. No Pi changes.
- **FR-07 Diagnostics.** Distinguish scheduled opportunities, preparation requests/completions and
  duration, ready vs still-preparing selection, substitutions, successful playback, fallback
  photos, failure/cancellation reasons and reserve depth. Expose session reserve/substitution/
  relocation counts through the existing System Health rotation pane; no separate diagnostic
  service.

## Acceptance target (owner activity after independent review and installation approval)

One photo between videos, photo 10 s, video 10 s, at least 30 minutes after warm-up: ≥ 95 % of
scheduled video opportunities result in playback; no avoidable consecutive fallback photos when a
prepared video is available; no blank screens or stalls; no unnecessary segment invalidation; no
unbounded resource growth. Measure scheduled opportunities separately from preparation requests;
report genuine source-media failures separately without excluding them from the success rate.
Additional: other ratios, video duration and slow-motion ending, photo and video variety, System
Health statistics, Pi resource use, and the outstanding R6-R13 Spotify acceptance tests.

## Acceptance outcome (2026-12-22)

R6-R14 (55) `2.10.4-r6-r14` was installed on the Sony Bravia on 2026-12-22; installation and version
verification passed. The independent review returned CONDITIONAL PASS with no installation blocker.
The owner granted **operational acceptance** and authorized release closeout: videos are playing
every other photo as configured, video playback is working, sound and volume control are working,
and the screensaver is operating satisfactorily.

The acceptance target above was **not independently measured**: the formal 30-minute diagnostic run,
the ≥95% scheduled video opportunity success rate, Pi resource observation during an extended run,
and individual R6-R13 Spotify acceptance scenarios are recorded as unmeasured / not individually
tested. See the [release record](../testing/R6_R14_55_RELEASE.md).
