# R6-R12 (53): simplified startup volume and playback reliability

Owner-approved consolidated requirements: the 2026-12-20 pasted R6-R12 request. Baseline is the exact installed R6-R11 correction-2 source, version 52. This build is versionCode 53, versionName `2.10.2-r6-r12`.

## Required behavior

1. Startup volume is a bounded, best-effort reduction to the configured maximum. It never raises volume. Downward HDMI-CEC feedback, including a larger decrease than requested, is accepted. Mute, deadline, no-progress, ownership, lifecycle, and guarded exit restoration remain.
2. A transient overlay displays the speaker icon, approved text, target on the left, current on the right, a left arrow, and a range-correct progress bar. Actual feedback updates it. It closes on every terminal result and is absent when no reduction is needed.
3. Photos begin immediately. Video selection, preparation, and playback do not depend on volume outcome. Spotify begins after the bounded volume attempt regardless of success, with configuration and lifecycle safeguards unchanged. A failed volume attempt remains an acceptance failure, even if playback proceeds.
4. The physical acceptance tool requires three consecutive natural five-minute idle startups. Each must verify volume behavior, Spotify, photo, first video within 60 seconds, overlay, and diagnostic history. It saves an immediate failure report. `-StartupOnly` exits after three passes; extended monitoring begins only after those passes.
5. Existing R6-R11 rotation, history, diagnostics, settings, video audio, cache, Spotify account, and Pi behavior remain compatible.

## Verification boundary

Host tests and APK packaging establish development evidence. Sony Bravia HDMI-CEC, overlay readability, audible Spotify, actual video, natural startup timing, guarded restoration, and two-hour stability require a separately authorized physical run. Do not install or change TV/Pi data during candidate preparation.
