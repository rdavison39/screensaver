Site-specific network addresses and reference-file details in this checkpoint copy are examples. The exact original is retained privately.

==================== START OF REQUIREMENTS ====================

NASWatchdog — BUILD_001

1. BUILD IDENTIFICATION

Component: NASWatchdog
Build: 001
Version: 0.1.0
Title: Foundation, NAS Monitoring and Diagnostics
Parent project: ScreenSaver
Language: Python 3.11
Development platform: Windows
Production platform: Raspberry Pi 5, Linux, systemd

Project directory:
C:\Rons Documents\Rons Personal Stuff\gitRepos\repo-programs\screenSaver\NASWatchdog

Future production deployment directory:
/opt/nas-watchdog

2. MANDATORY DEVELOPMENT RULES

1. Read and comply with the existing root AGENTS.md.
2. Create a component-specific NASWatchdog/AGENTS.md.
3. Restrict all BUILD_001 file changes to the NASWatchdog directory.
4. Preserve all existing ScreenSaver functionality and uncommitted changes.
5. Do not initialize a separate Git repository.
6. Maintain independent NASWatchdog build and version numbers.
7. Maintain numbered, version-controlled build requirements.
8. Include automated regression tests for every build.
9. Never remove existing functionality without approval.
10. Never modify or delete original photographs.
11. Never interfere with unrelated Raspberry Pi services.
12. Never automatically reboot the Raspberry Pi.
13. Never force-unmount a filesystem.
14. Do not deploy to production without explicit authorization.
15. Do not commit or push changes without authorization.
16. Do not introduce paid services or subscriptions.
17. Provide a complete build completion report against the acceptance criteria.
18. Combine any required user-executed commands into one command block. Windows PowerShell command blocks must begin with clear.
19. Preserve all existing staged, unstaged and untracked ScreenSaver changes.
20. Save these requirements in NASWatchdog/docs/requirements/BUILD_001.md.

3. BACKGROUND AND PROBLEM STATEMENT

The Raspberry Pi hosts Immich, which accesses original photographs stored on a WD My Cloud NAS.

On November 12, 2026, the Raspberry Pi and NAS were rebooted. The likely cause of the subsequent outage was that the Raspberry Pi became operational before the NAS was ready.

The NAS mount failed, but Immich started anyway.

Immich continued reporting a healthy Docker status for approximately 15 days despite being unable to access the original photographs.

Manual recovery required:

1. Mounting the NAS on the Raspberry Pi.
2. Restarting the Immich server container.
3. Verifying that original photographs were accessible.

Docker uses private bind mount propagation (rprivate), meaning that restoring a host mount does not necessarily restore access inside an already-running container.

NASWatchdog must ultimately detect these conditions and automatically recover without user intervention.

BUILD_001 establishes the monitoring foundation.

Corrective actions will be implemented in BUILD_002.

4. EXISTING PRODUCTION ENVIRONMENT

Raspberry Pi: Raspberry Pi 5
Pi IP address: 192.0.2.115
Operating system: Debian 12-based Raspberry Pi OS
Python: 3.11.2
Systemd: 252
NAS: WD My Cloud
NAS IP address: 192.0.2.62
SMB port: 445
Required NAS share: RonsMaster
Mount location: /mnt/ronsmaster
SMB version: 3.0
Authentication: Guest
Immich version: 2.7.5
Immich installation: /path/to/immich
Immich container: immich_server
Immich port: 2283
Container NAS access: Read-only
Docker mount propagation: rprivate
Immich restart policy: always

The existing /etc/fstab entry has already been updated to:

//192.0.2.62/RonsMaster /mnt/ronsmaster cifs guest,vers=3.0,uid=1000,gid=1000,file_mode=0777,dir_mode=0777,_netdev,nofail,x-systemd.automount,x-systemd.mount-timeout=30s 0 0

Do not modify this configuration during BUILD_001.

The configuration has been validated with zero errors and zero warnings.

A second NAS share, Entertainment, currently has an authentication failure. It is outside the scope of BUILD_001.

Other applications running on the Raspberry Pi include WireGuard, Financial Model, Wordle and existing monitoring services. These must not be disrupted.

5. PROJECT STRUCTURE

Create the following structure, adapting it where technically appropriate:

```text
NASWatchdog/
    AGENTS.md
    README.md
    VERSION
    CHANGELOG.md
    pyproject.toml
    .gitignore
    config/
        watchdog.example.json
    src/
        nas_watchdog/
            __init__.py
            __main__.py
            config.py
            monitor.py
            network.py
            filesystem.py
            docker.py
            status.py
            logging_config.py
    tests/
        unit/
        integration/
    systemd/
    scripts/
    docs/
        architecture/
        requirements/
            BUILD_001.md
```

Document any deviations from this proposed structure.

Do not create a separate Git repository.

6. FUNCTIONAL REQUIREMENTS

FR-001 — CONFIGURATION MANAGEMENT

Implement JSON-based configuration supporting:

- Multiple NAS devices.
- Multiple NAS shares.
- Multiple dependent applications.
- Configurable monitoring intervals.
- Configurable network and filesystem timeouts.
- Configurable reference files.
- Configurable logging.
- Configurable status output location.
- Maintenance mode.
- Monitoring-only mode.

Validate configuration at startup.

Invalid configuration must produce a clear diagnostic error.

Do not hardcode production-specific paths or IP addresses into monitoring logic.

FR-002 — NAS NETWORK MONITORING

Determine whether the NAS SMB service is reachable using a TCP connection to port 445.

Distinguish between:

- Connection successful.
- Connection refused.
- Connection timeout.
- Network unreachable.
- Unexpected error.

ICMP ping alone must not be considered sufficient evidence that the NAS is operational.

FR-003 — FILESYSTEM MOUNT VALIDATION

Determine whether the required NAS share is mounted.

Validate:

- Expected mount point.
- Expected remote share.
- Expected filesystem type.
- Actual mount status.

Distinguish a CIFS mount from an ordinary local directory or an inactive automount.

A directory existing at /mnt/ronsmaster must not be interpreted as proof that the NAS is mounted.

Use appropriate Linux mount inspection mechanisms.

Account for systemd automount behaviour.

FR-004 — REFERENCE FILE VALIDATION

Support configurable reference files to verify actual NAS file readability.

The initial production reference photograph is:

/mnt/ronsmaster/example/reference-original.JPG

Its verified SHA-256 checksum is:

0000000000000000000000000000000000000000000000000000000000000000

Both the Raspberry Pi and Immich container have successfully read this photograph and produced matching checksums.

Requirements:

- Verify that the reference file exists and is readable.
- Support checksum verification.
- Support multiple reference files.
- Distinguish missing reference files from unreadable storage.
- Do not modify reference files.
- Do not recursively scan the photograph collection.
- Avoid unnecessary repeated full-file reads.
- Use bounded lightweight readability checks during normal monitoring.
- Support configurable periodic full checksum verification.

FR-005 — DOCKER MONITORING

Monitor the configured Immich container.

Determine:

- Whether Docker is available.
- Whether the container exists.
- Whether the container is running.
- Container health status.
- Container restart policy.
- NAS bind mount configuration.
- Whether the reference photograph is readable inside the container.

Docker reporting a healthy container must not override a failed NAS accessibility check.

FR-006 — FAILURE CLASSIFICATION

Implement distinct machine-readable states for at least the following:

HEALTHY:
Required storage and application checks pass.

NAS_UNREACHABLE:
NAS SMB service unavailable.

NAS_NOT_MOUNTED:
Expected CIFS mount missing.

NAS_WRONG_MOUNT:
Unexpected filesystem or remote share.

NAS_UNREADABLE:
Mounted storage cannot be read.

REFERENCE_FILE_MISSING:
Configured reference file missing.

REFERENCE_CHECKSUM_MISMATCH:
Reference file integrity differs.

DOCKER_UNAVAILABLE:
Docker cannot be contacted.

CONTAINER_MISSING:
Configured container does not exist.

CONTAINER_STOPPED:
Container exists but is not running.

CONTAINER_UNHEALTHY:
Container reports unhealthy.

CONTAINER_STARTING:
Container is still starting.

CONTAINER_NAS_INACCESSIBLE:
Host storage accessible but container cannot read it.

MAINTENANCE:
Maintenance mode enabled.

UNKNOWN:
Insufficient information.

MONITOR_ERROR:
Monitoring operation failed.

Retain individual check results when multiple failures occur simultaneously.

A failed or incomplete check must never be silently reported as healthy.

FR-007 — CONTINUOUS MONITORING

Implement continuous monitoring with these configurable defaults:

Monitoring interval: 60 seconds
Network timeout: 5 seconds
Filesystem probe timeout: 10 seconds
Docker command timeout: 15 seconds
Failure confirmation threshold: 2 consecutive failures
Full checksum verification: Every 60 minutes
Automatic corrective actions: Disabled

Prevent overlapping monitoring cycles.

Account for potentially blocked CIFS operations.

A stalled filesystem probe must not indefinitely block the main watchdog process or cause unlimited accumulation of probe processes.

Document limitations associated with uninterruptible Linux filesystem operations.

FR-008 — OUTAGE TRACKING

Track:

- Last successful check.
- Last attempted check.
- First detected failure.
- Current outage duration.
- Consecutive failures.
- Last successful recovery.
- Total detected outages.
- Total observed recoveries.
- Current failure classification.

Persist sufficient state to preserve outage history across watchdog restarts.

Observed recovery means that a previously failed dependency becomes healthy. It does not imply that the watchdog performed corrective action.

FR-009 — LOGGING

Implement structured operational logging.

Log:

- Watchdog startup and shutdown.
- Version and build number.
- Configuration validation results.
- State transitions.
- Failure details.
- Observed recoveries.
- Maintenance mode changes.
- Monitoring errors.

Support standard output suitable for systemd journald.

Avoid repetitive log flooding when a failure persists.

Never log credentials or sensitive configuration values.

FR-010 — MACHINE-READABLE STATUS

Produce an atomically updated JSON status file suitable for future integration with the existing Raspberry Pi Monitor.

Proposed production location:

/var/lib/nas-watchdog/status.json

Include:

- Application version.
- Build number.
- Status schema version.
- Watchdog operating mode.
- Overall health.
- NAS network status.
- Mount status.
- Host file accessibility.
- Docker status.
- Container health.
- Container file accessibility.
- Last check timestamp.
- Last successful check.
- Current outage duration.
- Consecutive failures.
- Recovery counters.
- Diagnostic messages.

Use UTC timestamps in machine-readable output.

Document the JSON schema and health-state semantics.

FR-011 — COMMAND-LINE INTERFACE

Support the following operations or documented equivalents:

python -m nas_watchdog --version
python -m nas_watchdog --validate-config
python -m nas_watchdog --check-once
python -m nas_watchdog --status
python -m nas_watchdog --run

The single-check operation must produce a clear human-readable diagnostic report.

Document exit codes for healthy, unhealthy and configuration-error conditions.

FR-012 — MAINTENANCE MODE

Implement maintenance-mode configuration and reporting.

Monitoring may continue during maintenance mode, but maintenance must be clearly indicated in status output.

Design maintenance mode so future builds can suppress corrective actions.

FR-013 — VERSION IDENTIFICATION

Expose the following information through the command-line interface, startup logs and status output:

- Component name.
- Version.
- Build number.
- Build date and time.

Maintain a single authoritative source for version and build information.

7. SAFETY REQUIREMENTS

BUILD_001 is strictly monitoring-only.

It must not:

- Mount or unmount NAS shares as an explicit corrective action.
- Restart or stop Docker containers.
- Start or stop Immich.
- Modify /etc/fstab.
- Modify Docker Compose configuration.
- Modify the Immich database.
- Modify original photographs.
- Reboot the Raspberry Pi.
- Change firewall rules.
- Modify unrelated services.

Accessing an existing systemd automount may implicitly trigger a mount attempt. Account for this behaviour and document it.

Do not install or enable production systemd services during this build.

8. TESTING REQUIREMENTS

Automated tests must run on Windows without requiring a physical NAS, Docker installation or Raspberry Pi.

Use dependency injection and simulated command execution where appropriate.

Include tests for:

1. Valid configuration.
2. Invalid configuration.
3. Missing configuration.
4. NAS reachable.
5. NAS unreachable.
6. Network timeout.
7. Connection refused.
8. Correct CIFS mount.
9. Missing mount.
10. Empty local directory masquerading as a mount.
11. Wrong remote share.
12. Wrong filesystem type.
13. Inactive automount.
14. Reference file readable.
15. Reference file missing.
16. Reference file unreadable.
17. Reference checksum mismatch.
18. Filesystem probe timeout.
19. Docker unavailable.
20. Container missing.
21. Container stopped.
22. Container starting.
23. Container unhealthy.
24. Healthy container with inaccessible NAS.
25. Host NAS accessible but container NAS inaccessible.
26. All dependencies healthy.
27. Multiple simultaneous failures.
28. Failure confirmation threshold.
29. Outage duration tracking.
30. Observed recovery tracking.
31. Persistence across watchdog restarts.
32. Maintenance mode.
33. Atomic status file updates.
34. Status schema validation.
35. Logging without credential exposure.
36. Prevention of overlapping monitoring cycles.
37. Bounded handling of stalled probes.
38. Version and build reporting.
39. Monitoring-only safety enforcement.
40. Graceful shutdown.

These are required test scenarios, not a requirement to create exactly 40 test functions.

All automated tests must pass before BUILD_001 is considered complete.

9. DOCUMENTATION REQUIREMENTS

Create documentation covering:

- Project purpose.
- Architecture.
- Configuration reference.
- Installation for local development.
- Windows test execution.
- Linux runtime requirements.
- Command-line usage.
- Failure classifications.
- Status JSON schema.
- Monitoring-only safety limitations.
- Known limitations.
- Future deployment approach.
- Future recovery architecture.

Save these complete requirements in:

NASWatchdog/docs/requirements/BUILD_001.md

10. FUTURE BUILD ROADMAP

Do not implement these future builds without authorization.

BUILD_001:
Foundation, monitoring and diagnostics.

BUILD_002:
Automatic NAS recovery and Immich startup protection.

BUILD_003:
Raspberry Pi deployment and outage recovery testing.

BUILD_004:
Integration with the existing Raspberry Pi Monitor.

BUILD_005:
Additional NAS shares, including Entertainment.

Future corrective actions must support:

- Retry backoff.
- Maintenance mode.
- Restart-loop prevention.
- Safe handling of stale Docker mount references.
- Automatic recovery after simultaneous Pi and NAS reboots.
- Automatic recovery when only the NAS is rebooted.
- Automatic recovery when only the Pi is rebooted.
- Automatic recovery following temporary network interruptions.
- Protection against prolonged NAS outages.
- Preservation of unrelated Raspberry Pi services.

The ultimate acceptance criterion for the completed watchdog is that the entire infrastructure can be powered off and restarted in any order, and Immich will recover without manual intervention.

11. ACCEPTANCE CRITERIA

AC-001:
NASWatchdog exists within the existing ScreenSaver repository.

AC-002:
No existing ScreenSaver files modified.

AC-003:
Existing uncommitted Android changes preserved.

AC-004:
Independent version 0.1.0 and BUILD_001 identification.

AC-005:
Validated configurable NAS monitoring.

AC-006:
Accurate SMB network connectivity monitoring.

AC-007:
Correct CIFS mount validation.

AC-008:
Reference file readability and checksum validation.

AC-009:
Docker and container health monitoring.

AC-010:
Container NAS accessibility monitoring.

AC-011:
Accurate failure classification.

AC-012:
Persistent outage and recovery tracking.

AC-013:
Structured operational logging.

AC-014:
Machine-readable status JSON.

AC-015:
Functional command-line interface.

AC-016:
Maintenance mode supported.

AC-017:
Monitoring-only safety enforced.

AC-018:
Bounded monitoring operations.

AC-019:
All automated tests pass.

AC-020:
Complete documentation.

AC-021:
Requirements saved in the repository.

AC-022:
No production deployment performed.

AC-023:
No unauthorized Git commit or push.

AC-024:
Complete build completion report provided.

12. BUILD COMPLETION REPORT

Upon completion, provide:

1. Version, build number and build timestamp.
2. Executive summary.
3. Implemented functionality.
4. Complete list of created and modified files.
5. Architecture decisions.
6. Automated test results, including passed, failed and skipped counts.
7. Acceptance criteria table with PASS, FAIL or NOT VERIFIED for every criterion.
8. Sample healthy status JSON.
9. Sample NAS failure status JSON.
10. Sample container NAS accessibility failure status JSON.
11. Known limitations.
12. Outstanding issues.
13. Git status.
14. Confirmation that existing ScreenSaver changes were preserved.
15. Confirmation that no production deployment occurred.
16. Recommendations for BUILD_002.

Do not claim production verification based solely on mocked or simulated tests.

Report any deviations from the requirements, blockers, implementation limitations and design decisions made without explicit user guidance.

Stop after BUILD_001 and wait for review and authorization.

Do not begin BUILD_002.

==================== END OF REQUIREMENTS ====================
