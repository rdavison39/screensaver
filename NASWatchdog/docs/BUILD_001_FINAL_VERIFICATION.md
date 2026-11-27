# BUILD_001 final verification and closure

The first audit found 22 passing Windows tests, a summarized requirements record with the end marker missing, and five partial test scenarios. The original submission is now restored in [BUILD_001.md](requirements/BUILD_001.md), with formatting normalized for Markdown. The prior audit also found that a timed-out Docker exec remained quarantined until watchdog restart, when the in-memory guard was lost even if the exec still existed. Local monitoring was verified. Production was not contacted.

The expanded Build 001 regression suite passed all 26 tests before any corrective-action implementation. Test identifiers below omit the `test_` prefix. The new cases are in `tests/integration/test_baseline_verification.py`.

| # | Scenario | Automated evidence |
| ---: | --- | --- |
| 1 | Valid config | valid_defaults |
| 2 | Invalid config | missing_malformed_unsafe_and_unknown |
| 3 | Missing config | missing_malformed_unsafe_and_unknown |
| 4 | Reachable NAS | tcp_outcomes |
| 5 | Unreachable NAS | tcp_outcomes, outage_threshold_persistence_and_recovery |
| 6 | TCP timeout | tcp_outcomes, worker_outcomes |
| 7 | Connection refused | tcp_outcomes |
| 8 | Correct CIFS | mountinfo_cifs_wrong_missing_and_automount |
| 9 | Missing mount | mountinfo_cifs_wrong_missing_and_automount |
| 10 | Local directory | existing_local_directory_is_not_mount |
| 11 | Wrong source | mountinfo_cifs_wrong_missing_and_automount |
| 12 | Wrong filesystem | mountinfo_cifs_wrong_missing_and_automount, bind_mapping_and_effective_filesystem |
| 13 | Inactive automount | mountinfo_cifs_wrong_missing_and_automount |
| 14 | Readable file | reference_outcomes, real_read_only_reference_worker |
| 15 | Missing file | reference_outcomes, host_reference_and_docker_classifications |
| 16 | Unreadable file | reference_outcomes, host_reference_and_docker_classifications |
| 17 | Checksum mismatch | reference_outcomes, checksum_mismatch_latches_until_scheduled_verification |
| 18 | Filesystem timeout | worker_outcomes, host_reference_and_docker_classifications |
| 19 | Docker unavailable | docker_inspection_and_missing |
| 20 | Container missing | docker_inspection_and_missing |
| 21 | Container stopped | docker_inspection_and_missing |
| 22 | Container starting | docker_inspection_and_missing |
| 23 | Container unhealthy | docker_inspection_and_missing |
| 24 | Healthy Docker / bad NAS | healthy_and_container_independent_of_docker_health |
| 25 | Host readable / container unreadable | healthy_and_container_independent_of_docker_health, bind_mapping_and_effective_filesystem |
| 26 | All healthy | healthy_and_container_independent_of_docker_health |
| 27 | Simultaneous failures | multiple_failures_and_skipped_check_retained |
| 28 | Confirmation threshold | outage_threshold_persistence_and_recovery |
| 29 | Outage duration | outage_threshold_persistence_and_recovery |
| 30 | Observed recovery | outage_threshold_persistence_and_recovery |
| 31 | Persistence | outage_threshold_persistence_and_recovery |
| 32 | Maintenance | maintenance_and_credential_safe_transition_logs |
| 33 | Atomic status | atomic_replace_failure_keeps_existing_and_cleans_temp |
| 34 | Nested status schema | nested_status_schema_and_identity, status_rejects_non_managed_files_and_bad_history |
| 35 | Credential-safe errors | external_error_and_invalid_config_redact_credentials, maintenance_and_credential_safe_transition_logs |
| 36 | Non-overlap | prevents_overlapping_cycles_and_graceful_shutdown |
| 37 | Stalled child bound | timed_out_worker_holds_its_slot, bind_mapping_and_effective_filesystem |
| 38 | Version/build | nested_status_schema_and_identity, cli_version_validation_and_missing_status |
| 39 | Monitoring-only | monitoring_command_surface_exact_allowlist, cli_version_validation_and_missing_status |
| 40 | Graceful shutdown | cli_sigterm_reaches_shutdown_handler, prevents_overlapping_cycles_and_graceful_shutdown |

The signal test raises SIGTERM inside a child process running the real CLI signal setup. Linux systemd delivery and uninterruptible CIFS remain live validation work.
