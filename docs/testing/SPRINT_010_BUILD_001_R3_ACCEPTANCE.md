# Sprint 010 BUILD_001_R3 traceability

Target version 2.10.0-dev1-r3 (38). The approved [R3 amendment](../requirements/SPRINT_010_BUILD_001_REQUIREMENTS_R3.md) applies over the [R2 cumulative requirements, document R4](../requirements/SPRINT_010_BUILD_001_REQUIREMENTS_R4.md). R2 baseline XML records 102 cases, 101 passed and one skipped, across 22 suites. The candidate receipt carries final Gradle counts and APK verification.

| Requirement | Implementation and host coverage | Pending physical evidence |
| --- | --- | --- |
| VID-039 | Retained custom seconds, default-match setting, effective cap and saved replay cap. `VideoDurationTest` covers missing/invalid values, 7 seconds, changing the photo interval, all custom choices and cap accounting. | Settings remote navigation and persistence after restart, actual display length and short-clip natural end. |
| VID-040 | Forced discovery and preparation banner; visible clip or actionable failure. Automatic preparations leave controls and photo rendering alone. `VideoPreparationTest` covers forced and automatic readiness gates. | Observe settings and overlay force, progress and failure messages. |
| VID-041 | One monotonic 20-second preparation deadline. `VideoPreparationTest` covers late frames, expiry and fallback with the same budget. | Check timeout timing under a suitable off-device or existing failure condition. |
| VID-042 | Bounded diagnostics for discovery, output, format, buffering, ready, seek, frame, handoff, pause and exit with fixed reasons. | Export actual Bravia diagnostics and verify useful stages and absence of private data. |
| VID-043 | Fitted output, attached surface and renderer frame gate. `VideoPreparationTest` covers layout, seek and obsolete callbacks. `VideoPolicyTest` covers motion geometry. | Observe a real first frame, all motion directions and stationary fallback. |
| VID-044 | One owned player and output with release-before-retry, five-second buffering and a 12 MiB target. Low-memory admission. `VideoPreparationTest` covers replacement output ownership. | Observe memory, decoder release and response on Bravia. |
| VID-045 | Photo timer and history remain live while an automatic candidate prepares. The boundary gate allows a later photograph to finish before handoff. `VideoPreparationTest` covers delayed boundary; `VideoPolicyTest` covers cadence and newly visible images. | Confirm uninterrupted real photo cadence and companion rendering through preparation. |
| VID-046 | Visible callback starts observation. The clock follows verified playing position and resumes from pause without loading time. `VideoDurationTest` and `VideoPolicyTest` cover clock, pauses, stalls and cap. | Check remote pause/resume for player, clock and motion and confirm Spotify continuity. |
| VID-047 | Session-scoped ID suppression, retained through discovery refresh; bounded backoff. `VideoPreparationTest` covers suppression, reset and cooldown. | Check unsupported media and no repeated failures in a mixed session. |

## Bravia acceptance checklist

These checks remain pending. Use the preserved signer and upgrade evidence after authorization. Record observations by criterion.

| Criterion | Check |
| --- | --- |
| A01 | Verify in-place upgrade to 38 and retained photo, Spotify, email, source, cadence and volume values. |
| A02 | Use the remote to change settings. Confirm Match shows the actual 7-second configured photo interval; change the photo interval and verify the effective display updates. Verify Custom 5, 7, 15 and 60 seconds and that switching back restores the prior custom value. |
| A03 | Check disabled photo-only operation, frequencies 1 and 2, companion counts and manual advances. Revisit history and verify it adds no cadence count. |
| A04 | Force a known H.264 MP4 first, then a representative iPhone MOV. Record codec, dimensions and output surface, and actual visible playback. |
| A05 | Time the 7-second matched cap and a selected custom cap. Verify a shorter clip advances at natural end. |
| A06 | Use random segments, navigate back and forward, and verify history retains the saved position and cap after a duration-mode change. Verify failed seek handling using suitable media. |
| A07 | Observe landscape and portrait fitting, frame and blur. Check horizontal, vertical and diagonal pan, zoom in, zoom out, and combined motion with video and rim together. Test stationary fallback separately. |
| A08 | Pause during preparation and visible playback, resume, open information and music overlays, force a video from each information overlay, navigate away during preparation, and confirm callbacks do not reopen playback. |
| A09 | Verify muted video preserves Spotify and TV volume. |
| A10 | Verify People and Match while photo scope is People, explicit All, separate album and empty/unavailable source handling. Refresh the count. |
| A11 | Observe failure and diagnostic reason using suitable existing unsupported or unreachable media if available. Verify the photo schedule continues, preparation is bounded, and the failed asset is suppressed. |
| A12 | Verify idle startup and exit, including exit during playback or preparation, and confirm resources release. Recheck the existing Settings-from-slideshow issue. |
| A13 | Record actual compatibility or fallback/skip for 4K, HEVC and HDR, using existing Immich media. |
| A14 | Observe a 30-minute mixed session. Record memory, storage, response, and Immich service responsiveness. |
| A15 | Check physical photo-only behavior, transitions, Smart Rotation, email and Spotify controls against the existing workflow. |

Open ScreenSaver settings on the selected ADB device for A01–A03, A06 or A10.

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
$serial = Read-Host 'Enter the already connected Bravia ADB serial'
& $adb -s $serial shell am start -n ca.thedavisons.screensaver/.MainActivity
```