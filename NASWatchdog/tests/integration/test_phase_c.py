from pathlib import Path
from contextlib import redirect_stdout
import io
import json
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from nas_watchdog.__main__ import main
from nas_watchdog.config import load_config
from tests.support import fixture, monitor_fixture


class PhaseCTests(unittest.TestCase):
    root = Path(__file__).resolve().parents[2]

    def test_phase_c_config_and_unit_enforce_monitoring(self):
        cfg = load_config(self.root / "config/watchdog.phase-c.json")
        self.assertEqual(cfg.recovery.mode, "MONITOR_ONLY")
        self.assertEqual(cfg.applications[0].restart_policy, "always")
        unit = (self.root / "systemd/nas-watchdog-monitoring.service").read_text()
        self.assertIn("--run --monitor-only", unit)
        self.assertNotIn("RequiresMountsFor", unit)

    def test_install_and_rollback_have_no_docker_write_commands(self):
        for name in ("deploy-monitoring.sh", "rollback-monitoring.sh"):
            script = (self.root / "scripts" / name).read_text()
            self.assertNotRegex(script, r"\bdocker\s+(update|restart|start|stop|compose|rm)\b")
            self.assertNotRegex(script, r"\bsystemctl\s+(restart|stop)\s+docker")
            self.assertIn("phase-c-managed", script)
        script = (self.root / "scripts/deploy-monitoring.sh").read_text()
        self.assertLess(script.index('cmp -s /etc/fstab'), script.index('install -d -m 0755'))
        self.assertIn('Matching monitoring deployment already active', script)
        self.assertIn('--check-once --dry-run', script)
        self.assertIn('chown -R root:root "$opt/current/src"', script)
        self.assertIn('chmod -R u=rwX,go=rX "$opt/current/src"', script)

    def test_cycle_duration_is_published_with_status(self):
        with TemporaryDirectory() as directory:
            monitor, _, _, _ = monitor_fixture(directory)
            status = monitor.check_once()
            self.assertGreaterEqual(status["cycle_duration_seconds"], 0)
            self.assertEqual(monitor.store.load()["cycle_duration_seconds"], status["cycle_duration_seconds"])

    def test_cli_monitor_only_overrides_automatic_configuration(self):
        with TemporaryDirectory() as directory:
            path = fixture(directory)
            data = json.loads(path.read_text())
            data.pop("monitoring_only")
            data["applications"][0]["restart_policy"] = "no"
            data["recovery"] = {"mode": "AUTOMATIC_RECOVERY", "application": "immich",
                                "dependencies": ["immich_redis"]}
            path.write_text(json.dumps(data))
            self.assertEqual(load_config(path).recovery.mode, "AUTOMATIC_RECOVERY")
            with patch("nas_watchdog.__main__.Monitor") as monitor, redirect_stdout(io.StringIO()):
                self.assertEqual(main(["--config", str(path), "--run", "--monitor-only"]), 0)
            self.assertTrue(monitor.return_value.recovery.audit_only)
            monitor.return_value.run.assert_called_once()
