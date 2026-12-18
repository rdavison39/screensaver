# SPRINT_010_BUILD_001_R6_R10 — DEF-025 video rotation correction (approved)

Version **2.10.1-r6-r10 (51)**. Baseline is the installed, independently reviewed R6-R9 (50)
replacement candidate exact source archive, SHA-256
`F0CAF35337064B3A5E556E7C58C0BCBF58CD418DFA1D60A69D9C27151121E3B2`
(`R6_R9_CANDIDATE-20261217-193605-764\private\R6_R9_EXACT_SOURCE.zip`, 227 entries).
Target package remains `ca.thedavisons.screensaver`, service `.MyDreamService`.

Defect **DEF-025** (High, playback — automatic video rotation stalled at the cycle tail).
Read-only investigation: `working_files\reports\R6_R9_VIDEO_REGRESSION_20261217\INVESTIGATION_REPORT.md`.
Owner approved the R6-R10 scope (requirements 1–9) on 2026-12-17.

## Approved requirements

1. Persist automatic `below_minimum` video rejections in the existing bounded six-hour
   quarantine (`VideoSpanStore.markIncompatible`) instead of the session-only
   `videoDurationRejected` set, so short tail assets cannot return as fresh every dream session.
2. Add `input_budget` to the existing bounded failure deferral policy
   (`VideoRecoveryPolicy.shouldDefer`, three failures, 30-minute deferral).
3. Preserve strict no-repeat rotation, reservation/commit rules and all existing photo/video history.
4. Preserve the R6-R9 startup volume correction and DEF-024 safeguards without modification.
5. Verify quarantine and deferral expiry cannot recreate an indefinite cycle-tail stall;
   expired assets are retried and re-quarantined/re-deferred by the same bounded rules.
6. Verify stale capability proof cannot create a circular dependency where presentation is
   required for rollover while rollover is required for presentation; the existing background
   seen-asset preparation probe supplies proof without presenting or advancing the cycle.
7. Review all existing video preparation and handoff/playback failure reasons for equivalent
   rotation-blocking gaps (`SPRINT_010_BUILD_001_R6_R10_FAILURE_REVIEW.md`).
8. Address confirmed equivalent gaps within the existing recovery architecture:
   - infrastructure/service/transport/upstream faults keep the existing global hold and never
     penalise assets or commit a cycle;
   - confirmed measured/asset incompatibility reasons quarantine (six hours);
   - remaining asset-specific preparation/handoff/playback faults defer after three failures
     (30 minutes).
9. Preserve continuous video testing (Settings continuous test) and keep it from altering
   automatic rotation history or recovery state.

## Implementation summary

| Area | Change | Location |
| --- | --- | --- |
| Failure policy | Added `VideoRecoveryAction`, expanded infrastructure set, added quarantine set (`below_minimum`, `shorter_than_cap`, `unsupported_container`, `video_stream_missing`, `unsupported_video`), added `input_budget` and reviewed asset-specific handoff/playback reasons to bounded deferral, added `failureAction(reason, failures, tracked)` | `app/src/main/java/ca/thedavisons/screensaver/VideoRecoveryPolicy.kt` |
| Service wiring | `noteRotationFailure` now applies `QUARANTINE` via `markIncompatible` and `DEFER` via `markDeferred`; infrastructure and untracked plans unchanged | `app/src/main/java/ca/thedavisons/screensaver/MyDreamService.kt` |
| Version | versionCode 51, versionName `2.10.1-r6-r10` | `app/build.gradle.kts` |
| Tests | Focused R6-R10 regression suite (`R6R10VideoRecoveryTest`) | `app/src/test/java/ca/thedavisons/screensaver/R6R10VideoRecoveryTest.kt` |

Unchanged: `VideoRotation.kt`, `VideoSpanStore.kt` storage format, `VideoQuarantine.kt`,
`VideoPreparation.kt`, `VideoPrepClient.kt`, settings, startup volume files
(`StartupVolumeController.kt`, `StartupVolumeFlow.kt`, `SpotifyVolumeController.kt`,
`StartupVolumePolicy.kt`) and Spotify/photo paths. No settings migration or user-facing
setting change. Six-hour quarantine and 30-minute deferral bounds are preserved.

## Verification and acceptance criteria

- Focused `R6R10VideoRecoveryTest` covers: all seven currently failing tail assets with
  representative failures; persistent `below_minimum` quarantine across dream sessions;
  `input_budget` deferral threshold; mixed quarantined/deferred tail; quarantine and
  deferral expiry; recent and stale capability proof; successful rollover into the next
  cycle; no premature repeats/falsely recorded presentations; preservation of existing
  rotation history; unavailable VideoPrep service and recovery; continuous/forced plans
  cannot alter automatic rotation state; startup gate regression protection.
- Existing targeted suites remain green: `StartupVolumePolicyTest`,
  `StartupVolumeControllerTest`, `R6R9CecVolumeTest`, `R6R6ReviewTest`, plus video
  recovery suites `R6R7VideoRecoveryTest`, `R6R7ReviewRecoveryTest`, `VideoPreparationTest`.
- Full host regression `:app:testDebugUnitTest --rerun` exit 0; `:app:assembleDebug` exit 0
  using the existing reduced-memory configuration.
- Candidate R6-R10 (51) with APK, checksums, exact source archive, test evidence and
  handover under `working_files`; ready for independent review.

## Scope exclusions

No rotation history reset, settings change, Raspberry Pi modification, TV install,
deployment, commit or push. Do not weaken strict rotation or disable the startup gate.
Physical TV acceptance requires separate owner approval after independent review.

## DEF-026 independent-review correction (replacement R6-R10 (51) candidate)

Independent review `working_files\reviews\R6_R10_51_INDEPENDENT_CODE_REVIEW-20261217.md`
FAILED the first R6-R10 candidate on **DEF-026 (High): production transport-to-recovery
classification**. `VideoPrepClient.call` mapped socket/interrupted I/O timeouts to asset
`timeout`, `responseError` mapped generic HTTP 500 to `service_protocol`, and
`download_failed`, playback `network_error` and `stall` were asset-deferred; a service
outage could defer healthy fresh videos and falsely enable rollover.

Owner-directed replacement scope (requirements 1–10):

1. Preserve the existing candidate and create a pre-edit checkpoint.
2. Correct the production transport-to-recovery classification in `VideoPrepClient.kt`
   and use a shared production recorder (`VideoRotationRecovery`) in `MyDreamService`.
3. Socket timeouts, interrupted call/read timeouts, HTTP 5xx/408, generic protocol errors,
   failed clip downloads/I/O, service-side cancellations and playback connection/stall
   faults use the existing global recovery hold (`VideoFailures.defer` 5 s) instead of
   individual asset failure counters.
4. Distinguish transport/client preparation timeouts (`transport_timeout`) from confirmed
   asset-specific server job failure reason `timeout` (still bounded deferral after three).
5. Infrastructure failures cannot defer, quarantine or otherwise penalise healthy assets
   or advance rotation history.
6. Automatic video playback resumes after infrastructure recovery and global-hold expiry.
7. The DEF-025 correction for all seven observed cycle-tail assets is preserved
   (`below_minimum` quarantine; `input_budget`, `segment_validation_failed`, `timeout`
   bounded deferral).
8. Regression tests drive the actual production mapping functions and shared recovery
   recorder, not duplicated policy models.
9. Tests cover repeated infrastructure failures, mixed infrastructure/asset failures,
   recovery after outage and preservation of strict rotation/history.
10. Startup volume correction, DEF-024 safeguards, Spotify, settings and all rotation
    history remain unmodified.

Acceptance: targeted tests, full host regression and `:app:assembleDebug` pass with the
reduced-memory configuration; replacement candidate has fresh APK checksums, exact source
and test evidence; previous candidate is preserved and marked SUPERSEDED; requirements,
traceability, defect register (DEF-026), CURRENT_STATUS and handover updated. No install,
deployment, Pi changes, history reset, commit or push.
