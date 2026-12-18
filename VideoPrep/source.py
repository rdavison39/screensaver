"""Bounded, seekable access to the configured Immich origin and our synthetic originals."""
from contextlib import contextmanager
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import re
from threading import Lock, Thread
from time import monotonic
from urllib.parse import urlsplit

BLOCK = 256 * 1024
RANGE = re.compile(r"bytes=(\d{1,19})-(\d{0,19})")
CONTENT_RANGE = re.compile(r"bytes (\d{1,19})-(\d{1,19})/(\d{1,19})")


class MediaError(Exception):
    pass


def origin(value):
    url = urlsplit(value)
    if (url.scheme not in ("http", "https") or not url.hostname or url.username is not None
            or url.password is not None or url.query or url.fragment
            or not re.fullmatch(r"(?:/[a-zA-Z0-9_-]+)*/?", url.path)):
        raise ValueError("INVALID_IMMICH_ORIGIN")
    _ = url.port
    return url


def bounds(header, total):
    if not header:
        return 0, total - 1
    match = RANGE.fullmatch(header)
    if not match:
        raise MediaError("invalid_range")
    start = int(match[1])
    end = min(int(match[2]), total - 1) if match[2] else total - 1
    if start > end:
        raise MediaError("invalid_range")
    return start, end


class ReadBudget:
    def __init__(self, deadline, cancelled, max_bytes, max_requests=320):
        self.deadline = deadline
        self.cancelled = cancelled
        self.remaining = max_bytes
        self.requests = max_requests
        self.transferred = 0
        self.network_ms = 0
        self.relay_error = None
        self.lock = Lock()

    def check(self):
        if self.cancelled.is_set():
            raise MediaError("cancelled")
        if monotonic() >= self.deadline:
            raise MediaError("timeout")

    def reserve(self, size):
        self.check()
        with self.lock:
            if self.remaining < size or self.requests <= 0:
                raise MediaError("input_budget")
            self.remaining -= size
            self.requests -= 1
    def received(self, size, elapsed_ms=0):
        with self.lock:
            self.transferred += size
            self.network_ms += elapsed_ms


class RemoteSource:
    def __init__(self, base, asset, key, budget):
        self.base = base
        self.path = base.path.rstrip("/") + "/api/assets/" + asset + "/original"
        self.key = key
        self.budget = budget
        self.total = None
        self.prefix = self.fetch(0, 4095)

    def fetch(self, start, end):
        self.budget.reserve(end - start + 1)
        connect = http.client.HTTPSConnection if self.base.scheme == "https" else http.client.HTTPConnection
        timeout = max(0.1, min(4.0, self.budget.deadline - monotonic()))
        connection = connect(self.base.hostname, self.base.port, timeout=timeout)
        started = monotonic()
        try:
            connection.request("GET", self.path, headers={
                "x-api-key": self.key, "Range": f"bytes={start}-{end}", "Accept-Encoding": "identity"
            })
            response = connection.getresponse()
            if response.status in (401, 403, 404):
                raise MediaError("asset_unavailable")
            match = CONTENT_RANGE.fullmatch(response.getheader("Content-Range", ""))
            if response.status != 206 or not match or response.getheader("Content-Encoding") not in (None, "identity"):
                raise MediaError("range_unsupported")
            first, last, total = map(int, match.groups())
            if first != start or last != min(end, total - 1) or last < first or self.total not in (None, total):
                raise MediaError("range_invalid")
            length = last - first + 1
            data = bytearray()
            while len(data) < length:
                self.budget.check()
                part = response.read1(min(65536, length - len(data)))
                if not part:
                    raise MediaError("range_truncated")
                data.extend(part)
            self.total = total
            self.budget.received(len(data), round((monotonic() - started) * 1000))
            return bytes(data)
        except (OSError, http.client.HTTPException):
            raise MediaError("upstream_unavailable") from None
        finally:
            connection.close()


class FileSource:
    def __init__(self, path, budget):
        self.path = Path(path)
        self.budget = budget
        self.total = self.path.stat().st_size
        self.prefix = self.fetch(0, min(self.total, 4096) - 1)

    def fetch(self, start, end):
        self.budget.reserve(end - start + 1)
        with self.path.open("rb") as file:
            file.seek(start)
            data = file.read(end - start + 1)
            self.budget.received(len(data))
            return data


def demuxer(data):
    if len(data) >= 12 and data[4:8] in (b"ftyp", b"wide", b"moov", b"free", b"mdat"):
        return "mov"
    if data.startswith(b"RIFF") and data[8:12] == b"AVI ":
        return "avi"
    if data.startswith(b"\x1a\x45\xdf\xa3"):
        return "matroska"
    if data.startswith(bytes.fromhex("3026b2758e66cf11a6d900aa0062ce6c")):
        return "asf"
    if data.startswith(b"\x00\x00\x01\xba"):
        return "mpeg"
    if data.startswith(b"\x00\x00\x01\xb3"):
        return "mpegvideo"
    if data.startswith(b"FLV\x01"):
        return "flv"
    if data.startswith(b"OggS"):
        return "ogg"
    for stride, offset in ((188, 0), (192, 4), (204, 0)):
        if len(data) > offset + stride * 3 and all(data[offset + stride * k] == 0x47 for k in range(4)):
            return "mpegts"
    raise MediaError("unsupported_container")


@contextmanager
def relay(source):
    """Provide FFmpeg with a loopback-only file whose Range reads share one job budget."""
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_GET(self):
            if self.path != "/source":
                self.send_error(404)
                return
            try:
                start, end = bounds(self.headers.get("Range"), source.total)
            except MediaError:
                self.send_error(416)
                return
            try:
                chunk_end = min(end, start + BLOCK - 1)
                data = source.fetch(start, chunk_end)
                self.send_response(206 if self.headers.get("Range") else 200)
                self.send_header("Content-Length", str(end - start + 1))
                self.send_header("Accept-Ranges", "bytes")
                if self.headers.get("Range"):
                    self.send_header("Content-Range", f"bytes {start}-{end}/{source.total}")
                self.end_headers()
                self.wfile.write(data)
                while chunk_end < end:
                    start = chunk_end + 1
                    chunk_end = min(end, start + BLOCK - 1)
                    self.wfile.write(source.fetch(start, chunk_end))
            except MediaError as error:
                source.budget.relay_error = error.args[0]
                self.close_connection = True
            except OSError:
                # FFmpeg often closes a range once it has enough data.
                self.close_connection = True

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    worker = Thread(target=server.serve_forever, kwargs={"poll_interval": 0.05}, daemon=True)
    worker.start()
    try:
        yield f"http://127.0.0.1:{server.server_port}/source"
    finally:
        server.shutdown()
        server.server_close()
