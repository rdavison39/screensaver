"""Read-only Docker queries and bounded in-container reference reads."""

import json
from pathlib import PurePosixPath

from .filesystem import mount_entries
from .process import CommandLane


# Restrict inspect output to fields needed by monitoring. It may still contain
# sensitive paths, so command output never reaches status or logs.
INSPECT_FORMAT = "{{json .State}}\n{{json .HostConfig.RestartPolicy}}\n{{json .Mounts}}"
READ_SCRIPT = 'cat /proc/self/mountinfo && test -f "$1" && dd if="$1" of=/dev/null bs=4096 count=1 2>/dev/null'


class Docker:
    def __init__(self, lane=None):
        self.lane = lane or CommandLane()
        self.uncertain = set()

    def available(self, timeout):
        result = self.lane.run(["docker", "info", "--format", "{{.ServerVersion}}"], timeout)
        return result.outcome == "COMPLETE" and result.code == 0 and bool(result.stdout.strip())

    def inspect(self, app, timeout):
        result = self.lane.run(
            ["docker", "container", "inspect", "--format", INSPECT_FORMAT, app.container], timeout)
        if result.outcome != "COMPLETE":
            return "DOCKER_UNAVAILABLE", None
        if result.code != 0:
            if result.stderr.strip().lower().startswith(("error: no such container:", "error: no such object:",
                                                         "error response from daemon: no such container:",
                                                         "error response from daemon: no such object:")):
                return "CONTAINER_MISSING", None
            return "MONITOR_ERROR", None
        try:
            return self.parse_inspection(*map(json.loads, result.stdout.splitlines()))
        except (TypeError, ValueError):
            return "MONITOR_ERROR", None

    @staticmethod
    def parse_inspection(state, restart, mounts):
        try:
            if (type(state["Running"]) is not bool or not isinstance(mounts, list)
                    or not all(isinstance(mount, dict) and all(
                        isinstance(mount.get(field) or "", str) for field in ("Source", "Destination")
                    ) for mount in mounts)):
                raise ValueError
            health = (state.get("Health") or {}).get("Status", "not_configured")
            if health not in ("healthy", "starting", "unhealthy", "not_configured"):
                health = "unknown"
            policy = restart["Name"] or "no"
            if policy not in ("no", "always", "unless-stopped", "on-failure"):
                policy = "unknown"
            status = "OK"
            if not state["Running"] or state.get("Paused") or state.get("Restarting"):
                status = "CONTAINER_STOPPED"
            elif health == "starting":
                status = "CONTAINER_STARTING"
            elif health == "unhealthy":
                status = "CONTAINER_UNHEALTHY"
            elif health == "unknown":
                status = "UNKNOWN"
            return status, (health, policy, mounts)
        except (KeyError, TypeError, ValueError, AttributeError):
            return "MONITOR_ERROR", None

    def reference(self, container, target, share, timeout):
        if container in self.uncertain:
            return "QUARANTINED"
        result = self.lane.run(["docker", "exec", container, "sh", "-c", READ_SCRIPT,
                                "nas-watchdog", target], timeout)
        if result.outcome == "TIMEOUT":
            # Terminating the CLI is not proof the daemon stopped the exec.
            self.uncertain.add(container)
        if result.outcome != "COMPLETE":
            return result.outcome
        if result.code != 0:
            return "UNREADABLE"
        try:
            path = PurePosixPath(target)
            covering = [(mount, kind, source) for mount, kind, source in mount_entries(result.stdout)
                        if path.is_relative_to(mount)]
            depth = max(len(PurePosixPath(mount).parts) for mount, _, _ in covering)
            effective = [(kind, source) for mount, kind, source in covering
                         if len(PurePosixPath(mount).parts) == depth]
        except ValueError:
            return "PROBE_ERROR"
        return "READABLE" if effective == [(share.filesystem, share.source)] else "WRONG_FILESYSTEM"


def bind_target(app, share, ref, mounts):
    host_path = PurePosixPath(share.mount) / ref.path
    mount_point = PurePosixPath(share.mount)
    candidates = []
    for entry in mounts:
        source = PurePosixPath(entry.get("Source") or ".")
        destination = PurePosixPath(entry.get("Destination") or ".")
        if (entry.get("Type") == "bind" and source.is_absolute() and destination.is_absolute()
                and ".." not in (*source.parts, *destination.parts) and
                (source == mount_point or source.is_relative_to(mount_point))
                and host_path.is_relative_to(source)):
            candidates.append((entry, source, destination))
    for entry, source, destination in sorted(candidates, key=lambda item: -len(item[1].parts)):
        if entry.get("RW") is not (not app.read_only) or entry.get("Propagation") != app.propagation:
            continue
        target = destination / host_path.relative_to(source)
        if any(other is not entry and other.get("Destination") and
               (nested := PurePosixPath(other["Destination"])).is_relative_to(destination) and
               nested != destination and target.is_relative_to(nested) for other in mounts):
            continue
        return str(target)
    return None
