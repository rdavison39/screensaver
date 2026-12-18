# Approved R6-R2 requirements — VID-129–142
All approved by owner in this conversation, consolidated R6-R2 scope approved Dec 13, 2026. Retain prior requirements VID-001–128 (as amended by VPN-001–009), and accepted R6-R1 behavior. These are implementation and acceptance requirements, not evidence of implementation.

| ID | Requirement |
|---|---|
| VID-129 | Make the live workflow diagram the primary health interface. |
| VID-130 | Expand the diagram to cover all major functional components, using verified actual topology. |
| VID-131 | Colour-code components and connections based on measured health; pair color with readable text/icons. |
| VID-132 | Allow remote-control selection of individual components. |
| VID-133 | Display component details inline, not popups or a separate unrelated screen. |
| VID-134 | Group supporting technical services beneath their relevant parent components. |
| VID-135 | Explain downstream impact of confirmed failures, reasons and practical actions. |
| VID-136 | Display last refresh time and individual check results; distinguish last check, last success and stale values. |
| VID-137 | Obtain meaningful live statuses wherever practical without unnecessary monitoring infrastructure. |
| VID-138 | Make every component box individually selectable using D-pad; focus visible, OK selects. |
| VID-139 | Provide scrollable component-specific configuration and diagnostic details. |
| VID-140 | Keep main diagram uncluttered, show detail only when selected. |
| VID-141 | Preserve diagram position, selection and remote focus while navigating and refreshing; Back restores map focus. |
| VID-142 | Display actual measured/configured information, never simulated values or assumed healthy statuses. |

## Component details (when available and relevant)
Sony: model, Android/app version, configured/observed network address. VPN: configured route, local/remote addresses, actual route verification, no assertion of independently verified provider identity. Pi: LAN address, model/OS, bounded measured CPU/RAM/temperature/uptime/disk; supporting Docker and Nginx where relevant. Immich: actual server/connection, selected collection, independent TV and prep access checks, actual observed server/database/Redis/ML status if safely measurable. Video Prep: endpoint, service version, runtime/readiness, existing safe cache observations where available. Spotify: active account label, selected playlist, playback device, authorization/renewal where available, control and connectivity results; do not list unused accounts as active or expose tokens. Storage: actual device/share, mount type and location, configured media location, measured capacity/free where feasible, mount identity and separately scoped readability. No secrets, personal media names, raw credentials, or unnecessary private identifiers in reports; keep local diagnostic configuration private. Unavailable measurements must be explicitly labeled, with reason; not monitored is distinct from attempted-but-unknown, stale or confirmed failed. No speculative health derived from unrelated checks. Optional observations must not dominate main view.

## Defect-specific behavior
DEF-013: playback/skip success must not be contradicted by blanket Spotify unavailable message. Investigate actual source of status; model auth, reachability, playback/device/control independently. Handle stale results, timeout, 401/403, 429, no active device and partial capability failures appropriately; don't hide real failures or use success of one endpoint as proof of all. Reuse working playback/control and avoid unnecessary requests.
DEF-014–016: use real observations, explanatory reason/impact/action and timestamp, aggregate only based on actual dependencies; collapse technical detail under relevant component. Investigate collector snapshot generation, ingestion, schema/filtering, timestamps, permissions, service observation and status mapping before adding anything. Existing least-privilege collector may use narrowly scoped fixed allowlisted read-only observations; no Docker socket mounted into HTTP container, unrestricted root shell, arbitrary host commands, broad API or extra daemon. If safe observation not practical, report Not monitored with reason, not a fake green or meaningless blank.
DEF-017: current collector returns mismatch for first matching mount path; automount can precede actual CIFS. Evaluate effective mount identity and type across entries; test reordered/autofs+CIFS, actual wrong source, missing mount, unavailable data, escaped paths and multiple candidates. Do not pass stale/wrong mount because a historical match exists. Keep mount identity and read access separate, prove sentinel access only in actual observation context; missing sentinel is not proof of storage failure. No NAS writes, remounts or broad scans.

## Visual contract
`design/VID-129-142/System_Health_Interactive.html` and `VISUAL_CONTRACT.md`, revision 1, approved reconstruction. Use map-left/details-right landscape layout, native D-pad and scroll, status-labeled nodes/edges, retain existing dark settings styling and offline guide. Prototype-only simulation controls and values must never enter production. Correct illustrative topology to actual links (especially Spotify). No app-generated modal/dialog; inline details, loading/error states and actionable explanations. See exact contract and earlier visual references. Any material deviation requires owner approval; routine native adaptation is within scope.
