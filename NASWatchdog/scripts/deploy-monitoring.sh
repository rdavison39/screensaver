#!/usr/bin/env bash
# Phase C only. This script has no Docker write operations.
set -euo pipefail
umask 077
[[ $# == 2 && ${1-} == --apply-monitoring-only && $(id -u) == 0 ]] || {
    echo 'usage: root bash deploy-monitoring.sh --apply-monitoring-only CONFIG' >&2
    exit 2
}
root=$(cd -- "$(dirname -- "$0")/.." && pwd)
config=$2
opt=/opt/nas-watchdog
etc=/etc/nas-watchdog
state=/var/lib/nas-watchdog
unit=/etc/systemd/system/nas-watchdog.service
PYTHONPATH="$root/src" python3 -m nas_watchdog --config "$config" --validate-config
python3 - "$config" <<'PY'
import json, sys
with open(sys.argv[1], encoding="utf-8") as f:
    c = json.load(f)
if (c.get("monitoring_only", True) is not True or c.get("maintenance", False)
        or c.get("recovery", {}).get("mode", "MONITOR_ONLY") != "MONITOR_ONLY"
        or c["status_path"] != "/var/lib/nas-watchdog/status.json"):
    sys.exit("Phase C requires monitoring-only, no maintenance, and the managed state path")
PY
if [[ -f $etc/phase-c-managed ]]; then
    if cmp -s "$config" "$etc/watchdog.json" &&
       cmp -s "$root/systemd/nas-watchdog-monitoring.service" "$unit" &&
       diff -qr --exclude=__pycache__ "$root/src" "$opt/current/src" >/dev/null &&
       [[ -z $(find "$opt/current/src" \( ! -user root -o -perm /022 \) -print -quit) ]] &&
       systemctl is-enabled --quiet nas-watchdog.service && systemctl is-active --quiet nas-watchdog.service; then
        echo 'Matching monitoring deployment already active'
        exit
    fi
    echo 'Existing Phase C installation differs or is inactive. Verify it before any upgrade.' >&2
    exit 2
fi
for path in "$opt" "$etc" "$state" "$unit"; do
    if [[ -e $path || -L $path ]]; then echo 'Existing installation requires explicit review' >&2; exit 2; fi
done
# Back up configuration without printing or transferring secret values.
backup=$(mktemp -d /var/backups/nas-watchdog-phase-c.XXXXXXXX)
install -m 0600 /etc/fstab "$backup/fstab"
install -m 0600 /home/rdavison/immich/docker-compose.yml "$backup/docker-compose.yml"
install -m 0600 /home/rdavison/immich/.env "$backup/immich.env"
for file in fstab docker-compose.yml immich.env; do test -s "$backup/$file" && test -r "$backup/$file"; done
cmp -s /etc/fstab "$backup/fstab"
cmp -s /home/rdavison/immich/docker-compose.yml "$backup/docker-compose.yml"
cmp -s /home/rdavison/immich/.env "$backup/immich.env"
docker inspect --format '{{.Name}} {{.Id}} {{.Image}} {{.HostConfig.RestartPolicy.Name}} {{.RestartCount}} {{.State.StartedAt}}' \
    immich_server immich_postgres immich_redis immich_machine_learning > "$backup/immich-identities"
systemctl list-units --type=service --state=running --no-pager --no-legend > "$backup/running-services"
systemctl show mnt-ronsmaster.mount mnt-ronsmaster.automount -p Id -p LoadState -p ActiveState -p FragmentPath > "$backup/mount-units"
printf 'backup=%s\n' "$backup"
install -d -m 0755 "$opt" "$opt/current"
install -d -m 0700 "$etc" "$state"
cp -a "$root/src" "$opt/current/src"
chown -R root:root "$opt/current/src"
chmod -R u=rwX,go=rX "$opt/current/src"
install -m 0600 "$config" "$etc/watchdog.json"
printf '%s\n' "$backup" > "$etc/phase-c-managed"
install -m 0644 "$root/systemd/nas-watchdog-monitoring.service" "$unit"
export PYTHONPATH="$opt/current/src"
# The diagnostic runs before the service starts and uses the same probe journal.
result=0
python3 -m nas_watchdog --config "$etc/watchdog.json" --check-once --dry-run || result=$?
[[ $result == 0 || $result == 1 ]] || exit "$result"
python3 - "$state/status.json" <<'PY'
import json, sys
with open(sys.argv[1]) as f:
    status = json.load(f)
recovery = status["recovery"]
if recovery["dry_run"] is not True or recovery["last_action"] is not None:
    sys.exit("Dry-run guard verification failed")
print(json.dumps(recovery))
PY
systemctl daemon-reload
systemctl enable --now nas-watchdog.service
systemctl is-active nas-watchdog.service
systemctl is-enabled nas-watchdog.service
