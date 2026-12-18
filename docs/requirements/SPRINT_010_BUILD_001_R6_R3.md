# Sprint 010 R6-R3 approved requirements

The owner approved DEF-018 and VID-143–148 on December 13, 2026. Target Android 2.10.0-dev1-r6-r3 (44). The R6-R2 contract and accepted earlier behavior carry forward. The owner intends to install this candidate directly after review and separate approval, with R2 and R3 assessed as distinct physical acceptance phases.

| ID | Requirement |
|---|---|
| VID-143 | Trace the repetition path and report what evidence identifies the actual cause. Distinguish live observations from synthetic replays. |
| VID-144 | Keep durable, scope-aware fair video rotation. Reserve prefetch separately and count an asset only after genuine presentation. Limit retries, explain fallback repeats and leave explicit replay outside automatic selection. |
| VID-145 | Within Intelligent clip start, prefer randomized unseen full-length source windows, preserve existing timing and short-video handling, and choose useful remaining coverage when full disjoint windows are exhausted. |
| VID-146 | Track measured source-time progress across sessions and cap changes. Use exact request and observed playback evidence, expose unknown timing without inventing coverage, and retain the existing media and conversion limits. |
| VID-147 | Show truthful rotation scope, eligible and pending counts, presentations, progress and failures in the existing inline Immich details. Retain the approved R2 map and visual contract. |
| VID-148 | Preserve asset, clip request, observed position and timing for Back/forward replay. Reprepare exactly where possible and report unavailable replay without silently picking a new segment. |

No production deployment, source publication, network redesign, additional setting, or live-media scan is part of this candidate.
