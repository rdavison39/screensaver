# R6-R12 (53) acceptance and evidence

## Automated host checks

Run focused startup volume and video recovery tests, the PowerShell acceptance-script test, then the full host regression suite with one Gradle worker, parallel execution disabled, a 1536 MB heap and in-process Kotlin compilation. Preserve XML and console logs in the candidate package. Record passed, failed, skipped, and unexecuted counts explicitly.

## Physical qualification (procedure; executed outcome below)

Use `tools/diagnostics/Start-ScreenSaverPhysicalAcceptance.ps1` (tooling version **2.1-r6-r12**, with the AS-01/AS-02 acceptance-script corrections below) in a visible PowerShell window after verifying the candidate APK on the TV. The script sends HOME before each of three cycles, then waits for the configured five-minute inactivity timeout. No manual dream launch is used. Each startup must independently satisfy:

| Check | Acceptance evidence |
|---|---|
| Natural activation | ScreenSaverDiscovery startup log after at least 290 seconds of the 300-second idle interval |
| Volume | If starting above maximum, actual settled and sampled volume at or below maximum; if starting at or below, no upward adjustment |
| Spotify | Startup history, observed playing state, and Android media session playing |
| Photo | Recent counted photo presentation within 60 seconds |
| Video | Counted video history or rotation-presented log within 60 seconds |
| Overlay | Shown, updated, and dismissed for a reduction; absent without a reduction; screenshot when the brief display can be captured |
| Diagnostics | Startup history, volume outcome, presentation history and cumulative counters reconcile with observed events |

An unmet mandatory check produces an immediate diagnostic report and stops before extended monitoring. `-StartupOnly` saves a three-cycle PASS report and exits. The standard run begins 120 minutes of passive rotation/stability monitoring after the third pass. Sony viewing-distance overlay readability, audible Spotify, actual footage and recovery, guarded exit restoration, D-pad/thumbnail checks and Pi service behavior remain physical acceptance requirements; host tests do not establish them.

No production installation, history reset, Pi change, commit or push is part of candidate preparation.

## Acceptance-script tooling correction (2026-12-20)

The independent review ([`working_files/reviews/R6_R12_53_INDEPENDENT_REVIEW-20261220.md`](../../working_files/reviews/R6_R12_53_INDEPENDENT_REVIEW-20261220.md)) found two confirmed **acceptance-script-only** defects and gave the application candidate CONDITIONAL PASS. Both are corrected in the script (v2.1-r6-r12) and covered by `tools/diagnostics/Test-Start-ScreenSaverPhysicalAcceptance.ps1`:

- **AS-01** — Phase 4 System Health version validation and report label now check `2.10.2-r6-r12` (was the stale `2.10.2-r6-r11`).
- **AS-02** — Phase 3 captures a monitoring baseline (cumulative stats, video rotation state, device/host timestamp and sequence boundary) after the three-startup qualification and before monitoring; cumulative deltas, reconciliation and observed presentation events all cover the extended monitoring period only, excluding startup qualification events.

No Android source, APK, rebuild, re-sign, installation, Pi, history, commit or push is involved. See [`R6_R12_53_ACCEPTANCE_SCRIPT_CORRECTION.md`](R6_R12_53_ACCEPTANCE_SCRIPT_CORRECTION.md) and `working_files/reports/R6_R12_53_ACCEPTANCE_SCRIPT_CORRECTION_20261220/`. The reviewed candidate APK remained byte-for-byte unchanged (SHA-256 `6D60F10ECB5FC16E135B611F39EF634AE1D49BA450E732AC0A2F3A9A5EF12326`); at the time of that correction physical acceptance was still unexecuted.

## Final acceptance outcome — 2026-12-20/21

Executed results for this build (details, evidence paths and accepted limitations are in the
[R6-R12 release record](R6_R12_53_RELEASE.md)):

| Item | Result |
| --- | --- |
| Focused host tests | **79 passed** (7 suites) |
| Full host regression | **294 tests: 293 passed, 1 known skip**, 0 failures/errors |
| Independent application review | CONDITIONAL PASS (application); two acceptance-script-only defects AS-01/AS-02 |
| Acceptance-script corrections (v2.1-r6-r12) | Independently verified **PASS** |
| Production installation (in-place, Sony Bravia) | Verified: versionCode 53 / `2.10.2-r6-r12`, pulled APK byte-identical, 582/582 data files preserved |
| Natural automatic startup | **Observed** at 22:24:59 EST without manual launch; idle measured 550 s against the configured 300 s (cause unconfirmed) |
| Startup volume | Reduced 54 → 36 in 16 guarded steps against target 35; adjustment timed out (`ABORTED_TIMEOUT`); playback gate released |
| Overlay | Shown, updated from receiver feedback and dismissed; owner confirmed satisfactory |
| Playback | Playback continued as designed; two counted photo presentations recorded; owner confirmed satisfactory volume, overlay, Spotify, photo and video playback |
| Automated physical acceptance | **Stopped as FAIL** at qualification cycle 1: `STREAM_MUSIC is 36 after playback gate release, above maximum 35`. Not PASS. Extended monitoring and Phase 4 did not run |
| Owner disposition | One-point volume discrepancy explicitly accepted; remaining two startup cycles and the two-hour monitoring **waived**; R6-R12 accepted as the final operational release |

DEF-029 is recorded as resolved and owner accepted on the basis of successful playback despite the
incomplete volume adjustment.
