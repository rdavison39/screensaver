# Sprint 6 and 7 development checkpoint

Status: development backup, not a completed release. This record supersedes earlier candidate instructions prohibiting source publication only for the owner-authorized checkpoint. It does not waive remaining acceptance checks.

- Protected accepted baseline: Sprint 5 BUILD_003A, 2.5.2 (27), tag `SPRINT_005-complete`, commit `6ca3914871481ff4307e3c6617bf9e151220a439`.
- Sprint 6 BUILD_003, 2.6.0 (29): 70 host, 12 PhotoMailer and 2 physical database tests passed. Five-seed replay: 100% event coverage and 16.484% photo repeats at 10,000 slots, zero duplicate-window repeats; 48.452% individual coverage at 50,000 vs 60% aspirational target. No permanent-starvation proof.
- Sprint 7 BUILD_001, 2.7.0-dev1 (30): 29 targeted host tests passed; application and instrumentation APKs compiled and signing and manifest verified. Installed version confirmed by live diagnostic. Sprint 7 instrumentation execution result, physical UI acceptance and full final regression not yet supplied.
- Live diagnostic collected December 3, 2026: 47,304 eligible photos, 3,254 parent events, 3,817 child groups, 365 successful displays, 365 unique photos and 365 unique events, zero photo repeats, duplicate-group repeats and cooldown/rolling overrides. Reported 100% different-event dual displays (denominator not reported). Metadata refresh complete, connected, four offline displays. Initial operational evidence, not long-term acceptance.
- Sprint 6 BUILD_002 experimental blur classifier: 69 calibration photos, 1/6 rejected detected in fit, 0/6 leave-one-out; no protected photos flagged. Holdout untouched as reported. Automatic exclusion deferred. Experimental tools in `tools/photo-quality/experimental-sprint-006` are not production features and require separately retained local calibration data.
- Outstanding: physical UI and remote navigation, settings preservation, interactive playback, automatic launch, restart persistence, controlled offline recovery, sustained fairness/performance and final Sprint 7 regression and release acceptance. Keep development checkpoint tag distinct from completion tags.

## Recovery

The checkpoint is based on the verified 24-file Sprint 7 cumulative source manifest. The approved UI prototype and experimental blur tooling are included for reproducibility. Raw private evidence, photos, credentials, signing keystore, binary APKs, datasets and build caches are deliberately kept outside Git in private storage. The permanent ScreenSaver release archive contains the verified Sprint 5/6 APKs and development checkpoint ZIP; verify the Sprint 7 candidate APK remains archived separately. Back up the signing keystore privately and retain the original anonymous replay fixture and calibration data if available. The checkpoint ZIP does not contain those datasets.

APK SHA-256 values:

- 2.5.2 (27): `BA9D1AE16AEF1CE471487DC812B3A602825B1EB7F411A110BFBBC108CB206CB7`
- 2.6.0 (29): `60CC6EBE9FAA11124F0FD45EBAFB6C6385B72AC675303B798DA1630C6CDDC6BF`
- 2.7.0-dev1 (30): `7B45720054732ED908F5F5A689593F252B4B9599095B5EBAFD4C6714C20D5FBC`

No new compilation or device testing is implied by the Git checkpoint.
