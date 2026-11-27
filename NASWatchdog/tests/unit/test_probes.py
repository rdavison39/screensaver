import errno
import hashlib
import json
from pathlib import Path
import socket
import subprocess
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import MagicMock, Mock, patch

from nas_watchdog.config import ConfigError, load_config
from nas_watchdog.docker import Docker, bind_target
from nas_watchdog.filesystem import Filesystem, check_mount, mount_entries, read_reference
from nas_watchdog.network import Network, check_smb
from nas_watchdog.process import CommandLane, CommandResult

from tests.support import BIND, FILE, MOUNT, fixture


class ConfigTests(unittest.TestCase):
    def test_valid_defaults(self):
        with TemporaryDirectory() as tmp:
            config = load_config(fixture(tmp))
            self.assertEqual((config.interval, config.network_timeout, config.filesystem_timeout,
                              config.docker_timeout, config.confirmation, config.checksum_interval),
                             (60, 5, 10, 15, 2, 3600))
            self.assertEqual(config.status_path, Path(tmp) / "status.json")

    def test_missing_malformed_unsafe_and_unknown(self):
        with TemporaryDirectory() as tmp:
            cases = [{"monitoring_only": False}, {"network_timeout": -1}, {"confirmation": True},
                     {"automatic_repair": True}, {"devices": []},
                     {"applications": [{"id": "a", "container": "x", "shares": ["not-present"]}]}]
            for fields in cases:
                with self.subTest(fields=fields), self.assertRaises(ConfigError):
                    load_config(fixture(tmp, **fields))
            with self.assertRaises(ConfigError):
                load_config(Path(tmp) / "missing.json")
            path = fixture(tmp)
            path.write_text("{", encoding="utf-8")
            with self.assertRaises(ConfigError):
                load_config(path)


class ProbeTests(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.temp = Path(temporary.name)
        cfg = load_config(fixture(self.temp))
        self.share = cfg.devices[0].shares[0]
        self.reference = self.share.references[0]
        self.app = cfg.applications[0]

    def test_tcp_outcomes(self):
        for error, expected in [(None, "CONNECTED"), (TimeoutError(), "CONNECTION_TIMEOUT"),
                                (ConnectionRefusedError(), "CONNECTION_REFUSED"),
                                (OSError(errno.ENETUNREACH, ""), "NETWORK_UNREACHABLE"),
                                (socket.gaierror(), "NAME_RESOLUTION_FAILED"),
                                (OSError(errno.EINVAL, ""), "UNEXPECTED_ERROR")]:
            with self.subTest(result=expected):
                connect = Mock(side_effect=error, return_value=MagicMock(spec=socket.socket))
                self.assertEqual(check_smb("test", 445, 5, connect), expected)
                connect.assert_called_once_with(("test", 445), timeout=5)

    def test_mountinfo_cifs_wrong_missing_and_automount(self):
        for entries, result in [([MOUNT], "MOUNTED"), ([], "MISSING"),
                                ([("/mnt/photos", "autofs", "systemd-1")], "INACTIVE_AUTOMOUNT"),
                                ([("/mnt/photos", "cifs", "//other/photos")], "WRONG_MOUNT"),
                                ([("/mnt/photos", "ext4", "/dev/sda")], "WRONG_MOUNT"),
                                ([MOUNT, ("/mnt/photos", "autofs", "systemd-1")], "MOUNTED")]:
            with self.subTest(result=result):
                self.assertEqual(check_mount(self.share, entries), result)
        self.assertEqual(mount_entries(r"1 2 0:11 / /mnt/photos\040test rw - cifs //lab-nas/photos rw"),
                         [("/mnt/photos test", "cifs", "//lab-nas/photos")])
        with self.assertRaises(ValueError):
            mount_entries("malformed")

    def test_existing_local_directory_is_not_mount(self):
        self.assertTrue(self.temp.is_dir())
        from dataclasses import replace
        share = replace(self.share, mount=self.temp.as_posix())
        self.assertEqual(check_mount(share, []), "MISSING")

    def test_reference_outcomes(self):
        path = self.temp / "reference.jpg"
        self.assertEqual(read_reference(path), "MISSING")
        path.write_bytes(FILE)
        self.assertEqual(read_reference(path), "READABLE")
        self.assertEqual(read_reference(path, hashlib.sha256(FILE).hexdigest()), "VERIFIED")
        self.assertEqual(read_reference(path, "0" * 64), "CHECKSUM_MISMATCH")
        self.assertEqual(read_reference(self.temp), "UNREADABLE")
        with patch("nas_watchdog.filesystem.os.open", side_effect=PermissionError):
            self.assertEqual(read_reference(path), "UNREADABLE")
        self.assertEqual(path.read_bytes(), FILE)

    def test_worker_outcomes(self):
        lane = Mock()
        lane.run.return_value = CommandResult("TIMEOUT")
        self.assertEqual(Filesystem(lane).reference(self.share, self.reference, 10, True), "TIMEOUT")
        self.assertEqual(Network(lane)("test", 445, 5), "CONNECTION_TIMEOUT")

    def test_timed_out_worker_holds_its_slot(self):
        child = Mock()
        child.poll.return_value = None
        child.communicate.side_effect = subprocess.TimeoutExpired("probe", 0.1)
        start = Mock(return_value=child)
        lane = CommandLane(start)
        self.assertEqual(lane.run(["probe"], 0.1).outcome, "TIMEOUT")
        child.kill.assert_called_once()
        self.assertEqual(lane.run(["probe"], 0.1).outcome, "BUSY")
        start.assert_called_once()
        child.poll.return_value = 0
        child.communicate.side_effect = None
        child.communicate.return_value = ("OK", "")
        child.returncode = 0
        self.assertEqual(lane.run(["probe"], 1).stdout, "OK")

    def test_docker_inspection_and_missing(self):
        lane = Mock()
        docker = Docker(lane)
        lane.run.return_value = CommandResult("UNAVAILABLE")
        self.assertFalse(docker.available(15))
        lane.run.return_value = CommandResult("COMPLETE", 1, stderr="Error: No such container: synthetic")
        self.assertEqual(docker.inspect(self.app, 15)[0], "CONTAINER_MISSING")
        for running, health, expected in [(True, "healthy", "OK"), (False, "healthy", "CONTAINER_STOPPED"),
                                         (True, "starting", "CONTAINER_STARTING"),
                                         (True, "unhealthy", "CONTAINER_UNHEALTHY")]:
            payload = ({"Running": running, "Health": {"Status": health}}, {"Name": "always"}, [BIND])
            lane.run.return_value = CommandResult("COMPLETE", 0, "\n".join(map(json.dumps, payload)))
            with self.subTest(expected=expected):
                self.assertEqual(docker.inspect(self.app, 15)[0], expected)
        lane.run.return_value = CommandResult("COMPLETE", 0, "malformed")
        self.assertEqual(docker.inspect(self.app, 15)[0], "MONITOR_ERROR")

    def test_bind_mapping_and_effective_filesystem(self):
        target = bind_target(self.app, self.share, self.reference, [BIND])
        self.assertEqual(target, "/library/album/test image.jpg")
        self.assertIsNone(bind_target(self.app, self.share, self.reference, [{**BIND, "RW": True}]))
        self.assertIsNone(bind_target(self.app, self.share, self.reference,
                                     [BIND, {"Destination": "/library/album", "Type": "volume"}]))
        lane = Mock()
        docker = Docker(lane)
        lane.run.return_value = CommandResult("COMPLETE", 0, "4 1 0:12 / /library rw - cifs //lab-nas/photos ro")
        self.assertEqual(docker.reference("server", target, self.share, 15), "READABLE")
        lane.run.return_value = CommandResult("COMPLETE", 0, "4 1 0:12 / /library rw - ext4 /dev/root ro")
        self.assertEqual(docker.reference("server", target, self.share, 15), "WRONG_FILESYSTEM")
        lane.run.return_value = CommandResult("TIMEOUT")
        self.assertEqual(docker.reference("server", target, self.share, 15), "TIMEOUT")
        before = lane.run.call_count
        self.assertEqual(docker.reference("server", target, self.share, 15), "QUARANTINED")
        self.assertEqual(lane.run.call_count, before)
        args = lane.run.call_args.args[0]
        self.assertEqual(args[:5], ["docker", "exec", "server", "sh", "-c"])
        self.assertEqual(args[-1], target)
