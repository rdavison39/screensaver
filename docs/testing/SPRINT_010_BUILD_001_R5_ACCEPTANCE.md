# Sprint 010 BUILD_001_R5 acceptance and traceability

Version 2.10.0-dev1-r5 (40). This record accompanies the [approved requirements](../requirements/SPRINT_010_BUILD_001_R5.md) and [video preparation service plan](../../VideoPrep/README.md).

| ID | Candidate evidence and pending acceptance |
| --- | --- |
| VID-060 | Local original probe retains compatible H.264 progressive MP4. Remote range fixture and generated paths tested. Verify actual Immich and Sony compatibility independently. |
| VID-061 | FFmpeg muted H.264 MP4 validation covers size, square pixels, profile geometry, 30 fps and faststart output. Real Pi throughput pending. |
| VID-062 | Host policy tests cover intelligent selection, edge avoidance, exhaustion, short videos, migration and replay. Verify persisted scope history and saved segment playback on Android. |
| VID-063 | Pixel time-marker assertions cover beginning, middle and near-end synthetic MTS. Owner's actual Immich range-seek timing remains pending. |
| VID-064 | Pixel markers verify rotation normalization and a genuine portrait fixture. Physical TV orientation remains pending. |
| VID-065 | Android prepares one upcoming clip with up to three photos of lookahead, opens its player near the boundary and confines retries to the existing player and service deadlines. Physical cadence pending. |
| VID-066 | Host tests cover release, expiry, stale startup spool, cancellation and timeout. Verify device file release on native playback and exit. |
| VID-067 | Byte and slot bounds, one FFmpeg worker, bounded input relay, and length-verified client transfer. Host tests cover limits, concurrency and Range. |
| VID-068 | Two FFmpeg threads and lower priority where supported. Measure Pi load, storage, temperature and responsiveness. |
| VID-069 | Automatic preparation leaves photos scheduled and suppresses intrusive status. Verify mixed playback and network recovery. |
| VID-070 | Video uses the existing static Gaussian-style backdrop pipeline. Verify full visible surroundings on both surfaces. |
| VID-071 | Server derives the still from the selected normalized or verified direct segment. Host cases check generation; confirm visual match on TV. |
| VID-072 | Existing frame and blur implementation reused. Verify shared styling under existing configuration. |
| VID-073 | Existing decoded geometry and whole-frame motion tests retained. Verify fit and complete framed motion on both surfaces. |
| VID-074 | Safe stage/reason/reference, media interval, server and transfer timing, renderer and outcome diagnostics. Verify export on actual TV. |
| VID-075 | Continuous and finite suite modes use native dream playback without interleaved photos. Test on Bravia. |
| VID-076 | Immutable generic originals, 15 manifest entries and deterministic source positions. Host conversion uses the same service processing path. |
| VID-077 | Fixture overlay shows safe format, rotation, segment, marker expectation and measured stage. Verify TV layout and usability. |
| VID-078 | Case record separately tracks reported readiness/first frame, outcome and marked owner visual result. Owner visual results remain pending until entered. |
| VID-079 | Test the suite once stationary and once animated. SurfaceView or stationary fallback cannot satisfy animated acceptance. |
| VID-080 | Two Settings test actions and preserved information-overlay `Play next video`. Verify directions, replay, OK and Back on the remote. |
| VID-081 | Configurable endpoint for trusted local HTTPS or encrypted VPN. Actual remote/VPN operation pending. |
| VID-082 | No production host or path baked into the service. Configured origin paths and opaque case IDs exercised locally. |
| VID-083 | Standalone Dockerfile and Compose, with portable base images. Container build/runtime, amd64 and arm64 target checks remain pending if the build report records Docker unavailable. |
| VID-084 | Verified pinned Immich API contract, bounded original/mock Range permission and seek. Live Immich 3.4.2 range performance remains pending separately. |
| VID-085 | Generic fixture originals and hash manifest archived. Server deployment uses its own app data. |
| VID-086 | Different recoverable outcomes, scopes preserved and bounded work. Exercise disconnect/reconnect with normal service and cached photos. |
| VID-087 | Test downloads check full payload and authenticated Range. Confirm full app download before first frame and direct remote buffering. |
| VID-088 | Supported MP4 guarded playback survives service unavailability. Verify photos continue for incompatible sources and video-only status remains actionable. |
| VID-089 | Per-install token, same credential ownership, canonical IDs, fixed origin, redirect rejection and explicit encrypted transport configuration. Verify actual port/access restrictions before deployment. |
| VID-090 | Independent Compose install/rollback and signed Android in-place plan. Physical rollback and upgrade remain pending. |

## Independent owner investigations

1. Native TV player reference reel for V01–V07. Record actual upright playback and smoothness by case. This is separate from the R5 app and service.
2. Live Immich 3.4.2 authenticated Range/seek performance for actual MTS and rotated MP4. Record response codes, bytes, timings and any conversion benchmark. Local mock tests provide no live measurements.

## Physical release checkpoints

- Verify the private service bind, health, fixture manifest, APK version 40, signer, settings and exact R4 rollback evidence.
- Run the deterministic Android suite stationary and animated. For each case capture visible result, pixel orientation, time-marker color, fit, background, motion and mute. For V12 expect a minimum-duration skip and for V14 an unsupported-container outcome. V07 and V13 exercise slow motion. The native owner reel remains a separate result.
- Confirm real horizontal, vertical and diagonal pan, zoom in/out and combined motion with the framed video. Verify status and owner visual marks separately. Verify Selected source and People mode for continuous playback, skip, replay, pause, information overlay and Back.
- Observe at least 30 minutes of mixed playback. Check cadence, companions, history, photo-only mode, settings, Smart Rotation, Spotify, email, volume, idle startup and exit. Record memory, processing time, disk, Pi responsiveness and temporary-file release.
- Exercise server unavailable, reconnection, unsupported and malformed media, direct compatibility and optional WireGuard access. Keep DEF-004, DEF-005 and DEF-006 open until relevant device evidence supports closure.
