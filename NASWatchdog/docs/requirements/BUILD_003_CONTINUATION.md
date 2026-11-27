==================== START OF REQUIREMENTS ====================

NASWatchdog — BUILD_003 Continuation
Phase E and Initial Phase F

1. AUTHORIZATION

BUILD_003 Phases A through D are approved.

Authorization is granted to:

- Complete Phase E.
- Enable automatic NAS recovery.
- Activate Immich startup protection.
- Change the Immich server restart policy.
- Perform the specific controlled tests authorized below.
- Stop and restart only the Immich server container
  where required by the authorized tests.

Continue using version 0.3.0 and BUILD_003.

Do not begin BUILD_004.

Read the existing BUILD_003 requirements and production
checkpoint report before proceeding.

Save these continuation requirements in:

NASWatchdog/docs/requirements/BUILD_003_CONTINUATION.md


2. SAFETY RESTRICTIONS

Do not:

- Reboot the Raspberry Pi.
- Reboot the NAS.
- Disconnect the production network.
- Unmount the production NAS.
- Restart the Docker daemon.
- Modify the Immich database.
- Modify or delete original photographs.
- Upgrade Immich.
- Restart unrelated services.
- Commit or push Git changes.
- Deliberately create stalled kernel I/O operations.

All previous development and safety rules remain applicable.


3. PRE-ACTIVATION VERIFICATION

Verify:

- NASWatchdog remains healthy.
- Production configuration backups remain available.
- The NAS is mounted and readable.
- Host and container reference checksums match.
- Immich is healthy.
- Docker Engine API 1.41 remains operational.
- No unresolved Docker exec operations exist.
- No active backup or database maintenance operation
  would be interrupted.
- The rollback procedure is ready.

Record the current production service baseline.

Run the complete automated regression suite.

Resolve any unexpected failures before proceeding.


4. ACTIVATE AUTOMATIC RECOVERY

Complete Phase E as defined in BUILD_003.

Specifically:

- Apply Immich startup protection.
- Update the running Immich server restart policy.
- Update the persistent Docker Compose configuration.
- Prevent future Compose recreation from restoring
  unconditional Immich startup.
- Preserve all other container restart policies.
- Enable automatic recovery.
- Verify persistent recovery state.
- Verify the watchdog starts correctly at boot.
- Verify normal healthy operation does not trigger
  unnecessary corrective actions.

Avoid recreating the Immich container solely to change
its restart policy if the policy can be safely updated
without recreation.

Document the actual implementation and configuration
changes.


5. RECOVERY CONFIGURATION

Retain the approved defaults:

Monitoring interval: 60 seconds
Consecutive failure threshold: 2
Initial recovery backoff: 60 seconds
Maximum recovery backoff: 300 seconds
Restart cooldown: 120 seconds
Maximum start attempts: 3 per rolling hour

Verify that the rolling-hour limit expires automatically.

Do not permanently disable recovery when the rate
limit is reached.

Persist recovery counters and rate-limit information
across watchdog restarts.


6. AUTHORIZED LIVE TESTS

The following production tests are authorized.

TEST A — HEALTHY AUTOMATIC OPERATION

Enable automatic recovery.

Observe at least five consecutive healthy monitoring
cycles.

Verify that no unnecessary corrective actions occur.

TEST B — WATCHDOG RESTART

Restart only nas-watchdog.service.

Verify:

- Persistent state is retained.
- Automatic recovery remains enabled.
- Immich remains healthy.
- Immich is not unnecessarily restarted.
- Monitoring resumes successfully.

TEST C — MAINTENANCE MODE PERSISTENCE

Enable maintenance mode.

Restart only nas-watchdog.service.

Verify maintenance mode remains enabled.

Verify automatic corrective actions remain suspended.

TEST D — INTENTIONAL IMMICH SHUTDOWN

While maintenance mode is enabled:

- Stop only immich_server.
- Observe at least three monitoring cycles.
- Verify Immich remains stopped.
- Verify the watchdog does not attempt to restart it.
- Verify all other Immich containers remain operational.
- Verify unrelated Pi services remain operational.

TEST E — AUTOMATIC RECOVERY AFTER MAINTENANCE

Disable maintenance mode.

Verify the watchdog:

- Performs a fresh dependency assessment.
- Verifies NAS connectivity.
- Verifies the correct CIFS mount.
- Verifies host reference readability.
- Starts Immich automatically.
- Verifies a fresh container-side reference read.
- Verifies Immich application health.
- Records the successful automatic recovery.

Measure the total recovery time.

TEST F — FINAL HEALTHY OPERATION

Observe at least five consecutive healthy monitoring
cycles following recovery.

Verify:

- No restart loops.
- No unexpected corrective actions.
- No unresolved Docker exec operations.
- Matching host and container reference checksums.
- Correct recovery counters.
- Correct maintenance mode status.
- Automatic recovery remains enabled.
- All unrelated production services remain operational.


7. ADDITIONAL SIMULATED TESTS

Verify the following using controlled fixtures:

- Rolling-hour rate-limit expiration.
- Restart cooldown.
- Extended NAS outage.
- Retry backoff.
- Docker daemon disconnect and reconnect.
- Docker exec timeout and subsequent termination.
- Persistent quarantine across watchdog restart.
- Same-name replacement container.
- Unresolved mount operations.
- Stale container bind mount recovery.

Clearly distinguish simulated tests from live
production tests.


8. ROLLBACK READINESS

Verify the rollback procedure remains applicable
after automatic recovery activation.

Do not execute the full live rollback test yet.

If an unexpected production failure occurs:

- Stop further testing.
- Preserve diagnostic evidence.
- Enable maintenance mode where appropriate.
- Prevent repeated corrective actions.
- Report the failure.
- Recommend safe recovery or rollback.

Do not silently continue after a failed safety test.


9. COMPLETION REPORT

Update:

NASWatchdog/docs/BUILD_003_RESULTS.md

Include:

- Completed Phase E activities.
- Completed initial Phase F tests.
- Version and build information.
- Updated acceptance criteria.
- Automated regression test results.
- Live test results.
- Simulated test results.
- Immich restart policy before and after activation.
- Persistent Compose configuration changes.
- Watchdog service configuration.
- Recovery timing measurements.
- Corrective action history.
- Resource consumption.
- Production status JSON.
- Relevant journal evidence.
- Maintenance mode verification.
- Rollback readiness.
- Unrelated service preservation.
- Known defects and limitations.
- Outstanding production tests.
- Complete changed file inventory.
- Git status.
- Decisions made without explicit user guidance.

Report each acceptance criterion as:

PASS
FAIL
NOT VERIFIED

Do not mark reboot or NAS outage recovery criteria
as PASS based solely on simulated tests.


10. MANDATORY APPROVAL CHECKPOINT

Stop after completing the authorized tests.

Wait for further authorization before:

- Rebooting the NAS.
- Rebooting the Raspberry Pi.
- Disconnecting the NAS.
- Unmounting the NAS.
- Simulating production network failures.
- Performing a full live rollback.
- Upgrading Immich.

Do not begin BUILD_004.

Do not commit or push.

==================== END OF REQUIREMENTS ====================