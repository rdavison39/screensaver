# SPRINT_010 BUILD_001 R6 — consolidated scope
Approved by owner December 13, 2026 in ScreenSaver conversation: create R6, consolidate the proposed improvements, hand to Codex to implement and test. Preserve VID-001–090 except expressly superseded UI/transport behavior. Target candidate 2.10.0-dev1-r6 (41), subject to verification no version collision. One build, internal checkpoints only. Owner has not approved production R6 installation or Git publication.

| ID | Requirement | Acceptance |
|---|---|---|
| VID-091 | Custom video frequency, integer 1–100 individual photos. | 7 works; boundaries and invalid input handled inline; dual photo counts two. |
| VID-092 | Retain presets 1,2,5,10,20,50 and default 10. | Existing settings preserved, presets and custom value distinguishable. |
| VID-093 | Persist custom frequency across restart/upgrade. | Restore exact selected count; history revisits do not advance count. |
| VID-094 | Video test modes bypass photo cadence. | Both modes independent of frequency. |
| VID-095 | Remove HTTP-over-VPN checkbox. | No security acknowledgement toggle required. |
| VID-096 | Automatically verify secure transport. | HTTPS standard certificate/hostname validation; HTTP only via verified encrypted VPN path. |
| VID-097 | Prevent credential transmission over unsecured HTTP. | Fail closed; bind HTTP requests to verified VPN network and route, including DNS/connection/retries; reject redirects and unsafe fallback. |
| VID-098 | Recover preparation automatically after VPN reconnect. | Photos/music continue independently; retry bounded; no manual reconfiguration. |
| VID-099 | Combined endpoint/key provisioning workflow; easy TV input. | Inline setup plus supported private provisioning path; no typing 43 characters with remote required. |
| VID-100 | Warn before invalidating an existing access key. | Explicit save/cancel, endpoint/key pair atomically validated/committed; do not silently erase or send old token to new origin. |
| VID-101 | Test Connection action. | Distinguish authenticated response from mere reachability; no unnecessary conversion. |
| VID-102 | Explain missing configuration, authentication, routing, timeout and service failure separately. | Actionable inline status; suite remains discoverable and reason clear. |
| VID-103 | Prefetch next video during current playback, especially continuous mode. | Reduce observed 3–4 s visible wait, measure cold vs warmed; no requirement for impossible zero gap on slow source. |
| VID-104 | Eliminate previous-photo flash after video. | No stale-photo exposure during normal/skip/error/exit transitions. |
| VID-105 | Prepare next photograph before removing video layer. | Next image ready and committed before handoff. |
| VID-106 | Retain final video frame if next photograph not ready. | Hold actual last rendered frame or approved equivalent; never expose stale photo. |
| VID-107 | Smooth photo/video handoffs preserve frame, blur and animation. | Real TV visual pass. |
| VID-108 | Fade photo to video. | Same transition style as existing photos, gate on ready first frame. |
| VID-109 | Fade video to photo. | No abrupt layer removal. |
| VID-110 | Fade video to video. | Bounded single-decoder approach with retained frame if necessary; no hard cut; report any material limitation. |
| VID-111 | Inherit existing photo transition duration/style. | No extra transition setting. |
| VID-112 | Fade video, frame and blurred background as a composed unit. | No independent flash/flicker. |
| VID-113 | Prevent black screens, flicker and previous-photo flashes. | Include error, pause, skip, replay, timeout and surface fallback paths; do not disguise outage as successful playback. |
| VID-114 | Preserve playback duration, zoom/motion and uninterrupted Spotify. | Explicit timing definition, existing cap/slow motion/mute/history semantics; no regression. |
| VID-115 | System overview & health section in Settings. | Reachable via D-pad; native app, not external document. |
| VID-116 | Scrollable visual help guide. | Offline-readable architecture, photo/video flow, network/startup, failure/recovery, troubleshooting and inventory. |
| VID-117 | Dynamic diagram showing components and actual link health. | Separate TV→Immich, TV→VPN→prep, prep→Immich, Pi/Immich→storage, Spotify independent. |
| VID-118 | Installed component/service inventory with actual versions, addresses, ports. | Include TV app, WireGuard, Pi, relevant Docker services, NAS, proxy/Nginx and Spotify where available. Distinguish configured vs observed. |
| VID-119 | On-demand refresh and bounded health checks. | Loading, cancellation, partial results, timeout; no slideshow blocking or background polling burden. |
| VID-120 | Expandable component details, inline explanations and next actions. | Readable with remote; preserve focus and scroll; no application-generated modal. |
| VID-121 | Pi availability, uptime, temperature, CPU, RAM and disk. | Actual measured values and units; missing measurements unknown. |
| VID-122 | NAS mount and media readability. | Verify configured mount identity and readable media from appropriate access context; no writes or expensive scan. Distinguish mount absent, inaccessible, stale and unknown. |
| VID-123 | Identify failed links and impact on playback. | Do not infer NAS down merely from unreachable Pi; distinguish independent downstream availability. |
| VID-124 | Last successful check, timestamps and recent safe errors. | Stale results visibly labeled; failure never overwrites last success as new success. |
| VID-125 | TV remote-friendly readable 4K graphics. | D-pad focus, scrolling, Back, contrast, large text and clear text/icon status; no color-only meaning. |
| VID-126 | No credentials in guide, health response, logs or reports. | Redact API keys, access tokens, private keys, private asset IDs/paths; authorized inventory only. |
| VID-127 | Healthy, degraded, offline and unknown states. | Evidence per component and per link; add stale/not configured as appropriate. No false greens or fabricated values. |
| VID-128 | Discover/configure actual installation; no hardcoded Oakville topology. | Support changed endpoints, Florida TV, optional services and unavailable collector. |

## Implementation constraints and owner-approved direction
- Existing Pi runs portable VideoPrep container with a narrow systemd VPN-only listener. Extend authenticated read-only service capability; use smallest practical host-side collector if needed, fixed allowlisted observations with bounded timeouts. Never give TV/container Docker socket, privileged mode, SSH credentials, arbitrary command/path/URL execution, host root filesystem or broad DB access. Prefer existing read-only monitor where contract permits. Collector optional; independent install/rollback; no new public port. If prep service unreachable, host-only facts unknown/stale, not false offline. Health checks must not scan network or change config.
- Security: checkbox removal does NOT mean accepting HTTP by default. Prove the specific socket is on Android VPN network; ensure destination is within that network's routes and bind to its socket factory/network. Check route change, loss, DNS, IPv4/IPv6, connection pooling and redirects. No secrets sent until transport established; normal valid HTTPS supported. If VPN detection cannot be proven on Sony Android 10, fail closed and report blocker, retain safe HTTPS option. Do not silently downgrade or add global cleartext trust.
- Provisioning: use a narrow, explicitly owner-initiated local mechanism, e.g. authenticated/short-lived setup exchange or controlled ADB stdin-based import for dev builds. Avoid private key in CLI, clipboard/report, exported intent, shared storage, or permanent test config; preserve existing secret at rest protections. Never reset data. Treat endpoint/token update as one transaction. In-app help and diagnostics must remain usable offline.
- Preserve one active decoder, bounded spool/one conversion, existing media scope, opt-in, intelligent segment/short-video policy, original data and independent Spotify. No mass conversion, permanent new media, Immich transcoding, direct NAS/DB production media dependency, hard CPU quotas or changes to other apps. Avoid arbitrary new monitoring stack. R5 max source read 64 MiB, 40s deadline, 100 MB temporary output budget; preserve unless a measured issue warrants review.
- Apply current Development Rules V5.6: inline workflows not app-generated modal dialogs, use current TV design foundation; existing unrelated screens unchanged unless needed by approved requirement. Native OS dialogs allowed. No unrelated UI redesign.
