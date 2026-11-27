"""Bounded local Docker Engine transport and persistent reference probe tracking."""
import http.client
import json
import re
import socket
import sys
import time
from urllib.parse import quote

from .docker import Docker
from .process import CommandLane


class EngineError(Exception):
    def __init__(self, code=None):
        super().__init__("Docker Engine request failed")
        self.code = code


class UnixConnection(http.client.HTTPConnection):
    def __init__(self, path, timeout):
        super().__init__("localhost", timeout=timeout)
        self.path = path

    def connect(self):
        self.sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        self.sock.settimeout(self.timeout)
        self.sock.connect(self.path)


def _worker(path, timeout, method, endpoint, body):
    conn = UnixConnection(path, float(timeout))
    try:
        conn.request(method, endpoint, body=None if body == "-" else body,
                     headers={"Content-Type": "application/json"})
        response = conn.getresponse()
        raw = response.read(8 * 1024 * 1024 + 1)
        if len(raw) > 8 * 1024 * 1024:
            raise ValueError
        value = json.loads(raw) if raw and response.status < 300 else None
        print(json.dumps([response.status, value]))
    finally:
        conn.close()


class Engine:
    def __init__(self, path="/var/run/docker.sock", lane=None):
        self.path, self.lane = path, lane or CommandLane()
        self.api = None
        self.identity = None

    def request(self, method, path, timeout, body=None, *, versioned=True):
        if versioned and self.api is None:
            raise EngineError()
        endpoint = (f"/v{self.api}" if versioned else "") + path
        result = self.lane.run([sys.executable, "-m", "nas_watchdog.engine", self.path, str(timeout), method,
                                endpoint, "-" if body is None else json.dumps(body)], timeout)
        if result.outcome != "COMPLETE" or result.code != 0:
            raise EngineError()
        try:
            code, value = json.loads(result.stdout)
        except (ValueError, TypeError):
            raise EngineError() from None
        if type(code) is not int:
            raise EngineError()
        if not 200 <= code < 300:
            raise EngineError(code)
        return value

    def connect(self, timeout):
        version = self.request("GET", "/version", timeout, versioned=False)
        try:
            api = version["ApiVersion"]
            if not re.fullmatch(r"1\.\d+", api) or int(api.split(".")[1]) < 24:
                raise ValueError
        except (KeyError, TypeError, ValueError):
            raise EngineError() from None
        self.api = api
        info = self.request("GET", "/info", timeout)
        self.identity = info.get("ID") if isinstance(info, dict) else None
        if not isinstance(self.identity, str) or not self.identity:
            raise EngineError()


def segment(value):
    return quote(value, safe="")


def mountinfo_field(value):
    return "".join({" ": r"\040", "\t": r"\011", "\n": r"\012", "\\": r"\134"}.get(c, c) for c in value)


# Match escaped mountinfo paths before touching the reference. Environment values
# avoid awk interpreting the mountinfo escapes in command-line assignments.
PROBE = """P="$2" F="$3" S="$4" awk '
BEGIN { p=ENVIRON["P"]; fs=ENVIRON["F"]; src=ENVIRON["S"]; best=-1 }
$5 == "/" || $5 == p || index(p, $5 "/") == 1 {
    d=length($5)
    if (d >= best) {
        for (i=7; i<=NF && $i!="-"; i++);
        if (d>best) { best=d; matches=0; valid=0 }
        matches++
        if ($(i+1)==fs && $(i+2)==src) valid++
    }
}
END { exit !(matches==1 && valid==1) }
' /proc/self/mountinfo || exit 41
test -f "$1" && dd if="$1" of=/dev/null bs=4096 count=1 2>/dev/null"""


class EngineDocker(Docker):
    def __init__(self, engine, journal, clock=time.time):
        super().__init__(engine.lane)
        self.engine, self.journal, self.clock = engine, journal, clock
        self.observed = {}
        self.results = {}
        self.exec_counts = dict(created=0, inspected=0, verified=0)

    def available(self, timeout):
        self.observed.clear()
        self.results = {}
        try:
            self.engine.connect(timeout)
            self._reconcile_removals(timeout)
            return True
        except EngineError:
            return False

    def _reconcile_removals(self, timeout):
        for container_id, record in self.journal.entries("exec:").items():
            if record["daemon"] != self.engine.identity:
                continue
            try:
                self.container(container_id, timeout)
            except EngineError as error:
                if error.code == 404:
                    self.journal.delete("exec:" + container_id)
                else:
                    raise

    def container(self, identifier, timeout):
        value = self.engine.request("GET", f"/containers/{segment(identifier)}/json", timeout)
        if (not isinstance(value, dict) or not isinstance(value.get("Id"), str)
                or not re.fullmatch(r"[a-f0-9]{64}", value["Id"])):
            raise EngineError()
        return value

    def inspect(self, app, timeout):
        try:
            value = self.container(app.container, timeout)
            self.observed[app.container] = value
            return self.parse_inspection(value["State"], value["HostConfig"]["RestartPolicy"], value["Mounts"])
        except EngineError as error:
            return ("CONTAINER_MISSING" if error.code == 404 else "DOCKER_UNAVAILABLE"), None
        except (KeyError, TypeError):
            return "MONITOR_ERROR", None

    def reference(self, container, target, share, timeout):
        value = self.observed.get(container)
        if not value:
            return "PROBE_ERROR"
        cid = value["Id"]
        generation = value["State"].get("StartedAt")
        cached = self.results.pop((cid, target), None)
        if cached is not None:
            return cached
        key = "exec:" + cid
        record = self.journal.get(key)
        request = self.engine.request
        now = self.clock()
        if record:
            if record["daemon"] != self.engine.identity:
                return "QUARANTINED"
            if now < record["next"]:
                return "QUARANTINED" if now >= record["deadline"] else "PROBE_PENDING"
            try:
                result = request("GET", f"/exec/{segment(record['id'])}/json", timeout)
                if not isinstance(result, dict) or result.get("ContainerID") != cid or type(result.get("Running")) is not bool:
                    raise EngineError()
                self.exec_counts["inspected"] += 1
                if result["Running"]:
                    record["observed_running"] = True
                elif type(result.get("ExitCode")) is int:
                    code = result["ExitCode"]
                    self.journal.delete(key)
                    if record.get("generation") == generation and not record["delay"]:
                        outcome = "READABLE" if code == 0 else (
                            "WRONG_FILESYSTEM" if code == 41 else "UNREADABLE")
                        if record["source"] == share.source and record["fs"] == share.filesystem:
                            if record["target"] == target:
                                if outcome == "READABLE":
                                    self.exec_counts["verified"] += 1
                                return outcome
                            self.results[cid, record["target"]] = outcome
                    return "PROBE_PENDING"
            except EngineError as error:
                if error.code == 404:
                    # The exact ID is gone on the same daemon. Require a fresh read.
                    self.journal.delete(key)
                    return "PROBE_PENDING"
            if now >= record["deadline"] or not record["started"]:
                record["delay"] = min(300, max(15, record["delay"] * 2))
                record["next"] = now + record["delay"]
                self.journal.put(key, record)
                return "QUARANTINED"
            self.journal.put(key, record)
            return "PROBE_PENDING"

        try:
            created = request("POST", f"/containers/{cid}/exec", timeout, {
                "AttachStdout": False, "AttachStderr": False, "Tty": False,
                "Cmd": ["sh", "-c", PROBE, "nas-watchdog", target, mountinfo_field(target),
                        share.filesystem, mountinfo_field(share.source)],
            })
            eid = created["Id"]
            if not re.fullmatch(r"[a-f0-9]{64}", eid):
                raise EngineError()
            self.exec_counts["created"] += 1
        except (EngineError, KeyError, TypeError):
            return "PROBE_ERROR"
        record = dict(id=eid, daemon=self.engine.identity, target=target, source=share.source, fs=share.filesystem,
                      generation=generation,
                      deadline=now + timeout, next=now, delay=0, started=False, observed_running=False)
        self.journal.put(key, record)
        try:
            request("POST", f"/exec/{eid}/start", timeout, {"Detach": True, "Tty": False})
        except EngineError:
            record["next"] = now + 15
            record["delay"] = 15
            self.journal.put(key, record)
            return "QUARANTINED"
        record["started"] = True
        self.journal.put(key, record)
        return self.reference(container, target, share, timeout)

    def quarantine(self):
        now = self.clock()
        records = self.journal.entries("exec:")
        return {**self.exec_counts, "pending": sum(value["started"] and now < value["deadline"] for value in records.values()),
                "uncertain_or_stalled": sum(not value["started"] or now >= value["deadline"]
                                           for value in records.values())}


if __name__ == "__main__":
    try:
        _worker(*sys.argv[1:])
    except (OSError, ValueError, http.client.HTTPException):
        raise SystemExit(1)
