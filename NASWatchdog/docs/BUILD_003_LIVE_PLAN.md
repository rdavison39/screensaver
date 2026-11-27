# Proposed BUILD_003 live validation

Planning only. Obtain explicit approval for deployment, each reboot, fault injection and the recovery window. Confirm backup and console access, record original Immich Compose/restart configuration, take a health inventory of unrelated services, and begin in monitoring-only mode. Use synthetic disposable references for deliberate missing/changed-file tests. Keep original photographs, database and fstab unchanged. Never force/lazily unmount, reboot automatically or restart Docker as a recovery action.

## Read-only verification at each stage

Use `systemctl status nas-watchdog.service`, `journalctl -u nas-watchdog.service --since today`, `findmnt --mountpoint /mnt/ronsmaster`, the watchdog `--status` and `--check-once` operations, and narrowly scoped `docker inspect --format` for Immich's ID, restart policy, state and health. Read version from the daemon and verify a read-only reference inside the container. Record results and timings without credentials, paths to original photographs or raw environment dumps. For unrelated containers record status/restart counts beforehand, and compare afterward.

| Scenario | Expected evidence |
| --- | --- |
| Pi boots before WD My Cloud | Immich remains stopped with policy no, watchdog waits for SMB, then mounts via systemd, verifies the host and starts Immich. |
| NAS boots first | Guard waits for required dependency health and verifies storage before starting Immich. |
| Both boot together | Results satisfy the same guard regardless of readiness order. |
| Pi reboots alone | Startup takes the same guard path. Durable state is readable and pending work is reconciled. |
| NAS reboots alone | Confirmed outage stops only Immich. On recovery both host and container reference checks pass before completion. |
| Temporary network interruption | A failure below the threshold does not stop Immich. A confirmed outage follows policy. |
| Extended NAS outage | No rapid attempts or starts; diagnostics continue and recovery resumes when SMB returns. |
| Stale bind | Host reads work, container mount namespace is wrong, guarded stop/start reacquires the mount and verifies a fresh read. |
| Stalled CIFS | Monitoring continues with bounded probes. Observe persistent pending/blocked status and no duplicate work. |
| Docker exec timeout | Persisted exec ID remains until trusted daemon exit/removal, then a fresh read confirms recovery. |
| Watchdog restart during recovery | Same operation is reconciled using durable intent. A duplicate mount or restart is not issued. |
| Planned maintenance | Enable maintenance before stopping Immich. Verify status persists through service restart and no automatic restart occurs. |
| Maintenance ends | Disabling requires fresh host and dependency evidence before startup, then a fresh container-side read. |
| Unrelated services | WireGuard and other services retain expected state and restart counts for each scenario. |

Hold or roll back if the guard starts Immich without verified storage, any unrelated service changes unexpectedly, multiple work items accumulate, or production probe semantics differ from fixtures. In a safe maintenance window pause corrective actions, use the managed rollback procedure, verify the prior restart policy and service status, and follow the operator's validated recovery procedure only after storage is known good. Restoring an unconditional policy reintroduces the original boot-order risk. Do not restore it while storage is unavailable.
