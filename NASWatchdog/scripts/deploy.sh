#!/usr/bin/env bash
set -euo pipefail

usage() { printf '%s\n' "Usage: bash deploy.sh --validate CONFIG | --apply CONFIG IMMICH_COMPOSE_SERVICE"; }
[[ $# -ge 1 ]] || { usage; exit 2; }
source_root=$(cd -- "$(dirname -- "$0")/.." && pwd)
validate() {
    PYTHONPATH="$source_root/src" python3 -m nas_watchdog --config "$1" --validate-config
}
if [[ $1 == --validate && $# == 2 ]]; then
    validate "$2"
    exit
fi
[[ $1 == --apply && $# == 3 ]] || { usage; exit 2; }
[[ $(id -u) == 0 ]] || { echo "Root is required" >&2; exit 2; }
config=$2
service=$3
[[ $service =~ ^[A-Za-z0-9][A-Za-z0-9_-]*$ ]] || exit 2
validate "$config"
# This guard starts in observation mode. Enabling recovery is a separate step.
python3 - "$config" <<'PY'
import json, sys
c = json.load(open(sys.argv[1], encoding="utf-8-sig"))
recovery = c.get("recovery", {})
if (recovery.get("mode", "MONITOR_ONLY") != "MONITOR_ONLY"
        or recovery.get("socket", "/var/run/docker.sock") != "/var/run/docker.sock"
        or c["status_path"] != "/var/lib/nas-watchdog/status.json"
        or not any(a["container"] == "immich_server" and a.get("restart_policy") == "no"
                   for a in c.get("applications", []))):
    sys.exit("Installation requires the local Docker socket, managed state path and monitoring-only Immich guard")
PY

opt=/opt/nas-watchdog
etc=/etc/nas-watchdog
unit=/etc/systemd/system/nas-watchdog.service
docker=(docker --host unix:///var/run/docker.sock)
container=$("${docker[@]}" container inspect --format '{{.Id}}' immich_server)
[[ $container =~ ^[a-f0-9]{64}$ ]] || exit 2
compose_service=$("${docker[@]}" container inspect --format '{{index .Config.Labels "com.docker.compose.service"}}' "$container")
compose_dir=$("${docker[@]}" container inspect --format '{{index .Config.Labels "com.docker.compose.project.working_dir"}}' "$container")
[[ $compose_service == "$service" && $compose_dir == /home/rdavison/immich ]] || {
    echo "Immich Compose identity did not match" >&2; exit 2;
}
if [[ ! -e $etc/original-restart-policy ]]; then
    [[ ! -e $unit && ! -e $etc/watchdog.json && ! -e $opt/current ]] || {
        echo "Unmanaged installation exists" >&2; exit 2;
    }
fi
if [[ -L $opt/current && -e $unit && -f $etc/watchdog.json && -f $etc/immich-guard.compose.yaml ]] &&
    cmp -s "$config" "$etc/watchdog.json" &&
    cmp -s "$source_root/systemd/nas-watchdog.service" "$unit" &&
    diff -qr --exclude=__pycache__ "$source_root/src" "$opt/current/src" >/dev/null &&
    cmp -s <(printf 'services:\n  %s:\n    restart: "no"\n' "$service") "$etc/immich-guard.compose.yaml" &&
    [[ $("${docker[@]}" container inspect --format '{{.HostConfig.RestartPolicy.Name}}' "$container") == no ]] &&
    systemctl is-enabled --quiet nas-watchdog.service && systemctl is-active --quiet nas-watchdog.service; then
    echo "Matching monitoring release is already installed"
    exit
fi
install -d -m 0755 "$opt" "$opt/releases"
install -d -m 0700 "$etc" /var/lib/nas-watchdog
if [[ ! -e $etc/original-restart-policy ]]; then
    prior=$("${docker[@]}" container inspect --format '{{.HostConfig.RestartPolicy.Name}} {{.HostConfig.RestartPolicy.MaximumRetryCount}}' "$container")
    read -r policy count <<< "$prior"
    [[ $policy =~ ^(no|always|unless-stopped|on-failure)$ && $count =~ ^[0-9]+$ ]] || exit 2
    [[ $policy != on-failure || $count == 0 ]] || policy="$policy:$count"
    printf '%s\n' "$policy" > "$etc/original-restart-policy.tmp"
    chmod 0600 "$etc/original-restart-policy.tmp"
    mv -T "$etc/original-restart-policy.tmp" "$etc/original-restart-policy"
fi
release=$(mktemp -d "$opt/releases/build002.XXXXXXXX")
cp -a "$source_root/src" "$release/src"
install -m 0644 "$source_root/systemd/nas-watchdog.service" "$release/nas-watchdog.service"
install -m 0600 "$config" "$release/watchdog.json"
if [[ -L $opt/current ]]; then
    previous=$(readlink "$opt/current")
    [[ $previous == "$opt/releases/"* && -d $previous ]] || exit 2
    install -m 0600 "$etc/watchdog.json" "$previous/watchdog.json"
    ln -sfn "$previous" "$opt/previous"
fi
printf 'services:\n  %s:\n    restart: "no"\n' "$service" > "$etc/immich-guard.compose.yaml"
chmod 0600 "$etc/immich-guard.compose.yaml"
# Never recreate, start or stop any Compose service during installation.
"${docker[@]}" update --restart=no "$container" >/dev/null
ln -sfn "$release" "$opt/current"
install -m 0600 "$release/watchdog.json" "$etc/watchdog.json"
install -m 0644 "$release/nas-watchdog.service" "$unit"
systemctl daemon-reload
systemctl enable nas-watchdog.service
systemctl restart nas-watchdog.service
printf '%s\n' "Monitoring installed. Use the guarded Compose override on future Compose invocations."
