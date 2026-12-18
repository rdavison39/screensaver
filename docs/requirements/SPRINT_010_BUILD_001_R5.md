# R5 consolidated requirements and decision register
Owner agreed to architecture, requested Codex handoff, accepted simplification to two tests, preferred no hard CPU restriction, requested Gaussian blur. VID-060–090 consolidate earlier proposals. Treat parameter values as proposed implementation defaults to validate, not as individually signed-off requirements. Preserve VID-001–059 and previous unrelated accepted behavior; R5 overrides earlier prohibitions on on-demand conversion, redundant one-shot Settings test, and privacy rule only to permit local pseudonymous diagnostics (no exported raw IDs by default). No production authorization.

| ID | Requirement / implementation intent |
|---|---|
| VID-060 | Portable server performs on-demand conversion for incompatible or rotation-sensitive media; compatible sources may play directly. Reuse existing compatible Immich rendition if verified, not blindly. |
| VID-061 | Extract only required source segment; muted H.264 MP4, yuv420p square pixels, up to 1280 long/720 short edge, 30 fps, faststart, deinterlace as needed; bounded input acquisition; never permanently store full converted originals. |
| VID-062 | Add Intelligent rotation default for new setting; preserve existing explicit Beginning/Random choice where possible. For long videos choose valid varied interior spans, prefer unused/nonoverlapping portions, persist small bounded history per asset/account/scope; no content AI. Replay same selected segment, do not advance history on failed prep. Short videos begin at zero; existing short handling and minimum remain. Avoid first/last ~5% for long videos when feasible, allow all valid spans when history exhausted. Never select beyond duration; cap is wall time, speed determines source span. |
| VID-063 | For MTS/AVCHD use combined seek (coarse start about 5s before target, then accurate remaining offset); validate duration, frames, zero-based timestamps and known source start with fixtures. Bounded retry/fallback if invalid; don't blindly trust container duration or assume all files behave alike. |
| VID-064 | Normalize actual pixel orientation for rotation-sensitive sources; remove rotation metadata and verify upright pixel markers; preserve real portrait/landscape and aspect ratio. Avoid double rotation. |
| VID-065 | Prepare next clip while photos display. Proposed lookahead ~3 photos where cadence allows, one conversion at a time; prefetch early for test mode, do not make slide wait. Preserve existing first-frame gating; separate conversion readiness deadline from player preparation. |
| VID-066 | Delete generated clip/poster and input spool after release/cancel; clean stale files on restart, expiry and bounded eviction. Active files protected until release or safe lease expiry. Never touch originals. |
| VID-067 | Proposed 100 MB cap for temporary output clips/posters, at most 2 ready clips plus current within cap; bound source buffering separately and avoid whole long-file downloads; enforce budget on bytes, duration, requests and leases. |
| VID-068 | No hard CPU restriction; use current modest threads/low scheduling priority where feasible, one FFmpeg job, timeout, resource guardrails. |
| VID-069 | If clip not ready, keep photos moving, bounded retry/skip; no visible spinner during ordinary slideshow, no tight retry loop. |
| VID-070 | Default video background uses Gaussian blur consistent with photo settings, filling all unused screen space. |
| VID-071 | Static blurred still from selected segment (not unrelated thumbnail); prefer normalized selected frame, fallback neutral or existing poster on failure. No second active decoder/live blur. |
| VID-072 | Inherit existing photo frame/blur/appearance settings; preserve configuration. |
| VID-073 | Fit foreground video, no stretch/crop by default; motion and frame transform together; visible background fills surrounding screen. |
| VID-074 | Record diagnostic stage, opaque asset/case reference, chosen source segment, conversion and network timing, renderer, duration/speed, outcome, error type. Local debug opt-in may correlate known IDs; redact secrets, filenames, URLs and raw personal IDs from exported report by default. Separate parser/container vs actual decoder vs network/visibility failures. |
| VID-075 | Dedicated videos-only mode(s), bypass photo cadence. |
| VID-076 | Deterministic sequential acceptance suite with immutable originals, segment positions and expected outcomes; same production pipeline, including actual conversion. |
| VID-077 | Show case number, safe label, relevant format/rotation/segment, actual status; clear distinction automated vs human visual checks. |
| VID-078 | Record per-case readiness, visible/playback outcome and owner visual result; explicit skip/fail/not tested. |
| VID-079 | Test stationary and animated independently; stationary fallback is not motion pass; retain all prior pan/zoom/pause/Spotify acceptance. |
| VID-080 | Exactly two Settings test actions: Continuous video test (configured scope, random/intelligent selection, consecutive until Back) and Run video acceptance test suite (finite known suite). Remove redundant single random-video action; retain overlay Play next video. OK pause/resume, Right next, Left replay, Up info, Back exit to settings; do not alter saved slideshow settings. |
| VID-081 | Local and remote VPN usage supported without assumptions about subnet/TV location. |
| VID-082 | No hardcoded production IPs, NAS paths, Windows letters, or private home topology. Configurable server/Immich endpoints and credentials. |
| VID-083 | Independent portable Docker service, arm64/amd64, reproducible config; no dependency on existing Pi apps or Immich container shell/filesystem. |
| VID-084 | Supported Immich authenticated APIs, permissions preserved; no direct DB/host path dependency in production. Test original and/or documented progressive route against installed 3.4.2; validate range/seek. No unbounded full original download as default. |
| VID-085 | Self-contained server acceptance fixtures: generic synthetic originals and manifest, optionally separate owner-private originals in server data with explicit consent; not NAS-mounted test folder or Immich library import. Backup private fixtures separately; no personal media in Git. |
| VID-086 | Bounded recovery after VPN/server interruption; reconnect automatically, cached photos if available, no scope widening. |
| VID-087 | Generated clips transferred completely before playback; network timeouts and cache size bound. Direct compatible sources retain existing range playback, with remote prebuffer/fallback as needed. |
| VID-088 | Server unavailable -> compatible originals/photos, explain failures without blocking photos; test mode reports skips/failures and exits cleanly. |
| VID-089 | No new public internet ports; service restricted to intended LAN/VPN interface/access, authenticated API, secure credentials, no arbitrary URL/path input. Separate per-install service access configuration; TLS or encrypted VPN transport as applicable. |
| VID-090 | Independent install/remove/upgrade/rollback and restart; no Immich config or other Pi service changes. Portable runtime app data, no direct dependency on backup manager. |

## Decisions requiring verification
- Conversion selection logic may initially normalize all uncertain or rotated sources rather than trying speculative direct playback; known-compatible originals stay direct. Use observed compatibility rather than extension alone. Do not enable Immich transcoding.
- CPU/thread and output bitrate values are benchmark settings, not mandatory resource quotas; proposed 100 MB output budget and one concurrent conversion. Validate temp input/output accounting separately.
- Intelligent segment history should be lightweight; don't add enterprise infrastructure. Existing 7s photo-match, min 2s, slow mode floor .5x; preserve settings on upgrade. Long segment selection does not require generating an entire file.
- Static blur is the chosen initial design; visual approval pending. No live blur.
- Service endpoint/auth UI and exact deployment port/config are implementation proposals; document and validate before deployment. Use supported API contract and least privilege. No credentials in git, exported evidence or URL query strings.
- Standalone normalized test reel uses native player and cannot prove ScreenSaver renderer or on-demand service; separate API preflight tests access/performance, neither counts as physical R5 acceptance.
