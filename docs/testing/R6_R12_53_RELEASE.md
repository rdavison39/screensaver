# ScreenSaver R6-R12 (53) final release record

Date: 2026-12-21. Application `ca.thedavisons.screensaver`, version **2.10.2-r6-r12**, versionCode
**53**. This is the **final operational release accepted by the owner**. The installed Sony Bravia
build is the independently reviewed candidate `R6_R12_CANDIDATE-20261220-151946`, APK **24,557,645
bytes**, SHA-256 **`6D60F10ECB5FC16E135B611F39EF634AE1D49BA450E732AC0A2F3A9A5EF12326`** (v2 signed
with the signer retained since R6-R8). Candidate, exact source, manifests, logs, review and physical
evidence remain under excluded local `working_files/`. This tracked record contains sanitized
release facts; it does not contain keys, credentials or private device data.

## Version history

| Milestone | Release contribution |
| --- | --- |
| R6 through R6-R6 | System overview/health, configured VPN compatibility, video discovery, preparation/presentation and TV settings integration. |
| R6-R7 | Strict no-repeat video rotation, reserved preparation, presentation-only history commit, bounded recovery and capability proof. |
| R6-R8 (49) | One startup-volume maximum in actual TV/AVR index steps (default 35). Physical test found HDMI ARC/CEC receiver override; retained as recovery evidence only. |
| R6-R9 (50) | Guarded stepwise ARC/CEC startup reduction and playback gate; DEF-024 exact one-step detection/ambiguous-abort correction. |
| R6-R10 (51) | DEF-025 persistent short-asset quarantine and bounded tail deferral; DEF-026 transport/service outage isolation. See [R6-R10 record](R6_R10_51_RELEASE.md). |
| R6-R11 (52) | Expanded read-only rotation/startup diagnostics, bounded music-startup and recent-media history, thumbnail rows, sanitized retrieval script. Physical startup acceptance **failed** (DEF-029). |
| R6-R12 (53) | **Final release.** Bounded best-effort startup volume that accepts downward HDMI-CEC feedback, transient target/current overlay, playback independence (photos, video and Spotify no longer withheld by volume outcome), DEF-029 correction. |

Earlier milestone documents remain historical; they are not current operational instructions where
they conflict with this record.

## What changed in R6-R12

1. **Best-effort startup volume.** At dream start the target is still `min(current, configured
   maximum)` (default 35); volume is never raised. The controller lowers in guarded, spaced steps and
   verifies the settled result. Any downward HDMI-CEC feedback, including a larger decrease than the
   requested step, is accepted and the attempt continues from the observed index. Mute, deadline,
   no-progress, ownership, lifecycle and guarded exit restoration are unchanged. A failed or timed-out
   attempt is recorded, not fatal.
2. **Transient overlay.** While a reduction is in progress a temporary overlay shows the speaker
   icon, the target value on the left, the live current value on the right, a left arrow and a
   range-correct meter. It updates from actual receiver feedback and is dismissed on every terminal
   outcome (settled, failed, cancelled, timeout); it is not shown when no reduction is needed.
3. **Playback independence.** Photos begin immediately. Video selection, preparation and playback do
   not depend on the volume outcome. Spotify starts after the bounded volume attempt regardless of
   success, keeping its configuration and lifecycle safeguards. A failed attempt is still reported as
   an acceptance failure even though playback proceeds.
4. **Diagnostics (from R6-R11, retained).** System Health shows Spotify startup details, recent
   startups, Media rotation rows and recent media history with local-cached photo thumbnails; the
   sanitized export and `tools/diagnostics/Get-ScreenSaverDiagnostics.ps1` report the same data.
   Persistent bounded files: `no_backup/startup-music-history.json` (20 sessions / 24 KB / 30 days),
   `no_backup/recent-media-history.ndjson` (500 presentations / 256 KB / 7 days) and
   `no_backup/recent-media-stats.json`.
5. **Acceptance tooling.** `tools/diagnostics/Start-ScreenSaverPhysicalAcceptance.ps1` version
   **2.1-r6-r12** with the independently verified AS-01/AS-02 corrections (R6-R12 version validation
   in Phase 4; monitoring baseline/window alignment in Phase 3). Covered by
   `tools/diagnostics/Test-Start-ScreenSaverPhysicalAcceptance.ps1`.

Preserved: photo/video selection and rotation algorithms, Smart Rotation, offline cache, companion
rendering, transitions, motion, frames, video audio policy (muted), settings compatibility, Spotify
account/playlist state and Pi VideoPrep behavior.

## Verification

| Check | Result |
| --- | --- |
| Focused host tests (startup volume, CEC, video recovery, R6-R11 diagnostics) | **79 passed**, 7 suites, 0 failures/errors/skips |
| Full host regression | **294 tests: 293 passed, 1 known skip** (`SmartReplayTest.compareAnonymousPeopleReplay`), 0 failures/errors, 43 suites |
| `:app:assembleDebug` | exit 0 (approved reduced-memory configuration); APK SHA-256 matches the installed build |
| Independent application review | **CONDITIONAL PASS** for the candidate; two acceptance-script-only defects found (AS-01, AS-02) |
| Acceptance-script corrections | Independently verified **PASS**; both scripts parse with 0 errors; the extended test passes and fails against the uncorrected script as expected |
| Source integrity | Corrected exact-source archive 383 entries, SHA-256 `B849F13622BD6D2C038F357B0180E74ABC36C097D3A287CE2673ECB1D7E29ECD`; all 383 entries byte-match the worktree; candidate root 4/4 and review 68/68 manifests verify; zero `app/` differences versus the reviewed candidate |
| Production installation | In-place `adb install -r` succeeded 2026-12-20 22:14:14–22:14:19 EST, exit 0; installed versionCode 53 / `2.10.2-r6-r12`; pulled APK byte-identical to the candidate; `firstInstallTime` 2026-05-24 11:57:42 preserved; **582/582** app-data files byte-identical before/after |
| Natural automatic startup | **Observed**: dream started at 22:24:59 EST from the normal five-minute idle settings with no manual launch; logcat `event=startup appVersion=2.10.2-r6-r12 buildCode=53` |

Evidence is retained under `working_files/reports/R6_R12_53_BUILD_20261220/`,
`working_files/reports/R6_R12_INSTALL_20261220/`,
`working_files/reports/R6_R12_53_ACCEPTANCE_SCRIPT_CORRECTION_20261220/`,
`working_files/reviews/R6_R12_53_INDEPENDENT_REVIEW-20261220.md` and
`working_files/reports/R6_R12_53_PHYSICAL_ACCEPTANCE_20261220-221540/`.

## Physical acceptance outcome (2026-12-20)

**Automated physical acceptance: FAIL by criterion — not PASS.** The owner-authorized run of
`Start-ScreenSaverPhysicalAcceptance.ps1` v2.1-r6-r12 stopped at qualification cycle 1 with the
mandatory volume criterion unmet, wrote
`working_files/reports/R6_R12_53_PHYSICAL_ACCEPTANCE_20261220-221540/ACCEPTANCE_REPORT.md`
(`STREAM_MUSIC is 36 after playback gate release, above maximum 35`) and exited before extended
monitoring and Phase 4. Cycles 2 and 3 and the 120-minute monitoring did not run. This record does
not report that automated run as passed.

Observed sequence (logcat/events evidence):

- HOME reset at 22:15:50; natural dream start detected at 22:24:59.995 (idle measured **550.0 s**
  against the configured **300 s** inactivity timeout; the roughly 250 s excess remains
  **unexplained/unconfirmed**). No manual dream launch, settings change or data reset was used.
- `STREAM_MUSIC` started at 54, target 35. `Prepare` recorded the reduction and the overlay was
  shown, updated and dismissed.
- A receiver override was detected (`ReceiverOverrideDetected: original=54 target=35 settled=53`).
  Sixteen guarded steps lowered 54 → 36. At step 16 the controller requested 36 and the bounded
  attempt reached its deadline with volume settled at 36: `Aborted: reason=timeout
  outcome=ABORTED_TIMEOUT target=35 actual=36 steps=16 durationMs=10843`.
- The playback gate released immediately (`PlaybackGate: musicAutostart=true videoAutostart=true
  outcome=ABORTED_TIMEOUT settled=36`). Playback continued as designed: two counted photo
  presentations were recorded during the session (`presentations.csv`); video rotation state was
  unchanged (cycle 3, seen 370).

Owner acceptance (owner-confirmed; not all captured by the stopped automated run):

- Owner confirmed satisfactory volume level, overlay appearance, Spotify playback, photo playback
  and video playback in normal operation of R6-R12 (53).
- Owner **explicitly accepts the one-point volume discrepancy** (settled 36 against target 35).
- Owner **waived** the remaining two startup qualification cycles and the two-hour (120-minute)
  monitoring run.
- Owner accepted R6-R12 as the final operational release on the basis of that successful playback
  despite the incomplete volume adjustment.

**DEF-029 is recorded as resolved and owner accepted** on that basis; see the
[defect register](../investigations/SPRINT_010_DEFECT_REGISTER.md).

## Accepted limitations and unverified items

- Settled startup volume can remain one step above the configured maximum when the bounded attempt
  times out or receiver feedback is asymmetric (36 vs 35 here). The discrepancy is accepted by the
  owner and no automatic top-up was added.
- The physical cause of the extra receiver decrement that triggered the earlier DEF-029 abort, and of
  the 550 s versus 300 s idle interval, are both unconfirmed. No source change was made for the idle
  timing; Android inactivity/screensaver scheduling on the TV was not instrumented.
- The automated physical run did not evaluate its Spotify, photo, video-within-60-s, overlay-dismissal
  and diagnostics-reconciliation criteria for cycles 2-3, and the two-hour monitoring (rotation
  coverage, memory, presentation and sequence reconciliation, Phase 4 System Health / Media rotation /
  recent media / D-pad / thumbnail checks and the HOME exit with guarded volume restoration) was not
  executed. Those observations are waived and are not claimed as verified.
- Overlay readability at normal viewing distance, audible Spotify content, actual video footage
  quality, guarded exit volume restoration and manual/external volume intervention were not formally
  instrumented. The owner confirmed satisfactory overlay, Spotify, photo and video playback in normal
  use.
- On-device `no_backup/screensaver-diagnostics.txt` export was still the older build-50 file at
  acceptance time; the new bounded history files and System Health panes were populated.
- DEF-027 (music did not start at screensaver start; intermittent, root cause unconfirmed) remains a
  diagnostic-coverage item rather than a closed defect. R6-R11/R6-R12 history records the honest start
  trigger, volume outcome, gate release, request phases and verification reads for future occurrences.
- The known R6-R11 second-I/O-failure recent-history recovery limitation remains accepted and was
  never exercised on the device.
- Emulator/instrumentation suites were not re-run for R6-R12. Retained evidence is host tests,
  independent review, production installation evidence and the physical run above.

## Recovery and rollback

- Previous operational release retained for recovery: **R6-R11 (52) `2.10.2-r6-r11`**, APK 25,229,293
  bytes, SHA-256 `53BCE815304B2927D451FD036560E1659E3F74246DE9D8A22B8CB35F1C3F0C8B`, preserved as
  `working_files/reports/R6_R12_INSTALL_20261220/previous-installed-52.apk` and as the
  `R6_R11_CORRECTION2-20261219-084051` candidate package.
- Rollback to version 52 would be a separately authorized downgrade with data/signing checks; Android
  may reject a lower version code. Never uninstall or clear application data as a routine upgrade or
  recovery step.
- Keep APKs, signing material and private configuration outside Git. A source checkout alone does not
  guarantee an identical signed APK.

## Release closeout cleanup (2026-12-21)

Owner-approved cleanup removed only generated or superseded local artifacts outside Git; about
435 MB was released. Deleted: Gradle intermediates, generated sources and caches under `app/build`
and `build/`, and one empty stray directory in the repository root; four byte-identical duplicate APK
pulls from older install reports; the superseded candidate packages `R6_R8_CANDIDATE_SINGLE_MAX-20261216-235735-445`,
`R6_R9_CANDIDATE-20261217-191006-721`, `R6_R9_CANDIDATE-20261217-193605-764`,
`R6_R10_CANDIDATE-20261217-231241-212`, `R6_R10_CANDIDATE-20261217-234242-288`,
`R6_R11_CANDIDATE-20261218-200737332`, `R6_R11_REPLACEMENT-20261218-225101219`; and the four
pre-build source checkpoint snapshots under `working_files/handover/` (superseded by Git history and
the exact-source archives). Historical records that still name those `working_files/candidates/`
paths describe builds whose local packages were removed at this closeout; their source is retained in
Git history (R6-R10 and earlier) or is superseded by the released R6-R12 source.

Retained: the final candidate package with the installed APK and exact source archive, the corrected
tooling evidence and manifest, the focused and full automated test XMLs and logs, all independent
review reports, the physical acceptance evidence, the R6-R11 (52) recovery APK and package, the
R6-R11 failed-startup investigation, earlier install/build reports and checksums, and all release
documentation. A deletion manifest is kept at
`working_files/reports/R6_R12_53_RELEASE_CLOSEOUT_20261221/cleanup-deleted.txt`.

## Related records

- [Installation and rollback runbook](../deployment/SONY_BRAVIA_INSTALLATION.md)
- [Current architecture](../architecture/CURRENT_ARCHITECTURE.md)
- [R6-R12 requirements](../requirements/SPRINT_012_BUILD_001_R6_R12.md)
- [R6-R12 acceptance record](SPRINT_012_BUILD_001_R6_R12_ACCEPTANCE.md)
- [Acceptance-script correction (AS-01/AS-02)](R6_R12_53_ACCEPTANCE_SCRIPT_CORRECTION.md)
- [Defect register](../investigations/SPRINT_010_DEFECT_REGISTER.md)


