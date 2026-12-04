# Sprint 006 BUILD_003 — integrated Smart Rotation release candidate

Version 2.6.0 (29), proposed release identity. Base: 6ca3914871481ff4307e3c6617bf9e151220a439 (Sprint 5 accepted). BUILD_001 is development-accepted; BUILD_002 is closed as an experiment, not an accepted blur classifier. The owner approved proceeding with Smart Rotation only on December 3, 2026. No blur exclusion, quality index, new server process, manual hide or restoration is included. The 45-image holdout remains sealed. Preserve the original rotation mode on upgrade; Smart is opt-in.

## Candidate changes
- Carry all 18 verified BUILD_001 source files forward. Update version/build identity. Preserve original documentation as historical evidence.
- SR-R06: search past initial candidate window before relaxing diversity constraints; skip parents whose minimum rank cannot improve the current choice. Keep same-known-duplicate pairing prohibition. Add regression fixture. Worst-case scan cost remains a device acceptance risk.
- SR-R05: surface SQLite history write errors in diagnostics. Add transaction rollback/recovery instrumentation test. This does not guarantee crash-proof persistence or recover lost writes.
- SR-R01: keep the hybrid fairness mechanism and 60% long-term coverage as a stretch goal. Report fresh replay metrics; do not claim a starvation proof from finite runs.

## Acceptance gates (not yet passed)
1. Build isolated candidate from verified base. Run full Android host tests with anonymous replay (5 seeds; 4 scenarios; 4 horizons), full existing PhotoMailer tests, assemble debug and instrumentation APKs; confirm signatures and application version. All prior mandatory acceptance criteria remain, with long-run 60% aspirational. A missing replay or failed test blocks installation.
2. Review actual output and approve installation separately. Use ADB upgrade only, no uninstall or data clearing. Preserve verified Sprint 5 recovery APK and signing compatibility. If device policy prevents safe downgrade, stop; do not remove app or data to force rollback.
3. Execute instrumentation on explicitly selected Bravia (two SmartStore tests and any other existing tests); check settings navigation, modes, presets, actual People refresh, persistent history across restart, cache/offline fallback, sparse source, single/dual layout, divider, frame/motion, pause/resume, 20-display navigation, metadata, emailing and automatic launch. Record device memory/cadence and errors. No Immich/Pi writes or service restarts from scripts. No test email without owner action.
4. Owner acceptance precedes production source changes, commit/tag/push. Record any unresolved defects; update final acceptance and next sprint handover. Do not treat compile/host success as TV acceptance.
