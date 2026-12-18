"""Fixed, bounded read-only observations for the authenticated status route."""
import http.client
from ipaddress import ip_address
import json
from pathlib import Path
import re
from time import time

STATES = {"healthy", "degraded", "offline", "unknown", "stale", "unconfigured", "not_monitored"}
RESOURCE_KEYS = {
    "uptime_s": 10**10, "temperature_c": 200, "cpu_pct": 100,
    "ram_total_mib": 10**9, "ram_available_mib": 10**9, "disk_free_mib": 10**10,
    "storage_total_mib": 10**10, "storage_free_mib": 10**10,
}
COMPONENTS = ("host", "storage_mount", "media_read", "docker", "nginx", "immich_server",
              "immich_machine_learning", "immich_redis", "immich_postgres")
SAFE_CODES = {"measured", "snapshot_expired", "snapshot_unavailable", "not_configured",
              "mount_missing", "identity_mismatch", "readable", "unreadable", "mount_unverified",
              "active", "inactive", "status_unavailable", "not_observed", "unit_not_installed",
              "automount_idle", "mount_ambiguous", "no_sentinel", "invalid_sentinel"}
VERSION = re.compile(r"[0-9A-Za-z][0-9A-Za-z ._+()-]{0,55}")
LABEL = re.compile(r"[0-9A-Za-z][0-9A-Za-z ._+()/-]{0,95}")
PATH = re.compile(r"/[0-9A-Za-z _./-]{1,120}")
SHARE = re.compile(r"//[A-Za-z0-9.:-]{1,64}/[A-Za-z0-9_. -]{1,48}")


def display_inventory(inventory):
    result = {"host": {}, "storage": {}}
    if not isinstance(inventory, dict):
        return result
    for group, rules in (
        ("host", {"kernel": VERSION, "model": LABEL, "os": LABEL}),
        ("storage", {"device": LABEL, "mount_location": PATH, "library_location": PATH, "observed_share": SHARE}),
    ):
        values = inventory.get(group, {})
        if not isinstance(values, dict):
            continue
        for key, rule in rules.items():
            value = values.get(key)
            if isinstance(value, str) and rule.fullmatch(value) and ".." not in value.split("/"):
                result[group][key] = value
    address = inventory.get("host", {})
    try:
        if isinstance(address, dict):
            result["host"]["configured_lan"] = str(ip_address(address.get("configured_lan", "")))
    except ValueError:
        pass
    return result


def host_snapshot(path, now=None):
    now = time() if now is None else now
    if path is None:
        return {"state": "unknown", "reason": "not_configured"}
    try:
        with Path(path).open("rb") as stream:
            raw = stream.read(8193)
        if len(raw) > 8192:
            raise ValueError()
        snap = json.loads(raw)
        observed = snap["observed_at"]
        if type(observed) not in (int, float) or not 0 < observed <= now + 5:
            raise ValueError()
        age = max(0, round(now - observed))
        readings = {name: value for name, value in snap.get("resources", {}).items()
                    if name in RESOURCE_KEYS and type(value) in (int, float) and 0 <= value <= RESOURCE_KEYS[name]}
        components = {}
        for name in COMPONENTS:
            source = snap.get("components", {}).get(name, {})
            if not isinstance(source, dict):
                source = {}
            state = source.get("state")
            reason = source.get("reason")
            version = source.get("version")
            missing = "not_monitored" if name.startswith("immich_") else "unknown"
            components[name] = {"state": state if isinstance(state, str) and state in STATES else missing,
                                "reason": reason if isinstance(reason, str) and reason in SAFE_CODES else "not_observed"}
            if isinstance(version, str) and VERSION.fullmatch(version):
                components[name]["version"] = version
            kind = source.get("mount_type")
            if name == "storage_mount" and isinstance(kind, str) and re.fullmatch(r"[a-z0-9_-]{1,20}", kind):
                components[name]["mount_type"] = kind
        collector_version = snap.get("collector_version", "")
        return {"state": "stale" if age > 150 else "healthy",
                "reason": "snapshot_expired" if age > 150 else "measured",
                "observed_at": observed, "age_s": age, "resources": readings, "components": components,
                "inventory": display_inventory(snap.get("inventory", {})),
                "collector_version": collector_version if isinstance(collector_version, str) and VERSION.fullmatch(collector_version) else ""}
    except (OSError, ValueError, TypeError, AttributeError, KeyError):
        return {"state": "unknown", "reason": "snapshot_unavailable"}


def upstream_status(origin, key):
    if not key or not 1 <= len(key) <= 512:
        return {"state": "unknown", "reason": "not_checked"}
    connector = http.client.HTTPSConnection if origin.scheme == "https" else http.client.HTTPConnection
    connection = connector(origin.hostname, origin.port, timeout=2)
    try:
        endpoint = origin.path.rstrip("/") + "/api/search/metadata"
        connection.request("POST", endpoint, b'{"size":1,"filter":{"type":{"eq":"VIDEO"}}}',
                           {"Content-Type": "application/json", "x-api-key": key})
        response = connection.getresponse()
        if response.status == 200:
            return {"state": "healthy", "reason": "authenticated"}
        if response.status in (401, 403):
            return {"state": "degraded", "reason": "upstream_auth"}
        return {"state": "degraded", "reason": "upstream_response"}
    except (OSError, http.client.HTTPException):
        return {"state": "offline", "reason": "upstream_unreachable"}
    finally:
        connection.close()
