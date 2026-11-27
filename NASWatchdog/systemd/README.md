# Future systemd integration

Build 002 supplies `nas-watchdog.service` as a deployment artifact. It was not installed or enabled. See the [guard and rollback design](../docs/architecture/RECOVERY.md) and the [authorized-live-test prerequisites](../docs/BUILD_003_LIVE_PLAN.md).

## Build 001 planning record

This directory contains planning notes for a later authorized deployment. Build 001 does not ship an enable-ready unit.

The production service would run the CLI with `--run` under a dedicated account and a private configuration file, from `/opt/nas-watchdog`. Use systemd's state directory for `/var/lib/nas-watchdog/status.json` and capture stdout and stderr in journald. Validate the account's mount namespace, read-only reference access, Docker context and Docker socket permissions. Docker daemon access is privileged even when this code only issues observational commands. Avoid mount-namespace hardening that hides relevant mount events. Test service startup and shutdown with the actual configured environment before enabling it. Coordinate with existing Pi services and obtain authorization before rollout.
