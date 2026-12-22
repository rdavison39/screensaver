# Sprint 10 cumulative defect and improvement register
IDs retained; priorities proposed by handover author. Codex reconciles with repository, preserves earlier entries and evidence. Owner approves R6 scope, not final closure.

| ID | Priority / classification | Evidence and current state | Correction / target |
|---|---|---|---|
| DEF-001 | Medium installer | apksigner 37 v2 certificate output parser, corrected R1 installer R2; installed successfully | Retain regression; resolved installer |
| DEF-002 | Unknown | Original ID not sufficiently available here; do not invent or reuse | Reconcile historical register before editing |
| DEF-003 | Unknown | Original ID not sufficiently available here; do not invent or reuse | Reconcile historical register before editing |
| DEF-004 | High playback | R2 prep timeout; R5 real 4/4 and owner both modes work; intermittent/full suite not individually verified | R6 reliability/failure/prefetch tests; VID-065/069/103 |
| DEF-005 | High orientation | R3/R4 sideways; R5 normalized pixel markers, owner general positive report, individual TV results not recorded | R6 visual rotation acceptance, VID-064 |
| DEF-006 | High format | R4 Media3 3003 parsing container unsupported; MTS heavily represented; R5 real conversion verified, TV general pass | R6 full MTS/format acceptance, VID-060â€“064 |
| DEF-007 | Medium packaging | R5 Pi first build failed fixture read 0600; resume 0644, nonroot and 15 fixtures verified | Resolved live; make installer/Docker COPY permissions reproducible, test nonroot cold build R6 |
| DEF-008 | Medium usability | Suite skipped by remote when config incomplete; direct fix restored action | VID-099â€“102 inline reason and setup action, R6 |
| DEF-009 | High usability/playback | Repetitive black waiting/error screens when unconfigured; 3â€“4s waits even configured in continuous mode | VID-069/088/102/103, R6; useful status in test mode, photos continue ordinary mode |
| DEF-010 | Medium visual | Owner saw previous photo flash after video before next photo; suspected stale layer, not proven | VID-104â€“107/113, R6 |
| DEF-011 | Medium visual | Owner reports photo fades smooth, video pops in/out | VID-108â€“114, R6 |

Improvements VID-091â€“128 approved for consolidated R6; see R6_REQUIREMENTS.md. All target Codex implementation + automated verification, then owner acceptance. Additional maintenance outside R6: Nginx startup failure (WireGuard project), old OpenVPN review (no change), temporary imported VPN config copy cleanup pending verification. Pending development rules DR-PENDING-001 (clipboard credential entry, validate, redact, overwrite with safe report), DR-PENDING-002 (apply agreed rules now, update master once at closeout). Reconcile against canonical V5.6; do not update master on handover alone.

## R6 development outcomes

| Record | Outcome and required evidence |
|---|---|
| DEF-001 | Existing R5 signer continuity must also be verified for R6. Installer execution stays in the separately approved acceptance window. |
| DEF-002, DEF-003 | Open historical reconciliation. The available archived register and handoff lack enough evidence to identify both issues. |
| DEF-004 | Retained time limits, bounded prefetch, and distinct failure reasons. R6 host regression passed. Extended Bravia playback and cold/warmed wait measurements remain open. |
| DEF-005, DEF-006 | R6 host conversion suite passed its synthetic orientation, container, and codec checks. Bravia results for each real and synthetic acceptance case remain due. |
| DEF-007 | Docker COPY sets the Python source mode to 0644. The Windows host fixture tests passed. Cold nonroot container and isolated ARM64/AMD64 work remain due. |
| DEF-008 | Video-only actions remain visible and inline setup presents connection results. D-pad accessibility and actual secure configuration remain due. |
| DEF-009 | Video preparation failures have distinct test-mode feedback. Mixed playback retains its photo path and the service supports lookahead during playback. The reported 3â€“4 s wait has no fresh physical measurement. |
| DEF-010, DEF-011 | The visual handoff uses a retained composed layer and a readiness-gated reveal. Root cause on the Sony remains unconfirmed. Actual frame-capture quality, stationary fallback and physical fades remain open. |
| R6 secure transport gate | Android 10 lacks the public VPN owner API. The existing R5 HTTP-only service is therefore incompatible with R6 on that device. Validate an approved trusted HTTPS path before installation. |
| R6 diagnostics coverage | The independent Spotify check measures HTTPS reachability and uses a cached authorization when one is available. Live results on the owner account remain pending. Individual Immich container health needs a compatible authorized observation source. Optional host measurements and private live rollback configuration are due before separate production approval. |

## R6-R1 approved correction

| Record | Outcome and required evidence |
|---|---|
| DEF-012 | High compatibility regression: R6 rejects working Android 10 HTTP-over-VPN. Owner approved configured-VPN trust; targeted R6-R1 correction, VPN-001â€“009. Full build and physical route/no-leak/reconnect acceptance pending. See docs/requirements/SPRINT_010_BUILD_001_R6_R1.md. |


## R6-R1 production acceptance and R6-R2 open defects (2026-12-13)
Preserve historical entries above; this append supersedes obsolete R6 HTTPS installation gate and earlier pending-build statements. DEF-012: R1 implemented, 148 automated passes, live configured VPN route reported verified; physical disconnect/wrong-route/no-leak/reconnect acceptance remains due. DEF-010/011: implemented and included in owner's general positive R6-R1 functional acceptance; dedicated repeat visual proof deferred to final acceptance; retain original tests. DEF-001/007: installation had further parser and Docker legacy builder compatibility fixes, ultimately deployed per Codex; reconcile actual local deployment changes into maintained build instructions. DEF-002/003 remain historical reconciliation gaps, do not reuse.

| ID | Priority | Evidence | Target/correction | Status |
|---|---|---|---|---|
| DEF-013 | Medium | Owner: down-button slideshow controls say Spotify unavailable/check network despite music and next track working. | R6-R2: investigate independent status and successful playback/control, truthful status and regression. | Open |
| DEF-014 | Medium | Owner: storage Degraded with no useful explanation despite normal operation. | R6-R2: specific reason, impact, action, check time and scope. | Open |
| DEF-015 | Medium | Owner: about ten components have no meaningful status. | R6-R2: real observations where safe, honest not monitored/unknown with reason. | Open |
| DEF-016 | Medium | Owner prefers workflow diagram; technical list is not useful on main view. | R6-R2: interactive primary map and grouped inline details. | Open |
| DEF-017 | Medium | Codex install report: false NAS mismatch due to automount before CIFS; owner sees degraded. | R6-R2: mount detection correction and separate readability. | Open |

DEF-017 replaces the accidentally duplicated conversational NAS ID DEF-012. All previous accepted features and outstanding acceptance remain. VID-129â€“142 approved; reference rev1 transferred. No final acceptance/Git publication.

## R6-R2 candidate outcomes

| Defect | Development outcome and remaining acceptance |
|---|---|
| DEF-013 | Scoped Spotify playback and control observations with separate errors, freshness and account ownership checks. The exact exception on the owner's Sony was unavailable. Verify the overlay while music and next-track work, then verify genuine degraded controls separately. |
| DEF-014 | Storage detail explains effective identity, filesystem, read-access scope, timing and action. Verify the updated collector and optional readability on the production host after separate approval. |
| DEF-015 | Host resources, installed system units and two independent Immich API links use bounded observations. Per-container Immich statuses remain Not monitored in the current service boundary. |
| DEF-016 | Native map and grouped inline details. Final visual and physical acceptance remain separate. |
| DEF-017 | Effective mount lookup handles automount order and stacked mounts. Host tests passed, and a read-only Pi check resolved the actual CIFS mount using the R2 algorithm. No NAS data read or remount occurred. |

## R6-R3 candidate

| Defect | Development outcome and remaining acceptance |
|---|---|
| DEF-018 | Confirmed selection and segment-history repetition paths in code. Actual owner playback interval and effective live pool were unavailable. Durable fair rotation and measured source coverage are in the R3 candidate. See the individual investigation, timed fixture checks, and combined physical acceptance. |

| DEF-020 | R6-R6 candidate. Automatic video failure path investigated. Service-confirmed incompatibility is quarantined for six hours, while transient errors retry. Exact live trigger and Sony acceptance pending. |
| DEF-021 | R6-R6 candidate. Default 35 startup cap and configurable maximum. Sony audio range verified by read-only query. Physical volume display check pending. |
| DEF-022 | R6-R6 candidate. Upward fade removed and remote changes block restoration. Physical startup/remote acceptance pending. |

Review corrections REV-001 through REV-003 are implemented in the corrected R6-R6 candidate. The prior candidate remains archived for comparison. Native Sony acceptance remains pending.

## R6-R7 development update

DEF-020 failed physical acceptance on R6-R6 (47). Live investigation found 1,104 seen of 1,114 duration-qualified people videos. Seven unseen originals were genuinely unsupported by the R6-R3 Pi header allowlist (six ASF/WMV, one MPEG-PS); three unseen candidates remained but timed out or failed segment validation. Continuous testing selected from the full playable inventory, while automatic rotation only selected unseen assets. A 1,933 ms prepared automatic clip did not reach player initialization; its exact R6-R6 handoff gate was not logged. R6-R7 adds correlated selection, job and handoff diagnostics, bounded deferral with strict playable rotation, legacy container preparation, and explicit measured short-source rejection. Production deployment and physical acceptance remain open. The three exact per-asset failure subcauses remain open until correlated production traces are collected.

Independent R6-R7 review: REV-004 found the prepared-success timestamp made recovery circular after restart or a prolonged stall. Corrected with a bounded background probe of a previously presented asset and a shared rollover decision; service outage does not commit a cycle. REV-005 found merged footage intervals above 120,100 ms were dropped on reload. Corrected with a 24-hour source bound and restart round-trip tests. The 1,933 ms output alone is not evidence of below-minimum original source duration. Production handoff cause remains open.

## R6-R8 initial volume correction

| Defect | Development outcome and remaining acceptance |
|---|---|
| DEF-023 | High playback/audio. Reported screensaver startup volume did not apply as expected. Root cause remains probable rather than proven because the app log buffer rotated; probable causes were stale volume ownership blocking a launch and a legacy record retaining old values. Final owner-authorized R6-R8 (49) simplification replaces all startup volume modes with one actual TV volume index maximum (default 35), `target = minOf(current, configuredMaximum)`, non-raising, capped to device range, with mute/manual/restoration safeguards, stale-owner/failure handling, diagnostic logging and one-time migration (including the TV RELATIVE=15/max25 record) to 35 or device maximum if lower. Host regression passed; physical Sony acceptance remains pending. |

## R6-R9 CEC-aware startup volume limiter

| Defect | Development outcome and remaining acceptance |
|---|---|
| DEF-023 | High playback/audio. R6-R8 (49) physical acceptance on 2026-12-17 confirmed active HDMI-CEC System Audio Control: TV set 50→35 became one CEC step and AVR report reset stream to 49. R6-R9 (50) `2.10.1-r6-r9` implements CEC-aware bounded stepwise reduction (600 ms steps, max 20/12 s, one no-progress retry, abort on manual/mute/external/stop/ownership/timeout), settled verification, playback gating (music/video automatic start waits; photos immediate), sanitized route/systemAudio diagnostics and approved guarded stepwise restore (leaves volume reduced on unsafe/manual/external interference). Host targeted tests 42 passed and full host regression 37 suites/235 tests (234 passed, 1 known skip) exit 0; R6-R9 candidate prepared under working_files. Physical Sony Bravia/AVR acceptance, remote/mute/restore behavior checks remain pending separate owner approval. |


## R6-R9 DEF-024 correction

| Defect | Development outcome and remaining acceptance |
|---|---|
| DEF-024 | High startup-volume classification. Independent review found initial CEC override detection accepted any settled value from configured maximum to original; an uncaptured manual/external decrease could be misclassified as confirmed HDMI-CEC response and trigger further lowering. Owner-approved correction enters CEC mode only for the exact expected single step (`orig - 1` clamped to device/configured allowed maximum, still above maximum); partial decreases (50→40) and unchanged settles (50→50) are treated as ambiguous/external, stop automatic adjustment without another set call, mark manual restoration protection and deny automatic loud playback while above maximum. Focused tests added; targeted 4 suites/45 tests all passed and full host regression 37 suites/238 tests (237 passed, 1 known skip) exit 0; replacement R6-R9 (50) candidate prepared with fresh checksums/exact source; previous candidate superseded. Physical TV acceptance pending separate owner approval; DEF-023 remains open. |

## R6-R9 video playback regression investigation (DEF-025, 2026-12-17)

| Defect | Development outcome and remaining acceptance |
|---|---|
| DEF-025 | **High — playback regression (automatic video rotation stall at cycle tail).** Read-only TV investigation on installed R6-R9 (50), 2026-12-17 22:28–22:39 EST. Startup volume gate verified working and released (`Settled ... actual=35 steps=14 receiverOverride=true`; `PlaybackGate: musicAutostart=true videoAutostart=true outcome=COMPLETE`); automatic video slots scheduled/attempted (`video_every=2`, video enabled, 10 s custom, PEOPLE scope). Root cause is pre-existing R6-R7 DEF-020 strict rotation at cycle tail: `video_rotation_v3.xml` cycle 2 `seen=1107` of 1114 duration-qualified; the 7 fresh assets all fail — 4 measured short sources `below_minimum` (source 1919 ms < 2000 ms minimum; only session-scoped `videoDurationRejected`, never persisted/deferred), 1 `input_budget` (`88ada7ab9e`; not in `VideoRecoveryPolicy.shouldDefer`, never deferred), plus `segment_validation_failed` and `timeout` assets deferred after 3 failures. `VideoRotation.select` returns null because `fresh.all { it in deferred }` can never be true, so photos only; continuous/forced test works because it bypasses rotation and samples the full playable inventory. R6-R8 = R6-R7 video code; R6-R9 changes limited to gate/lifecycle. Rotation file last written 18:36 (235,617 bytes) before 20:16 R6-R9 install and grew from 166,985 bytes under R6-R8. Report/evidence: `working_files\reports\R6_R9_VIDEO_REGRESSION_20261217\INVESTIGATION_REPORT.md`. No source change, data/rotation reset, build, install, Pi/AVR change, commit or push at investigation time. |

## R6-R10 video rotation correction (DEF-025, 2026-12-17, owner-approved)

| Defect | Development outcome and remaining acceptance |
|---|---|
| DEF-025 | **High — playback regression corrected in source/host tests; candidate ready for independent review.** Owner approved R6-R10 requirements 1–9. Baseline R6-R9 (50) replacement exact source archive (`F0CAF353…21E3B2`). `VideoRecoveryPolicy` now classifies recovery actions: expanded infrastructure faults (`service_endpoint`, `redirect_rejected`, `upstream_unavailable`, `preparation_service_error` added) hold globally; confirmed measured/asset incompatibility (`below_minimum`, `shorter_than_cap`, `unsupported_container`, `video_stream_missing`, `unsupported_video`) quarantines six hours via existing `VideoSpanStore.markIncompatible`; remaining asset-specific preparation/handoff/playback faults (including `input_budget`) defer 30 minutes after three failures. `MyDreamService.noteRotationFailure` applies quarantine/deferral via `failureAction`; continuous/forced plans have no rotation reservation and cannot alter automatic recovery state; strict rotation, history, settings, startup volume and DEF-024 code unchanged. Verification: `R6R10VideoRecoveryTest` 11 tests plus existing video recovery/rotation and startup-volume regression suites — targeted 10 suites / 99 tests passed (exit 0); full host regression 38 suites / 249 tests (248 passed, 1 known skip `SmartReplayTest.compareAnonymousPeopleReplay`, 0 failures/errors, exit 0); `:app:assembleDebug` exit 0 (reduced-memory configuration), APK 24,442,953 bytes SHA-256 `3AC1987F8C6397CBBAE4E7F323EB74B28010959EC8F65E2A05699204EB72A58B`, versionCode 51, versionName `2.10.1-r6-r10`, v2 signature verified. Evidence `working_files\reports\R6_R10_BUILD_20261217-225457\`; R6-R10 candidate/handover under `working_files`. Physical TV acceptance and Pi/VideoPrep validation remain pending separate owner approval; no install, deployment, commit or push. |

## R6-R10 independent-review correction (DEF-026, 2026-12-17)

| Defect | Development outcome and remaining acceptance |
|---|---|
| DEF-026 | **High — production transport-to-recovery classification.** Independent review `working_files\reviews\R6_R10_51_INDEPENDENT_CODE_REVIEW-20261217.md` FAILED the first R6-R10 (51) candidate: `VideoPrepClient.call` mapped socket/interrupted I/O timeouts to asset `timeout`; `responseError` mapped generic HTTP 500 to `service_protocol`; `download_failed`, playback `network_error` and `stall` were asset-deferred; a temporary service outage could defer healthy fresh videos and falsely satisfy rollover. **Corrected in replacement candidate:** `VideoPrepClient` now exposes and uses production mapping functions: `transportFailureReason` (SocketTimeout/InterruptedIOException → `transport_timeout`; SSL/DNS/route/other transport unchanged infrastructure), `responseFailureReason` (HTTP 5xx and 408 → infrastructure; 5xx generic not `service_protocol`), `jobFailureReason` (confirmed server job reasons preserved, unknown → infrastructure `service_protocol`), `preparationWaitTimeoutReason` (client preparation wait timeout → `transport_timeout`), `unexpectedFailureReason` (clip I/O/other → `download_failed`/transport infrastructure); clip HTTP failures use `responseFailureReason`. Server job reason `timeout` remains confirmed asset-specific bounded deferral. `VideoRecoveryPolicy` updated: `transport_timeout`, `service_protocol`, `download_failed`, `cancelled`, `network_error`, `stall` are infrastructure/global-hold (5 s global `VideoFailures.defer`), never asset rejection/deferral/quarantine; `MyDreamService` uses extracted production `VideoRotationRecovery.record` (shared by tests) so infrastructure failures cannot penalise healthy assets or advance `seen`/cycle. **Verified:** `R6R10VideoRecoveryTest` expanded to 15 tests driving actual `VideoPrepClient` mapping functions through the same production recorder used by `noteRotationFailure`, covering socket/HTTP 500/transport timeout global hold, server-job timeout distinction, repeated infrastructure failures, mixed infrastructure/asset failures, outage/recovery, strict rotation, history preservation and all seven DEF-025 tail assets (`below_minimum` quarantine; `input_budget`/`segment_validation_failed`/`timeout` deferral). Targeted 10 suites / 103 tests passed exit 0 (61.2 s; R6R10 15); full host regression 38 suites / 253 tests, 252 passed, 1 known skip `SmartReplayTest.compareAnonymousPeopleReplay`, 0 failures/errors, exit 0 (36.3 s); `:app:assembleDebug` exit 0, 38 tasks, 38.4 s; replacement APK 25,018,447 bytes SHA-256 `622DC6AE05722A79A962BE87CE70DA72114D5D4EC0965064808E01288C70F113`, versionCode 51 / `2.10.1-r6-r10`, v2 signature verified. Pre-edit checkpoint `working_files\handover\R6_R10_PRE_DEF026_CHECKPOINT-20261217-232528`; previous candidate `R6_R10_CANDIDATE-20261217-231241-212` preserved and marked SUPERSEDED (do not install). Evidence `working_files\reports\R6_R10_DEF026_BUILD_20261217-232937\`. Startup volume/DEF-024/Spotify/settings/history unchanged. Physical TV acceptance and Pi/VideoPrep validation remain pending separate owner approval; no install, deployment, commit or push. |


## R6-R10 (51) release closeout disposition — 2026-12-18

- **DEF-025:** Corrected in replacement source; 15 focused R6-R10 tests and full host regression passed. Target-TV read-only monitor captured cycle 3 and two committed presentations after the former seven-asset tail, with four quarantined and three deferred; automatic recovery is physically evidenced. The monitor started after the rollover reservation and did not capture that event. Preserve the distinction between this device evidence and owner visual acceptance or extended playback.
- **DEF-026:** The first R6-R10 candidate failed independent review. The replacement production transport/HTTP/client-timeout/clip-download mapping and common recovery recorder passed focused independent re-review; no live induced outage test was performed. The superseded first candidate must not be installed.
- **DEF-023 / DEF-024 and TV-VERIFY-01/02:** Startup reduction from 50 to 35 through guarded HDMI ARC/CEC steps was captured on the installed version 51. Restoration during normal viewing and manual/external intervention remain physical acceptance items; do not silently mark those safeguards fully accepted.
- **Spotify and Pi VideoPrep:** Source and existing tests are preserved. Spotify playback/control after version 51 installation, a deliberate Pi outage/recovery test, and live Pi source/image equivalence have not been established by this Git closeout.

Current release evidence and paths: [R6-R10 release record](../testing/R6_R10_51_RELEASE.md). Historical entries above remain as dated investigation/build states.

## DEF-027 diagnostics investigation (2026-12-18, owner-requested)

| Defect | Development outcome and remaining acceptance |
|---|---|
| DEF-027 | **Open - music did not start when the screensaver started (owner-raised).** No earlier DEF-027 description, symptom time or captured evidence exists in this repository; the original observation still has to be confirmed by the owner. Investigation expanded to the existing diagnostic capabilities: System Health screen and Spotify health check, Background Music/Spotify diagnostics, startup-volume and playback-gate logs, video rotation diagnostics and persistent exports/logcat. Result: start time, volume outcome, gate release, device availability, request/response, playback confirmation, retries and failure reason are logcat-only or process-memory; only current settings (autostart, account display name, playlist, device) and video rotation state persist across dream end, process restart and TV reboot. Gaps G-1 to G-12 and a minimal proposal (D1 bounded sanitized `no_backup/startup-music-history.json`, at most five best-effort writes per dream; D1a honest three-value start trigger; D2 rows in the existing System Health Spotify pane and existing diagnostic report/export; D3 optional maintained read-only PowerShell retrieval script) are in [SPRINT_010_DEF_027_DIAGNOSTICS.md](SPRINT_010_DEF_027_DIAGNOSTICS.md). No source, build, install, deployment, settings/data change, commit or push. Awaiting owner approval and DEF-027 symptom confirmation. |

## R6-R11 (52) expanded rotation and startup diagnostics - candidate prepared (2026-12-18)

Owner approved the interactive prototype, proposed requirements and refinements (M1-M4, D1-D3). One consolidated R6-R11 release implemented as versionCode **52** / `2.10.2-r6-r11`. Candidate `working_files\candidates\R6_R11_CANDIDATE-20261218-200737332\app-debug.apk` (24,541,261 bytes; SHA-256 `2A284D96B60FCAE6752D64BC5EA53C8A7FD5089D349EF6B4056F7B6B24C8FFBC`; v2 signer matches R6-R8/R6-R9/R6-R10) prepared for independent review and owner physical acceptance; **not installed on the production TV**, no Pi deployment, no history reset, no commit or push.

| Defect | Development outcome and remaining acceptance |
|---|---|
| DEF-027 | **Diagnostics implemented in R6-R11 candidate; defect remains open (intermittent, root cause unconfirmed).** Persistent bounded music-startup session history (20 sessions / 24 KB / 30 days) preserves the original startup result separately from later recovery, records the honest start trigger, volume/gate outcome, device, request phases, verification reads and reason; surfaced in System Health Spotify details ("Selected music startup" heading + recent startups) and the expanded diagnostic export. Not verified on the physical TV (no install); live occurrence still to be captured. |
| DEF-028 (R6-R11 diagnostics scope) | Owner-requested expanded photo/video rotation diagnostics and recent media history implemented: read-only `RotationDiagnostics` model over existing inventory/Smart/shuffle/video stores (OPEN_READONLY, no preference writes, no cache `acquire`), cumulative repeat counters that survive expiry, 500-presentation / 256 KB / 7-day NDJSON recent history with atomic compaction and separate atomic stats, local-cache-only photo thumbnails, expanded export and maintained read-only PowerShell retrieval script `tools/diagnostics/Get-ScreenSaverDiagnostics.ps1`. Host regression 41 suites / 275 tests (274 passed, 1 known skip) exit 0; targeted R6-R11 3 suites / 22 tests passed; final APK 24,541,261 bytes SHA-256 `2A284D96…C8FFBC`. Requirements `docs/requirements/SPRINT_011_BUILD_001_R6_R11.md`; traceability/evidence `docs/testing/SPRINT_011_BUILD_001_R6_R11_TRACEABILITY.md`. Physical Sony acceptance, populated-history D-pad/thumbnail walkthrough, live Spotify verification and Pi checks remain deferred. |

## R6-R11 (52) independent-review findings and replacement (2026-12-18)

The first candidate above **failed** independent review and is rejected for installation. The replacement source corrects the findings below; host tests pass, while independent re-review and physical acceptance remain pending. Full per-finding evidence is in [R6-R11 replacement corrections](../testing/R6_R11_52_REPLACEMENT_CORRECTIONS.md).

| Tracking ID | Priority | Replacement status |
|---|---|---|
| R6R11-IR-01 | High | Terminal measured video range used for one presentation event; host regression added; independent re-review pending. |
| R6R11-IR-02 | High | Online standard-shuffle companion recorded through production hook; host regression added; TV pair check pending. |
| R6R11-IR-03 | High | Cross-cycle shuffle proved from retained scoped history, otherwise Unknown; video bounded-evidence Unknown; host regressions added. |
| R6R11-IR-04 | High | Recent NDJSON count/byte compaction and fresh-process newest-row loading corrected; restart regression added. |
| R6R11-IR-05 | High | Event ID/sequence reconciliation, duplicate suppression and incomplete-state handling added; interrupted-write/restart regressions added. |
| R6R11-IR-06 | High | Whitelisted PowerShell report now emits only sanitized enumerated fields; mock-ADB regression passed; live TV execution pending. |
| R6R11-IR-07 | Medium | Separate first counted photo/video periods and explicit incomplete state; host regression added. |
| R6R11-IR-08 | Medium | Later Spotify monitor observations leave original Unconfirmed unchanged; host regression added; live Spotify pending. |
| R6R11-IR-09 | Medium | Two-copy backup-preserving atomic replacement and interruption recovery; host regressions added. |
| R6R11-IR-10 | Medium | Video diagnostic counted only after accepted rotation commit; forced/test/history footage scope explained; host regression added. |
| R6R11-IR-11 | Medium | Thumbnail lookup/decode moved to IO refresh; host compiled; physical TV performance acceptance pending. |
| R6R11-IR-12 | Low | Replacement package to include 42 XMLs, corrected changed-file count and final-APK evidence status; package verification pending. |

## R6-R11 (52) second correction — focused re-review findings fixed (2026-12-19)

Focused re-review `working_files\reviews\R6_R11_52_REPLACEMENT_FOCUSED_REREVIEW-20261218.md` rejected `working_files\candidates\R6_R11_REPLACEMENT-20261218-225101219\`. Both rejected candidates remain unchanged. New candidate `working_files\candidates\R6_R11_CORRECTION2-20261219-084051\`: APK 25,229,293 bytes, SHA-256 `53BCE815304B2927D451FD036560E1659E3F74246DE9D8A22B8CB35F1C3F0C8B`, version `2.10.2-r6-r11` (52), v2 signer matches R6-R10; exact source `private\R6_R11_CORRECTION2_EXACT_SOURCE.zip`. Full matrix and evidence in [R6-R11 second replacement corrections](../testing/R6_R11_52_REPLACEMENT2_CORRECTIONS.md). No installation, deployment, Pi change, history reset, commit, push or tag.

| Finding | Correction and verification |
|---|---|
| IR-01 / IR-10 video history nonautomatic | `MyDreamService.recordVideoPresentation` now delegates capture/commit/terminal to production `VideoPresentationHistory.record`; forced, continuous, suite and history-replay plans emit uncounted terminal entries while rotation accounting stays reservation/automatic only. Production-path test `nonAutomaticVideoPlansAreRecordedWithoutRotationAccounting`. |
| IR-01 rollover cycle | `VideoPresentationHistory` records the actual `rotationCycle()` captured after accepted `present`; duplicate increment removed. Production-path test `rolloverVideoUsesCommittedCycleThroughProductionOrchestration` with real `VideoRotation` and store (cycle 2, not 3). |
| IR-04 / IR-09 interrupted compaction | `RecentMediaHistoryStore` reads target then `.bak`/`.bak2`/`.tmp` valid candidate and restores recovered rows into target before appending. Test `interruptedCompactionRecoversValidBackupAndContinuesAppending`. |
| IR-05 / IR-07 missing cumulative stats | Missing stats with any history file present is `complete=false`; rendered `(R6-R11 history)` rows and summary are Unknown after expiry. Test `missingCumulativeStatsAfterExpiryRenderUnknown` uses actual reader + renderers; fresh store remains complete zero. |
| IR-08 minor recovery accounting | `StartupMusicRecorder.recordObservation` no longer increments `recoveryAttempts` for later playback observations; only an actual recovery request/later start request does. Test `laterPlaybackObservationDoesNotCountAsRecoveryAttempt`. |

Verification: focused R6-R11 5 suites / 38 tests passed (exit 0); full regression 43 suites / 291 tests (290 passed, 1 known skip `SmartReplayTest.compareAnonymousPeopleReplay`), 0 failures/errors, exit 0; `assembleDebug` exit 0; PowerShell parser 0 errors and sanitized mock passed. DEF-027 remains open pending live occurrence; physical acceptance, emulator smoke, live Spotify and Pi/VideoPrep checks are unexecuted.

## DEF-029 — Sony HDMI-CEC startup volume overshoot aborts automatic playback (2026-12-20)

| ID | Severity / status | Evidence, impact and next action |
|---|---|---|
| DEF-029 | **High — open; physical startup acceptance failed.** | Natural R6-R11 (52) startup at 08:03:49 EST: initial STREAM_MUSIC 50, configured maximum 35. After receiver override, seven app steps reached requested 42; HDMI-CEC then reported 41. `StartupVolumeController.onStepSettled` classified `actual < expectedStep` as `unexpected_decrease`, logged a presumed manual change, and aborted at 41. Gate withheld automatic Spotify/video; startup history records Spotify `not_attempted`, zero attempts, and no video prep/presentation request. Origin of the extra CEC decrement is unproven. Volume controller/gate/Android port match R6-R10 source; R6-R10 earlier succeeded on the same 50→35 route, so no R6-R11 source regression is confirmed. Recommend bounded handling of one-step downward CEC overshoot while retaining the strict <=35 playback gate and genuine manual override protection. Add focused tests and repeat physical acceptance only with separate owner authorization. Evidence: `working_files/reports/R6_R11_FAILED_STARTUP_20261220/INVESTIGATION_REPORT.md`. No app correction made. |

## DEF-029 R6-R12 (53) correction candidate (2026-12-20)

The owner superseded the earlier recommendation for a strict volume gate. R6-R12 treats startup adjustment as bounded best effort: accepts any downward receiver feedback and continues from the observed index; a failed attempt is recorded but no longer suppresses Spotify or automatic video. Spotify still waits for the bounded attempt; photos and video do not. An overlay shows target/current feedback and closes at completion, failure, cancellation or timeout. The original extra CEC decrement remains unproven as to physical cause. Focused host regression covers the observed 50/requested 42/reported 41 sequence through the production controller. Physical Sony Bravia acceptance remains pending; a host pass alone does not close the device acceptance item.

## R6-R12 (53) final release closeout disposition — 2026-12-21

| ID | Final status | Evidence and basis |
|---|---|---|
| DEF-029 | **Resolved; owner accepted.** | Corrected in R6-R12 (53): the observed 50 → 42 request → 41 report sequence no longer aborts; downward HDMI-CEC feedback of any size is accepted and startup volume is a bounded best-effort reduction whose outcome no longer withholds Spotify or video. Focused host tests, the independent application review and the focused acceptance-script re-verification passed. On the production Sony Bravia the natural startup reduced 54 → 36 in 16 guarded steps against target 35 and the bounded attempt timed out (`ABORTED_TIMEOUT`); the playback gate released and playback continued (photos counted; owner confirmed satisfactory volume, overlay, Spotify, photo and video playback). The owner explicitly accepted the one-point discrepancy (36 vs 35) and waived the remaining startup cycles and the two-hour monitoring. The physical cause of the extra receiver decrement remains unproven. Release record: [R6-R12 (53)](../testing/R6_R12_53_RELEASE.md). |
| DEF-023 / DEF-024 (physical boundary) | **Accepted with the same limitation.** Guarded exit restoration, live manual/external volume intervention and overlay readability at viewing distance were not instrumented; the owner confirmed satisfactory operational behaviour and waived extended physical monitoring. No automatic top-up was added, so a settled value one step above the maximum is expected behaviour after a timeout or asymmetric receiver feedback. |
| DEF-027 | **Open — diagnostic coverage only.** Music did not start at screensaver start; intermittent, root cause unconfirmed and not reproduced with captured evidence. R6-R11/R6-R12 persist the honest start trigger, volume outcome, gate release, request phases and verification reads so a future occurrence can be diagnosed. No silent closure. |
| DEF-028 (R6-R11 diagnostics scope) | Closed as released: rotation diagnostics, bounded startup/recent-media history, thumbnails and sanitized retrieval are present in the final release and were exercised on the installed build during the physical run (startup session recorded, presentations counted, history parsed by the acceptance script). |
| Second-I/O-failure history recovery limitation (R6-R11 re-review) | Still accepted and unexercised; no change in R6-R12. |
| Sprint 10 acceptance limits (extended playback, memory, scheduled refresh, Pi image equivalence) | Not re-verified in R6-R12; the two-hour monitoring that would have covered rotation/memory continuity was waived. No claim of PASS. |

Automated physical acceptance of R6-R12 is recorded as FAIL by criterion (settled volume 36 above the
configured maximum 35) and is **not** reported as passed; the release is accepted by the owner on the
documented operational evidence above. Earlier entries in this register remain dated historical states.

## DEF-030 — Spotify playback interruption: inadequate monitoring and recovery (R6-R13 candidate / Correction R1, 2026-12-21/22)

The owner-reported 2026-12-21 definition "DEF-014" is registered here as **DEF-030**; tracked **DEF-014 remains the historical storage-health item** above, and the original diagnostic file names are retained for traceability (`screensaver-DEF014-20261221-164850.zip`, `screensaver-DEF014-Pi-20261221-165324.txt`). Read-only investigation: [DEF-030 Spotify playback monitoring investigation](DEF_030_SPOTIFY_PLAYBACK_MONITORING_20261221.md). Full working evidence: `working_files/reports/DEF014_SPOTIFY_INTERRUPTION_20261221/INVESTIGATION_REPORT.md`.

| ID | Severity / status | Evidence, impact and next action |
|---|---|---|
| DEF-030 | **Medium — corrected in R6-R13 (54) Correction R2 and carried into the installed, owner-accepted R6-R14 (55) `2.10.4-r6-r14`; owner operational acceptance 2026-12-22 (sound and volume control confirmed working; individual Spotify acceptance scenarios not individually tested).** Independent reviews of the original R6-R13 candidate and Correction R1 FAILED (do not install either); Correction R2 independently reviewed PASS. Correction R2 (same release 54 `2.10.3-r6-r13`, 2026-12-22) corrects the Correction R1 re-review findings on top of Correction R1: a local lifecycle / command-dispatch gate (`SpotifyPlaybackMonitor.dispatchGate`/`lifecycle`) making the final state check, attempt commit, attempt diagnostic and committed monitor record atomic with respect to session end, account change, intentional pause, music off, manual play, playlist change and renewal start (no network I/O under the gate; preventable local races closed; commands already dispatched cannot be recalled; external Spotify race unavoidable and not claimed atomic); terminal guards on the persisted recovery summary (`recordRecoveryAttempt`, `recordRecoveryResult`) so late asynchronous results cannot modify a terminal session while legitimate historical attempt evidence committed before the end is preserved; `MyDreamService` records the session-end marker after the gate-protected `stopped` transition; an ended session renders a pending recovery request as "session ended before confirmation"; 12 new integration tests including four real two-thread boundary races and the late-write test (6 initial failures against Correction R1 retained); manifest counts in the R2 records match the verified manifests. Record: [R6-R13 Correction R2](../testing/R6_R13_54_CORRECTION_R2.md). Correction R1 (same release 54 `2.10.3-r6-r13`, 2026-12-22) corrects the four independent-review findings and the test-coverage gaps: fresh session/account/music/playback revalidation with a fresh playback read (and fresh device list plus second playback read for a context restart) immediately before any automatic recovery command, suppressed when ownership is ambiguous or conflicting; recovery attempts consumed only when the command is issued and pending until bounded follow-up observations confirm owned playback with advancing progress or a valid track transition (15 s follow-up reads, 90 s window; successful HTTP status or one `is_playing=true` read is not sufficient); previous-ownership validity window reduced from 30 minutes to 120 seconds and invalidated by conflicting playback, owner pause, music off, account change or session end; System Health monitoring freshness (Current / Stale / Monitoring stopped / Screensaver session ended / Unavailable) using the existing 75 s evidence convention and terminal-status protection against late asynchronous writes; new integration-level orchestration/lifecycle tests with mocked Spotify responses and controlled scheduling. Record: [R6-R13 Correction R1](../testing/R6_R13_54_CORRECTION_R1.md). Residual limitation: Spotify has no atomic ownership compare-and-set, so an external client can still change playback between the fresh read and command acceptance. Original candidate `R6_R13_CANDIDATE-20261221-182436` preserved and must not be installed. | Installed release verified as R6-R12 (53) `2.10.2-r6-r12` (not R6-R5). Diagnostics show Spotify's own TV app (`com.spotify.tv.android` 9.2.10.3040) stopped its audio mid-track at 16:42:10.86–11.04 (state NONE, player paused/stopped/released, `abandonAudioFocus` by Spotify) and never resumed while internally advancing metadata; no ScreenSaver pause, audio-focus conflict, volume change, network change, media key or app kill was found. The confirmed ScreenSaver gap: the 60 s monitor read at 16:42:53.804 and then stopped playback checks for the rest of the dream without any recovery command. Original stop cause remains unconfirmed. R6-R13 corrects the existing monitor: continuous 60 s monitoring with a 15 s confirmation check, explicit playback classification (playing, stalled/frozen progress, paused, no player, other device, other context, auth, rate limit, network/API failure) using `progress_ms`/`duration_ms`, bounded recovery (resume playback; context restart only with the TV available and recent ownership), maximum two attempts, five-minute spacing, disable further automatic recovery after an unsuccessful/unconfirmed attempt, no command for other device/context or owner pause/music-off/account change, robust rescheduling, bounded persisted monitor diagnostics and System Health rows. No separate service; Nginx/swap/Pi untouched. Requirements: [R6-R13 requirements](../requirements/SPRINT_013_BUILD_001_R6_R13.md); traceability: [R6-R13 traceability](../testing/SPRINT_013_BUILD_001_R6_R13_TRACEABILITY.md). |

**DEF-030 closeout (2026-12-22).** R6-R13 Correction R2 was independently reviewed PASS and installed on the Sony Bravia; R6-R14 (55) `2.10.4-r6-r14` carries that monitoring/recovery source (with the DEF-032 diagnostic-ordering correction), re-verified the R6-R13 suites in its full regression (366 passed, one known skip, zero failures) and is the installed, owner-accepted operational release. The owner confirmed audio and volume control working and authorized release closeout. Individual Spotify acceptance scenarios (startup playback, recovery on interruption, owner pause suppression, System Health Spotify rows) were not individually tested or reported and are recorded as unmeasured under owner operational acceptance.

## DEF-031 — Video rotation reliability: consecutive fallback photos (resolved in R6-R14 (55), 2026-12-22)

| ID | Severity / status | Evidence, impact and next action |
|---|---|---|
| DEF-031 | **High playback reliability — resolved in the installed, owner-accepted R6-R14 (55) `2.10.4-r6-r14`; independent review CONDITIONAL PASS for physical acceptance testing; owner operational acceptance 2026-12-22.** Owner observed three or four consecutive photos with one photo between videos before R6-R13 and reproduced it under R6-R13 (54); Pi CPU/memory not saturated. | R6-R13 diagnostic sample (13:04-13:09): 12 videos, 12 consecutive photos around a 40 s preparation timeout, 3 `segment_changed` failures that discarded valid Pi-prepared clips (jobs `6f384a4abb`, `40d7e08a6f`, `11801175b7` all ready), 8 of 11 selections adopting an in-progress prefetch; Pi median preparation 10.06 s, max 16.3 s. Root causes: cadence reset on a missed boundary/failure, single prefetch with no reserve, `segment_changed` exact-window rejection, one-job 40 s timeout blocking the slot. Correction: `VideoReserve` (2 ahead), ready-first adoption/substitution, cadence kept due across fallback photos (`VideoCadence.boundaryMissed`), relocated automatic segments accepted with the actual start and learned duration, reserve-aware clip cache, new diagnostics and System Health rows. Evidence: [DEF-031 investigation](DEF_031_VIDEO_ROTATION_RELIABILITY_20261222.md), [R6-R14 correction record](../testing/R6_R14_55_VIDEO_ROTATION.md). **Closeout (2026-12-22):** the owner confirmed videos playing every other photo as configured and video playback working, and the screensaver operating satisfactorily. The formal 30-minute diagnostic run, the ≥95% scheduled video opportunity target and Pi resource observation were **not independently measured**; operational acceptance was granted by the owner. The unexplained historical Pi preparation timeout remains a known limitation, not a resolved root cause. |

## DEF-032 — Spotify monitor record could overwrite a concurrent lifecycle status (R6-R14, 2026-12-22)

| ID | Severity / status | Evidence, impact and next action |
|---|---|---|
| DEF-032 | **Low diagnostic accuracy — corrected in R6-R14 (55) `2.10.4-r6-r14`; confirmed by independent review; carried in the installed, owner-accepted release (2026-12-22).** Found during the R6-R14 full regression: the existing R6-R13 `R6R13CorrectionR2Test.musicOffRaceAtDispatchBoundaryIsSerialized` failed intermittently with `persisted monitor state expected suspended_music_off but was recovering`. | `SpotifyPlaybackMonitor.persist` took the watchdog snapshot and wrote the monitor record outside `dispatchGate`; a snapshot taken before a concurrent lifecycle transition could be submitted after the transition status write and overwrite it with the stale `recovering` state. Correction: `persist` snapshots and submits under the dispatch gate (no I/O under the gate). Command boundary, recovery confirmation, ownership window and terminal guards unchanged. Evidence: [R6-R14 correction record](../testing/R6_R14_55_VIDEO_ROTATION.md); suite 12/12 and full host regression 367/366/1 skip/0 failures after the correction. |

## R6-R14 (55) release closeout — owner operational acceptance (2026-12-22)

R6-R14 (55) `2.10.4-r6-r14` (APK 24,623,181 bytes, SHA-256
`a0da37db4d710f67cec4a22c1a52b852a7b8e8898a0b00040b76088617a9de5a`) was installed in place on the
Sony Bravia on 2026-12-22; installation and version verification passed. The independent review is
preserved as a **CONDITIONAL PASS** with no installation blocker — it is not rewritten as an
unconditional independent pass. Automated evidence: 48 JUnit suites / 367 tests, 366 passed, one
known skip (`SmartReplayTest.compareAnonymousPeopleReplay`), zero failures. The owner granted
**operational acceptance** and authorized release closeout, confirming videos playing every other
photo as configured, video playback, sound and volume control working, and satisfactory screensaver
operation. **Unmeasured**: the formal 30-minute diagnostic run, the ≥95% scheduled video opportunity
target and individual Spotify acceptance scenarios; these are recorded as not individually tested
under owner operational acceptance. DEF-030, DEF-031 and DEF-032 are closed on that basis. Release
record: [R6-R14 final release record](../testing/R6_R14_55_RELEASE.md).
