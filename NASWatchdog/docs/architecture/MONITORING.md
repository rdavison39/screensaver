# Monitoring architecture

The CLI validates configuration and composes probes with the monitor. Dependencies are injectable for Windows tests. Each cycle inspects Linux mountinfo, probes each NAS over TCP, performs reference checks on eligible shares, inspects Docker, and tests access in the container's own mount namespace. It then classifies results and atomically writes a status snapshot. It waits the configured interval after the cycle ends.

Host mount checks use exact mount point/source/type, ignore the covering autofs entry when exactly one active filesystem is mounted, and fail closed on ambiguous stacked mounts. The monitor skips path access unless an active matching mount and SMB connectivity were observed. Mount inspection does not trigger automount. An existing systemd automount might still be triggered if a mount disappears between inspection and the read. Build 001 never explicitly initiates a mount.

Lightweight reference reads open regular files and read up to 4 KiB. The host checks full SHA-256 on its schedule, holding a mismatch across subsequent lightweight checks until a completed checksum supersedes it. Restarting schedules a fresh checksum. No reference content enters logs or status. Docker inspect output remains internal. The observed bind must be configured for the expected access mode and propagation. The reference must read in the container and the effective mount in its namespace must match CIFS/SMB source and type. A healthy Docker health check alone is insufficient. In-container reads check accessibility; checksum integrity is checked on the host.

Separate bounded subprocess lanes handle hostname/TCP, host file, and Docker probes. When a child times out, its lane requests termination and refuses new work while the child remains outstanding. A process in uninterruptible Linux I/O may persist after a kill request or watchdog shutdown. A timed-out Docker exec is quarantined for that container for the remainder of the watchdog process because CLI termination does not establish termination of the remote process. Before restarting a watchdog after repeated quarantines, an operator should verify the old execs have cleared. Build 001 does not recover them. Total cycle time can exceed the configured interval when multiple probes time out. The lock prevents concurrent cycles in one process; use a single writer per status file. Graceful shutdown stops between operations or after the current command deadline.

## Health classification

| State | Meaning |
| --- | --- |
| HEALTHY | All required checks completed successfully |
| NAS_UNREACHABLE | SMB connection not established. The network outcome distinguishes timeout, refusal, unreachable, DNS and other errors. |
| NAS_NOT_MOUNTED | Target missing from mountinfo or only covered by automount |
| NAS_WRONG_MOUNT | Wrong/ambiguous remote source or filesystem |
| NAS_UNREADABLE | Host mount appears correct but reference cannot be read within the probe limit |
| REFERENCE_FILE_MISSING | Host reference open reports a missing file |
| REFERENCE_CHECKSUM_MISMATCH | Full host SHA-256 differs |
| DOCKER_UNAVAILABLE | Docker CLI, daemon or bounded command lane unavailable |
| CONTAINER_MISSING | Docker reports no such configured container |
| CONTAINER_STOPPED | Not running, paused or restarting |
| CONTAINER_UNHEALTHY | Docker health reported unhealthy |
| CONTAINER_STARTING | Docker health reported starting |
| CONTAINER_NAS_INACCESSIBLE | Wrong/missing bind or unsuccessful container-side mount/read probe |
| CONTAINER_RESTART_POLICY_MISMATCH | Observed restart policy differs from the expected policy |
| MAINTENANCE | Maintenance flag enabled. Underlying classification and counters still update. |
| UNKNOWN | Required component evidence is insufficient |
| MONITOR_ERROR | Probe operation or interpretation failed |

The summary picks one classification by explicit priority in `monitor.py`. All simultaneously detected classifications are retained in diagnostics. Dependency skips are recorded and never substitute a passing check. If no Docker health check is configured, the observed state is `not_configured`. Running status, mount and read checks still apply.

## JSON schema version 1

| Key | Type and semantics |
| --- | --- |
| `component`, `version`, `build`, `built_at` | Build identity strings, timestamp UTC |
| `schema_version`, `mode`, `maintenance`, `overall_health` | Integer, monitoring mode string, boolean and summary enum respectively |
| `last_check`, `diagnostics` | UTC timestamp, array of simultaneous failure classifications |
| `devices[]` | Objects with string `id`, `network`, and a `shares` array |
| `shares[]` | String `id`, mount result, boolean `host_readable`, and `references` array |
| Host `references[]` | String `id`, `result`, `classification` and `checksum` |
| `docker_available` | Boolean, or null if not applicable/unknown |
| `applications[]` | ID, state, health, restart policy, nullable policy-match indicator, issues and references |
| Application `references[]` | String share ID, reference ID, bind state and accessibility state |
| `history` | Nullable UTC timestamps for `last_attempted`, `last_success`, `first_failure`, `last_recovery`. Nonnegative integer `outage_seconds`, `consecutive_failures`, `outages`, `recoveries`. Boolean `confirmed`, underlying `classification`. |

Atomic replacement uses a flushed, fsynced temporary file in the output directory. The same snapshot persists outage history. The first failed cycle is already unhealthy. A confirmed outage is counted once at the threshold. A subsequent fully healthy cycle counts one recovery. This is aggregate history for the configured watchdog, while each snapshot preserves detailed individual check results. Durations cover time between observations, including watchdog downtime. Abrupt power loss can lose the newest directory entry because platform-portable directory fsync is not available here. Existing unrecognized status files are protected from overwrite.

## Future recovery boundary

Implement recovery separately from the monitor. A future policy can assess sustained failures, maintenance, dependency preconditions and attempt limits before authorizing a narrowly scoped mount retry or Immich startup/restart. Require correct host and container reference reads after recovery, cap backoff and restart frequency, and validate boot/reboot sequences on the Pi. Preserve original media, other services and the current fstab. Build 001 contains no corrective action dispatcher.
