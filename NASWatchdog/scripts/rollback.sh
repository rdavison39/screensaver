#!/usr/bin/env bash
set -euo pipefail
usage() { printf '%s\n' "Usage: bash rollback.sh --validate | --previous | --uninstall"; }
[[ $# == 1 ]] || { usage; exit 2; }
if [[ $1 == --validate ]]; then
    printf '%s\n' "Expected state: /etc/nas-watchdog/original-restart-policy and the managed release links."
    exit
fi
[[ $1 == --previous || $1 == --uninstall ]] || { usage; exit 2; }
[[ $(id -u) == 0 ]] || exit 2
opt=/opt/nas-watchdog
etc=/etc/nas-watchdog
unit=/etc/systemd/system/nas-watchdog.service
[[ -f $etc/original-restart-policy ]] || {
    [[ ! -e $unit && ! -L $opt/current ]] && exit 0
    echo "Original restart policy is missing" >&2; exit 2;
}
if [[ $1 == --previous ]]; then
    previous=$(readlink "$opt/previous")
    [[ $previous == "$opt/releases/"* && -f $previous/nas-watchdog.service &&
       -f $previous/watchdog.json ]] || exit 2
    PYTHONPATH="$previous/src" python3 -m nas_watchdog --config "$previous/watchdog.json" --validate-config
    systemctl stop nas-watchdog.service
    ln -sfn "$previous" "$opt/current"
    install -m 0600 "$previous/watchdog.json" "$etc/watchdog.json"
    install -m 0644 "$previous/nas-watchdog.service" "$unit"
    systemctl daemon-reload
    systemctl start nas-watchdog.service
    exit
fi
policy=$(cat "$etc/original-restart-policy")
[[ $policy =~ ^(no|always|unless-stopped|on-failure(:[0-9]+)?)$ ]] || exit 2
docker=(docker --host unix:///var/run/docker.sock)
container=$("${docker[@]}" container inspect --format '{{.Id}}' immich_server)
[[ $container =~ ^[a-f0-9]{64}$ ]] || exit 2
compose_dir=$("${docker[@]}" container inspect --format '{{index .Config.Labels "com.docker.compose.project.working_dir"}}' "$container")
[[ $compose_dir == /home/rdavison/immich ]] || exit 2
if [[ -e $unit ]]; then
    systemctl disable --now nas-watchdog.service
fi
"${docker[@]}" update --restart="$policy" "$container" >/dev/null
rm -f -- "$unit" "$opt/current" "$opt/previous" "$etc/immich-guard.compose.yaml" "$etc/watchdog.json"
systemctl daemon-reload
rm -f -- "$etc/original-restart-policy"
echo "Removed the managed service. Releases and diagnostic state were retained."
