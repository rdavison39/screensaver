"""ScreenSaver preparation API. All media routes require the per-install bearer."""
from dataclasses import dataclass, field
import hmac
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import os
import re
import secrets
import signal
from shutil import disk_usage, rmtree, which
from threading import BoundedSemaphore, Event, Lock, Thread
from time import monotonic
import uuid

from fixtures import read_manifest
from health import host_snapshot, upstream_status
from media import CLIP_LIMIT, POSTER_LIMIT, prepare
from source import FileSource, MediaError, ReadBudget, RemoteSource, bounds, origin

VERSION = "2.10.0-dev1-r6-r7"
TOKEN_PATH = re.compile(r"/v1/jobs/([a-f0-9]{32})(?:/(clip|poster))?")
OWNED_DIR = re.compile(r"[a-f0-9]{32}")
MIN_FREE = 120_000_000
OUTPUT_BUDGET = 100_000_000
MAX_JOBS = min(3, OUTPUT_BUDGET // (CLIP_LIMIT + POSTER_LIMIT))


@dataclass(frozen=True)
class Config:
    data: Path
    immich: object
    token: str
    input_bytes: int = 64 * 1024 * 1024
    timeout: int = 40
    lease: int = 150
    status_file: Path | None = None


@dataclass
class Job:
    reference: str
    owner: bytes
    path: Path
    created: float
    touched: float
    cancel: Event = field(default_factory=Event)
    state: str = "preparing"
    result: dict = field(default_factory=dict)
    readers: int = 0
    claimed: bool = False


class Service:
    def __init__(self, config, prepare_media=prepare):
        self.config = config
        self.spool = config.data / "spool-r5"
        self.spool.mkdir(parents=True, exist_ok=True)
        for path in self.spool.iterdir():
            if path.is_dir() and not path.is_symlink() and OWNED_DIR.fullmatch(path.name):
                rmtree(path)
        self.fixtures = config.data / "fixtures"
        self.cases = read_manifest(self.fixtures)
        self.prepare_media = prepare_media
        self.jobs = {}
        self.guard = Lock()
        self.health_guard = Lock()
        self.stopping = Event()
        self.sweeper = Thread(target=self.sweep, daemon=True)
        self.sweeper.start()

    def owner(self, key):
        return hmac.digest(self.config.token.encode(), key.encode(), "sha256")

    def sweep(self):
        while not self.stopping.wait(1):
            with self.guard:
                self.reap(monotonic())

    def reap(self, now):
        for ref, job in list(self.jobs.items()):
            if job.state != "preparing" and job.readers == 0 and (
                    job.cancel.is_set() or now - job.touched >= self.config.lease):
                try:
                    if job.path.is_dir():
                        rmtree(job.path)
                except OSError:
                    continue
                del self.jobs[ref]

    def add(self, data, key):
        case = self.cases.get(data.get("case", "")) if isinstance(data.get("case"), str) else None
        if "case" in data and case is None:
            raise MediaError("unknown_case")
        if case:
            if "id" in data:
                raise MediaError("invalid_request")
            asset = None
            start, span = case["start_ms"], case["span_ms"]
        else:
            try:
                asset = str(uuid.UUID(data["id"]))
                if asset != data["id"].lower() or not 1 <= len(key) <= 512:
                    raise ValueError()
            except (KeyError, ValueError, TypeError, AttributeError):
                raise MediaError("invalid_asset_or_key") from None
            start, span = data.get("start_ms", 0), data.get("span_ms")
        if type(start) is not int or type(span) is not int or not 0 <= start <= 86_400_000 or not 100 <= span <= 120_000:
            raise MediaError("invalid_segment")
        replay = data.get("replay", False)
        force = data.get("normalize", False)
        if type(replay) is not bool or type(force) is not bool:
            raise MediaError("invalid_request")
        now = monotonic()
        with self.guard:
            self.reap(now)
            ready = sum(job.state == "ready" and not job.claimed for job in self.jobs.values())
            if any(job.state == "preparing" for job in self.jobs.values()) or len(self.jobs) >= MAX_JOBS or ready >= 2:
                raise MediaError("busy")
            if disk_usage(self.spool).free < MIN_FREE:
                raise MediaError("storage_unavailable")
            reference = secrets.token_hex(16)
            job = Job(reference, self.owner(key), self.spool / reference, now, now)
            job.path.mkdir()
            self.jobs[reference] = job
            Thread(target=self.work, args=(job, asset, key, case, start, span, replay, force), daemon=True).start()
        return reference

    def work(self, job, asset, key, case, start, span, replay, force):
        budget = ReadBudget(job.created + self.config.timeout, job.cancel, self.config.input_bytes)
        print(f"job={job.reference[:10]} stage=request start_ms={start} span_ms={span} normalized={force}", flush=True)
        try:
            if case:
                path = (self.fixtures / case["file"]).resolve()
                if path.parent != self.fixtures.resolve() or not path.is_file():
                    raise MediaError("fixture_unavailable")
                source = FileSource(path, budget)
            else:
                source = RemoteSource(self.config.immich, asset, key, budget)
            result = self.prepare_media(source, job.path, start, span, replay, force or case is not None)
            budget.check()
            status = "ready"
        except MediaError as error:
            result = {"reason": error.args[0]}
            status = "failed"
        except Exception:
            result = {"reason": "preparation_failed"}
            status = "failed"
        with self.guard:
            if status == "failed" and job.path.is_dir():
                try:
                    rmtree(job.path)
                except OSError:
                    pass
            job.result = result | {
                "request_start_ms": start,
                "request_span_ms": span,
                "prepare_ms": round((monotonic() - job.created) * 1000),
                "input_bytes": budget.transferred,
                "upstream_ms": budget.network_ms,
            }
            job.state = status
            print(f"job={job.reference[:10]} stage={status} reason={result.get('reason', 'none')} prepare_ms={round((monotonic() - job.created) * 1000)}", flush=True)
            job.touched = monotonic()
            self.reap(job.touched)

    def status(self, key):
        if self.health_guard.acquire(blocking=False):
            try:
                upstream = upstream_status(self.config.immich, key)
            finally:
                self.health_guard.release()
        else:
            upstream = {"state": "unknown", "reason": "check_busy"}
        with self.guard:
            cached = sum(job.state == "ready" for job in self.jobs.values())
        return {"version": VERSION, "observed_at": int(__import__("time").time()),
                "service": {"state": "healthy" if which("ffmpeg") and which("ffprobe") else "degraded",
                            "fixture_count": len(self.cases), "cached_clips": cached,
                            "architecture": __import__("platform").machine()},
                "upstream": upstream, "host": host_snapshot(self.config.status_file)}

    def stop(self):
        self.stopping.set()
        with self.guard:
            for job in self.jobs.values():
                job.cancel.set()
            self.reap(monotonic())


class BoundedServer(ThreadingHTTPServer):
    def __init__(self, address, handler):
        self.limits = BoundedSemaphore(12)
        super().__init__(address, handler)

    def process_request(self, request, client_address):
        if not self.limits.acquire(blocking=False):
            self.shutdown_request(request)
            return
        super().process_request(request, client_address)

    def process_request_thread(self, request, client_address):
        try:
            request.settimeout(6)
            super().process_request_thread(request, client_address)
        finally:
            self.limits.release()

    def handle_error(self, request, client_address):
        # Client disconnects and request data are not logged.
        pass


def make_server(address, app):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def reply(self, status, body):
            raw = json.dumps(body, separators=(",", ":")).encode()
            self.send_response(status)
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

        def authenticated(self):
            provided = self.headers.get("Authorization", "").encode()
            if not hmac.compare_digest(provided, ("Bearer " + app.config.token).encode()):
                self.reply(401, {"reason": "authentication_required"})
                return False
            return True

        def do_GET(self):
            if self.path in ("/healthz", "/readyz"):
                ready = bool(which("ffmpeg") and which("ffprobe") and app.cases)
                self.reply(200 if self.path == "/healthz" or ready else 503, {"version": VERSION, "ready": ready})
                return
            if not self.authenticated():
                return
            if self.path == "/v1/status":
                self.reply(200, app.status(self.headers.get("X-Immich-Key", "")))
                return
            if self.path == "/v1/cases":
                cases = [{"case": name} | {key: item for key, item in case.items() if key not in ("file", "sha256")}
                         for name, case in app.cases.items()]
                self.reply(200, {"cases": cases})
                return
            self.job_request(False)

        def do_POST(self):
            if not self.authenticated():
                return
            if self.path != "/v1/jobs":
                self.reply(404, {"reason": "not_found"})
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if not 1 <= length <= 2048:
                    raise ValueError()
                data = json.loads(self.rfile.read(length))
                if not isinstance(data, dict):
                    raise ValueError()
                ref = app.add(data, self.headers.get("X-Immich-Key", ""))
                self.reply(202, {"job": ref})
            except (ValueError, UnicodeError):
                self.reply(400, {"reason": "invalid_request"})
            except MediaError as error:
                status = 429 if error.args[0] == "busy" else 503 if error.args[0] == "storage_unavailable" else 400
                self.reply(status, {"reason": error.args[0]})

        def do_DELETE(self):
            if self.authenticated():
                self.job_request(True)

        def job_request(self, cancel):
            route = TOKEN_PATH.fullmatch(self.path)
            if route is None:
                self.reply(404, {"reason": "not_found"})
                return
            ref, media = route.groups()
            response = None
            file_to_send = None
            with app.guard:
                job = app.jobs.get(ref)
                owner = app.owner(self.headers.get("X-Immich-Key", ""))
                if job is None or not hmac.compare_digest(job.owner, owner) or job.cancel.is_set():
                    response = 404, {"reason": "job_unavailable"}
                elif cancel:
                    job.cancel.set()
                    app.reap(monotonic())
                    response = 200, {"state": "released"}
                else:
                    job.touched = monotonic()
                    if not media:
                        response = 200, {"state": job.state} | job.result
                    elif job.state == "ready" and ((media == "clip" and job.result["mode"] == "normalized")
                                                      or (media == "poster" and job.result["poster"])):
                        file_to_send = job.path / ("clip.mp4" if media == "clip" else "poster.jpg")
                        job.readers += 1
                        job.claimed = True
                    else:
                        response = 404, {"reason": "media_unavailable"}
            if response:
                self.reply(*response)
            if file_to_send:
                try:
                    self.media(file_to_send, "video/mp4" if media == "clip" else "image/jpeg")
                finally:
                    with app.guard:
                        job.readers -= 1
                        app.reap(monotonic())

        def media(self, path, kind):
            with path.open("rb") as file:
                size = path.stat().st_size
                value = self.headers.get("Range")
                try:
                    start, end = bounds(value, size)
                except MediaError:
                    self.send_response(416)
                    self.send_header("Content-Range", f"bytes */{size}")
                    self.send_header("Content-Length", "0")
                    self.end_headers()
                    return
                self.send_response(206 if value else 200)
                self.send_header("Content-Type", kind)
                self.send_header("Cache-Control", "no-store")
                self.send_header("Accept-Ranges", "bytes")
                length = end - start + 1
                self.send_header("Content-Length", str(length))
                if value:
                    self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
                self.end_headers()
                file.seek(start)
                deadline = monotonic() + 30
                while length and monotonic() < deadline:
                    block = file.read(min(65536, length))
                    if not block:
                        break
                    self.wfile.write(block)
                    length -= len(block)

    return BoundedServer(address, Handler)


def main():
    try:
        token = Path(os.environ["SSVP_TOKEN_FILE"]).read_text(encoding="utf-8").strip()
        if not re.fullmatch(r"[\x21-\x7e]{24,256}", token):
            raise ValueError()
        snapshot = os.environ.get("SSVP_STATUS_FILE")
        settings = Config(Path(os.environ.get("SSVP_DATA", "/data")), origin(os.environ["SSVP_IMMICH_ORIGIN"]), token,
                          status_file=Path(snapshot) if snapshot else None)
        app = Service(settings)
        with make_server((os.environ.get("SSVP_BIND", "127.0.0.1"), int(os.environ.get("SSVP_PORT", "8787"))), app) as server:
            print(f"ScreenSaver video preparation {VERSION} ready", flush=True)
            signal.signal(signal.SIGTERM, lambda *_: Thread(target=server.shutdown, daemon=True).start())
            try:
                server.serve_forever()
            finally:
                app.stop()
    except (ValueError, OSError, KeyError):
        raise SystemExit("Video preparation startup failed. Check origin, secret file and app data.") from None


if __name__ == "__main__":
    main()
