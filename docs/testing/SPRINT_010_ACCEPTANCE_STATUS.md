# Sprint 10 acceptance status

December 12, 2026. No native Sprint 10 APK was assembled. The checks below distinguish browser/reference behavior from Android and physical acceptance.

| ID | Evidence available now | Open acceptance work |
|---|---|---|
| A01 | Opt-in migration proposed. Sprint 9 baseline, APK and signer verified independently. | In-place upgrade, APK identity and migrated settings on Android. |
| A02 | Chrome passed D-pad-style arrows/Enter/Escape, visible focus, radio dialogs, enable/disable and browser persistence. | Native TV controls, focus, restart persistence and launcher flow. |
| A03 | Twelve host reference tests include dual-photo cadence and zero count for manual, duplicate, fallback, preload and error events. Browser photos-only mode passed. | End-to-end Android cadence and photo-only behavior. |
| A04 | Both synthetic H.264 MP4 and HEVC MOV decoded on Windows. | Accessed encoded/original variants and representative iPhone MOV on Bravia. |
| A05 | Browser passed elapsed cap and short clip ending. Host reference passed first-frame start, pause and buffering rules. | A real 2-minute and 6-second native clip. |
| A06 | Host reference verified inclusive random start boundaries and unknown/nonseekable starts. | Native seek failure retry and identical segment replay through shared history. |
| A07 | Rotated synthetic MOV has a 90° display matrix. Browser animation and stationary fallback passed. | Native aspect/orientation, frame, background blur, panning/zoom and stable output. |
| A08 | Browser pause/resume, skip and keyboard routing passed. Host reference ignored stale callbacks after skip/end. | Native pause, motion clock, overlays and history with real callbacks. |
| A09 | Source review identified Spotify recovery and volume ownership. Muted policy documented. | Real playback coexistence, unchanged TV volume and confirmed optional pause/resume. |
| A10 | Immich live version confirmed. Source rules reviewed. Browser and host reference covered explicit separate/all scope and empty/unknown fallback. | Authorized video discovery, visibility filters, People per server result and scoped inventory refresh. |
| A11 | Host reference verified 5-second first-frame and stall boundaries. | Native unsupported codec, network timeout and offline recovery. |
| A12 | DreamService stop paths and Spotify startup/cleanup reviewed. | Real auto activation, normal exit, verified release and unchanged music/volume. |
| A13 | Tagged Immich progressive handler selects an existing stored file. | Representative 4K/HEVC/HDR, chosen surface and actual service load with no on-demand transcode. |
| A14 | No mixed Android playback session took place. | At least 30 minutes on the Bravia with playback quality, memory and Pi responsiveness checks. |
| A15 | Historical Sprint 9 XML independently checked. 86 passed, one skipped, no failures/errors in 20 suites. Sprint 10 browser and stand-alone reference checks ran. | Fresh Android regressions and physical photo, smart rotation, email and Spotify checks. |

Android baseline invocation stopped with 1014 MiB available against the 2048 MiB safeguard. No Gradle invocation, Android instrumentation, emulator smoke test or deployment occurred. The 12 host reference tests do not exercise Android.
