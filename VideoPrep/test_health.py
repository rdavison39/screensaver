import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from subprocess import CompletedProcess

from health import host_snapshot
from collector.collector import media_state, mount_state, unit_state


class HealthTests(unittest.TestCase):
    def test_snapshots_are_allowlisted_and_stale_results_are_distinct(self):
        with tempfile.TemporaryDirectory() as temporary:
            path=Path(temporary)/"result.json"
            path.write_text(json.dumps({
                "observed_at":100,"secret":"secret-must-not-escape",
                "resources":{"cpu_pct":22,"invalid_temperature":70,"temperature_c":-300},
                "components":{"host":{"state":"healthy","reason":"measured"},
                              "storage_mount":{"state":"offline","reason":"mount_missing","source":"sensitive"},
                              "odd":{"state":"healthy"}}}),encoding="utf-8")
            value=host_snapshot(path,now=110)
            self.assertEqual("healthy",value["state"])
            self.assertEqual({"cpu_pct":22},value["resources"])
            text=json.dumps(value)
            self.assertNotIn("secret",text)
            self.assertNotIn("sensitive",text)
            self.assertNotIn('"odd"',text)
            self.assertEqual("stale",host_snapshot(path,now=300)["state"])
            path.write_bytes(b"x"*8193)
            self.assertEqual("unknown",host_snapshot(path,now=300)["state"])

    def test_mount_identity_and_readability_are_independent(self):
        sample=["26 21 0:24 / /fixture\\040storage ro - cifs //fixture/synthetic ro"]
        self.assertEqual("healthy",mount_state(sample,"/fixture storage","//fixture/synthetic")["state"])
        self.assertEqual("identity_mismatch",mount_state(sample,"/fixture storage","//fixture/other")["reason"])
        self.assertEqual("offline",mount_state(sample,"/missing","//fixture/synthetic")["state"])
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp)/"sample").write_bytes(b"sample")
            self.assertEqual("healthy",media_state(tmp,"sample",True)["state"])
            self.assertEqual("unknown",media_state(tmp,"../sample",True)["state"])
            self.assertEqual("unknown",media_state(tmp,"sample",False)["state"])
            self.assertEqual("degraded",media_state(tmp,"unavailable",True)["state"])
            self.assertEqual("not_monitored",media_state(tmp,None,True)["state"])
            with patch.object(Path,"open",side_effect=PermissionError):
                self.assertEqual("unreadable",media_state(tmp,"sample",True)["reason"])

    def test_effective_mount_beats_automount_and_hidden_old_source(self):
        mount="/fixture storage"
        source="//fixture/synthetic"
        auto="25 21 0:21 / /fixture\\040storage rw - autofs systemd-1 rw"
        old=f"26 25 0:24 / /fixture\\040storage ro - cifs {source} ro"
        wrong="32 26 0:25 / /fixture\\040storage ro - cifs //fixture/other ro"
        ext=f"32 26 0:25 / /fixture\\040storage ro - ext4 {source} ro"
        for lines in ((auto,old),(old,auto)):
            self.assertEqual("healthy",mount_state(lines,mount,source)["state"])
        self.assertEqual("automount_idle",mount_state((auto,old),mount,source,25)["reason"])
        self.assertEqual("mount_ambiguous",mount_state((auto,old,wrong),mount,source)["reason"])
        self.assertEqual("identity_mismatch",mount_state((wrong,old,auto),mount,source,32)["reason"])
        self.assertEqual("identity_mismatch",mount_state((old,ext),mount,source,32)["reason"])
        self.assertEqual("healthy",mount_state((wrong,old,auto),mount,source,26)["state"])
        self.assertEqual("offline",mount_state((auto,),mount,source)["state"])
        self.assertEqual("unknown",mount_state([],mount,source)["state"])
        self.assertEqual("unknown",mount_state(None,mount,source)["state"])

    def test_missing_unit_and_failed_probe_are_distinct(self):
        with patch("collector.collector.subprocess.run",return_value=CompletedProcess(
                [], 0, stdout="LoadState=not-found\nActiveState=inactive\n")):
            self.assertEqual("not_monitored",unit_state("nginx.service")["state"])
        with patch("collector.collector.subprocess.run",side_effect=OSError):
            self.assertEqual("unknown",unit_state("nginx.service")["state"])

    def test_snapshot_exposes_only_bounded_authorized_inventory(self):
        with tempfile.TemporaryDirectory() as temporary:
            path=Path(temporary)/"snapshot.json"
            path.write_text(json.dumps({"observed_at":100,"collector_version":"2.10.0-dev1-r6-r2",
                "components":{"storage_mount":{"state":"healthy","mount_type":"cifs"},"docker":{"state":[]}},
                "inventory":{"host":{"model":"Example Pi","configured_lan":"192.0.2.20","secret":"must-not-escape"},
                             "storage":{"mount_location":"/example/library","observed_share":"//example/photos",
                                        "library_location":"/../prohibited","url":"https://user:secret@example"}}}),encoding="utf-8")
            reading=host_snapshot(path,now=108)
            self.assertEqual({"host":{"model":"Example Pi","configured_lan":"192.0.2.20"},
                              "storage":{"mount_location":"/example/library","observed_share":"//example/photos"}},reading["inventory"])
            self.assertEqual("not_monitored",reading["components"]["immich_redis"]["state"])
            self.assertEqual("unknown",reading["components"]["docker"]["state"])
            self.assertEqual("cifs",reading["components"]["storage_mount"]["mount_type"])
            self.assertNotIn("secret",json.dumps(reading))
