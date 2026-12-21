# R6-R12 (53) acceptance-script tooling correction (AS-01, AS-02)

Date: 2026-12-20. Scope: **tooling and documentation only**. Origin: independent review
`working_files/reviews/R6_R12_53_INDEPENDENT_REVIEW-20261220.md` (CONDITIONAL PASS; two material
acceptance-script defects). The reviewed application candidate
`working_files/candidates/R6_R12_CANDIDATE-20261220-151946/` and its APK remain byte-for-byte
unchanged: APK SHA-256 `6D60F10ECB5FC16E135B611F39EF634AE1D49BA450E732AC0A2F3A9A5EF12326`.
There is no Android source change, no Gradle run, no rebuild or re-sign, no installation, no
Pi change, no history reset and no commit or push.

## AS-01 — stale R6-R11 version validation

- **Defect:** Phase 4 compared the System Health header against `2\.10\.2-r6-r11` while the installed
  build renders `BuildConfig.VERSION_NAME` = `2.10.2-r6-r12` (`TvSettingsShell.kt:51`). A full run
  therefore produced a false `FAIL/UNVERIFIED` completion row and an overall FAIL; the report line
  also named `2.10.2-r6-r11`.
- **Correction:** production helper `Test-HealthVersionLabel` matches `2\.10\.2-r6-r12`, Phase 4 calls
  it, and both the result evidence and the report text name `2.10.2-r6-r12`. No `2.10.2-r6-r11`
  version label remains in the script.

## AS-02 — Phase 3 statistics baseline and event window alignment

- **Defect:** the cumulative-stats baseline (`$statsBase`) and baseline timestamp were captured in
  Phase 1, but `$windowEvents`/`$windowSeen` were cleared at the start of every qualification cycle.
  Phase 3 deltas therefore spanned three qualification cycles plus monitoring while observed events
  covered only cycle 3 plus monitoring; the counter-consistency criterion failed and Phase 3
  deltas/percentages were skewed. `$preBaselineEntries` could never be non-zero.
- **Correction:** immediately after the `-StartupOnly` early exit and before monitoring starts, the
  script now captures:
  - monitoring cumulative stats (`$statsMonitorBase`) and video rotation state (`$videoMonitorBase`);
  - the device baseline timestamp (`$monitorBaselineDeviceSec`/`$monitorBaselineMs`) and host time;
  - a monitoring boundary (`Get-MonitoringEventBoundary`) whose sequence comes from the baseline
    stats `ls` (last sequence) with a device-timestamp fallback for legacy entries without a sequence.
  Phase 3 delta calculations (`$deltaP`…`$deltaNc`, plus report-only `pr` and video not-counted deltas)
  use the monitoring baseline. New helpers `Test-MonitoringEvent` and `Split-MonitoringWindow` divide
  observed events into monitoring and qualification sets; only monitoring events feed Phase 3
  observed counts, sample CSV counters, sequence-gap checks, reconciliation and category report rows.
  Phase 2 startup criteria and report rows use the saved qualification events. Reconciliation is
  sequence-exact (presentation delta equals monitoring-window events; photo and video counters each
  reconcile), eliminating the clock-boundary race and the qualification mismatch.

## Preserved behaviour

`-StartupOnly` still exits after three qualifying cycles before any monitoring baseline. Fail-fast
`Write-StartupFailureReport` still writes the immediate failure report and exits 1 before the baseline
and monitoring. The three-cycle loop, HOME idle reset, six mandatory criteria, monitoring duration
and Phase 4 checks are otherwise unchanged (Phase 4 version check corrected by AS-01).

## Verification

- `Test-Start-ScreenSaverPhysicalAcceptance.ps1` is extended and passes (exit 0): existing
  startup-only/fail-fast assertions, AS-01 label checks (accepts R6-R12, rejects R6-R11 and empty,
  rejects any remaining stale label, verifies Phase 4 wiring and report labels), a simulated
  **three-startup qualification followed by extended monitoring** (three cycles then five monitoring
  events; monitoring window excludes the three qualification events; `delta p`, photo and video
  counters reconcile; invariant holds; the pre-correction Phase 1 comparison is demonstrated to
  mismatch), sequence/timestamp boundary cases, and production wiring/phase-order checks.
- `Start-ScreenSaverPhysicalAcceptance.ps1` parser: 0 errors. The extended test is run against the
  reviewed (uncorrected) script too and fails as expected, demonstrating detection.
- The identical test run output, script parser check, diff and corrected exact-source archive manifest
  are retained under `working_files/reports/R6_R12_53_ACCEPTANCE_SCRIPT_CORRECTION_20261220/`.
- Not executed: live TV acceptance (script is static/read-only tested only). Physical acceptance
  remains unexecuted; DEF-029 remains open on the device.

## Changed files (tooling/documentation only)

- `tools/diagnostics/Start-ScreenSaverPhysicalAcceptance.ps1` (v2.1-r6-r12)
- `tools/diagnostics/Test-Start-ScreenSaverPhysicalAcceptance.ps1`
- `docs/testing/SPRINT_012_BUILD_001_R6_R12_ACCEPTANCE.md`
- `docs/testing/R6_R12_53_ACCEPTANCE_SCRIPT_CORRECTION.md` (new)
