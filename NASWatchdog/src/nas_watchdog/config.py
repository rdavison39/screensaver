"""Strict validation of the monitoring-only JSON configuration."""

from dataclasses import dataclass
import json
from pathlib import Path, PurePosixPath
import re


class ConfigError(ValueError):
    pass


@dataclass(frozen=True)
class Reference:
    id: str
    path: str
    sha256: str | None


@dataclass(frozen=True)
class Share:
    id: str
    source: str
    mount: str
    filesystem: str
    references: tuple[Reference, ...]


@dataclass(frozen=True)
class Device:
    id: str
    host: str
    port: int
    shares: tuple[Share, ...]


@dataclass(frozen=True)
class Application:
    id: str
    container: str
    shares: tuple[str, ...]
    read_only: bool
    propagation: str
    restart_policy: str | None


@dataclass(frozen=True)
class RecoverySettings:
    mode: str
    application: str | None
    dependencies: tuple[str, ...]
    socket: str
    initial_retry: float
    max_retry: float
    restart_cooldown: float
    restart_window: float
    restart_limit: int


@dataclass(frozen=True)
class Config:
    devices: tuple[Device, ...]
    applications: tuple[Application, ...]
    status_path: Path
    interval: float
    network_timeout: float
    filesystem_timeout: float
    docker_timeout: float
    confirmation: int
    checksum_interval: float
    maintenance: bool
    log_level: str
    recovery: RecoverySettings


def object_fields(value, allowed, required=()):
    if not isinstance(value, dict) or value.keys() - set(allowed) or set(required) - value.keys():
        raise ConfigError("missing, unrecognized or invalid configuration fields")
    return value


def label(value):
    if not isinstance(value, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,63}", value):
        raise ConfigError("invalid identifier")
    return value


def string(value):
    if not isinstance(value, str) or not value.strip() or any(ord(c) < 32 for c in value):
        raise ConfigError("invalid empty or control-character string")
    return value


def sequence(value, *, required=True):
    if not isinstance(value, list) or (required and not value):
        raise ConfigError("expected a configuration list")
    return value


def number(value, minimum, maximum, *, integer=False):
    if type(value) not in ((int,) if integer else (float, int)) or not minimum <= value <= maximum:
        raise ConfigError("numeric configuration value outside its permitted range")
    return value


def boolean(value):
    if type(value) is not bool:
        raise ConfigError("expected a boolean setting")
    return value


def unique(values):
    if len(set(values)) != len(values):
        raise ConfigError("duplicate configuration identifier or mount point")


def posix_path(value, absolute):
    path = PurePosixPath(string(value))
    if path.is_absolute() != absolute or ".." in path.parts or not path.name or "\\" in value:
        raise ConfigError("invalid Linux mount point or reference path")
    return str(path)


def load_config(path):
    try:
        data = json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        raise ConfigError("configuration missing, unreadable or invalid JSON") from None
    object_fields(data, ("devices", "applications", "status_path", "interval", "network_timeout",
                         "filesystem_timeout", "docker_timeout", "confirmation", "checksum_interval",
                         "maintenance", "monitoring_only", "logging", "recovery"), ("devices", "status_path"))
    legacy_monitor_only = boolean(data.get("monitoring_only", True))
    if not legacy_monitor_only and "recovery" not in data:
        raise ConfigError("Build 001 requires monitoring_only=true")
    devices = []
    shares = []
    for raw in sequence(data["devices"]):
        object_fields(raw, ("id", "host", "port", "shares"), ("id", "host", "shares"))
        host = string(raw["host"])
        if not re.fullmatch(r"[A-Za-z0-9.:-]+", host):
            raise ConfigError("invalid SMB host")
        device_shares = []
        for item in sequence(raw["shares"]):
            object_fields(item, ("id", "source", "mount", "filesystem", "references"),
                          ("id", "source", "mount", "references"))
            source = string(item["source"])
            if not re.fullmatch(r"//[^/@\s]+/[^/@]+", source):
                raise ConfigError("expected an SMB share without credentials")
            filesystem = item.get("filesystem", "cifs")
            if filesystem not in ("cifs", "smb3"):
                raise ConfigError("expected cifs or smb3 filesystem")
            references = []
            for ref in sequence(item["references"]):
                object_fields(ref, ("id", "path", "sha256"), ("id", "path"))
                digest = ref.get("sha256")
                if digest is not None and (not isinstance(digest, str) or
                                           not re.fullmatch(r"[0-9a-fA-F]{64}", digest)):
                    raise ConfigError("invalid SHA-256 checksum")
                references.append(Reference(label(ref["id"]), posix_path(ref["path"], False),
                                            digest.lower() if digest else None))
            unique([ref.id for ref in references])
            device_shares.append(Share(label(item["id"]), source, posix_path(item["mount"], True),
                                       filesystem, tuple(references)))
        shares.extend(device_shares)
        devices.append(Device(label(raw["id"]), host, number(raw.get("port", 445), 1, 65535, integer=True),
                              tuple(device_shares)))
    unique([device.id for device in devices])
    unique([share.id for share in shares])
    unique([share.mount for share in shares])
    applications = []
    share_ids = {share.id for share in shares}
    for app in sequence(data.get("applications", []), required=False):
        object_fields(app, ("id", "container", "shares", "read_only", "propagation", "restart_policy"),
                      ("id", "container", "shares"))
        selected = tuple(label(value) for value in sequence(app["shares"]))
        unique(selected)
        if set(selected) - share_ids:
            raise ConfigError("unknown application share identifier")
        propagation = app.get("propagation", "rprivate")
        if propagation not in ("private", "rprivate", "shared", "rshared", "slave", "rslave"):
            raise ConfigError("invalid Docker bind propagation")
        restart = app.get("restart_policy")
        if restart not in (None, "no", "always", "unless-stopped", "on-failure"):
            raise ConfigError("invalid Docker restart policy")
        applications.append(Application(label(app["id"]), label(app["container"]), selected,
                                        boolean(app.get("read_only", True)), propagation, restart))
    unique([app.id for app in applications])
    raw_recovery = object_fields(data.get("recovery", {}), ("mode", "application", "dependencies", "socket",
        "initial_retry", "max_retry", "restart_cooldown", "restart_window", "restart_limit"))
    mode = raw_recovery.get("mode", "MONITOR_ONLY")
    if mode not in ("MONITOR_ONLY", "AUTOMATIC_RECOVERY"):
        raise ConfigError("invalid recovery mode")
    if "monitoring_only" in data and legacy_monitor_only != (mode == "MONITOR_ONLY"):
        raise ConfigError("monitoring_only conflicts with configured recovery mode")
    app_id = raw_recovery.get("application")
    target = next((app for app in applications if app.id == app_id), None)
    deps = tuple(label(item) for item in sequence(raw_recovery.get("dependencies", []), required=False))
    unique(deps)
    if mode == "AUTOMATIC_RECOVERY" and (target is None or target.container != "immich_server" or
            target.restart_policy != "no" or not deps or "immich_server" in deps):
        raise ConfigError("automatic recovery requires immich_server, guarded restart policy and explicit dependencies")
    if app_id is not None and target is None:
        raise ConfigError("unknown recovery application")
    initial = number(raw_recovery.get("initial_retry", 60), 1, 3600)
    maximum = number(raw_recovery.get("max_retry", 300), initial, 86400)
    recovery = RecoverySettings(mode, app_id, deps, posix_path(raw_recovery.get("socket", "/var/run/docker.sock"), True),
        initial, maximum, number(raw_recovery.get("restart_cooldown", 120), 1, 86400),
        number(raw_recovery.get("restart_window", 3600), 1, 604800),
        number(raw_recovery.get("restart_limit", 3), 1, 100, integer=True))
    logging = object_fields(data.get("logging", {}), ("level",))
    level = logging.get("level", "INFO")
    if level not in ("DEBUG", "INFO", "WARNING", "ERROR"):
        raise ConfigError("invalid logging level")
    status = Path(string(data["status_path"]))
    if not status.is_absolute():
        status = Path(path).resolve().parent / status
    return Config(tuple(devices), tuple(applications), status,
                  number(data.get("interval", 60), 0.1, 86400),
                  number(data.get("network_timeout", 5), 0.1, 300),
                  number(data.get("filesystem_timeout", 10), 0.1, 300),
                  number(data.get("docker_timeout", 15), 0.1, 300),
                  number(data.get("confirmation", 2), 1, 100, integer=True),
                  number(data.get("checksum_interval", 3600), 1, 604800),
                  boolean(data.get("maintenance", False)), level, recovery)
