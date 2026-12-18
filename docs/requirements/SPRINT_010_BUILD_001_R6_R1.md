# SPRINT_010_BUILD_001_R6-R1 — approved transport correction
Owner authorized December 13, 2026. Governing Development Rules V5.6. Baseline R6 2.10.0-dev1-r6 (41), target 2.10.0-dev1-r6-r1 (42), subject to local identity check. R5 remains the production rollback baseline. No deployment or Git publication authorized.

## Requirement/defect addendum (supersedes only the R6 identity gate)
DEF-012: R6 regression — Android 10 cannot satisfy independent VPN-owner check, so the existing R5 HTTP-over-WireGuard preparation endpoint is refused. No observed failure of the existing R5 VPN. Correction: trust the owner's configured VPN; never claim independent provider authentication. Keep all remaining VID-001–128 requirements and outstanding acceptance, including DEF-010/011 (prior-photo flash and video fades).

| ID | R6-R1 correction / evidence required |
|---|---|
| VPN-001 | Android 10+ HTTP via the app's OS-reported active VPN. Older Android still requires HTTPS; standard TLS unchanged. |
| VPN-002 | Destination must match the selected VPN interface's most-specific usable route. Reject missing/ambiguous routes and exposed exclusion routes (API 33+). |
| VPN-003 | Preserve network-specific socket factory and DNS; check the actual remote and local addresses, current route and selected VPN again before sending headers. |
| VPN-004 | No direct/underlay, proxy, redirect, pooled cross-network or retry fallback for prep requests. Retain HTTPS certificate/hostname checks. |
| VPN-005 | Missing/changed VPN or route fails closed; do not send prep or Immich access credentials over an unverified HTTP route. |
| VPN-006 | Existing bounded subsequent request/recovery logic reselects the active VPN after reconnect; verify live. |
| VPN-007 | In Settings/guide/health, say configured VPN route, not independent WireGuard provider verification. Installed WireGuard version remains informational. |
| VPN-008 | Preserve independent photo and Spotify paths and existing video transition/prefetch code. Verify physical playback. |
| VPN-009 | Retain existing Pi loopback/VPN-only service and verify existing BindToDevice restriction at pre-deployment; no Pi changes in this build. |

VID-095 (no manual checkbox), VID-097 (no insecure fallback), VID-098 (automatic recovery) retained. VID-096 and related VID-102/119/127 wording now use owner-trusted VPN plus route and socket verification rather than owner UID. Owner must keep the intended trusted VPN configured; a malicious/replaced VPN provider is outside this trust model. Do not equate VPN detection, package installation or a private IP with proof of encryption or provider identity. ADB inspection established current WireGuard configuration, not app runtime verification. No certificate, Cloudflare, Nginx, router, VPN profile, or server changes are required by the patch. Preserve existing service credentials, state and visual contracts.

## Verification and carry-forward
- Review patch affects seven Android source/test/build files. Local pure Kotlin helper smoke test: 10 assertions passed. Full Android build/tests, signing and actual APK identity pending until workstation script succeeds. Host/server R6 results retained because server source unchanged (10 tests, 15 fixture expectations); Docker isolated runtime remains pending. Reuse previous R6 evidence only within its scope.
- New tests cover inactive/non-VPN selection and absent, ambiguous or excluded routes. They do not prove platform routing. Actual Android 10 socket binding, local tunnel address, absence of credential leakage with VPN down/wrong route, reconnect and valid/invalid HTTPS remain R6-A04 physical/instrumented acceptance. Test only in an approved window with synthetic credentials for negative cases; do not disable always-on or change production routes during development. Stop if the TV cannot bind the VPN socket; do not relax routing/fail closed checks.
- DEF-010/011 video fade and previous-photo flash remain unaccepted on the TV; R6 transition implementation unchanged. Carry forward all outstanding R6 visual, Docker, Immich, Florida, 30-minute playback and recovery acceptance. Verify changed inline copy and health row at the equivalent screen states; physical owner visual acceptance pending.
- Existing R6 source recovery and R5 rollback must stay intact. Preserve changed R6 preimages and all approved visual references; this patch does not replace or remove them. Retain exact changed file hashes, candidate APK/signing evidence, full regression outputs and source delta. Local private R5 server rollback capture and isolated R6 runtime validation remain separate pre-deployment gates.
