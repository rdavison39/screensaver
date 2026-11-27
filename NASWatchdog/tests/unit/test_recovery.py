from dataclasses import replace
import io
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock

from nas_watchdog.config import load_config
from nas_watchdog.engine import EngineDocker, EngineError
from nas_watchdog.journal import Journal, lease
from nas_watchdog.logging_config import make_logger
from nas_watchdog.process import CommandResult
from nas_watchdog.recovery import Actions, Recovery
from tests.support import BIND, MOUNT, FakeFilesystem, fixture

A, B, E = "a" * 64, "b" * 64, "e" * 64


class Daemon:
    identity = "test-daemon"

    def __init__(self):
        self.cid = A
        self.old_exists = True
        self.running = False
        self.online = True
        self.start_uncertain = False
        self.exit_code = 0
        self.uncertain_exit = None
        self.calls = []
        self.lane = Mock()

    def connect(self, timeout):
        if not self.online:
            raise EngineError()

    def request(self, method, path, timeout, body=None):
        if not self.online:
            raise EngineError()
        self.calls.append((method, path, body))
        if path.startswith("/containers/") and path.endswith("/json"):
            identifier = path.split("/")[2]
            if identifier == A and not self.old_exists:
                raise EngineError(404)
            return container(self.cid if identifier == "immich_server" else identifier, True)
        if path.endswith("/exec"):
            return {"Id": E}
        if path.endswith("/start"):
            if self.start_uncertain:
                raise EngineError()
            return None
        if path == f"/exec/{E}/json":
            return {"ContainerID": self.cid, "Running": self.running,
                    "ExitCode": self.uncertain_exit if self.start_uncertain else self.exit_code}
        raise AssertionError(path)


def container(cid, running, policy="no"):
    return {"Id": cid, "Name": "/immich_server",
            "State": {"Running": running, "StartedAt": "generation", "Health": {"Status": "healthy"}},
            "HostConfig": {"RestartPolicy": {"Name": policy}}, "Mounts": [BIND]}


class RecoveryTests(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)
        root = load_config(fixture(self.folder))
        self.cfg = replace(root, applications=(replace(root.applications[0], restart_policy="no"),),
                           recovery=replace(root.recovery, mode="AUTOMATIC_RECOVERY", application="immich",
                                            dependencies=("immich_redis",)))
        self.now = [1000]
        self.journal = Journal(self.folder / "state.db")
        self.addCleanup(self.journal.close)
        self.engine = Daemon()
        self.docker = EngineDocker(self.engine, self.journal, clock=lambda: self.now[0])
        self.actions = Mock()
        self.actions.mount_plan.return_value = "mnt-photos.mount"
        self.actions.mount.return_value = "SUBMITTED"
        self.actions.mount_outcome.return_value = "UNCERTAIN"
        self.actions.change_application.return_value = "SUBMITTED"
        self.actions.dependencies_ready.return_value = True
        self.logs = io.StringIO()
        self.logger = make_logger("INFO", self.logs)
        self.recovery = self.controller()

    def controller(self, **kwargs):
        return Recovery(self.cfg, self.journal, self.actions, self.docker, self.logger, clock=lambda: self.now[0], **kwargs)

    def snapshot(self, running=True, network="CONNECTED", mount="MOUNTED", ref="READABLE", access="READABLE",
                 health="healthy", docker=True, policy="no"):
        self.docker.observed["immich_server"] = container(A, running, policy)
        classification = {"MISSING": "REFERENCE_FILE_MISSING", "CHECKSUM_MISMATCH": "REFERENCE_CHECKSUM_MISMATCH",
                          "UNREADABLE": "NAS_UNREADABLE"}.get(ref, "OK")
        return {"devices": [{"network": network, "shares": [{"id": "photos", "mount": mount,
                 "host_readable": ref == "READABLE", "references": [{"result": ref, "classification": classification}]}]}],
                "applications": [{"id": "immich", "health": health, "references": [{"accessibility": access}]}],
                "docker_available": docker}

    def test_delayed_startup_requires_mount_reference_dependencies_and_fresh_container_read(self):
        assess = self.recovery.assess
        self.assertEqual(assess(self.snapshot(False, "CONNECTION_TIMEOUT", "MISSING"))["state"], "WAITING_FOR_NAS")
        self.assertEqual(assess(self.snapshot(False, mount="MISSING"))["state"], "MOUNT_RECOVERY")
        self.actions.mount.assert_called_once_with("mnt-photos.mount")
        self.now[0] += 60
        self.actions.dependencies_ready.return_value = False
        self.assertEqual(assess(self.snapshot(False))["state"], "STARTUP_WAIT")
        self.actions.dependencies_ready.return_value = True
        self.assertEqual(assess(self.snapshot(False))["state"], "APPLICATION_STARTING")
        self.actions.change_application.assert_called_once_with(A, "start")
        self.now[0] += 120
        self.assertEqual(assess(self.snapshot(access="PROBE_PENDING"))["state"], "VERIFYING_RECOVERY")
        self.assertEqual(assess(self.snapshot(health="unhealthy"))["state"], "VERIFYING_RECOVERY")
        output = assess(self.snapshot())
        self.assertEqual((output["state"], output["automatic_recoveries"]), ("RECOVERY_COMPLETE", 1))

    def test_transient_and_prolonged_outage_recovery_protects_only_target(self):
        assess = self.recovery.assess
        offline = self.snapshot(network="NETWORK_UNREACHABLE")
        self.assertEqual(assess(offline)["state"], "FAILURE_PENDING")
        self.assertEqual(assess(self.snapshot())["state"], "HEALTHY")
        self.assertEqual(assess(offline)["state"], "FAILURE_PENDING")
        self.assertEqual(assess(offline)["state"], "PROTECTING_APPLICATION")
        self.now[0] += 60
        for _ in range(10):
            self.assertEqual(assess(self.snapshot(False, "CONNECTION_TIMEOUT", "MISSING"))["state"], "WAITING_FOR_NAS")
            self.now[0] += 600
        self.actions.change_application.assert_called_once_with(A, "stop")
        self.assertEqual(assess(self.snapshot(False))["last_action"], "START_IMMICH")
        self.assertEqual(self.actions.change_application.call_count, 2)

    def test_failed_mount_auth_fixture_retries_with_backoff(self):
        self.actions.mount.return_value = "FAILED"
        for delay in (60, 120, 240, 300, 300):
            status = self.recovery.assess(self.snapshot(False, mount="MISSING"))
            self.assertEqual((status["last_result"], status["retry_backoff_seconds"]), ("FAILED", delay))
            self.assertEqual(self.recovery.assess(self.snapshot(False, mount="MISSING"))["state"], "RETRY_BACKOFF")
            self.now[0] += delay
        self.assertEqual(self.controller().s["failures"], 5)

    def test_blocked_mount_persists_and_never_resubmits(self):
        self.actions.mount.return_value = "UNCERTAIN"
        self.recovery.assess(self.snapshot(False, mount="MISSING"))
        for _ in range(4):
            self.now[0] += 600
            self.assertEqual(self.controller().assess(self.snapshot(False, mount="MISSING"))["state"],
                             "RECOVERY_BLOCKED")
        self.actions.mount.assert_called_once()

    def test_wrong_mount_missing_reference_checksum_never_starts_or_restarts(self):
        for evidence in ({"mount": "WRONG_MOUNT"}, {"ref": "MISSING"}, {"ref": "CHECKSUM_MISMATCH"}):
            for _ in range(3):
                self.assertEqual(self.recovery.assess(self.snapshot(False, **evidence))["state"], "RECOVERY_BLOCKED")
        for ref in ("MISSING", "CHECKSUM_MISMATCH"):
            for _ in range(3):
                self.recovery.assess(self.snapshot(ref=ref))
        self.actions.mount.assert_not_called()
        self.actions.change_application.assert_not_called()

    def test_stale_bind_must_be_verified_and_restart_failure_is_tracked(self):
        for value in ("QUARANTINED", "UNREADABLE", "PROBE_PENDING"):
            self.assertEqual(self.recovery.assess(self.snapshot(access=value))["state"], "VERIFYING_RECOVERY")
        self.recovery.assess(self.snapshot(access="WRONG_FILESYSTEM"))
        self.assertEqual(self.recovery.assess(self.snapshot(access="WRONG_FILESYSTEM"))["last_action"], "STOP_IMMICH")
        self.now[0] += 60
        self.actions.change_application.return_value = "FAILED"
        status = self.controller().assess(self.snapshot(False))
        self.assertEqual((status["last_action"], status["last_result"], status["failed_recoveries"]),
                         ("START_IMMICH", "FAILED", 1))

    def test_stale_bind_success_counts_once_after_fresh_health_checks(self):
        self.recovery.assess(self.snapshot(access="WRONG_FILESYSTEM"))
        self.recovery.assess(self.snapshot(access="WRONG_FILESYSTEM"))
        self.now[0] += 60
        restored = self.controller()
        self.assertEqual(restored.assess(self.snapshot(False))["last_action"], "START_IMMICH")
        self.assertEqual(self.actions.change_application.call_args_list[0].args, (A, "stop"))
        self.assertEqual(self.actions.change_application.call_args_list[1].args, (A, "start"))
        self.now[0] += 120
        self.assertEqual(restored.assess(self.snapshot(access="QUARANTINED"))["automatic_recoveries"], 0)
        self.assertEqual(restored.assess(self.snapshot())["automatic_recoveries"], 1)
        final = self.controller().assess(self.snapshot())
        self.assertEqual((final["automatic_recoveries"], final["immich_restarts"]), (1, 1))

    def test_restart_cooldown_rate_limit_and_disabled_docker(self):
        self.cfg = replace(self.cfg, recovery=replace(self.cfg.recovery, restart_limit=1))
        recovery = self.controller()
        self.actions.change_application.return_value = "FAILED"
        self.assertEqual(recovery.assess(self.snapshot(False, docker=False))["state"], "RECOVERY_BLOCKED")
        self.assertEqual(recovery.assess(self.snapshot(False, policy="always"))["state"], "RECOVERY_BLOCKED")
        recovery.assess(self.snapshot(False))
        for delay in (60, 120, 3601):
            self.now[0] = 1000 + delay
            status = self.controller().assess(self.snapshot(False))
            self.assertEqual(status["state"], "APPLICATION_STARTING" if delay == 3601 else "RETRY_BACKOFF")
        self.assertEqual(self.actions.change_application.call_count, 2)

    def test_maintenance_persists_and_disable_requires_fresh_evidence(self):
        self.journal.put("maintenance", True)
        self.assertEqual(self.controller().assess(self.snapshot(False))["state"], "MAINTENANCE")
        self.actions.change_application.assert_not_called()
        self.journal.put("maintenance", False)
        self.assertEqual(self.controller().assess(self.snapshot(False, "CONNECTION_TIMEOUT"))["state"], "WAITING_FOR_NAS")
        self.assertEqual(self.controller().assess(self.snapshot(False))["state"], "APPLICATION_STARTING")

    def test_maintenance_change_invalidates_already_collected_sample(self):
        self.journal.put("maintenance", {"enabled": True, "generation": 1})
        self.recovery.begin_cycle()
        evidence = self.snapshot(False)
        self.journal.put("maintenance", {"enabled": False, "generation": 2})
        self.assertEqual(self.recovery.assess(evidence)["blockers"], ["fresh_assessment_required"])
        self.actions.change_application.assert_not_called()

    def test_observe_only_and_dry_run_and_lock(self):
        self.assertEqual(self.controller(audit_only=True).assess(self.snapshot(False))["mode"], "MONITOR_ONLY")
        preview = self.controller(dry_run=True).assess(self.snapshot(False))
        self.assertEqual(preview["proposed_action"], "START_IMMICH")
        self.actions.change_application.assert_not_called()
        self.assertIsNone(self.journal.get("recovery"))
        with lease(self.folder / "exclusive.lock"):
            with self.assertRaises(OSError):
                with lease(self.folder / "exclusive.lock"):
                    self.fail("second lease was acquired")

    def _probe(self, fresh=False):
        docker = EngineDocker(self.engine, self.journal, clock=lambda: self.now[0]) if fresh else self.docker
        app = self.cfg.applications[0]
        self.assertTrue(docker.available(15))
        self.assertEqual(docker.inspect(app, 15)[0], "OK")
        return docker.reference(app.container, "/library/photo.jpg", self.cfg.devices[0].shares[0], 15)

    def test_exec_id_persisted_before_start_disconnect_and_eventual_termination(self):
        self.engine.running = True
        self.assertEqual(self._probe(), "PROBE_PENDING")
        record = self.journal.get("exec:" + A)
        self.assertEqual(record["id"], E)
        self.now[0] += 30
        self.assertEqual(self._probe(fresh=True), "QUARANTINED")
        self.engine.online = False
        self.assertFalse(self.docker.available(15))
        self.assertEqual(self.journal.get("exec:" + A)["id"], E)
        self.now[0] += 300
        self.engine.online = True
        self.engine.running = False
        self.assertEqual(self._probe(fresh=True), "PROBE_PENDING")
        self.assertIsNone(self.journal.get("exec:" + A))
        self.assertEqual(self._probe(), "READABLE")
        self.assertEqual(sum(path.endswith("/exec") for _, path, _ in self.engine.calls), 2)

    def test_exec_start_timeout_is_uncertain_after_recreation_and_replacement_is_isolated(self):
        original = self.engine.request
        def verify(method, path, timeout, body=None):
            if path.endswith("/start") and self.engine.cid == A:
                self.assertEqual(self.journal.get("exec:" + A)["id"], E)
                self.assertFalse(self.journal.get("exec:" + A)["started"])
            return original(method, path, timeout, body)
        self.engine.request = verify
        self.engine.start_uncertain = True
        self.assertEqual(self._probe(), "QUARANTINED")
        self.now[0] += 30
        self.assertEqual(self._probe(fresh=True), "QUARANTINED")
        self.assertEqual(sum(path.endswith("/exec") for _, path, _ in self.engine.calls), 1)
        self.engine.cid, self.engine.old_exists, self.engine.start_uncertain = B, False, False
        self.assertEqual(self._probe(fresh=True), "READABLE")
        self.assertIsNone(self.journal.get("exec:" + A))
        self.assertIn(("GET", f"/containers/{A}/json", None), self.engine.calls)

    def test_lost_start_response_can_reconcile_durable_exit_code(self):
        self.engine.start_uncertain = True
        self.assertEqual(self._probe(), "QUARANTINED")
        with_journal = Journal(self.folder / "state.db")
        try:
            self.docker = EngineDocker(self.engine, with_journal, clock=lambda: self.now[0])
            self.now[0] += 60
            self.engine.uncertain_exit = 0
            self.assertEqual(self._probe(), "PROBE_PENDING")
            self.assertIsNone(with_journal.get("exec:" + A))
            self.engine.start_uncertain = False
            self.assertEqual(self._probe(), "READABLE")
        finally:
            with_journal.close()

    def test_mount_command_targets_only_matching_systemd_unit(self):
        fs = FakeFilesystem()
        lane = Mock()
        action = Actions(self.docker, fs, self.cfg, lane)
        share = self.cfg.devices[0].shares[0]
        self.assertIsNone(action.mount_plan(share))
        lane.run.assert_not_called()
        fs.entries = []
        properties = f"What={share.source}\nWhere={MOUNT[0]}\nType=cifs\nJob=0\nActiveState=inactive"
        lane.run.side_effect = [CommandResult("COMPLETE", 0, "mnt-photos.mount"),
                                CommandResult("COMPLETE", 0, properties),
                                CommandResult("TIMEOUT")]
        self.assertEqual(action.mount_plan(share), "mnt-photos.mount")
        self.assertEqual(action.mount("mnt-photos.mount"), "UNCERTAIN")
        self.assertEqual(lane.run.call_args.args[0], ["systemctl", "start", "--no-block", "mnt-photos.mount"])
