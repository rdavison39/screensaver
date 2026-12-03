# Sprint 5 final acceptance record — December 3, 2026

## Evidence
- BUILD_001: physical remote navigation feasibility confirmed; other buttons normal per owner.
- BUILD_002: 56 Android host tests passed, all 13 physical checklist items reported working.
- BUILD_003: 61 Android host tests passed, Pi installer reported 12 Python tests passed and service active. Test email received. Photo emails initially failed; server trace showed no recorded photo POST.
- BUILD_003A: 63 Android host tests passed (15 suites, zero failures, errors or skips). Installed version 2.5.2/27. Android trace showed photo POST completed HTTP 200; Pi recorded photo email at 09:37:33 local, Gmail accepted 1 of 1. Owner confirmed receipt and reported all final functional tests working, including extended history, divider, multiple recipients and dual-photo emailing. This is aggregate owner acceptance, not independent observation of each test.
- Trace-enabled mail server: 12 simulated Python tests rerun at closeout and passed. Server byte identity to live deployment is a closeout preflight requirement.
- Memory snapshot at 09:42:08: current process PSS 227487 KiB; native heap 81495 KiB; graphics 62588 KiB; system available 662016 KiB of 2369656 KiB; swap free 0 of 102396 KiB; app swap PSS 48 KiB. Older process logged history trim to six at 09:06:05. Dream bound, non-test, not waking.

## Deferred or not separately evidenced
- Extended several-hour memory trend, system swap pressure, repeated trimming frequency.
- Detailed edge cases from original checklists (e.g. every offline/refresh transition, malformed or oversized live attachments, refusal/duplicate/cancel cases, certificate mismatch, power/sleep behavior and pressure recovery). Simulated tests are not live acceptance of these cases.
- Git publication, APK recovery copy, and execution of corrected collector are administrative closeout tasks. No claim of full device instrumentation testing.

Functional acceptance reported by owner; no new build or automatic deployment authorized. Keep original APK, private configuration and signing material separately from Git.
