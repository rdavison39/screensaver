# ScreenSaver SPRINT_010_BUILD_001

## Integrated video playback draft R2

December 12, 2026. Proposed APK identity 2.10.0-dev1 / 36. Recovered baseline 2.9.0-dev1 / 35 at commit 2d8ea17a97ae5b2ec27fa39bc447b8fd56da3330. This document records requirements for owner review. Native integration and physical acceptance are pending.

### Objective and scope
Add video clips to the existing Sony BRAVIA 4K UR2 Android 10 screensaver, preserving its photo rotation, smart selection, panning, frames, blurred backgrounds, Spotify, email, automatic activation and remote controls. Use the existing Immich server on the Raspberry Pi 5. No new service, library-wide conversion, direct NAS access, separate video library, video editor or new paid infrastructure. Keep development to one numbered build if the investigation permits.

### Functional requirements (proposed)

| ID | Requirement | Default / behavior |
|---|---|---|
| VID-001 | Include or exclude videos | Off on upgrade and clean installation. Enable explicitly. Off keeps the photo pipeline active and cancels pending/active video when settings take effect. |
| VID-002 | Maximum clip duration | 15 s; choices 5, 10, 15, 20, 30, 60 s. Measure actual rendered playback time, not buffering or pause time. End at cap or natural end. |
| VID-003 | Frequency | One opportunity after 10 automatically displayed photos. Choices 5, 10, 20, 50. Count each photo once through the existing visibility callback. A dual display counts two. Attempt after the display finishes. Reset at the opportunity even if no clip is available. Manual advances and replays, bundled fallbacks, preloads and failed loads contribute zero. |
| VID-004 | Short videos | Play once to natural end; no looping or padding. |
| VID-005 | Segment start | Beginning by default. Random start is in the inclusive range zero to max(0, duration minus cap) once duration and seekability are confirmed. If seek fails before the first frame, retry once from zero within the same preparation deadline. Save the segment start that actually rendered. |
| VID-006 | Video soundtrack | Default muted before prepare. Disable the audio track and automatic audio-focus handling. Leave TV volume and Spotify commands untouched. |
| VID-007 | Background music | Spotify continues in default mode. Optional soundtrack remains muted until a pause is confirmed for the app-owned account, TV device and playlist. Suppress Spotify auto-recovery for this owned pause. Resume only that still-enabled, unchanged session when the clip exits. Keep the first native slice muted pending owner review and coexistence evidence. |
| VID-008 | Smart rotation | Give video a separate shuffle bag, failed-ID suppression and optional event diversity only with validated metadata. Exclude Live Photo companion tracks from standalone video selection. Keep photo selection and quality logic independent. |
| VID-009 | Frame and layout | One fitted video with one still background. Honor frame geometry, display rotation and pixel aspect ratio. Preserve the complete framed image within the safe viewport. |
| VID-010 | Failure recovery | Allow five seconds to first frame from clip handoff, including retries. Until first frame, keep the current photo visible. While expected to play, skip after five seconds without verified progress. Explicit pause suspends stall detection. Suppress a failed asset for the session or a defined cooldown and count one opportunity. |
| VID-011 | History | Preserve the existing current entry plus up to 20 previous displays and existing memory trimming. Store the video ID, actual segment start and cap without buffering a video snapshot. Revisit the same segment and leave rotation state untouched. |
| VID-012 | Panning | Reuse existing PhotoMotion when Match photo motion is selected and texture-backed animation is available. Transform the framed video as one unit using verified playing time. |
| VID-013 | Zoom | Inherit the gentle expand/shrink behavior from PhotoMotion. Clamp transforms to preserve the fitted frame within the safe area. The recovered UI has no independent pan/zoom speed control. |
| VID-014 | Frame | Move and scale video and its frame as one composed unit; maintain frame geometry. |
| VID-015 | Blurred background | Reuse an available still thumbnail/poster. Fall back to a neutral or current still background if unavailable. Use a single decoder. |
| VID-016 | Motion control | Keep Match photo motion and Stationary frame. Reuse the existing motion style and constrain travel to available playing time. Add no independent speed or zoom controls. |
| VID-017 | Pause/resume | OK pauses the player, clip clock and motion together. Resume at the same position. Preserve overlay precedence and leave Spotify state alone for muted video. |
| VID-018 | Motion fallback | Use a transformable texture-backed surface for animation when suitable. Use stationary framed playback on a SurfaceView if animation is unavailable or too slow. Confirm single-player release or surface switching and record the reason. |
| VID-019 | Source | Default to current Album, All photos or People scope. Separate album requires an explicit choice. Explicit All includes only accessible timeline videos. Apply permission, archive, hidden, trash, offline and Live Photo companion exclusions. Until verified, People video eligibility is unavailable and photos continue. |
| VID-020 | Format compatibility | Verify H.264 MP4 and a representative iPhone MOV on a compatible original or pre-existing encoded stream. Record source variant or unknown, codec, orientation, resolution and chosen surface. Evaluate 4K/HEVC/HDR separately and report fallback or skip for unsupported media. |
| VID-021 | TV settings | Append Video playback after Background Music to keep existing indices and deep links stable. Use the existing shell with a master checkbox, native single-choice dialogs, save-on-selection and the header Start ScreenSaver flow. Disable dependent controls while off. Keep simulated preview in the HTML. |
| VID-022 | Persistence | Use independently validated video keys. Invalid or missing enable value defaults off. Keep selected video album independent of photo albums. Preserve all existing settings. |
| VID-023 | Navigation and overlay | OK pauses/resumes. Left/Right keep history/advance behavior. Up opens item information and Down opens music when available. Video details can show date, location, duration and clip position, where present. Keep photo email restricted to photos. Play full video is deferred. |
| VID-024 | Playback lifecycle | Use one player, bounded buffering, cancellable requests and a generation ID on asynchronous callbacks. Release the player and surface on all dream stop paths. Keep existing photo prefetch and cache ownership independent. |
| VID-025 | Diagnostics | Provide availability or an eligible count, scope, attempts, plays, skips and sanitized reason codes. Exclude raw exceptions, URLs, file names, asset IDs and credentials. |
| VID-026 | Network and Pi load | Use the Immich 3.4.2 authenticated progressive playback route, which supports byte ranges and selects an existing encoded file or the original. Verify actual 206 and seek with a permission-scoped asset. Do not enter the separate on-demand streaming/transcoding route. Keep x-api-key in a same-origin request header. |
| VID-027 | Empty or unavailable source | Continue photos when video scope is empty, offline, denied or unavailable. Reuse prior complete video inventory only for its matching scope and account identity. Refresh independently with a bound and never substitute all videos. |
| VID-028 | Existing behavior | Photo-only mode and existing dual-photo, frame, blur, transitions, smart rotation, remote controls, email, Spotify account/playlist/renewal, volume startup, and automatic exit/start remain unchanged. No changes to existing photo files. |

### Acceptance criteria
| Test | Expected result |
|---|---|
| A01 | In-place upgrade preserves existing photo, Spotify, email, source and volume settings; correct build version. |
| A02 | Video settings visible and controllable by TV remote; focus and selection clear; save/restart restores values. |
| A03 | Disabled means photos only; enabled frequency matches actual photo count, including dual-photo threshold; manual history does not add counts. |
| A04 | Valid MP4 and representative iPhone MOV play without owner conversion; verify whether native or encoded source used. |
| A05 | 2-minute clip stops after chosen 15 s of actual playback; 6 s clip ends naturally; no forced looping. |
| A06 | Random start valid and repeat history restores identical segment; nonseekable fallback begins normally. |
| A07 | Landscape and portrait clip preserve orientation/aspect, frame and blur; gentle panning/zoom verified visually with no material dropped frames, tearing or cropping. Stationary fallback verified. |
| A08 | OK pauses video, motion and clock; resume continues; Left/Right and overlays work; skip cancels outstanding player callbacks. |
| A09 | Muted video leaves Spotify and TV volume unchanged; optional video audio resumes only appropriate music session and fails safely if Spotify unavailable. |
| A10 | Current scope, separate album and explicit all-videos work; empty People source shows diagnostic and continues photos, never expands scope automatically. |
| A11 | Missing/unsupported/stalled video skipped within bounded recovery; network outage does not hang slideshow. |
| A12 | Auto idle startup and normal exit continue; player released; no unexpected music/volume changes. |
| A13 | Representative 4K/HEVC/HDR playback or documented compatible fallback/skip; no new on-demand Pi transcoding. |
| A14 | At least 30 minutes mixed playback on actual TV; stable resource use, smooth photos, no repeating failure loop. Verify Pi service remains responsive. |
| A15 | Relevant existing automated regressions pass and physical photo-only behavior, transitions, smart rotation, email and Spotify controls remain acceptable. |

### Implementation order within BUILD_001

1. Verify baseline Android regressions on the isolated branch once the 2 GiB available RAM prerequisite is met.
2. Validate video discovery and a small authenticated byte range with a permitted test asset. Keep video discovery and inventory independent of photo inventory and smart rotation.
3. Integrate the muted, opt-in slice with playback-time accounting and typed display history. Keep the existing photo visible until a first video frame.
4. Add motion and stationary fallback against the same player lifecycle. Enable optional audio only after owner review of session ownership and confirmed muted coexistence.
5. Run focused tests and the applicable regression. Compile an identified APK and limit any emulator smoke test to two or three minutes. Use a separately authorized Bravia session for physical acceptance.

### Review decisions

- R1 proposed enabling videos by default for this owner. R2 opts in to retain existing photo behavior on upgrade.
- Current plus twenty previous displays follows the recovered implementation.
- Video can inherit PhotoMotion or remain stationary. No separate pan, zoom or speed controls are proposed.
- The HTML models all options with mock data. Native optional soundtrack activation is pending Spotify ownership and coexistence tests.
- Live People eligibility, authenticated ranges, representative MOV and HDR decoding on Bravia, and real Spotify coexistence remain pending.

### Public references

- [Immich 3.4.2 authenticated playback route](https://github.com/immich-app/immich/blob/v3.4.2/server/src/controllers/asset-media.controller.ts#L852-L880)
- [Immich 3.4.2 encoded-or-original selection](https://github.com/immich-app/immich/blob/v3.4.2/server/src/services/asset-media.service.ts#L1402-L1424)
- [Media3 container and codec guidance](https://developer.android.com/media/media3/exoplayer/supported-formats)
- [Media3 surface guidance](https://developer.android.com/media/media3/ui/surface)
- [Spotify pause playback](https://developer.spotify.com/documentation/web-api/reference/pause-a-users-playback)
