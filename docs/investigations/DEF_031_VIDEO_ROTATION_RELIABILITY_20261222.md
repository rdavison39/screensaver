# DEF-031 — Video rotation reliability: consecutive fallback photos (R6-R14 investigation, 2026-12-22)

Owner-reported: with one photo configured between videos the sequence is expected to be
Photo → Video → Photo → Video, but three or four consecutive photos frequently appear. Observed
before R6-R13 (then R6-R12 installed) and reproduced under R6-R13 (54). Owner measured Pi CPU and
memory and saw no saturation. Scope: personal single-user screensaver; Android dream video rotation
and the existing `VideoPrep` Pi service. Baseline: R6-R13 Correction R2 `2.10.3-r6-r13` (54),
HEAD `0addefe` (R6-R12 code plus the uncommitted R6-R13 Spotify changes).

## Evidence inspected

Two owner-collected diagnostic archives, extracted read-only to
`working_files/reports/R6_R14_VIDEO_ROTATION_DIAGNOSTICS_20261222/raw/`:

| Archive | SHA-256 | Contents used |
| --- | --- | --- |
| `screensaver-VIDEO_ROTATION-20261222-125709.zip` | `786bd303…0de5` | Pi container log (878 jobs), Pi health |
| `screensaver-VIDEO_ROTATION-20261222-130949.zip` | `6503a7f3…2525` | TV logcat 13:03:27–13:09:46 (R6-R13, PID 16728), Pi container log (896 jobs), Pi health |

`Pi-diagnostics.txt` cumulative `screensaver-video-prep` container jobs (confirmed independently
from the preliminary figures): **878 requests, 854 ready, 24 failed** at 12:57 and **896 / 870 /
26** at 13:09. Failures at 13:09: `cancelled` 13, `timeout` 5, `input_budget` 4,
`segment_validation_failed` 3, `upstream_unavailable` 1. Successful preparation `prepare_ms`:
min 327, p25 8 396, **median 10 061**, p75 11 453, p90 12 637, **max 16 295**; **51 % exceed 10 s**.
Containers: mpegts 569, mov 302, avi 20, asf 3, mpeg 1. Pi snapshot: load average 1.90, 4.2 GiB
available memory, 49.4 °C, `throttled=0x0`, swap 489 MiB of 511 MiB used; storage 61 %.

R6-R13 Android sample (13:04:21–13:09:41 dream session; timeline extracted to
`session-130949-key-events.txt`): **12 videos presented**, 17 completed preparation attempts
(**4 failed**, 12 ready, 1 in progress at capture; one further first-session job was cancelled by
the dream end at 13:03:57), **3 prefetched videos ready at selection, 8 still preparing**. Failures:
`segment_changed` 13:05:48 (10.51 s), `timeout` 13:07:21 (40.21 s), `segment_changed` 13:07:33
(7.69 s), `segment_changed` 13:07:48 (8.16 s). Photos displayed between successive videos:
**1, 1, 2, 1, 1, 12, 1, 1, 1, 1, 1** (the 12-photo run spans the 40 s timeout and the following
three failed preparations).

## Confirmed root causes (source + evidence correlated)

1. **A missed video boundary cleared the cadence and postponed the next attempt by a whole photo.**
   `MyDreamService.slideshowRunnable` (pre-R6-R14 lines 1405–1412) called `videoCadence.reset()`
   whenever a due boundary could not present a video, and `videoFinished` (line 971) reset it again
   after a failed attempt. `prepareUpcomingVideo` then required `lookahead(every, 3)` (at least one
   visible photo) before a new selection could start, so a single failure cost at least two full
   photo intervals (the photo during which the failure occurred plus the next one). In the sample
   the `segment_changed` failures each produced 2 consecutive photos.
2. **Only one prefetch existed and it started only when the current video became visible; nothing
   was ready in reserve.** `prefetchDuringPlayback` kept a single `aheadVideo` started at
   `rotation_presented` (about 9.4 s before the video's visible cap ended). Preparation takes a
   median 10.06 s and up to 16.3 s, so 8 of 11 selections adopted an in-progress preparation
   (`prefetch_selected … in_progress`). When the preparation was not ready at the due boundary the
   slot fell back to a photo; when it was still not ready after the next photo, another. During the
   40 s server `timeout` five photos were shown before the failure was known (13:06:50 → 13:07:18).
3. **`segment_changed` discarded a valid prepared clip.** For `Intelligent rotation` with a start
   above zero the client required the service's returned start to equal the requested start
   (`VideoPrepClient.prepare`, `requireExactWindow`). The Pi probes the real video-stream duration
   and, when the requested window does not fit (`media.py:191-194`), relocates the segment to the
   source start and returns `start_ms = 0` plus `source_duration_ms`. All three `segment_changed`
   jobs were **ready on the Pi** (`6f384a4abb` 10 055 ms, `40d7e08a6f` 7 444 ms, `11801175b7`
   8 012 ms) and were rejected by the client before download. The client's duration inventory came
   from Immich metadata (`VideoDiscovery`, `duration` field) and could exceed the measured stream
   duration; `chooseVideoSpan` respects the duration it is given, so the stale value led to a
   window beyond the real source. Each rejection wasted ~8–10 s of Pi work, counted an asset
   failure (15/30/60 s back-off, 30-minute deferral after three) and restarted the whole cycle.
   The reported "requested 33.60 s vs prepared 14.28 s" (asset `9293b017fa`, job `0dc8fd9754`) is a
   **diagnostic logging defect**: `preparation_requested` logged the span recomputed at selection
   (33 604 ms) while the job actually requested the prefetched window (14 280 ms, confirmed in the
   Pi log) and the prepared clip matched the job. `ready`/`presented` were consistent.
4. **A single 40 s preparation blocked every opportunity.** The Pi service runs one job at a time
   (`server.py:118`) with a 40 s budget (`timeout=40`); one job (`5bd13bdaff`, short `mov`,
   normalized, span 5 818 ms) timed out after 40 020 ms (reason `timeout`). With no reserve and the
   cadence reset, that cost 6 photos before the failure and further photos afterwards (12 in total).
   The archive cannot show why this job exceeded 40 s; CPU, memory and thermal readings are normal.

## Hypotheses not confirmed

- The exact reason the specific `timeout` job exceeded 40 s (large source, VPN transfer, or a
  decoder-heavy conversion) is not established from the logs; no Pi resource saturation was seen.
- Whether R6-R14's reserve keeps the 95 % playback target over 30 minutes on the physical TV is
  unverified; the correction makes every normal preparation complete before its slot.

## Was the issue present before R6-R13?

Yes. `git diff 0addefe -- MyDreamService.kt` for R6-R13 changes only the Spotify `recordEnded`
ordering; the video rotation code is unchanged from R6-R12. The R6-R12 rotation baseline shows
`opportunities played=2263 deferred=1974 failed=433` — the same deferral pattern. The owner
observed it before installing R6-R13.

## Correction summary (R6-R14, Android only — no Pi deployment)

- `VideoReserve` (bounded, capacity `VIDEO_RESERVE_AHEAD = 2`) and `chooseReserve` prefer a ready
  prepared video over an in-progress one; `fillVideoReserve` keeps the reserve filled with one
  preparation job at a time during videos and photos; `adoptReserve` / `adoptDueReadyReserve` /
  `substituteSlowPlan` adopt a ready entry in the current slot, including after a failure and at a
  due boundary where the intended plan is still preparing (the slow plan is kept, not discarded).
- `VideoCadence.boundaryMissed()` keeps the video due across fallback photos and counts them; the
  cadence is cleared only by a presented video or an explicit reset.
- `adoptReserve` never redraws the segment window of an adopted plan; `preparation_requested` now
  logs the plan's actual span and `adopted=prefetch|new`.
- `VideoPrepClient.resolvedSegmentStart` accepts a relocated automatic segment with its actual
  start (replay still requires the saved start); `segment_relocated` is logged; the reported source
  duration corrects the inventory on success.
- Clip cache allowance covers the bounded reserve (`CLIP_LIMIT * (VIDEO_RESERVE_AHEAD + 2)`); stale
  clips older than 180 s are released before each download.
- Diagnostics: `prefetch_started`/`prefetch_ready`/`prefetch_selected`/`preparation_requested`
  include asset and `reserve=`; new bounded events `opportunity_fallback`, `reserve_dropped`,
  `reserve_substituted`, `reserve_promoted`, `segment_relocated`; System Health adds
  "Prepared video reserve (session)", "Prepared-video substitutions (session)" and
  "Relocated segments (session)".

