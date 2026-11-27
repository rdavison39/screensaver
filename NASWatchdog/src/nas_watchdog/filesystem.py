import hashlib
import os
from pathlib import Path
import re
import stat
import sys

from .process import CommandLane


def mount_entries(text):
    entries = []
    for line in text.splitlines():
        left, separator, right = line.partition(" - ")
        before, after = left.split(), right.split()
        if not separator or len(before) < 6 or len(after) < 3:
            raise ValueError("invalid mountinfo record")
        def decode(value):
            return re.sub(r"\\([0-7]{3})", lambda m: chr(int(m[1], 8)), value)
        entries.append((decode(before[4]), after[0], decode(after[1])))
    return entries


def check_mount(share, entries):
    matches = [(kind, source) for target, kind, source in entries if target == share.mount]
    if not matches:
        return "MISSING"
    if all(kind == "autofs" for kind, _ in matches):
        return "INACTIVE_AUTOMOUNT"
    active = [(kind, source) for kind, source in matches if kind != "autofs"]
    if len(active) != 1:
        return "AMBIGUOUS_MOUNT"
    kind, source = active[0]
    return "MOUNTED" if (kind, source) == (share.filesystem, share.source) else "WRONG_MOUNT"


def read_reference(path, checksum=None):
    try:
        fd = os.open(path, os.O_RDONLY | getattr(os, "O_NONBLOCK", 0) |
                     getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_BINARY", 0))
        with os.fdopen(fd, "rb", buffering=0) as stream:
            if not stat.S_ISREG(os.fstat(stream.fileno()).st_mode):
                return "UNREADABLE"
            if not checksum:
                stream.read(4096)
                return "READABLE"
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
            return "VERIFIED" if digest == checksum else "CHECKSUM_MISMATCH"
    except FileNotFoundError:
        return "MISSING"
    except OSError:
        return "UNREADABLE"


class Filesystem:
    def __init__(self, lane=None, mountinfo=None):
        self.lane = lane or CommandLane()
        self.mountinfo = mountinfo or (lambda: Path("/proc/self/mountinfo").read_text(encoding="utf-8"))

    def mounts(self):
        return mount_entries(self.mountinfo())

    def reference(self, share, ref, timeout, full):
        path = str(Path(share.mount) / ref.path)
        payload = [path]
        if full and ref.sha256:
            payload.append(ref.sha256)
        result = self.lane.run([sys.executable, "-m", "nas_watchdog.filesystem", *payload], timeout)
        if result.outcome != "COMPLETE":
            return result.outcome
        value = result.stdout.strip()
        if result.code == 0 and value in ("READABLE", "VERIFIED", "MISSING", "UNREADABLE", "CHECKSUM_MISMATCH"):
            return value
        return "PROBE_ERROR"


if __name__ == "__main__":
    print(read_reference(*sys.argv[1:]))
