"""Assertions added after the Build 001 final audit."""
from contextlib import redirect_stderr, redirect_stdout
import io
import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, patch

from nas_watchdog.__main__ import main
from nas_watchdog.config import load_config
from nas_watchdog.docker import Docker, INSPECT_FORMAT, READ_SCRIPT
from nas_watchdog.process import CommandResult
from tests.support import BIND, fixture, monitor_fixture


class BaselineVerification(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.path = Path(tmp.name)

    def test_nested_status_schema_and_identity(self):
        monitor, _, _, _ = monitor_fixture(self.path)
        stdout, stderr = io.StringIO(), io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr), patch("nas_watchdog.__main__.Monitor", return_value=monitor):
            self.assertEqual(main(["--config", str(self.path / "config.json"), "--check-once"]), 0)
        status = json.loads((self.path / "status.json").read_text())
        startup = next(item for item in map(json.loads, stderr.getvalue().splitlines()) if item["event"] == "startup")
        for key, expected in {"component": "NASWatchdog", "version": r"^0\.[123]\.0$", "build": r"^00[123]$",
                              "built_at": r"^\d{4}-\d{2}-\d{2}T[\d:]+Z$"}.items():
            self.assertRegex(status[key], expected)
            self.assertEqual(startup[key], status[key])
        self.assertEqual({"0.1.0": "001", "0.2.0": "002", "0.3.0": "003"}[status["version"]], status["build"])
        shapes = [
            (status, {"schema_version": int, "mode": str, "maintenance": bool, "overall_health": str,
                      "last_check": str, "diagnostics": list, "devices": list, "docker_available": bool,
                      "applications": list, "history": dict}),
            (status["devices"][0], {"id": str, "network": str, "shares": list}),
            (status["devices"][0]["shares"][0], {"id": str, "mount": str, "host_readable": bool, "references": list}),
            (status["devices"][0]["shares"][0]["references"][0],
             dict.fromkeys(("id", "result", "classification", "checksum"), str)),
            (status["applications"][0], {"id": str, "state": str, "health": str, "restart_policy": str,
                                       "restart_policy_matches": bool, "references": list, "issues": list}),
            (status["applications"][0]["references"][0],
             dict.fromkeys(("share", "reference", "bind", "accessibility"), str)),
            (status["history"], {"last_attempted": str, "last_success": str, "first_failure": type(None),
                                 "last_recovery": type(None), "outage_seconds": int, "consecutive_failures": int,
                                 "outages": int, "recoveries": int, "confirmed": bool, "classification": str}),
        ]
        for obj, shape in shapes:
            for key, cls in shape.items():
                self.assertIs(type(obj[key]), cls, key)
        self.assertEqual(status["schema_version"], 1)

    def test_external_error_and_invalid_config_redact_credentials(self):
        secret = "synthetic-secret-value"
        lane = Mock()
        lane.run.return_value = CommandResult("COMPLETE", 1, stderr=secret, stdout=secret)
        docker = Docker(lane)
        docker.available = lambda _: True
        monitor, _, _, logs = monitor_fixture(self.path, docker=docker)
        status = monitor.check_once()
        self.assertEqual(status["overall_health"], "MONITOR_ERROR")
        self.assertNotIn(secret, logs.getvalue() + json.dumps(status))
        config = fixture(self.path, unknown_key=secret)
        with redirect_stderr(io.StringIO()) as errors:
            self.assertEqual(main(["--config", str(config), "--validate-config"]), 2)
        self.assertNotIn(secret, errors.getvalue())

    def test_monitoring_command_surface_exact_allowlist(self):
        cfg = load_config(fixture(self.path))
        share = cfg.devices[0].shares[0]
        lane = Mock()
        lane.run.side_effect = [
            CommandResult("COMPLETE", 0, "24.0"),
            CommandResult("COMPLETE", 0, "\n".join(map(json.dumps, (
                {"Running": True, "Health": {"Status": "healthy"}}, {"Name": "always"}, [BIND])))),
            CommandResult("COMPLETE", 0, "4 1 0:12 / /library ro - cifs //lab-nas/photos ro"),
        ]
        docker = Docker(lane)
        monitor, _, _, _ = monitor_fixture(self.path, docker=docker)
        self.assertEqual(monitor.check_once()["overall_health"], "HEALTHY")
        self.assertEqual([call.args[0] for call in lane.run.call_args_list], [
            ["docker", "info", "--format", "{{.ServerVersion}}"],
            ["docker", "container", "inspect", "--format", INSPECT_FORMAT, "immich_server"],
            ["docker", "exec", "immich_server", "sh", "-c", READ_SCRIPT, "nas-watchdog",
             "/library/" + share.references[0].path],
        ])

    def test_cli_sigterm_reaches_shutdown_handler(self):
        config = fixture(self.path)
        code = """
import signal
import sys
from unittest.mock import patch
from nas_watchdog.__main__ import main
class Loop:
    def __init__(self, *args): pass
    def run(self, stop):
        signal.raise_signal(signal.SIGTERM)
        assert stop.wait(2)
with patch('nas_watchdog.__main__.Monitor', Loop):
    sys.exit(main(['--config', sys.argv[1], '--run']))
"""
        run = subprocess.run([sys.executable, "-c", code, str(config)], text=True, capture_output=True, timeout=10)
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assertIn("shutdown", [record["event"] for record in map(json.loads, run.stdout.splitlines())])
