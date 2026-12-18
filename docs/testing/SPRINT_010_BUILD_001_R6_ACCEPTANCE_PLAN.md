# R6 verification plan
One consolidated candidate, not a production release. Codex performs automated tests and safe local/isolated integration; owner TV acceptance follows authorized install. Reuse valid R5 evidence, do not repeat just because conversation changes. Any Pi test service must be isolated (different project/port/data, no production credentials, no stop/restart of live service) and separately authorized if changes required. Do not simulate failure by taking down production NAS/Immich/WireGuard/Pi; use mocks/test injection, or owner-approved TV-only temporary VPN disconnect with secure recovery.

| Test | Coverage / pass criteria |
|---|---|
| R6-A01 | Baseline verified; R5 source snapshot/rollback before edits; 139 existing Android tests retained, known skip explained, full regression passes + new cases. |
| R6-A02 | Custom cadence 1/7/10/100, presets, invalid input, persistence, dual count, history, video tests independent. |
| R6-A03 | Atomic endpoint+token migration, save/cancel, masked inputs, correct/incorrect key, missing config, endpoint change, reboot. No secrets in logs or exported artifacts. Suite discoverable when unavailable. |
| R6-A04 | HTTPS valid/invalid certificate, HTTP actual VPN route binding, no VPN/wrong route, DNS/redirect/retry/pool/reconnect, no credential leak; fail closed. Android 10 device-level evidence required. |
| R6-A05 | Prepare next during photos and video; bounded queue/worker/cache, cold/warm timings, cancellation, delayed next, errors; continuous gap reduced where possible, normal no black spinner. |
| R6-A06 | Photo→video→photo and consecutive video fade, stale frame never shown, first frame gating, final frame hold, frame/background/motion coordinated. Verify texture and stationary fallback, pause/resume/skip/Back/timeout, no multiple active decoders. Automated state/animation sequencing + physical video evidence. |
| R6-A07 | 15 fixtures stationary and animated, expected skips V12/V14, V07/V13 slow, orientation/marker/aspect/mute, 7s target, source positions and replay; per-case outcomes, stationary fallback not motion pass. |
| R6-A08 | Health authenticated contract; actual state vs configured, last check vs last success, stale, partial failures, offline/unknown, invalid creds, unconfigured collector, resource bounds. Test independent TV→Immich, TV→prep, prep→Immich, storage mount and read access, container health, Nginx and Spotify. |
| R6-A09 | Host collector least privilege, fixed operations, no command injection/path traversal/SSRF, no Docker socket exposed, no secret response/log, failure/timeouts; no new public port. Test with safe synthetic state and isolated read-only actual host where authorized. |
| R6-A10 | Dashboard/guide actual matching screenshots healthy/degraded/offline/unknown, expanded, loading, disabled, focus, scroll and Back; guide offline, dynamic addresses, no simulator in production; compare visual reference. |
| R6-A11 | VPN unavailable at launch, during prep and playback; restore; photos/Spotify independent, direct compatible fallback only if safe; no credential leak; bounded retry. Restart TV and verify actual network service (R5 reboot interface already passed); Pi reboot verification deferred to authorized window, not mandatory reboot now. |
| R6-A12 | Normal mixed playback 30 min on Bravia, 5 or custom 7 cadence, real scoped library, Gaussian blur/frame/motion, Spotify and volume, photo-only, remote history/overlays, smart rotation, email, idle startup and exit. Record device/Pi memory/temp/storage, conversion latency and spool cleanup. |
| R6-A13 | Server full host tests and synthetic fixtures, permission-correct cold Docker build; ARM64 runtime on isolated Pi only if authorized, AMD64 if available. Independent rollback/upgrade compatibility, no Immich changes. If unavailable report blocker; don't claim passed. |
| R6-A14 | Candidate APK version/signature/hash; archived R5 rollback and service deployment receipt; implementation traceability for all 38 new requirements, cumulative defects, evidence, deviations, outstanding physical checks. |

Report actual counts, commands, failures/skips, evidence paths and unresolved owner gates. Final acceptance by owner only. Florida remote connectivity explicitly not verified; retain as separate location-specific acceptance.

## Development results

| Test | Status at handback |
|---|---|
| R6-A01 | Passed for local baseline, archive, and Android regression. R5 had 139 passes and one private-data skip. R6 has 147 passes and the same skip across 28 suites. |
| R6-A02 | Automated integer-boundary, default and individual photo counting checks passed. Persisted settings through an actual upgrade, remote entry, and both test modes remain for TV acceptance. |
| R6-A03 | Server auth checks passed and the review delta passed export scanning. Authorized device provisioning, invalid credential input, and upgrade/cancel behavior remain due. |
| R6-A04 | Host URL and VPN ownership policy tests passed. Actual trust, route and reconnect tests remain due. Trusted HTTPS is required on the Android 10 Sony. |
| R6-A05 | Prefetch path included in the candidate. Real cold/warm timings, visible wait and cleanup need device runs. |
| R6-A06 | Stale animation callbacks tested. Actual render capture, stationary fallback and physical frame sequence remain due. |
| R6-A07 | Fifteen synthetic FFmpeg fixture expectations passed on the host. The two playback surfaces, expected skips, markers, slow motion, segment clock, and each TV outcome remain due. |
| R6-A08 | Authenticated status, partial evidence, stale and unknown state mapping passed host tests. Live independent links, storage context, container health, Nginx, and Spotify remain due. |
| R6-A09 | Synthetic collector and read-only snapshot checks passed. Isolated Linux runtime and intended storage permissions remain due. |
| R6-A10 | Approved visual references inspected. See the handback visual comparison record for native emulator coverage and outstanding equivalent states. |
| R6-A11 | Live VPN interruption and restoration, restart and separate Florida path remain due. |
| R6-A12 | Thirty-minute physical mixed playback, resource measurements and extended usability checks remain due. |
| R6-A13 | Ten host service tests and all fifteen fixture expectations passed. Cold container, nonroot runtime, Linux/ARM64 and AMD64 acceptance remain due. |
| R6-A14 | Candidate identity, SHA-256, signer, R5 rollback APK and recovery verified. Review evidence archived. Capture live private Pi rollback configuration during the separately approved installation window. |
