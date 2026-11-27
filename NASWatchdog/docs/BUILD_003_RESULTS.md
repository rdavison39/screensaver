# NASWatchdog BUILD_003 production checkpoint

Version 0.3.0, build 003, built 2026-11-27 16:29:43 UTC. The Phase A–D deployment is monitoring-only. The release was installed on the Pi and observed against the real WD My Cloud NAS and Immich 2.7.5. Phase E and Phase F require separate authorization.

**Latest checkpoint:** Phase E and Tests A–G passed. Production is healthy in automatic recovery mode with maintenance off. Test H requires the operator's supported NAS restart. Test I depends on Test H passing.

## Phase A — baseline

| Item | Observed result |
| --- | --- |
| Access | Existing SSH credentials and verified host key, noninteractive sudo available |
| Runtime | Python 3.11.2, systemd 252.39, Docker 20.10.24+dfsg1, Engine API 1.41, minimum 1.12 |
| Docker socket | root:docker, mode 0660 |
| Capacity | 54 GiB free on the filesystem used by root, /opt and /var. 4,797 MiB available memory. Baseline CPU temperature 43.55 °C. |
| NAS | TCP 445 reachable. Exact CIFS source and mount matched. Runtime options showed SMB 3.0. fstab has automount configured. The mount was active, and the automount unit was inactive in the observed state. |
| Immich | 2.7.5, healthy, policy `always`, restart count 0. Compose service `immich-server`, configured in `/path/to/immich/docker-compose.yml`. |
| NAS bind | Read-only and `rprivate`. Bounded host and container reference reads produced matching SHA-256 equal to the configured checksum. |
| Existing services | Captured all initially running systemd services. Immich dependency containers were healthy. Docker, Financial Model, Wordle and WireGuard Monitor start timestamps were recorded. |
| Tools | Verified Python, systemctl, Docker, awk, tar, install, cmp, cp, timeout, sha256sum and curl. Both installer and rollback scripts passed local Bash syntax checks. |

## Phase B — backups and rollback

Private backup: `/var/backups/nas-watchdog-phase-c.<deployment>`. The directory is root:root 0700. The copies of `/etc/fstab`, the Compose file, and Immich's private environment file are root:root 0600. Each copy was checked for presence, readability, and byte-for-byte equality before installation and checked again afterward. Container/image IDs, restart policies and times, systemd running inventory, and mount-unit metadata are also in that backup. No database, photographs, thumbnails or videos were copied.

The [operations notes](BUILD_003_OPERATIONS.md) describe the scoped rollback. The rollback script was prepared and syntax-checked. The live rollback was deferred. Original production configuration stayed unchanged, so there was no need to restore it.

## Phase C — monitoring deployment

Deployed at 16:31 UTC to `/opt/nas-watchdog`, with private configuration at `/etc/nas-watchdog` and state at `/var/lib/nas-watchdog`. `nas-watchdog.service` is active/running and boot-enabled. The dedicated unit passes `--run --monitor-only`. The separate installer made no Docker write requests and did not change the Immich restart policy. The uploaded archive checksum matched before extraction.

The configured restart policy remains `always`. Dry-run checked the real production prerequisites and reported `startup_guard_not_enforced`, with no proposed or executed corrective action. Repeat installation of the same artifact returned the no-op path and preserved the watchdog start timestamp. The initial copy inherited the staging user's source ownership. I verified the installed bytes against the staged source, corrected the installed tree to root ownership and removed group/other write permissions, then verified the watchdog did not restart. The installer now enforces these permissions.

## Phase D — live monitoring

| UTC status time | Health | Cycle (s) | Main process RSS (MiB) | Pi CPU (°C) | Exec reads verified |
| --- | --- | ---: | ---: | ---: | ---: |
| 16:31:39 | HEALTHY | 1.129 | 22.77 | 41.90 | 1 |
| 16:32:40 | HEALTHY | 0.750 | 22.78 | 43.55 | 2 |
| 16:33:40 | HEALTHY | 0.738 | 22.78 | 43.55 | 3 |
| 16:34:41 | HEALTHY | 0.723 | 22.80 | 45.20 | 4 |
| 16:35:42 | HEALTHY | 0.726 | 22.80 | 44.10 | 5 |

All five samples stayed in monitoring-only mode. There were five exec creations, five inspections and five verified reads. No pending or quarantined exec remained at the fifth sample. Journald contained structured watchdog logs and no corrective-action event during the observed window. Status updated every 60–61 seconds. Service-cgroup CPU averaged 1.2359% of one core over the collection window. Main-process RSS was used because this Pi did not expose `memory.current` for the service. The timing includes probe work through status assembly. No fault recovery timings were measured. [Production status JSON](examples/build003-production-healthy.json)

Maintenance validation: The marker was enabled and read back through the CLI. The 16:36:43 UTC service sample reported `MAINTENANCE` with zero corrective attempts. I disabled the marker, confirmed it was false through a separate CLI invocation, and observed the 16:37:44 UTC sample return to `HEALTHY` with zero corrective attempts. The watchdog finished in monitoring-only with maintenance off.

The durable SQLite journal passed `PRAGMA quick_check`. Live status/history persisted across consecutive cycles and the maintenance marker through independent CLI calls. Outage persistence across an actual service restart or reboot was not exercised. Immich server/dependency container IDs, image IDs, restart policies, restart counts and start timestamps matched the backups. Every previously running service was still present. The sampled start timestamps for Docker, Financial Model, Wordle and WireGuard Monitor were unchanged.

## Tests

The 44 Build 002 tests passed before implementation. The final Windows Python 3.11.9 suite passed 48 tests with 0 failures and 0 skips. Linux validation used the actual installed service, Docker 1.41, SMB and CIFS. No artificial production outages were introduced. Safe recovery, backoff, and rolling-hour expiration remain covered by simulated regression tests.

## Acceptance

| ID | Result | Evidence |
| --- | --- | --- |
| AC-001 | PASS | Build 002 regressions |
| AC-002 | PASS | Production environment compatibility |
| AC-003 | PASS | Installed Docker API compatibility |
| AC-004 | PASS | Production baseline |
| AC-005 | PASS | Backups verified |
| AC-006 | PASS | Rollback procedure prepared |
| AC-007 | PASS | Watchdog installation |
| AC-008 | PASS | Systemd operational |
| AC-009 | PASS | Monitoring-only verified |
| AC-010 | PASS | Five healthy production checks |
| AC-011 | PASS | Production host readability |
| AC-012 | PASS | Production container readability |
| AC-013 | PASS | Production Docker exec inspection |
| AC-014 | PASS | Status JSON |
| AC-015 | PASS | Journald |
| AC-016 | PASS | Resource measurements |
| AC-017 | PASS | Maintenance mode |
| AC-018 | PASS | Dry-run diagnostics |
| AC-019 | PASS | Authorization received and Phase E activation completed. |
| AC-020 | PASS | Guarded policy, fresh Test E prerequisites and the independent Pi boot with NAS available were verified live. Live Test I also verified delayed NAS startup. |
| AC-021 | PASS | Live automatic recovery after the authorized application-only shutdown. Live Tests H and I verified NAS-fault recovery. |
| AC-022 | NOT VERIFIED | Stale Docker bind recovery deferred to a separately authorized phase |
| AC-023 | PASS | Live H and I showed operation-pending backoff and bounded attempts. Failed-action escalation remains simulated. |
| AC-024 | NOT VERIFIED | Production restart rate limit deferred to a separately authorized phase |
| AC-025 | PASS | Live Test I, including more than five minutes after SSH returned with NAS offline. |
| AC-026 | PASS | Live Test H with unchanged Pi boot ID. |
| AC-027 | PASS | Live Test G verified a graceful independent Pi reboot, a guarded startup and five healthy cycles. |
| AC-028 | NOT VERIFIED | Simultaneous reboot recovery deferred to a separately authorized phase |
| AC-029 | NOT VERIFIED | Live rollback deferred to a separately authorized phase |
| AC-030 | PASS | Unrelated service preservation |
| AC-031 | PASS | ScreenSaver preservation |
| AC-032 | PASS | No unauthorized Git commit/push |
| AC-033 | PASS | No unauthorized upgrade |
| AC-034 | PASS | Version/build reported |
| AC-035 | PASS | Checkpoint report |

## Phase F test records

Initial conditions for all rows are the Phase D monitoring-only release with healthy production dependencies. Actions, actual test results, fault detection/recovery times, corrective actions and test logs are unavailable because these exercises were not performed. The last verified final service state is the healthy Phase D snapshot. Non-disruptive service preservation was verified for Phase D and is repeated below as a formal recovery scenario for later authorization.

| Test | Expected result | Result |
| --- | --- | --- |
| T-001 | Watchdog restart preserves healthy dependencies | PASS (continuation Test B) |
| T-002 | Maintenance marker survives watchdog restart | PASS (continuation Test C) |
| T-003 | Intentional Immich stop is respected in maintenance | PASS (continuation Test D) |
| T-004 | Immich starts only after fresh evidence on maintenance exit | PASS (continuation Test E) |
| T-005 | Missing mount is recovered through the matching systemd unit | PASS (live Tests G and I) |
| T-006 | Delayed NAS availability eventually permits verified startup | PASS (live Test I) |
| T-007 | Stale private bind is reacquired and independently verified | NOT VERIFIED |
| T-008 | Temporary interruption respects the confirmation threshold | NOT VERIFIED |
| T-009 | NAS reboot recovers with Pi still running | PASS (live Test H) |
| T-010 | Pi reboot starts Immich only after guard checks | PASS (live Test G) |
| T-011 | Pi starts first and waits for NAS | PASS (live Test I) |
| T-012 | NAS starts first and Immich waits for app prerequisites | NOT VERIFIED |
| T-013 | Simultaneous reboot is independent of boot order | NOT VERIFIED |
| T-014 | Extended outage retains diagnostics and bounded retries | PASS (live Test I, no corrective retries needed while SMB was offline) |
| T-015 | Timed-out exec reconciles before fresh probe | NOT VERIFIED |
| T-016 | Watchdog restart preserves pending operation | NOT VERIFIED |
| T-017 | Same-name replacement is isolated by container identity | NOT VERIFIED |
| T-018 | Cooldown and rolling rate limit constrain starts and later expire | NOT VERIFIED |
| T-019 | Unrelated services remain available during recovery | PASS (continuation Tests D–F) |
| T-020 | Rollback restores original configuration | NOT VERIFIED |

## Inventory, limits and next decision

Repository changes are confined to NASWatchdog. Updated `README.md`, `CHANGELOG.md`, `src/nas_watchdog/{VERSION,__main__.py,monitor.py,engine.py}`, and `tests/integration/{test_baseline_verification.py,test_monitor.py}`. Added `config/watchdog.phase-c.json`, `scripts/{deploy-monitoring.sh,rollback-monitoring.sh}`, `systemd/nas-watchdog-monitoring.service`, `tests/integration/test_phase_c.py`, `docs/requirements/BUILD_003.md`, `docs/BUILD_003_OPERATIONS.md`, this report, and the production JSON example. The private requirements original matches the attachment byte-for-byte and includes its end marker. Production writes were scoped to the watchdog install, configuration, state, unit, backup, private staging and the watchdog maintenance marker. The uploaded artifact remains in the private staging directory `the private deployment staging path`.

ScreenSaver staged and unstaged diff hashes match the pre-build baseline. Pre-existing untracked paths remain present. The parent branch is `main` at `6ae373e`. No commit, push, NAS disconnect, reboot, Immich database change or upgrade occurred.

Production recovery and failure injection remain unverified. The [later upgrade procedure](BUILD_003_OPERATIONS.md#later-immich-upgrade) keeps machine learning on the Pi and defers the v3.4.2 upgrade to its own authorized window.

## Phase E continuation — safety hold

Version 0.3.0, build 003, unchanged. Phase E and initial Phase F were authorized by the [continuation requirements](requirements/BUILD_003_CONTINUATION.md). Activation did not apply changes and none of the controlled live tests A–F started.

- The pre-activation production baseline was healthy in monitoring-only, with API 1.41, zero pending/stalled probes and matching host/container reference checksums. Phase C backups remained readable. Compose 5.1.4 was available. Process checks found no matching backup process, and read-only PostgreSQL queries returned zero active maintenance and progress operations at that time.
- The first activation connection timed out. A read-only reconnect found the watchdog active and Immich still on policy `always`. The next activation attempt failed its health precondition before reaching any write, backup creation or maintenance enablement.
- The Pi reported a new boot at **12:37:54 p.m. EST (17:37:54 UTC)**. Docker, the watchdog and unrelated services had new startup timestamps. Immich started at **17:39:11 UTC** and was still starting in the **17:39:18 UTC** watchdog sample. The reboot was outside this workflow. Its initiator was not established.
- The **17:40:19 UTC** sample was healthy in forced monitoring-only, with maintenance off, one fresh verified reference per elapsed watchdog cycle, zero quarantine and zero corrective attempts. Compose and fstab still matched the Phase C backups byte for byte. The watchdog was active and enabled. No Phase E backup directory was created. [Read-only post-reboot status](examples/build003-continuation-post-boot.json)
- All **50** Windows tests passed, with zero failures and zero skips. These retain the prior cooldown, rolling-hour expiration, prolonged outage/backoff, daemon disconnect/reconnect, timeout/termination, persistent quarantine, replacement container, unresolved mount and stale-bind simulations. Two new tests cover precise Compose editing and rejection of ambiguous input.
- The prepared Phase E script would privately compare the rendered Compose models, commit the policy to the actual base Compose file, update the running container by immutable ID and require the start timestamp to stay unchanged. It would save the prior Compose, watchdog config and unit before changing them, enter maintenance during the switch, and restart only the watchdog. Its production write steps were not exercised.
- The Phase C rollback procedure and backup remain applicable to the unchanged deployment. No live rollback occurred. No new resource window, corrective-action history or recovery timing was measured. The Phase A–D resource window remains the only completed live measurement set.

AC-019 passes for **authorization only**. AC-020 through AC-029 remain **NOT VERIFIED**. AC-030 confirms the Phase D observation and current active service presence only; the intervening reboot reset production service start times, so there is no uninterrupted Phase E/F preservation result. The formal T-001 through T-020 records remain **NOT VERIFIED**. Tests A–F are all **NOT VERIFIED**.

Continuation files: `docs/requirements/BUILD_003_CONTINUATION.md`, this report, `docs/examples/build003-continuation-post-boot.json`, `scripts/activate-phase-e.py`, and `tests/integration/test_phase_e_activation.py`. Changes are confined to NASWatchdog. No Git commit, push, production configuration update, controlled shutdown, reboot command, upgrade, or BUILD_004 work occurred.

### Resume preflight

The operator confirmed the reboot was external and authorized resumption. The refreshed read-only baseline at 17:43:58 UTC showed NASWatchdog healthy, active and enabled in monitoring-only, no pending or stalled execs, Docker API 1.41, the expected CIFS mount and matching host/container reference checksums. The Phase C fstab, Compose and private environment backups still matched their live files byte for byte. Immich, Redis and machine learning were healthy. PostgreSQL initially reported starting and then reported healthy with zero consecutive health-check failures. No matching backup process, pending shutdown job or systemd scheduled-shutdown file was observed. This does not establish whether the external process plans further work.

All 50 Windows regression tests passed again. Phase E and Tests A–F remain on hold pending confirmation that the external process has finished maintenance and has no further reboot planned for the test window. No production writes or disruptive tests were performed during this preflight.

### Phase E resumed

The operator waived further verification of the external process's intentions and authorized Phase E and Tests A–F. The fresh 18:50:13 UTC snapshot was healthy and monitoring-only with zero unresolved Docker execs. Immich and all three dependencies were healthy. The Pi boot identity was recorded for the running checks.

The first activation attempt stopped before changes because Compose 5.1.4 was installed for the SSH operator and unavailable to root. The activation helper now renders the original and candidate Compose models as the operator, with restricted permissions on the temporary file. All 50 Windows tests passed after the correction. The complete rendered model comparison then verified that the only semantic change was the `immich-server` restart policy from `always` to `no`. The live container was updated by immutable ID with no recreation or start-time change.

Phase E pre-change backups are under `/var/backups/nas-watchdog-phase-e.<deployment>`, mode 0700. The Compose copy matches the Phase C backup. The original watchdog JSON and unit are retained, along with the original restart policy. The live fstab and private Immich environment still matched their Phase C copies. The [Phase E rollback order](BUILD_003_OPERATIONS.md#phase-e-rollback-preparation) was prepared and backup availability verified. Full rollback was not attempted.

The boot-enabled watchdog unit now runs with `--run`, and the config selects `AUTOMATIC_RECOVERY`. Startup into durable maintenance succeeded after the activation restart. The SQLite journal passed its integrity check. The verified configuration retains two confirming failures, a 60-second interval, 60–300 second backoff, a 120-second cooldown and three start attempts per rolling hour. The authorized tests began by leaving activation maintenance and observing healthy cycles.

### Live Tests A–F

| Test | Result | Production evidence |
| --- | --- | --- |
| A — healthy automatic mode | PASS | Five consecutive healthy cycles with zero corrective attempts. Immich kept the same container ID and start time. |
| B — watchdog-only restart | PASS | A new watchdog PID published healthy automatic mode at 18:56:54 UTC. The durable counters and rate-window state matched their pre-restart values. Immich did not restart. |
| C — maintenance persistence | PASS | A second watchdog-only restart published `MAINTENANCE` at 18:56:57 UTC. The durable marker remained enabled, with zero corrective attempts and Immich still healthy. |
| D — intentional Immich stop | NOT VERIFIED | The pre-stop safety gate failed. Open connections remained through the three-minute retry window, and anonymized TCP counters showed recent data on two sockets. An active transfer could not be ruled out. No Immich stop command was sent. |
| E — recovery after maintenance | NOT VERIFIED | Held at the Test D precondition. No recovery timing or automatic start was measured. |
| F — final post-recovery cycles | NOT VERIFIED | Held at the Test D precondition. The Test A healthy window is separate evidence. |

| Test | UTC | Health | Cycle (s) | Main RSS (MiB) | Pi CPU (°C) |
| --- | --- | --- | ---: | ---: | ---: |
| A | 2026-11-27T18:52:45Z | HEALTHY | 0.944 | 22.8 | 43.55 |
| A | 2026-11-27T18:53:46Z | HEALTHY | 0.764 | 22.8 | 44.1 |
| A | 2026-11-27T18:54:47Z | HEALTHY | 0.852 | 22.83 | 47.4 |
| A | 2026-11-27T18:55:48Z | HEALTHY | 0.948 | 22.83 | 47.95 |
| A | 2026-11-27T18:56:51Z | HEALTHY | 3.070 | 22.83 | 45.75 |
| B | 2026-11-27T18:56:54Z | HEALTHY | 2.299 | 22.72 | 46.85 |
| C | 2026-11-27T18:56:57Z | MAINTENANCE | 0.896 | 22.73 | 50.15 |

The final snapshot at 19:00:59 UTC showed healthy Immich, verified host and container reads, zero unresolved execs and zero corrective attempts. Automatic recovery is configured, but **the durable maintenance marker remains enabled** after the safety hold. Immich is still running with restart policy `no`. Redis, PostgreSQL and machine learning stayed healthy with their original policies and start timestamps. Docker, Financial Model, Wordle and WireGuard Monitor start timestamps were unchanged. The Pi boot ID did not change. Journald recorded startup, shutdown, maintenance and state transitions for the watchdog; it had no corrective-action event in the observed window. [Final live status](examples/build003-phase-e-maintenance.json)

At that hold, activation and Tests A–C were complete. Full live rollback, reboot and NAS outage tests remained unverified. No Git commit, push, upgrade or BUILD_004 work occurred. The continuation changes were limited to `scripts/activate-phase-e.py`, its regression test, the operating and results reports, and the live status example.

### Tests D–F completed under the revised transfer gate

The operator allowed routine active client traffic during the planned stop and required evidence of a significant operation before blocking. Read-only checks found no matching backup/transfer process, active PostgreSQL maintenance or backup, or active relevant Immich upload/library/import queues. A 12-second TCP sample measured 807 bytes sent, 2,127 received and zero queue backlog. The assessment used a 4 MiB payload and 512 KiB queue threshold as indicators of significant transfers. These are screening thresholds, not detection guarantees.

| Test | Result | Live evidence |
| --- | --- | --- |
| D — intentional Immich stop | PASS | Graceful stop of only `immich_server` at 19:08:38 UTC. It remained stopped at 19:09:05, 19:10:05 and 19:11:06 UTC while maintenance was enabled. Zero corrective attempts. Other Immich containers retained their identities, start timestamps, policies and health. |
| E — automatic recovery after maintenance | PASS | Maintenance disabled at 19:11:07.424 UTC. Fresh NAS, CIFS, host reference and dependency checks preceded a single watchdog start. Immich started at 19:12:07.160 UTC and the 19:13:07 UTC sample confirmed a fresh container-side read and healthy Immich. Automatic recovery was recorded. |
| F — post-recovery observation | PASS | Five consecutive healthy automatic-mode cycles, maintenance off. No extra corrective action, restart or unresolved exec. Final host/container checksums matched, and unrelated production services remained operational. |

Immich's process was stopped for **208.97 seconds**. Watchdog verification completed **271.3 seconds** after the stop. After maintenance was disabled, the process started in **59.74 seconds** and the test observed verified recovery in **122.06 seconds**. The verification timings include the configured observation cadence.

| UTC | Watchdog action | Result |
| --- | --- | --- |
| 2026-11-27T19:12:06Z | `START_IMMICH` | `INTENT` |
| 2026-11-27T19:12:07Z | `START_IMMICH` | `SUBMITTED` |
| 2026-11-27T19:13:07Z | `START_IMMICH` | `CONFIRMED` |

The durable journal recorded one start attempt, one success, zero failures and the rolling-window start timestamp. The `immich_restarts` counter remained zero because the operator-authorized command stopped Immich and the watchdog then started it. There was no watchdog-initiated stop/restart pair. The monitoring history recorded one observed outage and recovery for the intentional stop. The NAS remained mounted throughout.

| Test F UTC | Health | Cycle (s) | Main RSS (MiB) | Pi CPU (°C) |
| --- | --- | ---: | ---: | ---: |
| 2026-11-27T19:14:08Z | HEALTHY | 0.710 | 22.84 | 46.85 |
| 2026-11-27T19:15:09Z | HEALTHY | 0.707 | 22.84 | 45.75 |
| 2026-11-27T19:16:10Z | HEALTHY | 0.710 | 22.86 | 45.75 |
| 2026-11-27T19:17:11Z | HEALTHY | 0.720 | 22.86 | 46.3 |
| 2026-11-27T19:18:11Z | HEALTHY | 0.712 | 22.88 | 45.75 |

Service-cgroup CPU averaged **0.9934% of one core** during Test F. The final 19:18:11 UTC snapshot is healthy with maintenance disabled and automatic recovery operating. The final checker found no change in the Pi boot identity, the sampled unrelated services, or the other Immich containers. [Final live status](examples/build003-phase-f-healthy.json)

All **50 regression tests** passed on Windows, with zero failures and zero skips. This update changed only this report and the final production JSON sample. No additional production configuration changes, commit, push, upgrade or BUILD_004 work occurred. The mandatory approval checkpoint is reached. NAS outage, stale-bind fault injection, live retry/rate-limit saturation, actual boot-order behavior under the guard, and live rollback remain unverified.

### Test G — independent Raspberry Pi reboot

**PASS, live production.** All 50 Windows regressions passed before the reboot. At preflight the Pi had 55 GiB free, the watched containers were healthy, automatic recovery was on, maintenance was off, and there were no unresolved probes or actions. Phase C/E backups and original-policy evidence were readable and matched their expected counterparts. Both reference checksums matched. A 12-second traffic sample found 804 bytes sent, 2,120 received and no queued backlog. Process, database and job-queue checks showed no significant operation. The preflight record was saved before the reboot. [Pre-reboot baseline and journal cursor](examples/build003-test-g-preflight.json)

| UTC, 2026-11-27 | Observation |
| --- | --- |
| 20:15:52.267 | Sent the single graceful reboot request. |
| 20:16:24 | New kernel boot time, about 32 seconds after the request. |
| 20:17:07.843 | SSH returned on the new boot ID, 75.58 seconds after the request. |
| 20:17:44 | Watchdog startup journal event. Systemd reports the service active 79.78 seconds after kernel boot. |
| 20:17:45 | NAS SMB reachable, CIFS initially absent under inactive automount. Immich held stopped. One `MOUNT_SHARE` submitted. The CIFS mount unit became active about 81.41 seconds after kernel boot. |
| 20:18:46 | Mount confirmed and host reference readable. Immich remained stopped pending dependencies. |
| 20:22:48–49 | One `START_IMMICH` intent and submission after fresh prerequisites. Container start at 20:22:49.462, 6 minutes 57 seconds after request. |
| 20:23:50 | Immich healthy and fresh container read passed. The watchdog still awaited its persisted confirmation deadline. |
| 20:24:51 | Start confirmed and automatic recovery recorded, about 8 minutes 59 seconds after reboot request. |
| 20:28:55 | Fifth consecutive healthy cycle after confirmed recovery. |

PostgreSQL's configured Docker health-check interval is five minutes. The watchdog held startup while PostgreSQL was still starting and did not bypass it. The observation window was extended to account for that interval and the required five post-confirmation samples. The journal shows one mount and one supervised start with no repeated corrective action. Immich retained policy `no`; PostgreSQL, Redis and machine learning were healthy with their original policies. All services from the pre-reboot running inventory were again present, including WireGuard Monitor, Financial Model and Wordle. Host and container reference checksums matched. Cumulative recovery counters are three attempts, two successful recoveries and zero failed recoveries. No pending corrective action, Docker exec or quarantine remained. [Test G production status](examples/build003-test-g-healthy.json)

Test H and Test I have not completed. No changes were made to production configuration, Immich data or repository application code. Live rollback remains **NOT VERIFIED**.

### Test H preflight and operator handoff

The post-G preflight at 20:29:43 UTC found the NAS reachable, matching reference checksums, intact backups, healthy Immich and dependency containers, and no significant operation. The 12-second traffic screen measured 807 bytes sent, 2,127 received and zero queued bytes. Test H read-only observation was armed at 20:29:58.890 UTC on the same Pi boot, and the operator was asked to use the supported WD My Cloud restart control. The Pi remains running. No watchdog recovery conclusion can be drawn until an actual NAS outage is observed.

The six-minute armed window closed without an observed NAS outage. Test H is **NOT VERIFIED**, and Test I remains **NOT VERIFIED** because it depends on H passing. Re-arm observation before the operator restarts the NAS. At 20:36:00 UTC NASWatchdog was active and boot-enabled. Production status was healthy in automatic recovery mode with maintenance disabled, three corrective attempts, two successful recoveries, zero failures and no pending or quarantined Docker execs. An interim Windows run again passed all 50 tests with zero failures or skips. Final production acceptance remains open.

### Test H operator-present resumption

Test G was accepted. The refreshed safety baseline at 20:51:32 UTC showed matching checksums, intact backups, the same Pi boot, healthy dependencies, no significant operation, and no queued TCP bytes. The observer armed at 20:51:57.849 UTC with no pre-action timeout. The operator was prompted to restart through the supported WD My Cloud dashboard. The outage observation limit starts only when SMB loss is observed after the operator's restart. [Armed Test H production baseline](examples/build003-test-h-preflight.json)

### Test H live result — PASS

On 27 November 2026 (UTC), direct SMB probes observed loss at 21:02:43.030 and return at 21:04:45.411, an observed outage of 122.38 seconds. The watchdog first reported loss at 21:03:27 (about 44 seconds after the probe), held in failure confirmation, then issued one scoped stop at 21:04:27. It verified the mounted CIFS share and host file accessibility on the 21:05:29 cycle, confirmed Immich had stopped, and issued one start. Docker recorded startup at 21:05:30.005 (44.59 seconds after SMB returned). Immich was healthy and a fresh container probe read the reference on the 21:06:30 cycle. The watchdog confirmed recovery at 21:07:32 (166.59 seconds after SMB returned) after its operation-pending backoff. Five consecutive verified healthy cycles ended at 21:11:35.

The Pi boot ID and unrelated service identities remained unchanged. Host and container checksums matched. The existing CIFS mount recovered readability, so no new mount command or duplicate corrective action was needed. A live stale bind did not occur. Counters ended at five corrective attempts, three automatic recoveries, zero failed recoveries and zero pending or uncertain Docker execs. The observer’s final journal query returned an error after its checksum and service checks had passed. A separate read-only journal retrieval confirmed exactly one stop and one start. [Test H observations and corroborating journal](examples/build003-test-h-recovery.json)

T-009 is **PASS** (live production). Test I and final acceptance remain pending.

### Test I — delayed NAS startup

The fresh 21:13:10 UTC preflight confirmed backup integrity, matching checksums, healthy dependency containers, and no significant operation. The user initiated the WD My Cloud EX2 Ultra dashboard Hibernate operation. SMB loss was first observed at 21:18:50.679 UTC. NASWatchdog confirmed the Immich stop at 21:21:49 UTC and entered WAITING_FOR_NAS, with no pending corrective or Docker exec operation. The pre-reboot status and journal cursor were saved before dispatching the authorized Pi reboot. [Test I pre-reboot evidence](examples/build003-test-i-pre-reboot.json)

#### Final Test I result — PASS

| UTC, 27 November 2026 | Live observation |
| --- | --- |
| 21:18:50.679 | SMB first unreachable after the operator initiated Hibernate. |
| 21:20:46 | Watchdog initiated the only Immich stop. |
| 21:21:49 | Stop confirmed. Watchdog waited for the NAS with no pending operation. |
| 21:22:17 | One graceful Pi reboot requested. |
| 21:23:30.784 | SSH returned after 73.78 seconds. The boot ID changed to b6552d9d-327c-457c-85e4-da65b2530bc3. |
| 21:24:02 | Boot-enabled watchdog logged startup in automatic recovery mode. |
| 21:28:37.733 | Operator cleared to restore power after 306.95 seconds from SSH return. Immich stayed stopped, with zero new corrective attempts, duplicate mounts or unresolved operations. |
| 21:42:19.857 | SMB first reachable. Observed SMB outage was 23 minutes 29.18 seconds, including the operator hold and startup. |
| 21:42:22 | Watchdog requested one mount. |
| 21:43:23 | CIFS mounted and host reference readable, 63.14 seconds after SMB returned. |
| 21:44:23–25 | Watchdog confirmed the mount, requested one Immich start, and Docker recorded startup 125.20 seconds after SMB returned. |
| 21:45:26 | Immich healthy and fresh container file probe readable. |
| 21:48:28 | Watchdog confirmed automatic recovery, 368.14 seconds after SMB returned. Neither pending-action backoff resulted in a duplicate submission. |
| 21:52:31 | Fifth consecutive fully verified healthy cycle. |
| 21:53:02 | Final production checks confirmed matching checksums, intact backups, and a stable boot ID. |

The observer issued a false alarm because its identity comparison treated PostgreSQL moving from starting to healthy as a restart. A separate read-only inspection confirmed unchanged container IDs and start times for all three dependencies and unchanged activation times for Docker, WireGuard Monitor, Financial Model and Wordle during restoration. [Live Test I observations and corroborating journal](examples/build003-test-i-recovery.json)

### Build 003 final approval checkpoint

NASWatchdog 0.3.0, Build 003 passed Tests A–I. Automatic recovery is enabled, maintenance is disabled, and the service is healthy and enabled at boot. Immich is healthy with restart policy no. PostgreSQL, Redis and machine learning are healthy. The configured CIFS share is mounted and the host and container reference checksums match. The running systemd service inventory matched the preflight. The pre-existing Entertainment mount failure remains outside scope. There were eight cumulative corrective attempts, four successful automatic recoveries, zero failed automatic recoveries, zero unresolved Docker execs and zero unresolved corrective actions. No unnecessary restart loops occurred.

Final Windows regression suite: 50 passed, zero failed and zero skipped. Backups and documented rollback prerequisites were verified through read-only inspection. Live rollback remains NOT VERIFIED. The stale private bind and restart rate-limit saturation were not triggered in production. The relevant regression evidence remains separate from live verification. Simultaneous reboot was not run. Test I verifies delayed NAS availability with the Pi booting first. No production configuration or application code was changed in Tests H–I. No Immich upgrade, Git commit or push was performed. ScreenSaver changes were preserved.

Recommendation: approve normal production use for the verified recovery paths. Stop at the final approval checkpoint.
