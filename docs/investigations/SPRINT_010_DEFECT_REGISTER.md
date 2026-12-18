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
