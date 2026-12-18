# ScreenSaver R6-R10 (51) release record

Date: 2026-12-18. Application `ca.thedavisons.screensaver`, version **2.10.1-r6-r10**, versionCode **51**. Installed Sony Bravia build is the independently reviewed replacement candidate `R6_R10_CANDIDATE-20261217-234242-288`, APK SHA-256 **`622DC6AE05722A79A962BE87CE70DA72114D5D4EC0965064808E01288C70F113`** (25,018,447 bytes; Android debug signer retained from R6-R9). Candidate, exact source, manifests, logs and review remain under excluded local `working_files/`. This tracked record contains sanitized release facts; it does not contain keys or device data.

## Consolidated R6 history

| Milestone | Release contribution |
| --- | --- |
| R6 through R6-R6 | System overview/health, configured VPN compatibility, video discovery, preparation/presentation and TV settings integration; source and requirements retained in this repository. |
| R6-R7 | Strict no-repeat video rotation, reserved preparation and presentation-only history commit; bounded recovery and capability proof. |
| R6-R8 (49) | Replaced startup-volume modes with one actual-index maximum (default 35). Physical test found HDMI ARC/CEC receiver override; build 49 is retained as recovery evidence, not this release. |
| R6-R9 (50) | Guarded stepwise ARC/CEC startup reduction and playback gate; DEF-024 exact one-step detection/ambiguous-abort correction. Previously installed build preserved for recovery. |
| R6-R10 (51) | DEF-025 persistent short-asset quarantine and bounded tail deferral; DEF-026 transport/service outage isolation. Initial R6-R10 candidate failed independent review and is marked superseded; this replacement passed focused re-review. |

See [architecture](../architecture/CURRENT_ARCHITECTURE.md), [R6-R10 requirements](../requirements/SPRINT_010_BUILD_001_R6_R10.md), [defect register](../investigations/SPRINT_010_DEFECT_REGISTER.md), [VideoPrep source](../../VideoPrep/README.md) and [installation runbook](../deployment/SONY_BRAVIA_INSTALLATION.md). Earlier milestone documents remain historical; they are not current operational instructions where they conflict with this record.

## Current behavior and configuration

Photo source can be albums, all eligible photos or photos containing people; fixed/shuffle/Smart Rotation, inventory refresh, cache, transitions, companion rendering, frame and motion continue. Video is optional and muted. Automatic cadence reserves an eligible video while photos continue. Fresh unseen videos have priority; `seen`/cycle and segment history commit only on measured presentation. Four observed source-short assets entered six-hour persistent quarantine; the remaining observed `input_budget`, `segment_validation_failed` and server job `timeout` assets use 30-minute deferral after three failures. Rollover requires fresh tail deferral and recent capability proof; a background seen-asset preparation can refresh stale proof. Infrastructure outages receive a global five-second hold without an asset penalty. Continuous/forced video tests do not mutate automatic rotation recovery state.

The Raspberry Pi VideoPrep service is a separately managed Docker/Python dependency for normalized clips. It uses authenticated requests and a configured Immich origin; the app may use a verified direct-original route for compatible media. Pi service source is included in the Git release, but this closeout does **not** verify the live Pi source/image or change Pi services. Credentials, private endpoints, account state and runtime settings remain outside Git.

| Setting | Installed TV value captured before the in-place upgrade | Code default if unset |
| --- | --- | --- |
| Photo source | PEOPLE | PEOPLE for a new configuration; ALBUMS for legacy saved album/key state |
| Photo interval | 7 seconds | 10 seconds |
| Inventory refresh | 60 minutes | 60 minutes |
| Shuffle / Smart Rotation | Both enabled | Shuffle enabled / Smart Rotation disabled |
| Video enabled / frequency | Enabled / every 2 photos | Disabled / every 10 photos |
| Video duration | Custom 10 seconds | Match photo interval; custom fallback 15 seconds |
| Video source | Match photo source (PEOPLE) | Match photo source |
| Video motion / short handling | Motion enabled; handling preference absent | Motion enabled; intelligent slow motion, 2-second minimum |
| Startup volume maximum | 35 actual TV/AVR steps, migrated | 35 actual steps |
| VideoPrep transport | Configured HTTP over verified VPN | Service configuration required for preparation |

Configured values are from the sanitized pre-install settings record, not an assertion that every value was visually rechecked afterward. The 571-file byte-for-byte post-install comparison proves those settings files were preserved at install. Spotify uses the native TV application with saved account/playlist integration; playback and manual intervention require separate acceptance evidence.

## Verification and physical evidence

- Candidate exact source archive: 231 entries, SHA-256 `7D5AD7D182DEEB4B5459FC7B692E347D4DB2F3487E9C73952C24DAADA616D839`. Candidate manifests verified by the independent review (root 58/58, review 55/55). The first R6-R10 candidate failed DEF-026 review; the replacement focused independent review **PASS** is `working_files/reviews/R6_R10_51_DEF026_FOCUSED_REREVIEW-20261218.md`.
- Final host regression: **38 suites, 253 tests, 252 passed, one known skip** (`SmartReplayTest.compareAnonymousPeopleReplay`), zero failures/errors, exit 0. Targeted 103/103 passed; `:app:assembleDebug` exit 0. No release-closeout rebuild was required. Emulator/instrumentation and live Pi service test results are not claimed here.
- Owner-authorized `adb install -r` on Sony Bravia succeeded 2026-12-18 08:47:47 EST; installed version 51 and pulled APK hash matched the candidate. All **571/571** application-data files matched pre-install hashes immediately after installation, including video/photo rotation, preferences and databases. Evidence: `working_files/reports/R6_R10_INSTALL_20261218/INSTALL_REPORT.md`.
- Physical startup session logged ARC/CEC reduction **50→35** with 14 guarded steps, settled result 35 and automatic playback gate `COMPLETE`. This establishes the startup reduction on the target TV/AVR; it does not establish restoration or handling of live manual intervention.
- Read-only monitor `working_files/reports/R6_R10_INSTALL_20261218/video-cycle2-to-3-20261218-090542.log` recorded **cycle 3 with two committed presentations**, four active quarantines and three active deferrals while preserving history. It captured `rotation_presented ... cycle=3 fallback=false` and preferences `cycle=3 seen=2`; its capture began after the rollover reservation, so `cycle=2 rollover=true` was **not** in that log. The cycle transition and committed presentations establish automatic rotation recovery on the TV; the log does not itself prove a separate visual owner walkthrough.

## Outstanding acceptance and limitations

- Startup volume **restoration** during normal viewing and ambiguous **manual/external volume intervention** (TV-VERIFY-01/02, DEF-023/024 physical boundary) remain unaccepted without captured target-TV evidence.
- Spotify playback/control after the version 51 upgrade, settings/remote visual walkthrough, deliberate infrastructure outage/recovery, and extended playback/memory/performance testing have not been physically accepted by this record. DEF-026 source classification and host tests passed independent review, but a live outage was not induced or observed.
- The deployed Raspberry Pi VideoPrep image/source version was not independently reconciled during Git closeout; this commit captures approved local source without modifying the Pi.
- Rollback to version 50 would be a separately authorized downgrade with data/signing checks. The preserved version 50 APK and candidate remain under excluded `working_files/`; do not uninstall or clear data as routine recovery.

The owner has authorized this release documentation, development-branch commit and **local** annotated tag. Git push/merge and any further device/Pi operations remain separate actions requiring authorization.
