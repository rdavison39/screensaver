"""Sequential monitoring with dependency-aware checks and durable history."""

from datetime import datetime, timezone
import logging
import threading
import time

from . import version_info
from .docker import bind_target
from .filesystem import check_mount
from .logging_config import emit
from .status import SCHEMA_VERSION, Tracker, timestamp

# Priority affects the summary only. Individual check results retain all evidence.
PRIORITY = ("MONITOR_ERROR", "NAS_UNREACHABLE", "NAS_WRONG_MOUNT", "NAS_NOT_MOUNTED",
            "NAS_UNREADABLE", "REFERENCE_FILE_MISSING", "REFERENCE_CHECKSUM_MISMATCH",
            "DOCKER_UNAVAILABLE", "CONTAINER_MISSING", "CONTAINER_STOPPED", "CONTAINER_UNHEALTHY",
            "CONTAINER_STARTING", "CONTAINER_RESTART_POLICY_MISMATCH",
            "CONTAINER_NAS_INACCESSIBLE", "UNKNOWN")


class Monitor:
    def __init__(self, config, network, filesystem, docker, store, logger,
                 clock=lambda: datetime.now(timezone.utc), monotonic=time.monotonic):
        self.config, self.network, self.filesystem, self.docker = config, network, filesystem, docker
        self.store, self.logger, self.clock, self.monotonic = store, logger, clock, monotonic
        previous = store.load()
        self.tracker = Tracker(previous["history"] if previous else None)
        self.previous_health = previous["overall_health"] if previous else None
        self.previous_maintenance = previous["maintenance"] if previous else None
        self.last_checks = None
        self.checksums = {}
        self.lock = threading.Lock()
        self.recovery = None

    def _reference(self, share, ref):
        key = (share.id, ref.id)
        prior, due = self.checksums.get(key, (None, 0))
        now = self.monotonic()
        full = bool(ref.sha256 and now >= due)
        result = self.filesystem.reference(share, ref, self.config.filesystem_timeout, full)
        if full and result in ("VERIFIED", "CHECKSUM_MISMATCH"):
            prior = result
            self.checksums[key] = (result, now + self.config.checksum_interval)
        effective = "CHECKSUM_MISMATCH" if result == "READABLE" and prior == "CHECKSUM_MISMATCH" else result
        category = {"MISSING": "REFERENCE_FILE_MISSING",
                    "CHECKSUM_MISMATCH": "REFERENCE_CHECKSUM_MISMATCH",
                    "READABLE": "OK", "VERIFIED": "OK",
                    "PROBE_ERROR": "MONITOR_ERROR", "UNAVAILABLE": "MONITOR_ERROR"}.get(effective, "NAS_UNREADABLE")
        return {"id": ref.id, "result": result, "classification": category,
                "checksum": prior or ("PENDING" if ref.sha256 else "NOT_CONFIGURED")}

    def _collect(self, stop):
        cfg = self.config
        failures = set()
        devices, applications = [], []
        shares, accessible = {}, set()
        try:
            mounts = self.filesystem.mounts()
        except (OSError, ValueError):
            mounts = None
            failures.add("MONITOR_ERROR")
        for device in cfg.devices:
            if stop.is_set():
                raise InterruptedError
            network = self.network(device.host, device.port, cfg.network_timeout)
            if network != "CONNECTED":
                failures.add("MONITOR_ERROR" if network == "PROBE_ERROR" else "NAS_UNREACHABLE")
            device_status = {"id": device.id, "network": network, "shares": []}
            devices.append(device_status)
            for share in device.shares:
                shares[share.id] = share
                mount = check_mount(share, mounts) if mounts is not None else "INSPECTION_FAILED"
                if mount in ("MISSING", "INACTIVE_AUTOMOUNT"):
                    failures.add("NAS_NOT_MOUNTED")
                elif mount in ("WRONG_MOUNT", "AMBIGUOUS_MOUNT"):
                    failures.add("NAS_WRONG_MOUNT")
                references = []
                host_readable = mount == "MOUNTED" and network == "CONNECTED"
                for ref in share.references:
                    if stop.is_set():
                        raise InterruptedError
                    if mount != "MOUNTED" or network != "CONNECTED":
                        result = {"id": ref.id, "result": "SKIPPED_DEPENDENCY", "checksum": "NOT_CHECKED",
                                  "classification": "UNKNOWN"}
                    else:
                        result = self._reference(share, ref)
                        category = result["classification"]
                        if category != "OK":
                            failures.add(category)
                        if result["result"] in ("READABLE", "VERIFIED", "CHECKSUM_MISMATCH"):
                            accessible.add((share.id, ref.id))
                        else:
                            host_readable = False
                    references.append(result)
                device_status["shares"].append({"id": share.id, "mount": mount,
                                               "host_readable": host_readable, "references": references})
        if stop.is_set():
            raise InterruptedError
        docker_available = self.docker.available(cfg.docker_timeout) if cfg.applications else None
        for app in cfg.applications:
            if stop.is_set():
                raise InterruptedError
            classification, info = self.docker.inspect(app, cfg.docker_timeout) if docker_available else (
                "DOCKER_UNAVAILABLE", None)
            health, policy, mappings = info if info is not None else ("unknown", "unknown", [])
            issues = set()
            if classification != "OK":
                issues.add(classification)
            if info is not None and app.restart_policy is not None and app.restart_policy != policy:
                issues.add("CONTAINER_RESTART_POLICY_MISMATCH")
            checks = []
            for share_id in app.shares:
                share = shares[share_id]
                for ref in share.references:
                    if stop.is_set():
                        raise InterruptedError
                    target = bind_target(app, share, ref, mappings) if info is not None else None
                    bind = "MATCHED" if target else ("MISMATCH" if info is not None else "NOT_CHECKED")
                    if bind == "MISMATCH":
                        issues.add("CONTAINER_NAS_INACCESSIBLE")
                    if classification in ("OK", "CONTAINER_UNHEALTHY", "CONTAINER_STARTING", "UNKNOWN") and (
                        target and (share_id, ref.id) in accessible
                    ):
                        container_read = self.docker.reference(app.container, target, share, cfg.docker_timeout)
                        if container_read == "PROBE_PENDING":
                            issues.add("UNKNOWN")
                        elif container_read != "READABLE":
                            issues.add("CONTAINER_NAS_INACCESSIBLE")
                    else:
                        container_read = "SKIPPED_DEPENDENCY"
                    checks.append({"share": share_id, "reference": ref.id, "bind": bind,
                                   "accessibility": container_read})
            failures.update(issues)
            applications.append({"id": app.id, "state": classification, "health": health, "restart_policy": policy,
                                 "restart_policy_matches": None if app.restart_policy is None or info is None else
                                 policy == app.restart_policy, "references": checks, "issues": sorted(issues)})
        return devices, applications, docker_available, failures

    def check_once(self, stop=None):
        if not self.lock.acquire(blocking=False):
            raise RuntimeError("monitoring cycle already running")
        try:
            started = time.monotonic()
            stop = stop or threading.Event()
            if self.recovery is not None:
                self.recovery.begin_cycle()
            try:
                devices, apps, docker, failures = self._collect(stop)
            except InterruptedError:
                raise
            except Exception:
                emit(self.logger, "monitor_error", level=logging.ERROR, operation="collect")
                devices, apps, docker, failures = [], [], None, {"MONITOR_ERROR"}
            classification = next((state for state in PRIORITY if state in failures), "HEALTHY")
            now = self.clock()
            previous_recoveries = self.tracker.data["recoveries"]
            history = self.tracker.observe(classification, now, self.config.confirmation,
                                           count_failure=classification != "UNKNOWN")
            overall = "MAINTENANCE" if self.config.maintenance else classification
            status = {**version_info(), "schema_version": SCHEMA_VERSION, "mode": "MONITORING_ONLY",
                      "maintenance": self.config.maintenance, "overall_health": overall,
                      "last_check": timestamp(now), "diagnostics": sorted(failures), "devices": devices,
                      "docker_available": docker, "applications": apps, "history": history}
            if self.recovery is not None:
                if stop.is_set():
                    raise InterruptedError
                status["recovery"] = self.recovery.assess(status)
                mode = status["recovery"]["mode"]
                status["mode"] = "MONITORING_ONLY" if mode == "MONITOR_ONLY" else mode
                status["docker_exec"] = self.docker.quarantine()
                status["maintenance"] = mode == "MAINTENANCE"
                if status["maintenance"]:
                    overall = status["overall_health"] = "MAINTENANCE"
            status["cycle_duration_seconds"] = round(time.monotonic() - started, 3)
            self.store.write(status)
            if self.previous_maintenance != status["maintenance"]:
                emit(self.logger, "maintenance", enabled=status["maintenance"])
            checks = (devices, apps, docker, failures) if failures else None
            if self.previous_health != overall or self.last_checks != checks:
                emit(self.logger, "state_transition", old=self.previous_health, health=overall,
                     classification=classification, diagnostics=sorted(failures),
                     devices=devices, applications=apps, docker_available=docker)
            if history["recoveries"] > previous_recoveries:
                emit(self.logger, "observed_recovery", total=history["recoveries"])
            self.previous_health, self.previous_maintenance, self.last_checks = overall, status["maintenance"], checks
            return status
        finally:
            self.lock.release()

    def run(self, stop):
        while not stop.is_set():
            try:
                self.check_once(stop)
            except InterruptedError:
                break
            except (OSError, ValueError):
                emit(self.logger, "monitor_error", level=logging.ERROR, operation="publish_status")
            stop.wait(self.config.interval)
