# NASWatchdog 0.3.0

NASWatchdog checks whether a NAS is reachable, correctly mounted and readable by both the host and a dependent Docker application. Build 002 adds a durable Docker probe ledger, guarded Immich startup and optional recovery. Monitoring-only is the default. See the [recovery configuration and operating modes](docs/architecture/RECOVERY.md), [Build 002 report](docs/BUILD_002_RESULTS.md) and [proposed live validation](docs/BUILD_003_LIVE_PLAN.md).

Build 003 adds a separate Phase C monitoring installer, service-level monitoring-only enforcement, cycle timing and Docker probe counters. See the [production checkpoint report](docs/BUILD_003_RESULTS.md) and [operating, rollback and future upgrade notes](docs/BUILD_003_OPERATIONS.md).

## Local development and tests

Use Python 3.11. The component can run from source with no runtime dependencies. On Windows, run from the ScreenSaver repository root with Python installed and the Windows Python launcher available.

```powershell
clear
Set-Location NASWatchdog
$env:PYTHONPATH = (Join-Path (Get-Location) 'src')
py -3.11 -m unittest discover -s tests -t . -v
py -3.11 -m nas_watchdog --version
py -3.11 -m nas_watchdog --config config/watchdog.example.json --validate-config
```

For packaged installation use `python -m pip install .` in an isolated Python environment. Runtime uses only the standard library. Production probes require Linux `/proc/self/mountinfo`, access to the configured mount namespace and reference files, and a local Docker CLI and daemon if applications are configured. Target containers require `sh`, `cat` and `dd`. Use the same Docker context that runs Immich and a trusted service PATH.

## Configuration

Copy the illustrative example to a private `config/watchdog.json` and replace the example identifiers and paths. Reference paths are relative to their share mount. `sha256` is optional and accepts a 64-character hex string. Select a separate local JSON status file whose parent directory already exists. Relative status paths resolve from the config directory. Identifiers appear in diagnostics, so use neutral labels. Provide no auth secrets in this configuration.

| Setting | Behavior |
| --- | --- |
| `devices[].{id,host,port,shares}` | NAS identifier, DNS name/IP, SMB TCP port (445 by default), nonempty share list |
| `shares[].{id,source,mount,filesystem,references}` | Unique share identifier and absolute Linux mount point, expected UNC, cifs (default) or smb3, nonempty reference list |
| `references[].{id,path,sha256}` | Unique per-share ID, relative file path without parent traversal, optional expected checksum |
| `applications[].{id,container,shares}` | Optional applications, Docker container name/ID, referenced share IDs |
| `read_only`, `propagation`, `restart_policy` | Expected bind mode (read-only by default), propagation (rprivate by default), optional policy |
| `interval`, `network_timeout`, `filesystem_timeout`, `docker_timeout` | Positive seconds, defaults 60/5/10/15 |
| `confirmation`, `checksum_interval` | Confirm after two consecutive failing cycles by default. Full SHA-256 at startup and every 3,600 seconds after each completed checksum |
| `status_path`, `logging.level` | Required JSON status file, optional log threshold DEBUG/INFO/WARNING/ERROR |
| `maintenance`, `monitoring_only` | Defaults false and true. Automatic recovery requires an explicit, validated `recovery` section |

## CLI

Run `python -m nas_watchdog` with one operation and optional `--config PATH` (except `--version`, which needs no configuration).

| Operation | Output |
| --- | --- |
| `--version` | JSON build identity |
| `--validate-config` | Validation result in structured stderr |
| `--check-once` | Human-readable report on stdout, and writes status JSON |
| `--status` | Latest saved JSON on stdout |
| `--run` | Continuous checks, structured stdout after configuration validation. Stops on Ctrl+C/SIGTERM |
| `--maintenance enable\|disable\|status` | Set or query the durable maintenance marker |
| `--dry-run` | With `--run` or `--check-once`, report proposed corrective actions without executing them |

Exit codes are 0 for healthy or successful administrative operations, 1 for unhealthy or maintenance, 2 for configuration/argument error and 3 for missing or unusable status. A running monitor continues after status publication errors and reports them in its logs. Startup and transition logs are one JSON object per line and are suitable for capture by journald.

See [architecture and status schema](docs/architecture/MONITORING.md), [requirements](docs/requirements/BUILD_001.md), and [completion report](docs/BUILD_001_RESULTS.md). Production deployment requires separate authorization.
