# R6-R6 traceability and acceptance

| Requirement | Automated evidence | Physical status |
| --- | --- | --- |
| DEF-020 automatic recovery | Source trace, persisted six-hour unsupported-input quarantine, bounded transient retry and R5 rotation regression. Final Android XML in handback. | Pending. Record a meaningful automatic video sequence on Sony, count attempted/prepared/presented, and compare unavailable reasons. The precise prior failure trigger remains unverified. |
| DEF-020 preserve photographs and rotation | Existing R5 photo and rotation tests in full regression. | Pending continued playback through a service interruption at an approved test window. |
| DEF-021 default 35 cap | StartupVolumePolicyTest covers 50 to 35, 25 to 25 and never raise. Sony read-only AudioManager reported media range 0?100 on HDMI ARC. | Pending displayed volume and mute on real TV during automatic and manual launch. |
| DEF-022 no upward fade | Removed scheduled fade writes, applied policy at dream start, retained remote key forwarding and guarded restoration. Full Android regression. | Pending remote volume and mute during first 15 seconds, Spotify connection/retry and safe exit. |

R5 archived service source is byte identical to the candidate service source. No service deployment is required. Android emulator and physical acceptance were not run in this build.

## Review correction tests

R6R6ReviewTest covers 3,607 quarantined synthetic assets, encode/decode restart persistence, expiration, strict cycle rollover, transient unseen reservation, persisted migration on a preference proxy, and single-claim volume ownership with manual adjustment. Android compilation and full suite counts are recorded in the corrected receipt. Physical checks remain pending.
