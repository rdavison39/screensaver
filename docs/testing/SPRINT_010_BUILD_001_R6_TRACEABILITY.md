# Sprint 010 R6 implementation and verification

The R5 recovery archive and the local working baseline were verified before source edits. The build receipt records the actual Android test outcome and APK identity. Physical results and local visual observations are tracked separately in the acceptance and visual records.

| Requirement | Implementation evidence | Verification and open acceptance |
|---|---|---|
| VID-091 | Video Settings accepts a custom integer from 1 to 100. Photo cadence counts both images in a dual display. | Android cadence policy regression. Validate inline input and TV entry in A02. |
| VID-092 | Existing 1, 2, 5, 10, 20, 50 presets and default 10 remain. Selection stores whether the custom control was selected. | Android policy regression. Review selection appearance in A02. |
| VID-093 | Existing preference value is read as-is, with a separate custom selection flag. Historical photo revisits retain existing counting rules. | Android cadence regression. Check in-place upgrade and restart in A02/A03. |
| VID-094 | Continuous playback and the acceptance suite enter a video-only scheduling path. | Android video policy regression. Compare modes and source selection on TV in A02/A07. |
| VID-095 | Removed the security acknowledgement UI and its trust effect. | Source inspection. Confirm native setup screen in A03. |
| VID-096 | Platform HTTPS trust or Android-identified WireGuard ownership, routes, DNS, and bound sockets. | Android URL policy coverage. Android 10 production HTTPS and live secure tests in A04. |
| VID-097 | HTTPS requires valid trust. HTTP is blocked without an identified WireGuard owner and a routed connected socket. Authenticated requests reject redirects. | Source review and endpoint policy tests. Runtime certificate, routing, DNS, and leakage cases in A04. |
| VID-098 | Preparation requests re-evaluate transport. Retry and warm operations stay bounded and media fallback stays independent. | Android video fallback policy. Disconnect/reconnect on TV in A11. |
| VID-099 | Inline combined editor and debug-only private ADB stdin import. | Source review. D-pad and streamed import on an approved device in A03. |
| VID-100 | Explicit Save and Cancel. Test the new endpoint/key pair before atomically replacing the saved profile. | Android config policy. Upgrade, invalid replacement, cancel, and rollback on TV in A03. |
| VID-101 | Test Connection uses authenticated status and a compatible authenticated R5 health check. No conversion is queued. | Host authenticated HTTP contract. Verify TV action and live R5 compatibility in A03. |
| VID-102 | Inline missing configuration, rejected key, unverified route, timeout, and service status. Both test modes remain discoverable. | Source inspection and server auth tests. Confirm reasons and focus on TV in A03/A05. |
| VID-103 | Single bounded lookahead while video is playing. Mixed mode also uses its photo lookahead. | Existing Android policy coverage. Cold/warmed timing and cancellation behavior in A05. |
| VID-104 | Hold a composed frame or safe backdrop while replacing the incoming photo. | Source/transition review. Review normal, skipped, failed, and exited paths in A06. |
| VID-105 | Next photo bitmap and video first frame gate removal of the retained cover. | Source/transition review. Test delayed loading in A06. |
| VID-106 | Pause and capture the rendered frame by texture snapshot or PixelCopy. Use the selected backdrop when capture is unavailable or immediate stationary navigation is needed. | Source/transition review. Verify real captured-frame quality and fallback in A06. |
| VID-107 | Compose the handoff with the prepared background, picture rim, and retained foreground. | Bravia blur, frame, motion, and continuity in A06/A12. |
| VID-108 | Start photo-to-video reveal only after the first rendered frame callback. | Source/transition review. Device timing in A06. |
| VID-109 | Keep the outgoing video cover until the next photograph is ready. | Source/transition review. Device timing in A06. |
| VID-110 | Release the outgoing decoder after capture, then reveal the ready incoming video. | Source/transition review. Bravia consecutive video with texture and stationary fallback in A06. |
| VID-111 | Reuse the selected photo transition duration and its outgoing slide, push, center-expand or zoom-fade movement. The incoming SurfaceView stays composed beneath the retained cover. | Source inspection. Compare each affected style on TV in A06. |
| VID-112 | Fade the frame and backdrop with the captured foreground in one retained composition. | Source inspection. TV blur/frame behavior in A06. |
| VID-113 | Transition retains a safe visual while waiting and resets callback ownership on clearing or replacement. | Existing Android fallback regressions. Frame-by-frame timeout, replay, pause, skip and exit in A06/A11. |
| VID-114 | Clock starts after reveal. Preserve existing segment policy and muted video without changing Spotify preference behavior. | Android video policy and 15 host conversion fixtures. Timing, mute, history, and Spotify on TV in A07/A12. |
| VID-115 | Native System Overview and Help & Visual Guide categories. | Native focus and readback in A10. |
| VID-116 | Offline guide chapters on architecture, flows, startup, recovery, troubleshooting, and inventory. | Approved guide references inspected. Native layout, scrolling, and offline navigation in A10. |
| VID-117 | Diagram tracks TV-to-Immich, TV-to-preparation transport, upstream, mount, and an independent Spotify HTTPS probe. Spotify reuses a current in-memory token when one is available and leaves playback untouched. Unavailable evidence displays as unknown. | Android status mapping and host collector tests. Live independent links in A08. [Spotify playback state reference](https://developer.spotify.com/documentation/web-api/reference/get-information-about-the-users-current-playback) |
| VID-118 | App and WireGuard device inventory, configured endpoints, prep service version and optional host observations. Optional services require available local evidence. | Host metadata tests. Validate actual inventory completeness on the intended deployment in A08. |
| VID-119 | User-triggered, bounded, cancellable health refresh with independently updated results. | Source inspection. Loading, cancellation and timeout UI in A08/A10. |
| VID-120 | Expandable details and inline status actions with native focus. | Native D-pad, expansion and focus preservation in A10. |
| VID-121 | Optional read-only host collector exposes uptime, temperature, CPU, RAM, and disk from selected system sources. | Host collector tests. Isolated Linux/ARM64 evidence in A09/A13. |
| VID-122 | Compare configured mount identity and open a selected relative media sentinel read-only. Track mount and file status independently. | Synthetic mount and path tests. Validate the real storage context in A08/A09. |
| VID-123 | UI tracks each link separately. Failure reaching the prep host leaves downstream components unknown unless measured. | Android health mapping and host partial evidence tests. Confirm independent behavior in A08. |
| VID-124 | Separate last check and last success, stale labeling, safe diagnostic summary. | Android health freshness tests and host stale snapshot tests. Confirm update UI in A08/A10. |
| VID-125 | Dark TV layouts, status text and graphics, focusable actions, native scrolling. | Reference inspection. Native 4K remote visual acceptance in A10. |
| VID-126 | Mask key input. Authenticated health has allowlisted data and bounded read access. Preserve existing private recovery outside shared handback. | Host auth, injection and secret exclusion tests. Real service/log review in A03/A09. |
| VID-127 | Distinct healthy, degraded, offline, unknown, unconfigured and stale states. | Android and host policy tests. Equivalent native visual states in A10. |
| VID-128 | Runtime endpoints and optional read-only collector configuration. No site-specific production topology embedded in the added guide or dashboard. | Host optional collector tests. Confirm configured Oakville topology and separate Florida check in A08/A11. |
