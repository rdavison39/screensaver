"""Optional Linux host collector. Writes only its own allowlisted snapshot."""
import json
from dataclasses import dataclass
from pathlib import Path
import os
import platform
import re
import shutil
import subprocess
from time import sleep, time

OCTAL = re.compile(r"\\([0-7]{3})")
SHARE = re.compile(r"//[A-Za-z0-9.:-]{1,64}/[A-Za-z0-9_. -]{1,48}")


def mount_decode(value):
    return OCTAL.sub(lambda match: chr(int(match[1], 8)), value)


@dataclass(frozen=True)
class MountEntry:
    mount_id: int
    kind: str
    source: str


def mount_state(lines, mount, source, effective_id=None, expected_type=None):
    if not mount or not source:
        return {"state": "unknown", "reason": "not_configured"}
    if lines is None:
        return {"state": "unknown", "reason": "status_unavailable"}
    entries, parsed = [], False
    for line in lines:
        left, separator, right = line.partition(" - ")
        a, b = left.split(), right.split()
        if separator and len(a) >= 6 and len(b) >= 3 and a[0].isdigit():
            parsed = True
            if mount_decode(a[4]) == mount:
                entries.append(MountEntry(int(a[0]), b[0], mount_decode(b[1])))
    if not parsed:
        return {"state": "unknown", "reason": "status_unavailable"}
    if effective_id is not None:
        entries = [entry for entry in entries if entry.mount_id == effective_id]
    concrete = [entry for entry in entries if entry.kind != "autofs"]
    if not concrete:
        reason = "automount_idle" if entries else "mount_missing"
        return {"state": "offline", "reason": reason}
    if len(concrete) != 1:
        return {"state": "unknown", "reason": "mount_ambiguous"}
    active = concrete[0]
    required = expected_type or ("cifs" if source.startswith("//") else None)
    if active.source != source or (required and active.kind != required):
        return {"state": "degraded", "reason": "identity_mismatch"}
    return {"state": "healthy", "reason": "measured", "mount_type": active.kind}


def effective_mount_id(path):
    if not path or not hasattr(os, "O_PATH"):
        return None
    try:
        fd = os.open(path, os.O_PATH | os.O_DIRECTORY | os.O_NOFOLLOW | os.O_CLOEXEC)
        try:
            for line in Path(f"/proc/self/fdinfo/{fd}").read_text().splitlines():
                if line.startswith("mnt_id:"):
                    return int(line.split(":", 1)[1])
        finally:
            os.close(fd)
    except (OSError, ValueError):
        pass
    return None


def media_state(mount, name, matched):
    if not name:
        return {"state": "not_monitored", "reason": "no_sentinel"}
    if not matched:
        return {"state": "unknown", "reason": "mount_unverified"}
    if Path(name).is_absolute() or ".." in Path(name).parts:
        return {"state": "unknown", "reason": "invalid_sentinel"}
    try:
        root = Path(mount).resolve()
        path = (root / name).resolve()
        if not path.is_relative_to(root) or not path.is_file() or path.stat().st_dev != root.stat().st_dev:
            return {"state": "degraded", "reason": "unreadable"}
        # open() proves accessibility in the collector's context without reading file contents.
        with path.open("rb") as sample:
            if os.fstat(sample.fileno()).st_dev == root.stat().st_dev:
                return {"state": "healthy", "reason": "readable"}
            return {"state": "unknown", "reason": "mount_unverified"}
    except OSError:
        return {"state": "degraded", "reason": "unreadable"}


def resources():
    observations = {}
    def observe(key, action):
        try:
            observations[key] = action()
        except (OSError, ValueError, KeyError, IndexError, ZeroDivisionError):
            pass
    observe("uptime_s", lambda: int(float(Path("/proc/uptime").read_text().split()[0])))
    observe("temperature_c", lambda: round(float(Path("/sys/class/thermal/thermal_zone0/temp").read_text()) / 1000, 1))
    observe("disk_free_mib", lambda: shutil.disk_usage("/").free // (1024 * 1024))
    def cpu():
        def times():
            row = [int(x) for x in Path("/proc/stat").read_text().splitlines()[0].split()[1:9]]
            return sum(row), sum(row[3:5])
        start, idle = times()
        sleep(.18)
        end, idle_end = times()
        return round(100 * (1 - (idle_end - idle) / (end - start)), 1)
    observe("cpu_pct", cpu)
    for key, name in (("ram_total_mib", "MemTotal:"), ("ram_available_mib", "MemAvailable:")):
        observe(key, lambda: int(next(line.split()[1] for line in Path("/proc/meminfo").read_text().splitlines()
                                      if line.startswith(name))) // 1024)
    return observations


def unit_state(unit):
    try:
        # The only calls are the literal allowlisted service units below.
        response = subprocess.run(["systemctl", "show", "--property=LoadState,ActiveState", unit],
                                  capture_output=True, text=True, timeout=1.5)
        values = dict(line.split("=", 1) for line in response.stdout.splitlines() if "=" in line)
        if values.get("LoadState") == "not-found":
            return {"state": "not_monitored", "reason": "unit_not_installed"}
        state = values.get("ActiveState")
        if response.returncode == 0 and state == "active":
            return {"state": "healthy", "reason": "active"}
        if response.returncode == 0 and state in ("inactive", "failed"):
            return {"state": "offline", "reason": "inactive"}
    except (OSError, subprocess.TimeoutExpired):
        pass
    return {"state": "unknown", "reason": "status_unavailable"}


def host_inventory():
    result = {"kernel": platform.release()}
    for key, file in (("model", "/proc/device-tree/model"), ("os", "/etc/os-release")):
        try:
            with open(file, "rb") as stream:
                text = stream.read(2048).decode("utf-8").strip("\x00\n")
            if key == "os":
                text = next(line.split("=", 1)[1].strip('"') for line in text.splitlines()
                            if line.startswith("PRETTY_NAME="))
            result[key] = text
        except (OSError, UnicodeError, StopIteration):
            pass
    result["configured_lan"] = os.getenv("SSVP_HEALTH_LAN_ADDRESS", "")
    return result


def collect():
    mount = os.getenv("SSVP_EXPECTED_MOUNT")
    source = os.getenv("SSVP_EXPECTED_MOUNT_SOURCE")
    try:
        lines = Path("/proc/self/mountinfo").read_text().splitlines()
        storage = mount_state(lines, mount, source, effective_mount_id(mount), os.getenv("SSVP_EXPECTED_MOUNT_TYPE"))
    except OSError:
        storage = {"state": "unknown", "reason": "status_unavailable"}
    inventory = {"host": host_inventory(), "storage": {
        "device": os.getenv("SSVP_HEALTH_STORAGE_LABEL", ""),
        "mount_location": mount,
        "library_location": os.getenv("SSVP_HEALTH_LIBRARY_LOCATION", ""),
    }}
    if storage["state"] == "healthy" and source and SHARE.fullmatch(source):
        inventory["storage"]["observed_share"] = source
    facts = resources()
    if storage["state"] == "healthy" and os.getenv("SSVP_HEALTH_STORAGE_CAPACITY") == "1":
        try:
            space = shutil.disk_usage(mount)
            facts.update(storage_total_mib=space.total // (1024 * 1024), storage_free_mib=space.free // (1024 * 1024))
        except OSError:
            pass
    return {"collector_version": "2.10.0-dev1-r6-r2", "observed_at": int(time()), "inventory": inventory,
            "resources": facts, "components": {
        "host": {"state": "healthy", "reason": "measured", "version": platform.release()},
        "storage_mount": storage,
        "media_read": media_state(mount, os.getenv("SSVP_MEDIA_SENTINEL"), storage["state"] == "healthy"),
        "docker": unit_state("docker.service"), "nginx": unit_state("nginx.service"),
    }}


if __name__ == "__main__":
    target = Path(os.environ.get("SSVP_STATUS_OUTPUT", "/var/lib/screensaver-health/health.json"))
    temp = target.with_suffix(".new")
    try:
        temp.write_text(json.dumps(collect()) + "\n", encoding="utf-8")
        temp.chmod(0o644)
        temp.replace(target)
    except (OSError, ValueError, StopIteration):
        raise SystemExit("ScreenSaver health snapshot unavailable") from None
