# Build 003 operating and rollback notes

## Phase C

The Phase C installer `scripts/deploy-monitoring.sh` uses the dedicated `nas-watchdog-monitoring.service` template. Its unit forces `--monitor-only` independently of configuration. The installed production config expects Immich's existing `always` restart policy. Phase C deliberately leaves Docker, Compose, fstab, NAS mounts, Immich images and all unrelated services alone. The older Build 002 `deploy.sh` changes Immich restart policy and is outside the Phase C procedure.

The installer verifies independent byte-for-byte copies of fstab, the actual Compose file, and Immich's environment file before installation. It stores the originals, Docker identities/restart policies and relevant systemd baseline under a root-only directory below `/var/backups`. The environment backup must remain on the Pi with mode 0600. The installer rejects unknown existing paths. Repeating an identical active installation returns without changing services or configuration.

A configuration snapshot was checked with `--check-once --dry-run` before enabling the service, under the same durable probe journal used by the service. The expected blocker is `startup_guard_not_enforced` because Immich's policy has deliberately been left unchanged.

## Rollback readiness

The prepared `scripts/rollback-monitoring.sh` disables only `nas-watchdog.service` and archives its unit, application, config and state under a private backup directory. It checks the Phase C marker, unit mode, and backup equality before it takes action. Use it only after approval. For a partial installation whose marker/unit is missing, compare the known deployment paths with the preflight inventory and archive only those paths created by Phase C; do not remove arbitrary paths.

The Phase C deployment keeps fstab, Compose and Immich's environment unchanged, so the normal rollback has no Immich configuration to restore. If a later authorized phase changes them, compare against the stored originals, restore only approved changed files to their original paths and original ownership/permissions, and confirm Compose resolves the intended project and Immich policy before any service operation. Keep the environment backup private. Restoring an unconditional restart policy reintroduces boot-order exposure; perform that only in a maintenance window with verified storage and separate authorization. Database restoration and service recreation are outside this rollback.

## Later Immich upgrade

1. Obtain separate approval for the upgrade and a scheduled maintenance window. Record the current image digests, active Compose files, private environment settings, watchdog status and Immich restart policy. Enable durable watchdog maintenance and verify maintenance appears in live status with no corrective action in flight.
2. Create a fresh database backup using the supported Immich procedure. Keep the existing backup, verify the new backup is readable and checksum it, and arrange an isolated restore rehearsal if practical. Back up the current Compose/configuration separately and protect credentials. [Immich backup and restore](https://docs.immich.app/administration/backup-and-restore/)
3. Review the exact releases and official v3 migration instructions before approving the transition from 2.7.5 to 3.4.2. Verify database extension and PostgreSQL compatibility and reconcile configuration changes. Preserve the CIFS bind and, once separately activated, the startup guard and configured watchdog dependencies. Keep machine learning on the Pi. Pin the intended release in the approved change. [Immich upgrade instructions](https://docs.immich.app/install/upgrading/) · [Immich v3 migration guide](https://immich.app/blog/v3-migration)
4. Only in that later authorized window, apply the version-specific Compose changes. Verify server version, dependency health, host and fresh container NAS reads, matching reference checksums, client behavior, the effective Compose policy and the running container policy. A database migration can prevent an in-place downgrade. Use the documented compatible backup restore procedure instead of assuming that reverting the image restores the prior state. [Immich upgrade instructions](https://docs.immich.app/install/upgrading/)
5. Disable maintenance only after all prerequisite evidence is fresh. Verify the next watchdog cycles and continue observing resources and unrelated services.

Phase E and F are separate authorization gates. Before Phase E, plan how the persistent Compose guard will be included in ordinary operator workflows. The Build 002 installer must be reconciled with this separately managed Phase C installation before use.

## Phase E rollback preparation

Phase E updates only the `immich-server` restart field in the actual base Compose file and sets the existing `immich_server` container policy to `no` by immutable container ID. It validates the complete rendered model before publishing the change. No additional Compose override is needed for the normal production project invocation.

The Phase E backup at `/var/backups/nas-watchdog-phase-e.<deployment>` holds the pre-activation `docker-compose.yml`, watchdog unit, watchdog JSON and original restart policy. Before any authorized rollback, verify NAS and application health, enable durable watchdog maintenance, check a live maintenance snapshot and resolve any uncertain action. Restore the saved Compose file to `/path/to/immich/docker-compose.yml` with its original owner and mode, validate the rendered model, and use `docker update --restart=always` only on the verified Immich server ID. Restore the saved watchdog JSON and unit to their existing managed paths, reload systemd and restart only the watchdog. Verify the boot-enabled unit is forced monitoring-only, Immich's policy and health match the approved rollback target, and the original file checks still pass. Leave the persistent state and backup files in place. Clear maintenance only after verification and approval. The Phase C uninstall procedure applies only after the monitoring unit and policy are restored.

Live rollback has not been executed. Reinstating `always` restores Immich's previous exposure to boot-order failures, so defer it until a separately authorized, storage-verified maintenance window.

## Verified independent Pi reboot

With the NAS available, Test G verified a normal Pi reboot under the active startup guard. SSH returned after about 76 seconds. The watchdog mounted CIFS through the existing systemd unit, checked the host reference, then waited while PostgreSQL was still starting. PostgreSQL has a five-minute Docker health-check interval on this Pi. Allow time for that check and the watchdog's confirmation cycle before deciding that startup has stalled. From the reboot request, Immich started in about 6 minutes 57 seconds and the watchdog confirmed recovery in about 8 minutes 59 seconds. The app's restart policy remained `no`. [Test G evidence](BUILD_003_RESULTS.md#test-g--independent-raspberry-pi-reboot)

For a later NAS restart test, confirm a healthy baseline and a quiet transfer window, arm observations, then use the WD My Cloud dashboard's supported restart control and keep the Pi running. The two-sample watchdog threshold may not be reached during a short NAS restart. Record any resulting coverage limitation before attempting delayed NAS startup.
