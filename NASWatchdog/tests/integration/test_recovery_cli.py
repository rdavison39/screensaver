from contextlib import redirect_stderr, redirect_stdout
import io
import json
from pathlib import Path
import re
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock

from nas_watchdog.__main__ import main
from nas_watchdog.engine import Engine
from nas_watchdog.journal import Journal
from nas_watchdog.process import CommandResult
from tests.support import fixture


class RecoveryCliTests(unittest.TestCase):
    def test_maintenance_cli_persists_across_connections(self):
        with TemporaryDirectory() as directory:
            path = fixture(directory)
            for action, expected in (("enable", True), ("status", True), ("disable", False), ("status", False)):
                with redirect_stdout(io.StringIO()) as out, redirect_stderr(io.StringIO()):
                    self.assertEqual(main(["--config", str(path), "--maintenance", action]), 0)
                self.assertIs(json.loads(out.getvalue())["maintenance"], expected)

    def test_docker_negotiates_reported_version(self):
        lane = Mock()
        lane.run.side_effect = [CommandResult("COMPLETE", 0, '[200, {"ApiVersion":"1.40"}]'),
                                CommandResult("COMPLETE", 0, '[200, {"ID":"local"}]')]
        engine = Engine(lane=lane)
        engine.connect(15)
        self.assertEqual(engine.identity, "local")
        self.assertEqual([call.args[0][-2] for call in lane.run.call_args_list], ["/version", "/v1.40/info"])

    def test_static_deploy_and_rollback_boundaries(self):
        root = Path(__file__).resolve().parents[2]
        deploy = (root / "scripts/deploy.sh").read_text()
        rollback = (root / "scripts/rollback.sh").read_text()
        unit = (root / "systemd/nas-watchdog.service").read_text()
        for script in (deploy, rollback):
            self.assertIn("--validate", script)
            self.assertIn("container inspect", script)
            self.assertIn("com.docker.compose.project.working_dir", script)
            self.assertIn("/home/rdavison/immich", script)
            self.assertNotRegex(script, r"(?m)^\s*(reboot|umount|mount)\b")
            self.assertNotRegex(script, r"systemctl\s+(start|stop|restart)\s+docker")
            self.assertNotRegex(script, r"\bcompose\s+(up|down|restart)\b")
            self.assertEqual(len(re.findall(r'update --restart=[^\n]+ "\$container"', script)), 1)
        self.assertIn('update --restart=no "$container"', deploy)
        self.assertIn('update --restart="$policy" "$container"', rollback)
        self.assertIn("original-restart-policy", deploy)
        self.assertIn("original-restart-policy", rollback)
        self.assertIn("StateDirectory=nas-watchdog", unit)
        self.assertNotRegex(unit, r"(RequiresMountsFor|BindsTo|Requires)=.*mnt")
        self.assertNotIn("--dry-run", unit)
