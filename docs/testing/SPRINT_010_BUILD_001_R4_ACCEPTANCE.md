# Sprint 010 BUILD_001_R4 traceability

Candidate 2.10.0-dev1-r4 (39). The [R4 amendment](../requirements/SPRINT_010_BUILD_001_R4_AMENDMENT.md) supersedes conflicting prior requirements. The candidate receipt contains actual build and regression results. The R3 baseline had 116 Android unit cases with one known skip. This record separates software evidence from physical observations.

| Requirement | Software coverage | Pending physical acceptance |
| --- | --- | --- |
| VID-048 | Input track metadata and already-rotated output are handled separately. `VideoDimensionsTest` covers 0°, 90°, 180°, 270°, and portrait shapes. | Verify true upright playback on Bravia with identifiable landscape, portrait and rotated tracks. DEF-005 cause remains unconfirmed. |
| VID-049 | Output fit uses decoder-reported dimensions and sample aspect. Unit tests cover geometry for both surface margins and fitted frame motion. | Inspect viewport, proportions, frame, blur, and cropping on both surfaces. |
| VID-050 | Animated TextureView and stationary SurfaceView retain distinct selection paths and reasons. Existing and new geometry cases cover pan and combined motion. | Observe actual TextureView motion and verify stationary fallback independently. |
| VID-051 | Random selection reserves the cap in media at 1×; short videos start at zero. Timing and seek failures have bounded handling. History stores rendered start, cap and speed. | Verify random boundaries, replay and seek behavior using suitable clips. |
| VID-052 | Diagnostics emit fixed reason codes, measured stage times, track/output geometry, durations and segment timing. | Capture actual device diagnostics and check that private values stay absent. |
| VID-053 | Unit cases cover all quarter-turn angles, already-applied rotation, sample aspect, both viewport margins, motion and genuine portrait. | Test available angles with real clips and record missing fixtures. |
| VID-054 | Original duration metadata, default 2 seconds, all six choices, fractional boundary checks, and bounded player validation of missing values. | Check settings retention, both sides of threshold, and count changes on Bravia. |
| VID-055 | Earlier first-frame lifecycle and single-player regressions retained. Match and custom duration remain valid; one 20-second budget is shared by retries. | Confirm photo cadence, output release, and the 7-second match with real playback. |
| VID-056 | Intelligent default, 0.5× floor, and 1–7-second examples tested. Unsupported speeds have one Normal fallback for new playback. | Time 2–6-second clips, 7 seconds and longer, with actual playback at the selected speeds. |
| VID-057 | Three distinct handling modes, persisted settings keys, explanatory TV controls and shared minimum validation. | Confirm remote focus, save/restart, Normal natural end, and Skip behavior. |
| VID-058 | Verified progress and visible wall-clock timing gate cap and motion. Tests cover 0.5×, pre-roll, buffering, pause, seek jumps and stall tracking. | Pause and resume playback and motion together, measure elapsed cap and natural end. |
| VID-059 | Source count separates metadata-qualified, pending and excluded candidates. Diagnostics report player-reported speed, media progress and visible elapsed. | Confirm skip explanations, count updates and usable diagnostics on device. |

## Bravia checklist for release acceptance

| Criterion | Check after separately authorized installation |
| --- | --- |
| A01 | Verify in-place version 39 and preserved slideshow, photo, Spotify, email, source, timing and volume settings. |
| A02 | Change the approved short-video controls and minimum choices with the remote. Verify saved values after restart. Check Match against the actual photo interval and test custom caps. |
| A03 | Verify disabled photos-only, automatic frequencies 1 and 2, companion and manual photo counts, and history with no extra cadence count. |
| A04 | Force known H.264 MP4 and representative iPhone MOV. Record landscape, genuine portrait and supported rotated-track examples. Capture track/output orientation and a visible first frame. |
| A05 | At 7 seconds matched, check below-minimum skip, 2 seconds at 0.5× for about 4 seconds, 3 seconds at 0.5× for about 6 seconds, 4–6 seconds at computed speed for about 7 seconds, and long clips capped at about 7 seconds. Repeat with Normal, Skip and a custom cap. |
| A06 | Check random start has enough remaining media, and history retains the same start, speed and cap after mode or duration changes. Record seek fallback when suitable media is available. |
| A07 | Test upright output, frame and blur on both surfaces. Observe horizontal, vertical and diagonal pan, zoom in, zoom out, and combined motion on TextureView. Verify SurfaceView stationary playback independently. |
| A08 | Verify pause and resume during preparation and playback, photo and video overlay force, navigation, cancellation and ordinary history. |
| A09 | Verify muted sound, Spotify continuity and unchanged TV volume, including slow playback. |
| A10 | Verify People-only, Match, album and explicit All selection, counts and policy exclusions without scope expansion. |
| A11 | Verify unavailable or unsupported video continues photos, yields a useful reason and respects the single 20-second preparation budget. Verify a natural short end and dream exit are distinct. |
| A12 | Verify idle startup, exit during preparation or playback, decoder release, and the prior Settings-from-slideshow issue. |
| A13 | Record actual 4K, HEVC and HDR compatibility or fallback/skip using existing media. |
| A14 | Observe at least 30 minutes of mixed playback and measure TV memory, storage, responsiveness and Pi service responsiveness. |
| A15 | Verify photo transitions, companion layout, Smart Rotation, email and Spotify controls against the established behavior. |

Open ScreenSaver settings on the already connected ADB device.

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
$serial = Read-Host 'Enter the already connected Bravia ADB serial'
& $adb -s $serial shell am start -n ca.thedavisons.screensaver/.MainActivity
```
