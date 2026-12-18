"""Generate generic immutable acceptance originals and a content-addressed manifest."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import subprocess
import struct


def ffmpeg(*args):
    subprocess.run(["ffmpeg", "-v", "error", "-nostdin", *map(str, args)],
                   stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, check=True)


def hash_file(path):
    return sha256(path.read_bytes()).hexdigest()


def set_rotation(path, angle):
    # Set the synthetic video track's ISO BMFF display matrix explicitly.
    # This is reproducible across FFmpeg versions that differ in rotate-tag remux behavior.
    data = bytearray(path.read_bytes())

    def box(start, end, kind):
        while start + 8 <= end:
            size, name = struct.unpack_from(">I4s", data, start)
            if size < 8 or start + size > end:
                break
            if name == kind:
                return start + 8, start + size
            start += size
        raise ValueError("Synthetic media track is missing")

    movie = box(0, len(data), b"moov")
    video_track = box(*movie, b"trak")  # The generator maps video before audio.
    track_header, _ = box(*video_track, b"tkhd")
    matrix = track_header + (52 if data[track_header] == 1 else 40)
    a, b, c, d = {90: (0, -65536, 65536, 0), 180: (-65536, 0, 0, -65536),
                  270: (0, 65536, -65536, 0)}[angle]
    struct.pack_into(">9i", data, matrix, a, b, 0, c, d, 0, 0, 0, 1 << 30)
    path.write_bytes(data)


def create_video(path, duration, *, width=320, height=180, angle=0, interlaced=False, codec="libx264"):
    rate = 60 if interlaced else 30
    source = f"testsrc2=size={width}x{height}:rate={rate}"
    filters = (
        "drawbox=x=0:y=0:w=iw/4:h=ih/4:color=red:t=fill,"
        "drawbox=x=iw*3/4:y=0:w=iw/4:h=ih/4:color=lime:t=fill,"
        "drawbox=x=0:y=ih*3/4:w=iw/4:h=ih/4:color=blue:t=fill,"
        "drawbox=x=iw*3/4:y=ih*3/4:w=iw/4:h=ih/4:color=yellow:t=fill,"
        "drawbox=x=iw/3:y=ih/3:w=iw/3:h=ih/3:color=red:t=fill:enable='lt(t,8)',"
        "drawbox=x=iw/3:y=ih/3:w=iw/3:h=ih/3:color=lime:t=fill:enable='between(t,8,21.99)',"
        "drawbox=x=iw/3:y=ih/3:w=iw/3:h=ih/3:color=blue:t=fill:enable='gte(t,22)'"
    )
    if angle:
        filters += {90: ",transpose=clock", 180: ",hflip,vflip", 270: ",transpose=cclock"}[angle]
    if interlaced:
        filters += ",tinterlace=interleave_top,setsar=4/3"
    extra = []
    if codec == "libx264":
        extra += ["-preset", "ultrafast", "-g", "30"]
    if codec == "libx265":
        extra += ["-preset", "ultrafast", "-x265-params", "pools=1:frame-threads=1:log-level=error"]
    if interlaced:
        extra += ["-flags", "+ilme+ildct", "-x264-params", "tff=1", "-f", "mpegts", "-mpegts_m2ts_mode", "1"]
    ffmpeg("-n", "-f", "lavfi", "-i", source, "-f", "lavfi", "-i", "sine=frequency=220:sample_rate=48000",
           "-t", duration, "-vf", filters, "-filter_threads", 1, "-c:v", codec, "-threads", 1,
           "-pix_fmt", "yuv420p", "-c:a", "ac3" if interlaced else "aac", *extra, path)
    if angle:
        set_rotation(path, angle)


def read_manifest(root):
    manifest = json.loads((root / "manifest.json").read_text(encoding="utf-8"))
    if manifest.get("schema") != 1 or not 1 <= len(manifest["cases"]) <= 30:
        raise ValueError("Invalid fixture manifest")
    for case in manifest["cases"].values():
        path = (root / case["file"]).resolve()
        if path.parent != root.resolve() or hash_file(path) != case["sha256"]:
            raise ValueError("Fixture no longer matches its immutable manifest")
    return manifest["cases"]


def generate(root):
    root.mkdir(parents=True, exist_ok=True)
    manifest = root / "manifest.json"
    if manifest.exists():
        return read_manifest(root)
    if any(root.iterdir()):
        raise SystemExit("Use a fresh fixture directory for initial generation")

    create_video(root / "landscape.mp4", 16)
    create_video(root / "interlaced.mts", 33, height=240, interlaced=True)
    create_video(root / "rotated-90.mp4", 33, angle=90)
    create_video(root / "short-rotated.mov", 3.5, angle=90)
    create_video(root / "portrait.mp4", 8, width=180, height=320)
    create_video(root / "rotated-180.mp4", 8, angle=180)
    create_video(root / "rotated-270.mp4", 8, angle=270)
    create_video(root / "legacy.avi", 8, codec="mpeg4")
    create_video(root / "below-minimum.mp4", 1.3)
    create_video(root / "short-five.mp4", 5)
    create_video(root / "hevc.mp4", 8, codec="libx265")
    (root / "corrupt.mp4").write_bytes(b"generic invalid media\n")

    definitions = [
        ("Landscape H.264", "MP4 H.264", 0, "landscape.mp4", 0, 7000, "visible", "red"),
        ("AVCHD beginning", "MTS interlaced", 0, "interlaced.mts", 0, 7000, "visible", "red"),
        ("AVCHD middle", "MTS interlaced", 0, "interlaced.mts", 12000, 7000, "visible", "green"),
        ("AVCHD near end", "MTS interlaced", 0, "interlaced.mts", 25000, 7000, "visible", "blue"),
        ("Rotated MP4 middle", "MP4 H.264", 90, "rotated-90.mp4", 12000, 7000, "visible", "green"),
        ("Rotated MP4 near end", "MP4 H.264", 90, "rotated-90.mp4", 25000, 7000, "visible", "blue"),
        ("Short rotated MOV", "MOV H.264", 90, "short-rotated.mov", 0, 3500, "slow_motion", "red"),
        ("Native portrait", "MP4 H.264", 0, "portrait.mp4", 0, 7000, "visible", "red"),
        ("Half-turn metadata", "MP4 H.264", 180, "rotated-180.mp4", 0, 7000, "visible", "red"),
        ("Three-quarter-turn metadata", "MP4 H.264", 270, "rotated-270.mp4", 0, 7000, "visible", "red"),
        ("Legacy AVI", "AVI MPEG-4", 0, "legacy.avi", 0, 7000, "visible", "red"),
        ("Below minimum", "MP4 H.264", 0, "below-minimum.mp4", 0, 1300, "below_minimum", "red"),
        ("Five-second slow motion", "MP4 H.264", 0, "short-five.mp4", 0, 5000, "slow_motion", "red"),
        ("Malformed source", "invalid", 0, "corrupt.mp4", 0, 7000, "unsupported", "unknown"),
        ("HEVC original", "MP4 HEVC", 0, "hevc.mp4", 0, 7000, "visible", "red"),
    ]
    cases = {}
    for index, row in enumerate(definitions, 1):
        label, format_name, angle, name, start, span, expectation, marker = row
        cases[f"V{index:02d}"] = dict(label=label, format=format_name, rotation=angle, file=name,
                                    start_ms=start, span_ms=span, expectation=expectation, marker=marker,
                                    sha256=hash_file(root / name))
    manifest.write_text(json.dumps({"schema": 1, "cases": cases}, indent=2) + "\n", encoding="utf-8")
    return cases


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("folder", type=Path)
    args = parser.parse_args()
    print(f"Verified {len(generate(args.folder))} fixture cases")
