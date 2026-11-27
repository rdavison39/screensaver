Site-specific network addresses and reference-file details in this checkpoint copy are examples. The exact original is retained privately.

==================== START OF REQUIREMENTS ====================

NASWatchdog — BUILD_002

1. BUILD IDENTIFICATION

Component: NASWatchdog
Version: 0.2.0
Build: 002
Title: Automatic NAS Recovery and Immich Startup Protection

BUILD_001 is conditionally accepted.

All outstanding BUILD_001 deficiencies must be addressed
as part of BUILD_002.

Read and comply with both the parent and component AGENTS.md
files.

Save these complete requirements in:

NASWatchdog/docs/requirements/BUILD_002.md

Verify that the END OF REQUIREMENTS marker is present before
beginning implementation.


2. MANDATORY DEVELOPMENT RULES

- Preserve all existing ScreenSaver changes.
- Restrict changes to NASWatchdog/.
- Preserve existing NASWatchdog functionality.
- Do not initialize a separate Git repository.
- Do not commit or push without authorization.
- Do not deploy to production during BUILD_002.
- Do not modify production configuration during BUILD_002.
- Never modify or delete original photographs.
- Never modify the Immich database.
- Never automatically reboot the Raspberry Pi.
- Never force-unmount a filesystem.
- Never restart the entire Docker daemon as a recovery action.
- Never interfere with unrelated Raspberry Pi services.
- Do not introduce paid services.
- Maintain complete automated regression coverage.
- Report blockers, defects and design limitations explicitly.


3. RESOLVE BUILD_001 OUTSTANDING ITEMS

Before implementing automatic corrective actions:

- Complete the BUILD_001 requirements record.
- Identify the missing original requirements.
- Resolve all five partially covered test scenarios identified
  during the BUILD_001 verification.
- Produce an updated requirements-to-test traceability table.
- Run the complete BUILD_001 regression suite.

Do not invent missing original requirements.

If the complete original requirements cannot be recovered,
report exactly what is missing and request the missing text
before proceeding.

Retain the BUILD_001 verification findings in the repository.


4. DOCKER EXEC QUARANTINE CORRECTION

Implement the recovery approach recommended during the
BUILD_001 verification.

Requirements:

- Track reference probes by actual Docker container ID,
  not simply configured container name.
- Permit no more than one outstanding reference probe
  per container.
- Persist the Docker exec ID before starting the probe.
- Inspect timed-out Docker exec operations using bounded
  requests and retry backoff.
- Allow fresh probes after the daemon confirms the previous
  exec has terminated.
- Handle replacement containers with the same configured name.
- Preserve uncertain probe state across watchdog restarts.
- Do not assume that terminating the local Docker CLI
  terminates the underlying Docker exec operation.
- Do not clear quarantine merely because the watchdog
  restarted.
- Handle Docker daemon disconnects and reconnects.
- Handle container removal and replacement safely.
- Report uncertain or stalled probes explicitly.
- Require a fresh successful container-side reference
  read before declaring recovery.

Use Docker Engine API capabilities compatible with the
actual installed Docker version.

Do not assume API version 1.57 is available.

Document any remaining limitations associated with
uninterruptible Linux CIFS operations.


5. AUTOMATIC NAS RECOVERY

Implement configurable automatic recovery for required
NAS shares.

The production NAS is:

Device: WD My Cloud
Address: 192.0.2.62
SMB port: 445
Share: RonsMaster
Mount point: /mnt/ronsmaster
Filesystem: CIFS
Authentication: Guest
SMB version: 3.0

Recovery must:

- Detect when the NAS is unavailable.
- Detect when the NAS becomes reachable.
- Verify SMB connectivity.
- Verify the expected remote share is mounted.
- Attempt safe mounting when appropriate.
- Verify actual reference file readability.
- Distinguish missing mounts from inaccessible mounts.
- Detect incorrect filesystem mounts.
- Avoid mounting over an unexpected filesystem.
- Avoid duplicate mount attempts.
- Avoid accumulating blocked mount processes.
- Respect maintenance mode.
- Record every recovery attempt and its outcome.

Use the existing systemd-managed mount configuration.

Do not introduce a second competing mount mechanism.

Never force-unmount or lazily unmount a filesystem.

If safe recovery is not possible, report the failure
and continue bounded monitoring.


6. IMMICH STARTUP PROTECTION

Implement a startup guard specifically for:

Container: immich_server
Compose directory: /path/to/immich

The Immich server must not start automatically against
an empty local mount directory.

Prepare a production deployment mechanism that:

- Replaces the Immich server's unconditional restart
  policy with controlled startup.
- Prevents Docker daemon startup from bypassing the guard.
- Allows other Docker containers to start normally.
- Verifies NAS availability before starting Immich.
- Verifies the correct CIFS mount.
- Verifies reference file readability.
- Verifies required Immich dependencies are ready.
- Starts Immich only after prerequisite checks pass.
- Verifies container-side NAS accessibility after startup.
- Reports startup failures clearly.

Preserve the existing restart policies for:

- immich_postgres
- immich_redis
- immich_machine_learning
- All unrelated Docker containers

Do not introduce a global Docker dependency on the NAS.

Prepare configuration changes and deployment scripts,
but do not apply them to the production Raspberry Pi
during BUILD_002.


7. IMMICH RUNTIME PROTECTION

When a required NAS dependency fails during normal
operation:

- Detect the failure.
- Confirm the failure using the configured threshold.
- Protect Immich from operating against unavailable
  original photograph storage.
- Stop only the Immich server when appropriate.
- Record why the server was stopped.
- Attempt safe NAS recovery.
- Restart Immich after host storage has been verified.
- Verify container-side reference file accessibility.
- Verify Immich application health.
- Record successful recovery only after all required
  checks pass.

If the host can access the NAS but Immich cannot,
account for stale Docker private bind mount references.

Restart the Immich server only when justified by
verified dependency conditions.

Do not restart healthy services unnecessarily.

Distinguish reference file deletion or checksum mismatch
from an actual storage outage.

Do not repeatedly restart Immich because an individual
reference photograph has been renamed or modified.


8. RECOVERY STATE MACHINE

Implement an explicit recovery state machine.

Suggested states:

HEALTHY
STARTUP_WAIT
FAILURE_PENDING
OUTAGE_CONFIRMED
PROTECTING_APPLICATION
WAITING_FOR_NAS
MOUNT_RECOVERY
HOST_STORAGE_VERIFIED
APPLICATION_STARTING
APPLICATION_RECOVERY
VERIFYING_RECOVERY
RECOVERY_COMPLETE
RETRY_BACKOFF
RECOVERY_BLOCKED
MAINTENANCE

Adapt these states where technically appropriate.

Document transitions, entry conditions, permitted
corrective actions and exit conditions.

Persist sufficient state to resume safely following
watchdog restarts.

Ensure repeated execution is safe and idempotent.


9. RETRY AND RESTART PROTECTION

Configurable initial defaults:

Monitoring interval: 60 seconds
Consecutive failures before runtime protection: 2
Initial recovery retry interval: 60 seconds
Maximum retry interval: 300 seconds
Network timeout: 5 seconds
Filesystem probe timeout: 10 seconds
Docker command timeout: 15 seconds

Implement:

- Increasing retry backoff.
- Maximum retry interval.
- Restart cooldown.
- Configurable restart rate limits.
- Protection against rapid restart loops.
- Protection against overlapping recovery operations.
- Persistent recovery attempt tracking.
- Bounded command execution.
- Safe handling of blocked operations.

Continue monitoring during prolonged NAS outages.

Do not permanently abandon recovery simply because
the NAS has been offline for an extended period.

Where an operation remains uncertain or blocked,
continue safe diagnostics without issuing duplicate
operations.


10. MAINTENANCE MODE

Implement operational maintenance mode.

Maintenance mode must:

- Persist across watchdog restarts.
- Persist across Raspberry Pi reboots.
- Suppress automatic corrective actions.
- Prevent intentionally stopped Immich containers
  from being automatically restarted.
- Continue safe monitoring and status reporting.
- Clearly indicate that recovery is suspended.

Provide documented commands to:

- Enable maintenance mode.
- Disable maintenance mode.
- Query maintenance mode.
- Perform a read-only health check.

Maintenance mode must support planned Immich upgrades.

Disabling maintenance mode must trigger a fresh
dependency assessment before corrective actions resume.


11. OPERATING MODES

Support at least:

MONITOR_ONLY
AUTOMATIC_RECOVERY
MAINTENANCE

Default to MONITOR_ONLY until explicitly configured
otherwise.

Do not enable automatic production recovery during
BUILD_002.

Provide a dry-run mechanism that reports proposed
corrective actions without executing them.


12. STATUS AND DIAGNOSTICS

Extend the existing JSON status schema.

Preserve backward compatibility where possible.

Include:

- Current operating mode.
- Recovery state.
- Current outage duration.
- Last recovery attempt.
- Next scheduled recovery attempt.
- Recovery attempt count.
- Successful automatic recovery count.
- Failed recovery count.
- Immich restart count.
- Last corrective action.
- Last corrective action result.
- Current retry backoff.
- Maintenance mode status.
- Docker exec quarantine status.
- Recovery blockers.
- Version and build identification.

Distinguish observed recovery from automatic recovery.

Maintain structured journald-compatible logging.

Never expose credentials.


13. DEPLOYMENT PREPARATION

Prepare repeatable deployment and rollback scripts.

Proposed production directory:

/opt/nas-watchdog

Proposed configuration directory:

/etc/nas-watchdog

Proposed persistent state directory:

/var/lib/nas-watchdog

Proposed systemd service:

nas-watchdog.service

Deployment must ultimately support:

- Installing the application.
- Validating configuration.
- Installing systemd service definitions.
- Backing up affected production configuration.
- Configuring Immich startup protection.
- Enabling watchdog monitoring.
- Explicitly enabling automatic recovery.
- Upgrading existing watchdog installations.
- Rolling back watchdog installations.
- Restoring the original Immich restart policy.
- Uninstalling the watchdog safely.

Deployment scripts must be idempotent.

Do not store production passwords in Git.

Document required Linux permissions and Docker access.

Use the minimum practical privileges.

Do not execute deployment scripts during BUILD_002.


14. AUTOMATED TESTING

Retain and pass all BUILD_001 regression tests.

Resolve the five partially covered BUILD_001 scenarios.

Add automated tests covering:

- NAS unavailable during startup.
- NAS becoming available after a delayed startup.
- NAS unavailable during normal operation.
- Temporary network interruption.
- Prolonged NAS outage.
- SMB authentication failure.
- Missing CIFS mount.
- Incorrect filesystem mounted.
- Successful mount recovery.
- Failed mount recovery.
- Blocked mount operation.
- Host NAS readable but container NAS inaccessible.
- Stale Docker bind mount.
- Successful Immich restart.
- Failed Immich restart.
- Immich dependencies not ready.
- Immich health check failure.
- Reference photograph missing.
- Reference photograph checksum mismatch.
- Docker daemon unavailable.
- Docker daemon disconnect and reconnect.
- Docker exec timeout.
- Docker exec eventually terminates.
- Docker exec remains stalled.
- Docker exec state survives watchdog restart.
- Same-name replacement container.
- Container removal confirmation.
- Maintenance mode activation.
- Maintenance mode persistence.
- Intentional Immich shutdown during maintenance.
- Maintenance mode deactivation.
- Monitoring-only operation.
- Dry-run operation.
- Retry backoff.
- Restart cooldown.
- Restart rate limiting.
- Overlapping recovery prevention.
- Persistent recovery counters.
- Recovery state persistence.
- Recovery after watchdog restart.
- Deployment script validation.
- Rollback script validation.
- Preservation of unrelated services.
- Prevention of unauthorized destructive operations.

Use mocked dependencies and controlled test fixtures.

Automated tests must run on Windows without requiring
access to the production Raspberry Pi or NAS.

Where Linux-specific behaviour cannot be verified on
Windows, identify the required BUILD_003 live tests.

Do not claim that simulated tests prove production
CIFS or Docker recovery behaviour.


15. BUILD_003 LIVE VALIDATION PLAN

Prepare, but do not execute, a detailed live test plan.

Required production scenarios:

- Raspberry Pi boots before WD My Cloud.
- WD My Cloud boots before Raspberry Pi.
- Both devices reboot simultaneously.
- Raspberry Pi reboots independently.
- NAS reboots independently.
- Temporary network interruption.
- Extended NAS outage.
- Stale Docker bind mount.
- Stalled CIFS operation.
- Docker exec timeout and subsequent recovery.
- Watchdog restart during recovery.
- Planned Immich maintenance.
- Successful recovery after maintenance.
- Preservation of unrelated Raspberry Pi services.

Define expected results, verification commands,
safety precautions and rollback procedures.

Any disruptive production test requires explicit
authorization.


16. ACCEPTANCE CRITERIA

AC-001: BUILD_001 requirements record completed.
AC-002: All partial BUILD_001 test scenarios resolved.
AC-003: All BUILD_001 regression tests pass.
AC-004: Docker exec quarantine limitation corrected.
AC-005: Docker probe state persists across restarts.
AC-006: Same-name container replacement handled safely.
AC-007: Automatic NAS recovery implemented.
AC-008: Immich startup guard implemented.
AC-009: Immich runtime protection implemented.
AC-010: Stale Docker mount recovery implemented.
AC-011: Recovery state machine implemented.
AC-012: Retry backoff implemented.
AC-013: Restart-loop protection implemented.
AC-014: Maintenance mode persists across restarts.
AC-015: Monitoring-only mode preserved.
AC-016: Dry-run operation supported.
AC-017: Persistent recovery tracking implemented.
AC-018: Extended JSON diagnostics implemented.
AC-019: Structured logging implemented.
AC-020: Deployment scripts prepared.
AC-021: Rollback scripts prepared.
AC-022: All automated regression tests pass.
AC-023: BUILD_003 live validation plan documented.
AC-024: Existing ScreenSaver changes preserved.
AC-025: No unrelated files modified.
AC-026: No production deployment performed.
AC-027: No unauthorized Git commit or push.
AC-028: Version 0.2.0 and BUILD_002 reported.
AC-029: Complete requirements-to-test traceability.
AC-030: Complete build completion report provided.


17. BUILD COMPLETION REPORT

Provide:

- Version, build number and build timestamp.
- Executive summary.
- BUILD_001 outstanding issue resolution.
- Requirements completeness verification.
- Complete created and modified file inventory.
- Architecture decisions.
- Recovery state machine description.
- Docker quarantine correction description.
- Automated test results.
- Requirements-to-test traceability.
- Acceptance criteria results.
- Sample healthy status JSON.
- Sample outage status JSON.
- Sample recovery status JSON.
- Sample maintenance status JSON.
- Known limitations.
- Outstanding defects.
- Production validation requirements.
- Deployment and rollback approach.
- Git status.
- Confirmation that existing ScreenSaver changes remain intact.
- Confirmation that no production deployment occurred.
- Recommendations for BUILD_003.

Report every acceptance criterion as:

PASS
FAIL
NOT VERIFIED

Distinguish local implementation verification from
production verification.

Report all decisions made without explicit user guidance.

Stop after BUILD_002.

Do not begin BUILD_003.

Do not deploy to production.

Wait for review and authorization.

==================== END OF REQUIREMENTS ====================