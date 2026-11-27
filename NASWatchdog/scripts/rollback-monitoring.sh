#!/usr/bin/env bash
# Prepared for an explicitly authorized Phase C rollback.
set -euo pipefail
umask 077
[[ $# == 1 && ${1-} == --apply-monitoring-rollback && $(id -u) == 0 ]] || exit 2
etc=/etc/nas-watchdog
unit=/etc/systemd/system/nas-watchdog.service
[[ -f $etc/phase-c-managed && -f $unit ]] || { echo 'No managed Phase C deployment'; exit 2; }
grep -q -- '--run --monitor-only' "$unit" || { echo 'Service is no longer a Phase C unit'; exit 2; }
backup=$(cat "$etc/phase-c-managed")
[[ $backup == /var/backups/nas-watchdog-phase-c.* && -d $backup ]] || exit 2
cmp -s /etc/fstab "$backup/fstab"
cmp -s /home/rdavison/immich/docker-compose.yml "$backup/docker-compose.yml"
cmp -s /home/rdavison/immich/.env "$backup/immich.env"
archive=$(mktemp -d /var/backups/nas-watchdog-monitoring-rollback.XXXXXXXX)
systemctl disable --now nas-watchdog.service
mv -- "$unit" "$archive/"
mv -- /opt/nas-watchdog "$archive/application"
mv -- "$etc" "$archive/configuration"
mv -- /var/lib/nas-watchdog "$archive/state"
systemctl daemon-reload
printf 'archived=%s\n' "$archive"
