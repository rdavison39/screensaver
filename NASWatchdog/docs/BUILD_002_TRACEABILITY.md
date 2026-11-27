# BUILD_002 requirements-to-test traceability

[Build 001 coverage](BUILD_001_FINAL_VERIFICATION.md) remains part of the regression suite. The tests below use injected responses or local private files. Test identifiers omit `test_`. Windows does not exercise a live Linux Docker socket, daemon, systemd unit, mount or real SMB authentication. Script validation checks safety boundaries and Bash syntax. The deployment and rollback scripts were not executed.

| Required scenario(s) | Automated evidence |
| --- | --- |
| NAS unavailable during startup | `delayed_startup_requires_mount_reference_dependencies_and_fresh_container_read` |
| NAS becomes available after delayed startup | `delayed_startup_requires_mount_reference_dependencies_and_fresh_container_read` |
| Missing CIFS mount | `delayed_startup_requires_mount_reference_dependencies_and_fresh_container_read` |
| Successful mount recovery | `delayed_startup_requires_mount_reference_dependencies_and_fresh_container_read` |
| Successful guarded Immich startup | `delayed_startup_requires_mount_reference_dependencies_and_fresh_container_read` |
| Immich dependencies not ready | `delayed_startup_requires_mount_reference_dependencies_and_fresh_container_read` |
| Immich health check failure | `delayed_startup_requires_mount_reference_dependencies_and_fresh_container_read` |
| NAS unavailable during operation | `transient_and_prolonged_outage_recovery_protects_only_target` |
| Temporary network interruption | `transient_and_prolonged_outage_recovery_protects_only_target` |
| Prolonged NAS outage | `transient_and_prolonged_outage_recovery_protects_only_target` |
| Preserve unrelated services | `transient_and_prolonged_outage_recovery_protects_only_target` |
| SMB authentication failure (reachable SMB with failed mount) | `failed_mount_auth_fixture_retries_with_backoff` |
| Failed mount recovery | `failed_mount_auth_fixture_retries_with_backoff` |
| Retry backoff | `failed_mount_auth_fixture_retries_with_backoff` |
| Persistent recovery counters | `failed_mount_auth_fixture_retries_with_backoff` |
| Blocked mount operation | `blocked_mount_persists_and_never_resubmits` |
| Persistent pending operation | `blocked_mount_persists_and_never_resubmits` |
| Recovery after watchdog restart | `blocked_mount_persists_and_never_resubmits` |
| Incorrect filesystem mounted | `wrong_mount_missing_reference_checksum_never_starts_or_restarts` |
| Reference photograph missing | `wrong_mount_missing_reference_checksum_never_starts_or_restarts` |
| Reference checksum mismatch | `wrong_mount_missing_reference_checksum_never_starts_or_restarts` |
| Host readable/container inaccessible | `stale_bind_must_be_verified_and_restart_failure_is_tracked` |
| Stale Docker bind | `stale_bind_must_be_verified_and_restart_failure_is_tracked` |
| Failed Immich restart | `stale_bind_must_be_verified_and_restart_failure_is_tracked` |
| Docker daemon unavailable | `restart_cooldown_rate_limit_and_disabled_docker` |
| Restart cooldown | `restart_cooldown_rate_limit_and_disabled_docker` |
| Restart rate limiting | `restart_cooldown_rate_limit_and_disabled_docker` |
| Enforce guarded restart policy | `restart_cooldown_rate_limit_and_disabled_docker` |
| Daemon disconnect and reconnect | `exec_id_persisted_before_start_disconnect_and_eventual_termination` |
| Docker exec timeout | `exec_id_persisted_before_start_disconnect_and_eventual_termination` |
| Exec eventually terminates | `exec_id_persisted_before_start_disconnect_and_eventual_termination` |
| Exec remains stalled | `exec_id_persisted_before_start_disconnect_and_eventual_termination` |
| Fresh post-timeout verification | `exec_id_persisted_before_start_disconnect_and_eventual_termination` |
| Same-name container replacement | `exec_start_timeout_is_uncertain_after_recreation_and_replacement_is_isolated` |
| Container removal confirmation | `exec_start_timeout_is_uncertain_after_recreation_and_replacement_is_isolated` |
| No duplicate uncertain probe | `exec_start_timeout_is_uncertain_after_recreation_and_replacement_is_isolated` |
| Exec state survives journal reopening | `lost_start_response_can_reconcile_durable_exit_code` |
| Lost exec start response | `lost_start_response_can_reconcile_durable_exit_code` |
| Maintenance activation | `maintenance_cli_persists_across_connections / maintenance_persists_and_disable_requires_fresh_evidence` |
| Maintenance persistence | `maintenance_cli_persists_across_connections / maintenance_persists_and_disable_requires_fresh_evidence` |
| Intentional Immich shutdown during maintenance | `maintenance_cli_persists_across_connections / maintenance_persists_and_disable_requires_fresh_evidence` |
| Maintenance deactivation | `maintenance_cli_persists_across_connections / maintenance_persists_and_disable_requires_fresh_evidence` |
| Monitoring-only | `observe_only_and_dry_run_and_lock` |
| Dry run | `observe_only_and_dry_run_and_lock` |
| Overlapping recovery prevention | `observe_only_and_dry_run_and_lock` |
| Mount command scoped to verified existing mount unit | `mount_command_targets_only_matching_systemd_unit` |
| Blocked systemctl command | `mount_command_targets_only_matching_systemd_unit` |
| Deployment script validation (static) | `static_deploy_and_rollback_boundaries / monitoring_command_surface_exact_allowlist` |
| Rollback script validation (static) | `static_deploy_and_rollback_boundaries / monitoring_command_surface_exact_allowlist` |
| Preserve unrelated services | `static_deploy_and_rollback_boundaries / monitoring_command_surface_exact_allowlist` |
| Prevent unauthorized destructive operations | `static_deploy_and_rollback_boundaries / monitoring_command_surface_exact_allowlist` |
| Engine API version negotiation | `docker_negotiates_reported_version` |

The following combinations also establish specific original scenarios:

- Successful Immich restart is covered as a stop, confirmation, guarded start and fresh storage/health gate by the runtime protection, startup and stale-bind tests together. A dedicated end-to-end stale-bind fixture exercises the full sequence once.
- Operational recovery state and counters are asserted by creating a new controller. Exec durability and maintenance additionally reopen SQLite from disk. Live service restart, daemon IPC behavior, and reboot scenarios remain in the [live validation plan](BUILD_003_LIVE_PLAN.md).
- Credential redaction, status shape, build identity, monitoring-only command safety and signal handling remain in the expanded Build 001 tests.
