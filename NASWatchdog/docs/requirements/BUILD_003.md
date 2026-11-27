Site-specific network addresses and reference-file details in this checkpoint copy are examples. The exact original is retained privately.

==================== START OF REQUIREMENTS ====================

NASWatchdog — BUILD_003

1. BUILD IDENTIFICATION

Component: NASWatchdog
Version: 0.3.0
Build: 003
Title: Raspberry Pi Deployment and Production Recovery Validation

BUILD_002 is approved for local implementation.

Read and comply with both parent and component AGENTS.md.

Read the following existing documents before proceeding:

NASWatchdog/docs/BUILD_002_RESULTS.md
NASWatchdog/docs/BUILD_002_TRACEABILITY.md
NASWatchdog/docs/BUILD_003_LIVE_PLAN.md
NASWatchdog/docs/architecture/RECOVERY.md

Save these complete requirements in:

NASWatchdog/docs/requirements/BUILD_003.md

Verify that the END OF REQUIREMENTS marker is present
before beginning implementation.


2. MANDATORY RULES

- Preserve all existing ScreenSaver changes.
- Restrict repository changes to NASWatchdog/.
- Preserve all existing functionality.
- Do not commit or push without authorization.
- Never modify or delete original photographs.
- Never modify the Immich database.
- Never force-unmount or lazily unmount filesystems.
- Never automatically reboot the Raspberry Pi.
- Never restart the entire Docker daemon.
- Never interfere with unrelated Raspberry Pi services.
- Never expose credentials in logs or reports.
- Do not introduce paid services.
- Do not upgrade Immich during this build.
- Do not implement remote machine learning.
- Maintain complete regression coverage.
- Report all blockers, defects and limitations.
- Combine required user commands into one command block.
- Windows PowerShell command blocks must begin with clear.


3. PRODUCTION ENVIRONMENT

Raspberry Pi: Raspberry Pi 5
Pi address: 192.0.2.115
SSH user: rdavison
NAS: WD My Cloud
NAS address: 192.0.2.62
SMB port: 445
NAS share: RonsMaster
Mount point: /mnt/ronsmaster
Filesystem: CIFS
SMB version: 3.0
Authentication: Guest

Immich version: 2.7.5
Immich directory: /path/to/immich
Immich server container: immich_server
Immich port: 2283

Watchdog installation: /opt/nas-watchdog
Watchdog configuration: /etc/nas-watchdog
Watchdog persistent state: /var/lib/nas-watchdog
Watchdog service: nas-watchdog.service

Other production services include:

- WireGuard
- Financial Model
- Wordle
- Raspberry Pi monitoring
- Immich PostgreSQL
- Immich Redis
- Immich machine learning

These services must remain unaffected by watchdog deployment
and recovery operations.


4. PHASE A — PRE-DEPLOYMENT VALIDATION

Run the complete local regression suite.

Verify the installed production environment using read-only
commands.

Check:

- SSH connectivity.
- Python version.
- Systemd version.
- Docker Engine version.
- Supported Docker API version.
- Docker socket permissions.
- Available disk space.
- Available memory.
- Current CPU temperature.
- Current NAS mount configuration.
- Current CIFS mount status.
- Current systemd automount status.
- Current Immich restart policy.
- Current Immich health.
- Current Immich bind mount configuration.
- Host reference photograph readability.
- Container reference photograph readability.
- Matching reference photograph checksums.
- Existing production service status.
- Availability of required deployment tools.

Capture a production baseline.

Do not assume Docker API version 1.57 is supported.

Use the actual supported API version.

Verify that the deployment scripts are compatible with the
production operating system.

If SSH access requires credentials, ask the user to execute
the necessary commands rather than attempting to discover
or store credentials.


5. PHASE B — BACKUP AND ROLLBACK PREPARATION

Before making production configuration changes:

- Back up /etc/fstab.
- Back up Immich Docker Compose configuration.
- Back up Immich environment configuration securely.
- Record the existing Immich restart policy.
- Record the existing container image identifiers.
- Record relevant systemd configuration.
- Record existing production service status.
- Verify backup files exist and are readable.
- Verify rollback instructions are complete.

The user has already copied an Immich database backup
to the Windows laptop.

Do not copy the entire photograph collection.

Do not copy generated thumbnails or encoded videos.

Do not modify the Immich database.

Document exactly how to restore the original configuration
if watchdog deployment fails.


6. PHASE C — MONITORING-ONLY DEPLOYMENT

Install NASWatchdog on the Raspberry Pi.

Authorization for BUILD_003 permits installation and
monitoring-only deployment.

It does not authorize disruptive recovery tests or enabling
automatic corrective actions.

Requirements:

- Install the application under /opt/nas-watchdog.
- Install validated production configuration.
- Create required persistent state directories.
- Install the systemd service.
- Enable monitoring-only operation.
- Verify the service starts successfully.
- Verify automatic watchdog startup is configured.
- Verify structured logging.
- Verify status JSON generation.
- Verify persistent outage state.
- Verify the watchdog version and build number.
- Verify appropriate file permissions.
- Verify no credentials are exposed.
- Verify no unrelated services are restarted.

Do not change the Immich restart policy during this phase.

Do not enable automatic corrective actions.

Do not restart Immich unnecessarily.


7. PHASE D — LIVE MONITORING VALIDATION

Verify at least five consecutive successful monitoring
cycles against the actual production NAS and Immich.

Verify:

- NAS SMB connectivity.
- Correct CIFS mount.
- Actual host file readability.
- Actual container file readability.
- Reference photograph checksum verification.
- Immich health.
- Correct Docker container identification.
- Docker exec creation and inspection.
- Persistent status reporting.
- No unexpected corrective actions.
- No unexpected container restarts.
- Acceptable watchdog resource consumption.
- Continued availability of unrelated services.

Measure and report:

- Watchdog CPU usage.
- Watchdog memory usage.
- Monitoring cycle duration.
- Pi CPU temperature.
- Status file update frequency.

Validate the maintenance-mode commands without disrupting
Immich.

Validate dry-run recovery diagnostics.

Do not deliberately disconnect the NAS.

Do not deliberately stall CIFS operations on the production
system during this phase.


8. MANDATORY APPROVAL CHECKPOINT

After completing Phases A through D, STOP.

Provide a production monitoring validation report.

Include:

- Deployment results.
- Production environment compatibility.
- Actual Docker API version.
- Monitoring results.
- Sample production status JSON.
- Systemd service status.
- Resource consumption.
- Backup locations.
- Rollback readiness.
- Outstanding issues.
- Existing production service status.
- Recommended next actions.

Wait for explicit user approval before:

- Changing the Immich restart policy.
- Enabling automatic recovery.
- Stopping or restarting Immich for testing.
- Unmounting the NAS.
- Disconnecting the NAS.
- Rebooting the NAS.
- Rebooting the Raspberry Pi.
- Simulating production network failures.

Do not treat authorization to install monitoring-only
software as authorization to perform disruptive tests.


9. PHASE E — AUTOMATIC RECOVERY ACTIVATION

Execute this phase only after explicit user approval.

Before enabling automatic recovery:

- Verify monitoring-only deployment is healthy.
- Verify the NAS is mounted and readable.
- Verify Immich is healthy.
- Verify rollback readiness.
- Verify persistent maintenance mode.
- Verify watchdog startup ordering.
- Verify the watchdog can manage only the intended
  Immich server container.

Apply the prepared Immich startup protection configuration.

Ensure both the running container restart policy and the
persistent Docker Compose configuration are updated.

Ensure future Compose recreation does not accidentally
restore unconditional Immich startup.

Preserve the restart policies of PostgreSQL, Redis,
machine learning and unrelated Docker containers.

Verify Docker daemon startup cannot bypass the Immich
startup guard during normal unattended startup.

Enable automatic recovery.

Verify that healthy operation does not trigger unnecessary
restarts.

Retain the following defaults unless production validation
demonstrates a need to change them:

Monitoring interval: 60 seconds
Consecutive failure threshold: 2
Initial recovery backoff: 60 seconds
Maximum recovery backoff: 300 seconds
Restart cooldown: 120 seconds
Maximum start attempts: 3 per rolling hour

The rolling-hour rate limit must expire automatically.

Do not permanently abandon recovery after the limit
has been reached.

Persist rate-limit state across watchdog restarts.


10. PHASE F — CONTROLLED RECOVERY TESTING

Execute disruptive tests only after explicit approval
for the relevant test.

Test scenarios:

T-001:
Watchdog restart while all dependencies are healthy.

T-002:
Persistent maintenance mode across watchdog restart.

T-003:
Intentional Immich shutdown during maintenance.

T-004:
Automatic Immich recovery after maintenance ends.

T-005:
NAS mount unavailable while NAS remains reachable.

T-006:
NAS becomes available after delayed startup.

T-007:
Host NAS accessible but container bind mount stale.

T-008:
Temporary NAS connectivity interruption.

T-009:
NAS reboot while Raspberry Pi remains operational.

T-010:
Raspberry Pi reboot while NAS remains operational.

T-011:
Raspberry Pi starts before NAS becomes available.

T-012:
NAS starts before Raspberry Pi.

T-013:
Both devices restart simultaneously.

T-014:
Extended NAS outage and bounded retry behaviour.

T-015:
Docker exec timeout and subsequent recovery.

T-016:
Watchdog restart during an active recovery.

T-017:
Same-name replacement Docker container.

T-018:
Restart cooldown and rolling-hour rate limit.

T-019:
Preservation of unrelated production services.

T-020:
Successful rollback to original configuration.

Do not deliberately create an uninterruptible kernel
I/O condition on the production Pi.

Use controlled fixtures for hazardous or impractical
failure scenarios.

Clearly distinguish simulated tests from live tests.

Do not interrupt an active backup, file transfer or
database maintenance operation to conduct testing.

For every test, record:

- Test identifier.
- Initial conditions.
- Actions performed.
- Expected result.
- Actual result.
- Detection time.
- Recovery time.
- Corrective actions.
- Relevant log evidence.
- Final service status.
- PASS, FAIL or NOT VERIFIED.


11. PRODUCTION SAFETY

If unexpected production behaviour occurs:

- Stop further disruptive testing.
- Preserve diagnostic evidence.
- Enable maintenance mode where appropriate.
- Do not issue duplicate uncertain operations.
- Do not attempt destructive corrective actions.
- Notify the user.
- Recommend safe recovery or rollback.

Never claim successful recovery solely because Docker
reports that Immich is healthy.

Successful recovery requires:

- Correct NAS mount.
- Successful host reference read.
- Successful fresh container reference read.
- Healthy Immich server.
- No unresolved required dependency failures.


12. IMMICH UPGRADE PREPARATION

The user intends to upgrade Immich from v2.7.5 to v3.4.2
after successful watchdog deployment and recovery testing.

Prepare a documented maintenance procedure covering:

- Enabling watchdog maintenance mode.
- Confirming corrective actions are suspended.
- Creating a fresh Immich database backup.
- Preserving current Immich configuration.
- Performing an authorized Immich upgrade.
- Verifying NAS accessibility after the upgrade.
- Verifying the Immich startup guard remains effective.
- Verifying the Immich restart policy.
- Disabling maintenance mode.
- Confirming normal watchdog operation.

Do not perform the Immich upgrade during BUILD_003.

All Immich machine-learning processing will remain on
the Raspberry Pi 5.

Remote machine learning is explicitly excluded.


13. REGRESSION TESTING

Retain all 44 passing BUILD_002 automated tests.

Add tests for any new functionality or defects discovered
during deployment.

Verify:

- Windows regression compatibility.
- Linux runtime compatibility.
- Production configuration validation.
- Deployment idempotency.
- Rollback behaviour.
- Version reporting.
- Persistent state compatibility.
- Monitoring-only safety.
- Maintenance mode.
- Automatic recovery safety.
- Rolling-hour rate-limit expiration.

Report passed, failed and skipped test counts.

Do not silently skip failing tests.


14. ACCEPTANCE CRITERIA

AC-001: Existing BUILD_002 regression tests pass.
AC-002: Production environment compatibility verified.
AC-003: Installed Docker API compatibility verified.
AC-004: Production baseline recorded.
AC-005: Configuration backups verified.
AC-006: Rollback procedure prepared.
AC-007: Watchdog installed successfully.
AC-008: Systemd service operational.
AC-009: Monitoring-only mode verified.
AC-010: Five consecutive healthy production checks.
AC-011: Production host NAS readability verified.
AC-012: Production container NAS readability verified.
AC-013: Production Docker exec inspection verified.
AC-014: Status JSON verified.
AC-015: Journald logging verified.
AC-016: Resource consumption measured.
AC-017: Maintenance mode verified.
AC-018: Dry-run diagnostics verified.
AC-019: Automatic recovery activation authorized.
AC-020: Immich startup protection verified.
AC-021: Runtime recovery verified.
AC-022: Stale Docker bind recovery verified.
AC-023: Retry backoff verified.
AC-024: Restart rate limiting verified.
AC-025: Delayed NAS startup recovery verified.
AC-026: Independent NAS reboot recovery verified.
AC-027: Independent Pi reboot recovery verified.
AC-028: Simultaneous reboot recovery verified.
AC-029: Rollback validated.
AC-030: Unrelated production services preserved.
AC-031: Existing ScreenSaver changes preserved.
AC-032: No unauthorized Git commit or push.
AC-033: No unauthorized Immich upgrade.
AC-034: Version 0.3.0 and BUILD_003 reported.
AC-035: Complete production validation report provided.

Report each criterion as PASS, FAIL or NOT VERIFIED.

At the mandatory approval checkpoint, criteria requiring
later authorized phases must remain NOT VERIFIED.


15. BUILD COMPLETION REPORT

Provide:

- Version, build number and build timestamp.
- Executive summary.
- Completed deployment phases.
- Complete changed file inventory.
- Production compatibility results.
- Automated regression results.
- Live test results.
- Simulated test results.
- Acceptance criteria results.
- Production status JSON.
- Systemd service status.
- Watchdog resource consumption.
- Recovery timing measurements.
- Backup and rollback information.
- Known limitations.
- Outstanding defects.
- Production service status.
- Git status.
- Decisions made without explicit user guidance.
- Recommendations for the Immich upgrade.

Save the report in:

NASWatchdog/docs/BUILD_003_RESULTS.md

Do not begin BUILD_004.

Do not upgrade Immich.

STOP after Phase D and wait for explicit authorization
before activating automatic recovery or conducting
disruptive production tests.

==================== END OF REQUIREMENTS ====================