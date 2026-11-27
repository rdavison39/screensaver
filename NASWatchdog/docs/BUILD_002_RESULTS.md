# NASWatchdog BUILD_002 completion report

Version 0.2.0, build 002, timestamp 2026-11-27 16:08:55 UTC.

BUILD_002 implements opt-in systemd NAS recovery, guarded Immich startup and runtime protection for the single Immich server. It persists Docker exec identities, recovery intents and maintenance mode. The monitoring-only default is preserved. This is a Windows-verified local build. Production was not contacted. The deployment and rollback scripts were syntax-checked and statically tested without being executed.

## Requirements and baseline

[Build 002](requirements/BUILD_002.md) is the byte-for-byte attachment with its end marker. [Build 001](requirements/BUILD_001.md) was restored from the original conversation with Markdown formatting normalization. It contains FR-001–013, all 40 test scenarios, AC-001–024 and its end marker. The [baseline audit and 40-scenario trace](BUILD_001_FINAL_VERIFICATION.md) records the original five gaps and their new assertions.

The expanded Build 001 suite passed **26 of 26** before corrective implementation. The final Windows Python 3.11.9 suite passed **44 of 44**, with **0 failed** and **0 skipped**. Bash syntax checks for both scripts passed. No live Docker, systemd, SMB authentication or service changes were part of the run. The [Build 002 trace](BUILD_002_TRACEABILITY.md) distinguishes injected and static evidence.

## Implementation decisions

- Use SQLite and local process leases for durable operation intent, maintenance and non-overlap. Key Docker exec tracking by daemon/container identity and persist the exec ID before start. A confirmed terminal exec or removal permits a fresh read. Uncertain operations remain blocked across watchdog restart.
- Mount only through the existing matching systemd unit. Validate target/source/type and reject unexpected or ambiguous mounts. Use explicit durable states, two confirming samples by default and retry delays of 60–300 seconds. Immich start attempts have a default 120-second cooldown and a maximum of three per rolling hour.
- Guard only `immich_server`, require observed restart policy `no`, explicit healthy dependencies, verified host storage and valid bind configuration. After startup require both container-side NAS evidence and healthy Immich. A missing or changed reference does not by itself justify a restart. A generic container read failure or quarantine also does not justify a restart without stale-bind evidence.
- Retain status schema 1 with additive recovery diagnostics and preserve the legacy top-level monitoring-only mode value. Report recovery actions and observed monitoring recoveries separately. Use a local Unix Docker socket and daemon-reported API version without hardcoding a newer release.
- Prepare a managed release installer, Compose-only override for Immich, service file and rollback options. No dependency container restart policies are altered by those scripts. Deploy starts in monitoring-only. Privileged local Docker/socket and systemd access is documented rather than claiming sandbox isolation.

See [recovery state machine and operations](architecture/RECOVERY.md) and [planned production verification](BUILD_003_LIVE_PLAN.md).

## Synthetic JSON samples

- [Healthy](examples/build002/healthy.json)
- [Confirmed NAS outage and Immich protection](examples/build002/outage.json)
- [Successful automatic recovery after fresh evidence](examples/build002/recovery.json)
- [Maintenance](examples/build002/maintenance.json)

## Acceptance

PASS below means the local deliverable or local test evidence was verified. Production execution is separately **NOT VERIFIED**.

| Criterion | Result | Local evidence |
| --- | --- | --- |
| AC-001 | PASS | Original Build 001 requirements restored |
| AC-002 | PASS | Five baseline test gaps covered |
| AC-003 | PASS | Baseline regressions pass |
| AC-004 | PASS | Exec quarantine reconciles confirmed exit |
| AC-005 | PASS | Exec state persists |
| AC-006 | PASS | Same-name replacement isolated |
| AC-007 | PASS | Systemd-only mount recovery |
| AC-008 | PASS | Guarded Immich startup |
| AC-009 | PASS | Confirmed runtime storage protection |
| AC-010 | PASS | Verified stale-bind recovery |
| AC-011 | PASS | Durable recovery state machine |
| AC-012 | PASS | Bounded retry backoff |
| AC-013 | PASS | Restart cooldown/rate limits |
| AC-014 | PASS | Durable maintenance |
| AC-015 | PASS | Backward-compatible monitoring-only default |
| AC-016 | PASS | Dry-run proposals |
| AC-017 | PASS | Persistent attempt and recovery counters |
| AC-018 | PASS | Extended status JSON |
| AC-019 | PASS | Structured lifecycle and action logs |
| AC-020 | PASS | Deployment artifacts prepared |
| AC-021 | PASS | Rollback artifacts prepared |
| AC-022 | PASS | All automated regression tests pass |
| AC-023 | PASS | Build 003 live plan documented |
| AC-024 | PASS | ScreenSaver changes preserved |
| AC-025 | PASS | Changes confined to NASWatchdog |
| AC-026 | PASS | No production deployment |
| AC-027 | PASS | No commit or push |
| AC-028 | PASS | 0.2.0 / 002 identity |
| AC-029 | PASS | Requirements-to-test traceability |
| AC-030 | PASS | Completion report |

## Inventory and Git

- Updated `.gitignore`, `AGENTS.md`, `README.md`, `CHANGELOG.md`, `systemd/README.md` and `docs/requirements/BUILD_001.md`.
- Added `config/watchdog.recovery.example.json`, `scripts/deploy.sh`, `scripts/rollback.sh` and `systemd/nas-watchdog.service`.
- Updated `src/nas_watchdog/{VERSION,__main__.py,config.py,docker.py,monitor.py}`. Added `engine.py`, `journal.py` and `recovery.py` under the same package.
- Updated `tests/support.py` and `tests/integration/test_monitor.py`. Added `tests/integration/test_baseline_verification.py`, `tests/integration/test_recovery_cli.py` and `tests/unit/test_recovery.py`.
- Added `docs/requirements/BUILD_002.md`, `docs/BUILD_001_FINAL_VERIFICATION.md`, `docs/BUILD_002_TRACEABILITY.md`, this report, `docs/BUILD_003_LIVE_PLAN.md`, `docs/architecture/RECOVERY.md` and four JSON samples in `docs/examples/build002/`.

`main` remains at `6ae373e`. NASWatchdog remains untracked within the parent repository. Staged and unstaged ScreenSaver fingerprints matched the baseline and pre-existing untracked ScreenSaver paths were preserved. No commit, push, production configuration change, or production deployment occurred.

## Outstanding live validation and operating limits

Actual Pi Docker Engine API and systemd mount properties are unverified. Mount authentication failures are surfaced as failed or uncertain systemd outcomes. TCP reachability alone does not establish authentication. The startup guard expects a pre-existing managed container, Docker health checks and consistent use of the Compose override for later manual container recreation. A changed daemon identity, unresolved systemd job, or uninterruptible CIFS can leave recovery blocked for operator review. Tests do not establish timing, Linux namespace behavior, or safe privilege reduction on production.

For BUILD_003 review, start with production read-only preflight and verify the actual service keys, Docker API, dependency health, mount identity and rollback artifacts before enabling anything. Then approve each disruptive scenario separately and use the documented rollback criteria. BUILD_003 was not started.
