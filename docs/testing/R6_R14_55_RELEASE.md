# ScreenSaver R6-R14 (55) final release record

Date: 2026-12-22. Application `ca.thedavisons.screensaver`, version **2.10.4-r6-r14**, versionCode
**55**. This is the **installed, owner-accepted operational release**. The installed Sony Bravia
build is the independently reviewed candidate `working_files/candidates/R6_R14_55_CANDIDATE-20261222-142641/`,
APK **24,623,181 bytes**, SHA-256
**`a0da37db4d710f67cec4a22c1a52b852a7b8e8898a0b00040b76088617a9de5a`**, v2 signed with the certificate
retained since R6-R8 (`a4209209ae31461cfca8cae3d6493998a583afb9346e946d3ca5910f23ffc564`). Candidate,
exact source, manifests, logs, review and acceptance evidence remain under excluded local
`working_files/`. This tracked record contains sanitized release facts; it does not contain keys,
credentials or private device data.

## Version history

| Milestone | Release contribution |
| --- | --- |
| R6 through R6-R11 | System overview/health, video discovery and preparation, strict no-repeat video rotation, startup-volume and recovery work, bounded diagnostics. |
| R6-R12 (53) | Final operational release then: best-effort startup volume, transient target/current overlay, playback independence. See [R6-R12 record](R6_R12_53_RELEASE.md). |
| R6-R13 (54) | DEF-030 Spotify playback monitoring and bounded recovery (original candidate and Correction R1 **FAILED** independent review and must not be installed; **Correction R2** independently reviewed PASS). See [Correction R2 record](R6_R13_54_CORRECTION_R2.md). |
| R6-R14 (55) | **Current release.** DEF-031 video rotation reliability and DEF-032 Spotify diagnostic-ordering race; carries the R6-R13 Correction R2 source. |

Earlier milestone documents remain historical; they are not current operational instructions where
they conflict with this record.

## What changed in R6-R14

1. **Video rotation cadence (DEF-031).** A missed due boundary or failed attempt no longer resets the
   photo cadence: `VideoCadence.boundaryMissed()` keeps the video due across fallback photographs and
   counts them; only a presented video, a settings/source change or teardown resets the cadence.
2. **Bounded prepared reserve.** `VideoReserve` keeps up to two automatic plans ahead of the active
   plan with one preparation job at a time; `chooseReserve` prefers a ready entry, adopts the plan's
   prepared window without redrawing it, and promotes a ready entry after a failure or at a due
   boundary while keeping a slow plan. Test modes keep their own single ahead path.
3. **Relocated automatic segments.** `VideoPrepClient.resolvedSegmentStart` accepts a relocated
   automatic segment with its actual start and learns the measured source duration; saved replay
   still requires its start and fixtures keep the service start. `requireExactWindow` was removed.
4. **Bounded cache and diagnostics.** Clip cache allowance covers the reserve
   (`CLIP_LIMIT * (VIDEO_RESERVE_AHEAD + 2)`) with stale-clip cleanup; new events
   (`opportunity_fallback`, `reserve_dropped`, `reserve_substituted`, `reserve_promoted`,
   `segment_relocated`, asset/`reserve=` details) and System Health session rows for prepared reserve,
   substitutions and relocated segments.
5. **Spotify diagnostic ordering (DEF-032).** `SpotifyPlaybackMonitor.persist` takes its watchdog
   snapshot and submits the monitor record and overlay text under the same `dispatchGate` used by the
   command commit and lifecycle transitions (the sink only enqueues; no I/O under the gate). Command
   eligibility, recovery confirmation, the 120-second ownership window and terminal guards are
   unchanged.

Carried unchanged from R6-R13 Correction R2: Spotify monitoring and bounded recovery (DEF-030),
startup volume, photo/smart/shuffle rotation, video duration and slow-motion ending, settings
schema and the Pi `VideoPrep` service (no Pi source or deployment change).

## Defect closeout

| ID | Resolution |
| --- | --- |
| DEF-030 | Spotify monitoring and bounded recovery implemented in R6-R13 Correction R2 and carried into R6-R14; the R6-R13 regression suites were re-verified in R6-R14 (366 passed, one known skip); owner confirmed sound and volume control working. Individual Spotify acceptance scenarios were not individually tested; operational acceptance granted by the owner. |
| DEF-031 | Video rotation reliability corrected and installed; owner confirmed videos playing every other photo as configured and video playback working. The formal 30-minute diagnostic run and the ≥95% scheduled video opportunity target were not independently measured. The unexplained historical Pi preparation timeout remains a known limitation, not a resolved root cause. |
| DEF-032 | Dispatch-gated diagnostic snapshot and enqueue correction; the intermittent R6-R13 race test and full regression pass; independent review confirmed the correction. |

## Verification

| Check | Result |
| --- | --- |
| Focused host tests | `R6R14VideoRotationTest` 17/17 passed; R6-R13 suites (22 + 6 + 16 + 12) pass |
| Full host regression | **48 suites / 367 tests: 366 passed, one known skip** (`SmartReplayTest.compareAnonymousPeopleReplay`), **0 failures/errors** |
| Independent review | **CONDITIONAL PASS for owner-authorized physical acceptance testing**; no demonstrated installation blocker (`working_files/reviews/R6_R14_55_INDEPENDENT_REVIEW-20261222.md`). This is not an unconditional independent pass. |
| Candidate integrity | APK SHA-256 `a0da37db4d710f67cec4a22c1a52b852a7b8e8898a0b00040b76088617a9de5a`; exact source manifest and ZIP 272 entries (272/272 worktree matches); root `SHA256SUMS.txt` 83/83 verified |
| Installation on Sony Bravia | In place on 2026-12-22; **installation and version verification PASS** (versionCode 55 / `2.10.4-r6-r14`) |
| Owner operational acceptance | **Granted 2026-12-22** (see below) |

Preserved evidence: candidate package `working_files/candidates/R6_R14_55_CANDIDATE-20261222-142641/`
(including `review/BUILD_REPORT.md`, `review/CHANGED_FILES.md`, `review/junit/`, `review/logs/`,
`review/emulator/`, `review/initial/`, `review/device-sample/`), build evidence
`working_files/reports/R6_R14_VIDEO_ROTATION_20261222_BUILD_20261222-141954/`, device diagnostic
sample `working_files/reports/R6_R14_VIDEO_ROTATION_DIAGNOSTICS_20261222/`, initial test failure
evidence `working_files/reports/R6_R14_VIDEO_ROTATION_20261222/initial/`, the independent review and
the R6-R13 Correction R2 recovery candidate.

## Owner operational acceptance (2026-12-22)

The owner installed R6-R14 (55) `2.10.4-r6-r14` on the Sony Bravia on 2026-12-22, confirmed
installation and version verification, and confirmed that:

- Videos are playing every other photo as configured.
- Video playback is working.
- Sound is working.
- Volume control is working.
- The screensaver is operating satisfactorily.
- Release closeout is authorized.

This is **owner operational acceptance**, not an independently measured acceptance run. The following
remain **unmeasured / not individually tested** and are not reported as verified:

- The formal 30-minute diagnostic playback run.
- The ≥95% scheduled video opportunity target.
- Individual Spotify acceptance scenarios (startup playback, recovery on interruption, owner pause
  suppression, System Health Spotify rows) as separate reported tests.
- Pi CPU/memory/thermal observation during an extended run.

## Accepted limitations and unmeasured items

- The reason one Pi `VideoPrep` job exceeded its 40-second budget in the 2026-12-22 device sample is
  not established; the bounded reserve limits its effect. This is retained as a known limitation, not
  a resolved root cause.
- Immich metadata duration may exceed the measured stream duration; the first occurrence of an asset
  may be relocated to the source start (accepted and then learned).
- The 17 new video tests exercise cadence/reserve/segment policy helpers; they do not instantiate the
  Android dream orchestration. Physical playback reliability is established by owner operational
  use, not by an independent 30-minute measurement.
- An exhaustive concurrency proof for the DEF-032 dispatch gate is not claimed; the specific race
  test and the full regression pass.
- The independent review remains a **CONDITIONAL PASS**; it is not rewritten as an unconditional
  independent pass.
- Emulator smoke verified settings launch and version identity only; video rotation and Spotify were
  not accepted on the emulator.

## Recovery and rollback

- Previous installed build retained for recovery: **R6-R13 (54) Correction R2 `2.10.3-r6-r13`**, APK
  25,334,631 bytes, SHA-256
  `61AA3CE11DB8674A44C2545575BE86B7738892772A44FB92A1A71759DC34BEE8`, preserved as
  `working_files/candidates/R6_R13_CORRECTION_R2-20261222-105610/`.
- Earlier releases retained: R6-R12 (53) `2.10.2-r6-r12` candidate and R6-R11 (52) recovery APK.
- Rollback would be a separately authorized downgrade with version-code, signing and data
  compatibility checks. Never uninstall or clear application data as a routine upgrade or recovery
  step. Keep APKs, signing material and private configuration outside Git.

## Related records

- [Installation and rollback runbook](../deployment/SONY_BRAVIA_INSTALLATION.md)
- [Current architecture](../architecture/CURRENT_ARCHITECTURE.md)
- [R6-R14 requirements](../requirements/SPRINT_014_BUILD_001_R6_R14.md)
- [R6-R14 traceability](SPRINT_014_BUILD_001_R6_R14_TRACEABILITY.md)
- [R6-R14 correction record](R6_R14_55_VIDEO_ROTATION.md)
- [DEF-031 investigation](../investigations/DEF_031_VIDEO_ROTATION_RELIABILITY_20261222.md)
- [R6-R13 Correction R2 record](R6_R13_54_CORRECTION_R2.md)
- [Defect register](../investigations/SPRINT_010_DEFECT_REGISTER.md)

