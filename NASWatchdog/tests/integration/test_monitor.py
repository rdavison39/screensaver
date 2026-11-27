from contextlib import redirect_stderr, redirect_stdout
from datetime import datetime, timedelta, timezone
import io
import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import threading
import unittest
from unittest.mock import patch

from nas_watchdog import version_info
from nas_watchdog.config import load_config
from nas_watchdog.filesystem import Filesystem
from nas_watchdog.monitor import Monitor
from nas_watchdog.status import StatusStore, Tracker

from tests.support import FILE, fixture, monitor_fixture


class MonitorTests(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)

    def test_healthy_and_container_independent_of_docker_health(self):
        monitor, _, docker, _ = monitor_fixture(self.root)
        stage = monitor.check_once()
        self.assertEqual(stage["overall_health"], "HEALTHY")
        self.assertEqual(stage["schema_version"], 1)
        self.assertTrue(stage["last_check"].endswith("Z"))
        self.assertEqual(stage["history"]["last_success"], stage["last_check"])
        docker.container_result = "UNREADABLE"
        stage = monitor.check_once()
        self.assertEqual(stage["overall_health"], "CONTAINER_NAS_INACCESSIBLE")
        self.assertTrue(stage["devices"][0]["shares"][0]["host_readable"])
        self.assertEqual(stage["applications"][0]["health"], "healthy")

    def test_multiple_failures_and_skipped_check_retained(self):
        monitor, filesystem, docker, _ = monitor_fixture(self.root, network=lambda *_: "CONNECTION_REFUSED")
        filesystem.entries = []
        docker.state, docker.health = "CONTAINER_UNHEALTHY", "unhealthy"
        snapshot = monitor.check_once()
        self.assertEqual(snapshot["overall_health"], "NAS_UNREACHABLE")
        self.assertEqual(set(snapshot["diagnostics"]), {"NAS_UNREACHABLE", "CONTAINER_UNHEALTHY", "NAS_NOT_MOUNTED"})
        self.assertEqual(snapshot["applications"][0]["references"][0]["accessibility"], "SKIPPED_DEPENDENCY")

    def test_host_reference_and_docker_classifications(self):
        monitor, filesystem, docker, _ = monitor_fixture(self.root)
        for result, expected in [("TIMEOUT", "NAS_UNREADABLE"), ("MISSING", "REFERENCE_FILE_MISSING"),
                                 ("UNREADABLE", "NAS_UNREADABLE"), ("CHECKSUM_MISMATCH", "REFERENCE_CHECKSUM_MISMATCH")]:
            filesystem.result = result
            with self.subTest(expected=expected):
                self.assertEqual(monitor.check_once()["overall_health"], expected)
        filesystem.result = "VERIFIED"
        monitor.checksums.clear()
        docker.online = False
        self.assertEqual(monitor.check_once()["overall_health"], "DOCKER_UNAVAILABLE")

    def test_checksum_mismatch_latches_until_scheduled_verification(self):
        seconds = [10]
        monitor, fs, _, _ = monitor_fixture(self.root, monotonic=lambda: seconds[0])
        fs.result = "CHECKSUM_MISMATCH"
        self.assertEqual(monitor.check_once()["overall_health"], "REFERENCE_CHECKSUM_MISMATCH")
        fs.result = "VERIFIED"
        self.assertEqual(monitor.check_once()["overall_health"], "REFERENCE_CHECKSUM_MISMATCH")
        seconds[0] += 3600
        self.assertEqual(monitor.check_once()["overall_health"], "HEALTHY")

    def test_outage_threshold_persistence_and_recovery(self):
        now = [datetime(2026, 11, 27, tzinfo=timezone.utc)]
        online = [False]
        options = dict(network=lambda *_: "CONNECTED" if online[0] else "NETWORK_UNREACHABLE",
                       clock=lambda: now[0])
        m1, _, _, _ = monitor_fixture(self.root, **options)
        first = m1.check_once()["history"]
        self.assertEqual((first["confirmed"], first["outages"], first["consecutive_failures"]), (False, 0, 1))
        now[0] += timedelta(seconds=70)
        m2, _, _, logs = monitor_fixture(self.root, **options)
        failed = m2.check_once()["history"]
        self.assertEqual((failed["confirmed"], failed["outages"], failed["outage_seconds"]), (True, 1, 70))
        online[0] = True
        now[0] += timedelta(seconds=70)
        recovered = m2.check_once()["history"]
        self.assertEqual((recovered["recoveries"], recovered["consecutive_failures"], recovered["outage_seconds"]),
                         (1, 0, 0))
        self.assertEqual(recovered["last_recovery"], recovered["last_success"])
        self.assertIn("observed_recovery", logs.getvalue())

    def test_maintenance_and_credential_safe_transition_logs(self):
        monitor, _, _, messages = monitor_fixture(self.root, config={"maintenance": True})
        first = monitor.check_once()
        self.assertEqual(first["overall_health"], "MAINTENANCE")
        self.assertEqual(first["history"]["classification"], "HEALTHY")
        monitor.check_once()
        events = [json.loads(line)["event"] for line in messages.getvalue().splitlines()]
        self.assertEqual(events.count("state_transition"), 1)
        self.assertIn("maintenance", events)
        for private in ("lab-nas", "test image.jpg", "/mnt/photos", "immich_server"):
            self.assertNotIn(private, messages.getvalue())
            self.assertNotIn(private, json.dumps(first))

    def test_prevents_overlapping_cycles_and_graceful_shutdown(self):
        gate = threading.Event()
        inside = threading.Event()
        stop = threading.Event()
        def network(*_):
            inside.set()
            gate.wait(3)
            return "CONNECTED"
        monitor, _, _, _ = monitor_fixture(self.root, network=network)
        worker = threading.Thread(target=monitor.run, args=(stop,))
        worker.start()
        try:
            self.assertTrue(inside.wait(2))
            with self.assertRaisesRegex(RuntimeError, "already running"):
                monitor.check_once()
        finally:
            stop.set()
            gate.set()
            worker.join(3)
        self.assertFalse(worker.is_alive())

    def test_atomic_replace_failure_keeps_existing_and_cleans_temp(self):
        monitor, _, _, _ = monitor_fixture(self.root)
        status = monitor.check_once()
        path = self.root / "status.json"
        original = path.read_bytes()
        with patch("nas_watchdog.status.os.replace", side_effect=OSError):
            with self.assertRaises(OSError):
                monitor.store.write({**status, "overall_health": "UNKNOWN"})
        self.assertEqual(path.read_bytes(), original)
        self.assertFalse(list(self.root.glob(".status.json.*")))
        self.assertEqual(monitor.store.load(), status)

    def test_status_rejects_non_managed_files_and_bad_history(self):
        path = self.root / "status.json"
        path.write_text('{"unrelated":true}', encoding="utf-8")
        store = StatusStore(path)
        with self.assertRaises(ValueError):
            store.write({})
        self.assertEqual(path.read_text(encoding="utf-8"), '{"unrelated":true}')
        with self.assertRaises(ValueError):
            Tracker({"unexpected": 0})
        with self.assertRaises(ValueError):
            StatusStore(path, config_path=path)

    def test_cli_version_validation_and_missing_status(self):
        path = fixture(self.root)
        def cli(*args):
            return subprocess.run([sys.executable, "-m", "nas_watchdog", *args],
                                  capture_output=True, text=True, timeout=10)
        version = cli("--version")
        self.assertEqual(version.returncode, 0)
        self.assertEqual(json.loads(version.stdout), version_info())
        self.assertEqual({"0.1.0": "001", "0.2.0": "002", "0.3.0": "003"}[version_info()["version"]], version_info()["build"])
        self.assertEqual(cli("--config", str(path), "--validate-config").returncode, 0)
        self.assertEqual(cli("--config", str(path), "--status").returncode, 3)
        fixture(self.root, monitoring_only=False)
        refused = cli("--config", str(path), "--run")
        self.assertEqual(refused.returncode, 2)
        self.assertIn("monitoring_only=true", refused.stderr)

    def test_real_read_only_reference_worker(self):
        from dataclasses import replace
        config = load_config(fixture(self.root))
        share = replace(config.devices[0].shares[0], mount=str(self.root))
        ref = replace(share.references[0], path="test image.jpg")
        file = self.root / ref.path
        file.write_bytes(FILE)
        self.assertEqual(Filesystem().reference(share, ref, 5, True), "VERIFIED")
        self.assertEqual(file.read_bytes(), FILE)

    def test_cli_single_check_and_status(self):
        from nas_watchdog.__main__ import main
        monitor, _, docker, _ = monitor_fixture(self.root)
        args = ["--config", str(self.root / "config.json")]
        out, logs = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(logs), patch("nas_watchdog.__main__.Monitor", return_value=monitor):
            self.assertEqual(main([*args, "--check-once"]), 0)
            docker.container_result = "UNREADABLE"
            self.assertEqual(main([*args, "--check-once"]), 1)
        self.assertIn("CONTAINER_NAS_INACCESSIBLE", out.getvalue())
        with redirect_stdout(io.StringIO()) as status, redirect_stderr(logs):
            self.assertEqual(main([*args, "--status"]), 1)
        self.assertEqual(json.loads(status.getvalue())["overall_health"], "CONTAINER_NAS_INACCESSIBLE")
