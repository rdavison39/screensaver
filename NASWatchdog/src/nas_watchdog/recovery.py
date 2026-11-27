"""Conservative, persistent recovery controller for the single guarded service."""
import threading
import time

from .docker import bind_target
from .engine import EngineError
from .filesystem import check_mount
from .logging_config import emit
from .process import CommandLane


class Actions:
    def __init__(self, docker, filesystem, config, lane=None):
        self.docker, self.filesystem, self.config = docker, filesystem, config
        self.lane = lane or CommandLane()
        self.planned_mount = None

    def _properties(self, unit):
        result = self.lane.run(["systemctl", "show", "--all", unit, "--property=What,Where,Type,Job,Result,ActiveState"],
                               self.config.docker_timeout)
        if result.outcome != "COMPLETE" or result.code != 0:
            return None
        return dict(line.split("=", 1) for line in result.stdout.splitlines() if "=" in line)

    def mount_plan(self, share):
        self.planned_mount = None
        if check_mount(share, self.filesystem.mounts()) not in ("MISSING", "INACTIVE_AUTOMOUNT"):
            return None
        result = self.lane.run(["systemd-escape", "--path", "--suffix=mount", "--", share.mount],
                               self.config.docker_timeout)
        unit = result.stdout.strip()
        if (result.outcome != "COMPLETE" or result.code != 0 or
                not unit.endswith(".mount") or unit.startswith("-") or any(c.isspace() for c in unit)):
            return None
        props = self._properties(unit)
        if (not props or props.get("What") != share.source or props.get("Where") != share.mount or
                props.get("Type") != share.filesystem or props.get("Job") not in ("", "0") or
                props.get("ActiveState") not in ("inactive", "failed")):
            return None
        self.planned_mount = (unit, share)
        return unit

    def mount(self, unit):
        plan, self.planned_mount = self.planned_mount, None
        if not plan or plan[0] != unit:
            return "FAILED"
        try:
            if check_mount(plan[1], self.filesystem.mounts()) not in ("MISSING", "INACTIVE_AUTOMOUNT"):
                return "FAILED"
        except (OSError, ValueError):
            return "FAILED"
        result = self.lane.run(["systemctl", "start", "--no-block", unit], self.config.docker_timeout)
        if result.outcome != "COMPLETE":
            return "UNCERTAIN"
        return "SUBMITTED" if result.code == 0 else "FAILED"

    def mount_outcome(self, unit, submitted):
        props = self._properties(unit)
        if props and props.get("Job") in ("", "0") and (
            props.get("ActiveState") == "failed" and props.get("Result") not in (None, "", "success")
            or submitted and props.get("ActiveState") == "inactive"
        ):
            return "FAILED"
        return "UNCERTAIN"

    def dependencies_ready(self, names):
        try:
            for name in names:
                state = self.docker.container(name, self.config.docker_timeout)["State"]
                if (state.get("Running") is not True or state.get("Paused") or state.get("Restarting") or
                        (state.get("Health") or {}).get("Status") != "healthy"):
                    return False
        except (EngineError, KeyError, TypeError):
            return False
        return True

    def change_application(self, cid, operation):
        if operation not in ("start", "stop"):
            raise ValueError("invalid application operation")
        try:
            path = f"/containers/{cid}/{operation}" + ("?t=10" if operation == "stop" else "")
            self.docker.engine.request("POST", path, self.config.docker_timeout)
            return "SUBMITTED"
        except EngineError as error:
            return "UNCERTAIN" if error.code is None or error.code >= 500 else "FAILED"


STORAGE = {"UNREADABLE", "TIMEOUT", "BUSY"}
REFERENCE = {"REFERENCE_FILE_MISSING", "REFERENCE_CHECKSUM_MISMATCH"}


class Recovery:
    def __init__(self, config, journal, actions, docker, logger, dry_run=False, clock=time.time, audit_only=False):
        self.cfg = config
        self.settings = config.recovery
        self.journal, self.actions, self.docker, self.logger = journal, actions, docker, logger
        self.dry_run, self.clock = dry_run, clock
        self.audit_only = audit_only
        self.lock = threading.Lock()
        self.cycle_marker = None
        self.app = next((item for item in config.applications if item.id == self.settings.application), None)
        self.s = journal.get("recovery", dict(state="STARTUP_WAIT", attempts=0, successes=0, failures=0,
            restarts=0, last=None, next=0, backoff=0, action=None, result=None, pending=None,
            streak=0, failure_kind=None, incident=False, attempted=False, starts=[], started_until=0))

    def maintenance(self):
        marker = self.journal.get("maintenance", False)
        return self.cfg.maintenance or bool(marker["enabled"] if isinstance(marker, dict) else marker)

    def begin_cycle(self):
        self.cycle_marker = self.journal.get("maintenance", False)

    def _marker_changed(self):
        return self.cycle_marker != self.journal.get("maintenance", False)

    def _persist(self):
        if not self.dry_run and not self.audit_only and self.settings.mode == "AUTOMATIC_RECOVERY":
            self.journal.put("recovery", self.s)

    def _result(self, state, mode, blocker=None, proposed=None):
        old = self.s["state"]
        self.s["state"] = state
        self._persist()
        if state != old or proposed:
            emit(self.logger, "recovery_state", state=state, blocker=blocker, proposed=proposed)
        return {"state": state, "mode": mode, "dry_run": self.dry_run, "blockers": [blocker] if blocker else [],
                "proposed_action": proposed, "last_attempt": self.s["last"], "next_attempt": self.s["next"] or None,
                "attempts": self.s["attempts"], "automatic_recoveries": self.s["successes"],
                "failed_recoveries": self.s["failures"], "immich_restarts": self.s["restarts"],
                "last_action": self.s["action"], "last_result": self.s["result"],
                "retry_backoff_seconds": self.s["backoff"], "pending_operation":
                self.s["pending"]["action"] if self.s["pending"] else None}

    def _defer(self, now):
        self.s["backoff"] = min(self.settings.max_retry, max(self.settings.initial_retry, self.s["backoff"] * 2))
        self.s["next"] = now + self.s["backoff"]

    def _attempt(self, now, mode, action, state, callback, **identity):
        with self.journal.action_lease():
            return self._submit(now, mode, action, state, callback, **identity)

    def _submit(self, now, mode, action, state, callback, **identity):
        if self.maintenance():
            return self._result("MAINTENANCE", "MAINTENANCE", "maintenance")
        if self._marker_changed():
            return self._result("STARTUP_WAIT", mode, "fresh_assessment_required")
        if self.dry_run:
            return self._result(state, mode, proposed=action)
        self.s.update(last=now, action=action, result="UNCERTAIN", attempted=True, incident=True,
                      attempts=self.s["attempts"] + 1, pending={"action": action, **identity})
        self._defer(now)
        if action == "START_IMMICH":
            self.s["starts"].append(now)
            self.s["started_until"] = now + self.settings.restart_cooldown
            if self.s.pop("stopped_by_watchdog", False):
                self.s["restarts"] += 1
        self._persist()  # Record intent even if the process dies during the request.
        emit(self.logger, "corrective_action", action=action, result="INTENT")
        self.s["result"] = callback()
        if self.s["result"] == "FAILED":
            self.s["pending"] = None
            self.s["failures"] += 1
        self._persist()
        emit(self.logger, "corrective_action", action=action, result=self.s["result"])
        return self._result(state, mode)

    def _resolve_pending(self, shares, value, now, mode):
        pending = self.s["pending"]
        if not pending:
            return None
        action = pending["action"]
        if action == "MOUNT_SHARE":
            if shares.get(pending["share"], {}).get("mount") == "MOUNTED":
                outcome = "CONFIRMED"
            else:
                outcome = self.actions.mount_outcome(pending["unit"], self.s["result"] == "SUBMITTED")
        elif value and value["Id"] == pending["container_id"] and self.docker.engine.identity == pending["daemon"]:
            running = value["State"].get("Running")
            outcome = "CONFIRMED" if running is (action == "START_IMMICH") else "UNCERTAIN"
            if action == "START_IMMICH" and running is False and self.s["result"] == "SUBMITTED":
                outcome = "FAILED"
        else:
            outcome = "UNCERTAIN"
            if self.docker.engine.identity == pending["daemon"]:
                try:
                    self.docker.container(pending["container_id"], self.cfg.docker_timeout)
                except EngineError as error:
                    if error.code == 404:
                        outcome = "FAILED"
        if outcome == "UNCERTAIN":
            if now >= self.s["next"]:
                self._defer(now)
            return self._result("RECOVERY_BLOCKED", mode, "operation_not_confirmed")
        self.s["pending"] = None
        self.s["result"] = outcome
        if outcome == "FAILED":
            self.s["failures"] += 1
        elif action == "STOP_IMMICH":
            self.s["stopped_by_watchdog"] = True
        self._persist()
        emit(self.logger, "corrective_action", action=action, result=outcome)
        return None

    def assess(self, status):
        if not self.lock.acquire(blocking=False):
            raise RuntimeError("recovery assessment already running")
        try:
            if self.cycle_marker is None:
                self.begin_cycle()
            return self._assess(status)
        finally:
            self.cycle_marker = None
            self.lock.release()

    def _assess(self, status):
        mode = self.settings.mode
        if self.maintenance():
            return self._result("MAINTENANCE", "MAINTENANCE", "maintenance")
        if self._marker_changed():
            return self._result("STARTUP_WAIT", mode, "fresh_assessment_required")
        if (self.audit_only or mode != "AUTOMATIC_RECOVERY") and not self.dry_run:
            return self._result("MONITOR_ONLY", "MONITOR_ONLY")
        if not self.app:
            return self._result("RECOVERY_BLOCKED", mode, "no_guarded_application")
        now = self.clock()
        devices = {share["id"]: (device["network"], share) for device in status["devices"] for share in device["shares"]}
        if any(share not in devices for share in self.app.shares):
            return self._result("RECOVERY_BLOCKED", mode, "missing_storage_evidence")
        shares = {key: devices[key][1] for key in self.app.shares}
        value = self.docker.observed.get(self.app.container) if status["docker_available"] else None
        if self.s["pending"]:
            if self.dry_run:
                return self._result("RECOVERY_BLOCKED", mode, "recorded_operation_pending")
            if now < self.s["next"]:
                return self._result("RETRY_BACKOFF", mode, "operation_pending")
            pending_result = self._resolve_pending(shares, value, now, mode)
            if pending_result:
                return pending_result
        if not value:
            return self._result("RECOVERY_BLOCKED", mode, "guarded_container_unavailable")
        if value.get("Name") != "/" + self.app.container or value["HostConfig"]["RestartPolicy"].get("Name") != "no":
            return self._result("RECOVERY_BLOCKED", mode, "startup_guard_not_enforced")
        state = value["State"]
        if type(state.get("Running")) is not bool or state.get("Paused") or state.get("Restarting"):
            return self._result("RECOVERY_BLOCKED", mode, "container_state_uncertain")
        running = state["Running"]
        configured = {share.id: share for device in self.cfg.devices for share in device.shares}
        missing = [key for key, detail in shares.items() if detail["mount"] in ("MISSING", "INACTIVE_AUTOMOUNT")]
        wrong = any(detail["mount"] in ("WRONG_MOUNT", "AMBIGUOUS_MOUNT") for detail in shares.values())
        offline = any(devices[key][0] not in ("CONNECTED", "PROBE_ERROR", "UNEXPECTED_ERROR") for key in shares)
        uncertain_network = any(devices[key][0] in ("PROBE_ERROR", "UNEXPECTED_ERROR") for key in shares)
        unavailable = any(ref["result"] in STORAGE for detail in shares.values() for ref in detail["references"])
        reference_issue = any(ref["classification"] in REFERENCE for detail in shares.values() for ref in detail["references"])
        host_ok = all(detail["mount"] == "MOUNTED" and devices[key][0] == "CONNECTED" and
                      detail["host_readable"] and detail["references"] and
                      all(ref["classification"] == "OK" for ref in detail["references"])
                      for key, detail in shares.items())
        application = next((item for item in status["applications"] if item["id"] == self.app.id), None)
        if not application:
            return self._result("RECOVERY_BLOCKED", mode, "missing_application_evidence")
        bind_ok = all(bind_target(self.app, configured[key], ref, value["Mounts"])
                      for key in shares for ref in configured[key].references)
        accesses = [ref["accessibility"] for ref in application["references"]]
        stale = running and host_ok and bind_ok and any(x == "WRONG_FILESYSTEM" for x in accesses)
        host_fault = offline or wrong or bool(missing) or unavailable
        kind = "storage" if host_fault else "stale_bind" if stale else None
        if kind and kind == self.s["failure_kind"]:
            self.s["streak"] += 1
        else:
            self.s.update(failure_kind=kind, streak=int(kind is not None))
        identity = dict(container_id=value["Id"], daemon=self.docker.engine.identity)
        if kind and running:
            if self.s["streak"] < self.cfg.confirmation:
                return self._result("FAILURE_PENDING", mode, kind)
            if now < self.s["next"] or (stale and now < self.s["started_until"]):
                return self._result("RETRY_BACKOFF", mode, kind)
            return self._attempt(now, mode, "STOP_IMMICH", "PROTECTING_APPLICATION",
                                 lambda: self.actions.change_application(value["Id"], "stop"), **identity)
        if wrong or not bind_ok or uncertain_network:
            return self._result("RECOVERY_BLOCKED", mode, "wrong_mount_bind_or_incomplete_network_evidence")
        if reference_issue:
            return self._result("RECOVERY_BLOCKED", mode, "reference_missing_or_checksum_mismatch")
        if offline:
            return self._result("WAITING_FOR_NAS", mode, "smb_unreachable")
        if missing:
            if now < self.s["next"]:
                return self._result("RETRY_BACKOFF", mode, "mount_retry")
            share = configured[missing[0]]
            unit = self.actions.mount_plan(share)
            if not unit:
                self._defer(now)
                return self._result("RECOVERY_BLOCKED", mode, "mount_not_safe_or_job_active")
            return self._attempt(now, mode, "MOUNT_SHARE", "MOUNT_RECOVERY",
                                 lambda: self.actions.mount(unit), share=share.id, unit=unit)
        if not host_ok:
            return self._result("STARTUP_WAIT", mode, "host_storage_unverified")
        if not running:
            self.s["starts"] = [start for start in self.s["starts"] if now - start < self.settings.restart_window]
            if (now < max(self.s["next"], self.s["started_until"]) or
                    len(self.s["starts"]) >= self.settings.restart_limit):
                return self._result("RETRY_BACKOFF", mode, "restart_rate_or_cooldown")
            if not self.actions.dependencies_ready(self.settings.dependencies):
                return self._result("STARTUP_WAIT", mode, "immich_dependencies_not_ready")
            return self._attempt(now, mode, "START_IMMICH", "APPLICATION_STARTING",
                                 lambda: self.actions.change_application(value["Id"], "start"), **identity)
        if not accesses or any(item != "READABLE" for item in accesses) or application["health"] != "healthy":
            if (self.s["action"] == "START_IMMICH" and self.s["result"] == "CONFIRMED"
                    and now >= self.s["started_until"]):
                self.s["result"] = "STARTED_BUT_UNVERIFIED"
                self.s["failures"] += 1
                emit(self.logger, "corrective_action", action="VERIFY_IMMICH", result=self.s["result"])
            return self._result("VERIFYING_RECOVERY", mode, "immich_health_or_container_read_unverified")
        if self.s["incident"] and self.s["attempted"]:
            if not self.actions.dependencies_ready(self.settings.dependencies):
                return self._result("VERIFYING_RECOVERY", mode, "immich_dependencies_not_ready")
            self.s.update(successes=self.s["successes"] + 1, incident=False, attempted=False, next=0, backoff=0)
            return self._result("RECOVERY_COMPLETE", mode)
        self.s.update(next=0, backoff=0)
        return self._result("HEALTHY", mode)
