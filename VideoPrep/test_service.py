import contextlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from threading import Event, Thread
from time import monotonic, sleep
import unittest
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from fixtures import generate
from media import prepare, probe, process
from server import Config, Service, make_server
from source import FileSource, MediaError, ReadBudget, RemoteSource, bounds, origin, demuxer

ASSET = "11111111-1111-4111-8111-111111111111"
TOKEN = "synthetic-local-test-service-token"
UPSTREAM = "synthetic-fixture-test-only"


@contextlib.contextmanager
def running(server):
    worker = Thread(target=server.serve_forever, kwargs={"poll_interval": .02}, daemon=True)
    worker.start()
    try:
        yield f"http://127.0.0.1:{server.server_port}"
    finally:
        server.shutdown()
        server.server_close()


def request(base, path, *, body=None, method="GET", auth=True, owner=UPSTREAM, more=None):
    headers = {"X-Immich-Key": owner}
    if auth:
        headers["Authorization"] = "Bearer " + TOKEN
    headers.update(more or {})
    data = json.dumps(body).encode() if body is not None else None
    return urlopen(Request(base + path, data=data, headers=headers, method=method), timeout=6)


def result(base, path, **kwargs):
    with request(base, path, **kwargs) as response:
        return json.load(response)


def wait_for_job(base, ref, owner=UPSTREAM):
    deadline = monotonic() + 25
    while monotonic() < deadline:
        state = result(base, f"/v1/jobs/{ref}", owner=owner)
        if state["state"] != "preparing":
            return state
        sleep(.05)
    raise AssertionError("test job timed out")


def mock_source(file, logs, redirect=None):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_GET(self):
            if self.path != f"/api/assets/{ASSET}/original" or self.headers.get("x-api-key") != UPSTREAM:
                self.send_error(403)
                return
            logs.append(self.headers.get("Range"))
            if redirect:
                self.send_response(302)
                self.send_header("Location", redirect)
                self.end_headers()
                return
            raw = file.read_bytes()
            start, end = bounds(self.headers["Range"], len(raw))
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{end}/{len(raw)}")
            self.send_header("Content-Length", str(end - start + 1))
            self.end_headers()
            with contextlib.suppress(OSError):
                self.wfile.write(raw[start:end+1])

    return ThreadingHTTPServer(("127.0.0.1", 0), Handler)


class ServiceTests(unittest.TestCase):
    def test_legacy_container_headers_and_bounded_conversion(self):
        cases = (("asf", "wmv2", "asf"), ("mpeg", "mpeg2video", "mpeg"))
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for name, codec, container in cases:
                with self.subTest(container=name):
                    original = root / (name + ".original")
                    subprocess.run(["ffmpeg", "-v", "error", "-nostdin", "-f", "lavfi", "-i",
                        "testsrc2=size=320x180:rate=30", "-t", "3", "-an", "-c:v", codec,
                        "-threads", "1", "-f", container, str(original)], check=True)
                    budget = ReadBudget(monotonic() + 25, Event(), 32 * 1024 * 1024)
                    source = FileSource(original, budget)
                    self.assertEqual(name, demuxer(source.prefix))
                    job = root / (name + "-job")
                    job.mkdir()
                    result = prepare(source, job, 0, 2000, False, False)
                    self.assertEqual("normalized", result["mode"])
                    self.assertLessEqual(abs(2000 - result["span_ms"]), 100)
                    self.assertTrue((job / "clip.mp4").is_file())
            self.assertEqual("flv",demuxer(b"FLV\x01"))
            self.assertEqual("ogg",demuxer(b"OggS"))
            self.assertEqual("mpegvideo",demuxer(b"\x00\x00\x01\xb3"))

    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        cls.root = Path(cls.temp.name)
        installed = os.environ.get("SSVP_TEST_FIXTURES")
        cls.fixtures = Path(installed) if installed else cls.root / "fixture-data"
        cls.cases = generate(cls.fixtures)

    @classmethod
    def tearDownClass(cls):
        cls.temp.cleanup()

    @contextlib.contextmanager
    def service(self, upstream, prepare_media=prepare, lease=150):
        with tempfile.TemporaryDirectory(dir=self.root) as folder:
            data = Path(folder)
            shutil.copytree(self.fixtures, data / "fixtures")
            # Only service-owned stale directories are removed on startup.
            stale = data / "spool-r5" / ("a" * 32)
            stale.mkdir(parents=True)
            (stale / "clip.mp4").write_bytes(b"stale")
            also = stale.parent / "keep"
            also.mkdir()
            app = Service(Config(data, origin(upstream), TOKEN, timeout=18, lease=lease), prepare_media)
            self.assertFalse(stale.exists())
            self.assertTrue(also.exists())
            try:
                with running(make_server(("127.0.0.1", 0), app)) as base:
                    yield base, app
            finally:
                app.stop()

    def test_status_requires_service_auth_and_unknown_storage_is_independent(self):
        with running(mock_source(self.fixtures / "landscape.mp4", [])) as upstream, self.service(upstream) as (base, _):
            with self.assertRaises(HTTPError) as error:
                result(base, "/v1/status", auth=False)
            self.assertEqual(401, error.exception.code)
            status = result(base, "/v1/status", owner="")
            self.assertEqual("healthy", status["service"]["state"])
            self.assertEqual("unknown", status["upstream"]["state"])
            self.assertEqual("unknown", status["host"]["state"])
            self.assertNotIn("original", json.dumps(status))

    def test_origin_and_range_validation(self):
        for value in ("file:///tmp/foo", "http://u:p@localhost", "https://localhost?token=x", "http://localhost/#fragment"):
            with self.assertRaises(ValueError):
                origin(value)
        self.assertEqual((12, 19), bounds("bytes=12-", 20))
        for value in ("bytes=-4", "bytes=3-4,7-", "bytes=20-"):
            with self.assertRaises(MediaError):
                bounds(value, 20)

    def test_redirect_rejected_and_key_never_forwarded(self):
        for target in ("/alternate", "http://127.0.0.1:1/private"):
            logs = []
            with running(mock_source(self.fixtures / "landscape.mp4", logs, target)) as base:
                with self.assertRaisesRegex(MediaError, "range_unsupported"):
                    RemoteSource(origin(base), ASSET, UPSTREAM, ReadBudget(monotonic() + 3, Event(), 10000))
            self.assertEqual(["bytes=0-4095"], logs)

    def test_auth_owner_permission_full_download_and_range(self):
        logs = []
        with running(mock_source(self.fixtures / "landscape.mp4", logs)) as upstream, self.service(upstream) as (base, app):
            self.assertTrue(result(base, "/readyz", auth=False)["ready"])
            with self.assertRaises(HTTPError) as error:
                result(base, "/v1/cases", auth=False)
            self.assertEqual(401, error.exception.code)
            with self.assertRaises(HTTPError) as error:
                result(base, "/v1/jobs", body={"id": "../../private", "span_ms": 7000}, method="POST")
            self.assertEqual(400, error.exception.code)
            bad = result(base, "/v1/jobs", body={"id": ASSET, "span_ms": 7000}, method="POST", owner="wrong")["job"]
            self.assertEqual("asset_unavailable", wait_for_job(base, bad, owner="wrong")["reason"])
            result(base, f"/v1/jobs/{bad}", method="DELETE", owner="wrong")
            direct = result(base, "/v1/jobs", body={"id": ASSET, "span_ms": 7000}, method="POST")["job"]
            self.assertEqual("direct", wait_for_job(base, direct)["mode"])
            result(base, f"/v1/jobs/{direct}", method="DELETE")
            ref = result(base, "/v1/jobs", body={"id": ASSET, "span_ms": 7000, "normalize": True}, method="POST")["job"]
            state = wait_for_job(base, ref)
            self.assertEqual("normalized", state["mode"])
            with self.assertRaises(HTTPError) as error:
                request(base, f"/v1/jobs/{ref}/clip", owner="other")
            self.assertEqual(404, error.exception.code)
            with request(base, f"/v1/jobs/{ref}/clip") as complete:
                whole = complete.read()
            self.assertGreater(len(whole), 1000)
            with request(base, f"/v1/jobs/{ref}/clip", more={"Range": "bytes=13-26"}) as byte_range:
                self.assertEqual(206, byte_range.status)
                self.assertEqual(whole[13:27], byte_range.read())
            self.assertTrue(all(value.startswith("bytes=") for value in logs))
            result(base, f"/v1/jobs/{ref}", method="DELETE")
            self.assertFalse((app.spool / ref).exists())

    def test_mts_near_end_uses_authenticated_ranges_and_the_expected_frame(self):
        calls = []
        with running(mock_source(self.fixtures / "interlaced.mts", calls)) as upstream, self.service(upstream) as (base, _):
            ref = result(base, "/v1/jobs", body={"id": ASSET, "start_ms": 25000, "span_ms": 7000}, method="POST")["job"]
            status = wait_for_job(base, ref)
            self.assertEqual("normalized", status["mode"])
            self.assertEqual(25000, status["start_ms"])
            self.assertLessEqual(abs(7000 - status["span_ms"]), 100)
            with request(base, f"/v1/jobs/{ref}/clip") as clip:
                pixels = subprocess.check_output(
                    ["ffmpeg", "-v", "error", "-i", "pipe:0", "-frames:v", "1",
                     "-vf", "crop=2:2:(iw-2)/2:(ih-2)/2", "-pix_fmt", "rgb24", "-f", "rawvideo", "pipe:1"],
                    input=clip.read())
            self.assertTrue(pixels[2] > 160 and pixels[0] < 80 and pixels[1] < 80)
            self.assertTrue(any(not value.startswith("bytes=0-") for value in calls))
            result(base, f"/v1/jobs/{ref}", method="DELETE")

    def test_time_marked_windows_and_replay_keep_distinct_measured_source_ranges(self):
        source = self.fixtures / "interlaced.mts"
        with running(mock_source(source, [])) as upstream, self.service(upstream) as (base, _):
            windows, jobs = {}, set()
            for start,color,replay in ((0,0,False),(12000,1,False),(25000,2,False),(12000,1,True)):
                ref = result(base,"/v1/jobs",body={"id":ASSET,"start_ms":start,"span_ms":7000,
                    "normalize":True,"replay":replay},method="POST")["job"]
                self.assertNotIn(ref,jobs)
                jobs.add(ref)
                state = wait_for_job(base,ref)
                self.assertEqual("ready",state["state"])
                self.assertEqual((start,7000),(state["request_start_ms"],state["request_span_ms"]))
                first,last = state["source_observed_start_ms"],state["source_observed_end_ms"]
                self.assertLessEqual(start,first)
                self.assertLessEqual(first,start+125)
                self.assertGreater(last,start+6800)
                self.assertLessEqual(last,start+7000)
                with request(base,f"/v1/jobs/{ref}/clip") as clip:
                    pixel = subprocess.check_output(["ffmpeg","-v","error","-i","pipe:0","-frames:v","1",
                        "-vf","crop=2:2:(iw-2)/2:(ih-2)/2","-pix_fmt","rgb24","-f","rawvideo","pipe:1"],input=clip.read())
                self.assertEqual(tuple(1 if i==color else 0 for i in range(3)),tuple(int(v>120) for v in pixel[:3]))
                if replay:
                    self.assertEqual(windows[start],(first,last,pixel[:3]))
                else:
                    windows[start]=(first,last,pixel[:3])
                self.assertEqual("released",result(base,f"/v1/jobs/{ref}",method="DELETE")["state"])

    def test_concurrency_cancel_recovery_and_ttl(self):
        entered = Event()

        def delayed(source, job, start, span, replay, force):
            entered.set()
            if start:
                while True:
                    source.budget.check()
                    sleep(.025)
            (job / "clip.mp4").write_bytes(b"test-only")
            return {"mode": "normalized", "start_ms": 0, "span_ms": span, "poster": False}

        with running(mock_source(self.fixtures / "landscape.mp4", [])) as upstream, self.service(upstream, delayed, lease=1) as (base, app):
            ref = result(base, "/v1/jobs", body={"id": ASSET, "start_ms": 1000, "span_ms": 5000}, method="POST")["job"]
            self.assertTrue(entered.wait(2))
            with self.assertRaises(HTTPError) as error:
                result(base, "/v1/jobs", body={"case": "V01"}, method="POST")
            self.assertEqual(429, error.exception.code)
            result(base, f"/v1/jobs/{ref}", method="DELETE")
            deadline = monotonic() + 2
            while (app.spool / ref).exists() and monotonic() < deadline:
                sleep(.05)
            self.assertFalse((app.spool / ref).exists())
            refs = [result(base, "/v1/jobs", body={"case":"V01"}, method="POST")["job"]]
            self.assertEqual("ready", wait_for_job(base, refs[0])["state"])
            second = result(base, "/v1/jobs", body={"case":"V01"}, method="POST")["job"]
            wait_for_job(base, second)
            refs.append(second)
            with self.assertRaises(HTTPError) as error:
                result(base, "/v1/jobs", body={"case":"V01"}, method="POST")
            self.assertEqual(429, error.exception.code)
            with request(base, f"/v1/jobs/{refs[0]}/clip") as claimed:
                self.assertEqual(b"test-only", claimed.read())
            third = result(base, "/v1/jobs", body={"case":"V01"}, method="POST")["job"]
            wait_for_job(base, third)
            refs.append(third)
            with self.assertRaises(HTTPError) as error:
                result(base, "/v1/jobs", body={"case":"V01"}, method="POST")
            self.assertEqual(429, error.exception.code)
            sleep(2.1)
            self.assertTrue(all(not (app.spool / item).exists() for item in refs))

    def test_process_timeout_and_input_budget(self):
        import sys
        with self.assertRaisesRegex(MediaError, "timeout"):
            process([sys.executable, "-c", "import time; time.sleep(20)"], ReadBudget(monotonic() + .15, Event(), 1000))
        with self.assertRaisesRegex(MediaError, "input_budget"):
            FileSource(self.fixtures / "landscape.mp4", ReadBudget(monotonic() + 2, Event(), 2))

    def test_all_synthetic_cases_normalize_actual_pixels_and_time(self):
        for name, case in self.cases.items():
            with self.subTest(case=name), tempfile.TemporaryDirectory(dir=self.root) as path:
                budget = ReadBudget(monotonic() + 20, Event(), 64 * 1024 * 1024)
                source = FileSource(self.fixtures / case["file"], budget)
                work = Path(path)
                if case["expectation"] == "unsupported":
                    with self.assertRaisesRegex(MediaError, "unsupported_container"):
                        prepare(source, work, case["start_ms"], case["span_ms"], False, True)
                    continue
                done = prepare(source, work, case["start_ms"], case["span_ms"], False, True)
                self.assertEqual(case["start_ms"], done["start_ms"])
                self.assertLessEqual(abs(case["span_ms"] - done["span_ms"]), 100)
                self.assertTrue(done["poster"])
                video, _, _, audio = probe(["-i", str(work / "clip.mp4")], budget)
                self.assertFalse(audio)
                width, height = video["width"], video["height"]
                self.assertEqual(name == "V08", height > width)
                if name in ("V02", "V03", "V04"):
                    self.assertAlmostEqual(16 / 9, width / height, delta=.03)
                rgb = subprocess.check_output([
                    "ffmpeg", "-v", "error", "-i", str(work / "clip.mp4"), "-frames:v", "1",
                    "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1"
                ])

                def assert_color(fx, fy, expected):
                    start = (round(fy * height) * width + round(fx * width)) * 3
                    color = tuple(int(value > 120) for value in rgb[start:start+3])
                    colors = {"red": (1,0,0), "green": (0,1,0), "blue": (0,0,1), "yellow": (1,1,0)}
                    self.assertEqual(colors[expected], color)

                assert_color(.12, .12, "red")
                assert_color(.88, .12, "green")
                assert_color(.12, .88, "blue")
                assert_color(.88, .88, "yellow")
                assert_color(.5, .5, case["marker"])


if __name__ == "__main__":
    unittest.main()
