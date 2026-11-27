import hashlib
import io
import json
from pathlib import Path

from nas_watchdog.config import load_config
from nas_watchdog.logging_config import make_logger
from nas_watchdog.monitor import Monitor
from nas_watchdog.status import StatusStore

FILE = b"local synthetic test photo"
SHARE = "//lab-nas/photos"
MOUNT = ("/mnt/photos", "cifs", SHARE)
BIND = {"Type": "bind", "Source": "/mnt/photos", "Destination": "/library",
        "RW": False, "Propagation": "rprivate"}


def fixture(directory, **changes):
    path = Path(directory) / "config.json"
    data = {"status_path": "status.json", "monitoring_only": True,
            "devices": [{"id": "nas", "host": "lab-nas", "shares": [{
                "id": "photos", "mount": "/mnt/photos", "source": SHARE,
                "references": [{"id": "known-photo", "path": "album/test image.jpg",
                                "sha256": hashlib.sha256(FILE).hexdigest()}]}]}],
            "applications": [{"id": "immich", "container": "immich_server", "shares": ["photos"],
                              "restart_policy": "always"}], **changes}
    path.write_text(json.dumps(data), encoding="utf-8")
    return path


class FakeFilesystem:
    entries = [MOUNT]
    result = "VERIFIED"

    def mounts(self):
        return self.entries

    def reference(self, share, ref, timeout, full):
        return self.result if full or self.result != "VERIFIED" else "READABLE"


class FakeDocker:
    online = True
    state = "OK"
    health = "healthy"
    container_result = "READABLE"

    def available(self, timeout):
        return self.online

    def inspect(self, app, timeout):
        return self.state, (self.health, "always", [BIND])

    def reference(self, container, target, share, timeout):
        return self.container_result

    def quarantine(self):
        return {"pending": 0, "uncertain_or_stalled": 0}


def monitor_fixture(directory, **options):
    path = fixture(directory, **options.pop("config", {}))
    config = load_config(path)
    filesystem = options.pop("filesystem", FakeFilesystem())
    docker = options.pop("docker", FakeDocker())
    stream = io.StringIO()
    monitor = Monitor(config, options.pop("network", lambda *_: "CONNECTED"), filesystem, docker,
                      StatusStore(config.status_path, path, [MOUNT[0]]), make_logger("DEBUG", stream), **options)
    return monitor, filesystem, docker, stream
