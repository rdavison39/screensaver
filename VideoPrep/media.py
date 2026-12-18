"""FFmpeg processing for a single authorized range-backed segment."""
import json
import math
import re
from shutil import which
import subprocess
from time import monotonic
from threading import Thread

from source import MediaError, demuxer, relay

CLIP_LIMIT = 30_000_000
POSTER_LIMIT = 350_000
FILTER = ("bwdif=mode=send_frame:deint=interlaced,"
          "scale=w='max(2,trunc(iw*sar/2)*2)':h=ih,setsar=1,"
          "scale=w='if(gte(iw,ih),min(iw,1280),min(iw,720))':"
          "h='if(gte(iw,ih),min(ih,720),min(ih,1280))':"
          "force_original_aspect_ratio=decrease:force_divisible_by=2,setsar=1,fps=30")


FRAME_TIME = re.compile(rb"Parsed_showinfo_.*\bn:\s*\d+\s+pts:\s*-?\d+\s+pts_time:\s*([-+0-9.eE]+)")


def source_timing(stream, result):
    first = last = None
    discontinuity = False
    # Consume diagnostics without saving or returning FFmpeg output, URLs or source metadata.
    while line := stream.readline(8192):
        sample = FRAME_TIME.search(line)
        if sample:
            pts = millis(sample[1])
            if pts is None:
                discontinuity = True
                continue
            if last is not None and not 0 <= pts-last <= 250:
                discontinuity = True
            if first is None:
                first = pts
            last = pts
    if first is not None and last is not None and last > first and not discontinuity:
        result.extend((first,last))


def process(args, budget, timing=None):
    if args[0] == "ffmpeg" and which("nice"):
        args = ["nice", "-n", "10", *args]
    try:
        stderr = subprocess.PIPE if timing is not None else subprocess.DEVNULL
        with subprocess.Popen(args, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=stderr) as child:
            reader = None
            if timing is not None:
                stream = child.stderr
                child.stderr = None  # The diagnostic reader owns this pipe.
                reader = Thread(target=source_timing, args=(stream, timing), daemon=True)
                reader.start()
            try:
                while True:
                    budget.check()
                    try:
                        output, _ = child.communicate(timeout=min(.2, max(.01, budget.deadline - monotonic())))
                        break
                    except subprocess.TimeoutExpired:
                        continue
                if child.returncode != 0:
                    raise MediaError(budget.relay_error or "media_process_failed")
                return output
            finally:
                if child.poll() is None:
                    child.kill()
                    child.communicate()
                if reader is not None:
                    reader.join()
                    stream.close()
    except OSError:
        raise MediaError("media_tools_unavailable") from None


def input_args(url, container, seek=0):
    options = ["-protocol_whitelist", "http,tcp", "-probesize", "2097152", "-analyzeduration", "4000000"]
    if container == "mov":
        options += ["-enable_drefs", "0", "-use_absolute_path", "0"]
    if seek > 0:
        options += ["-ss", seconds(seek)]
    return [*options, "-f", container, "-i", url]


def seconds(ms):
    return f"{ms / 1000:.3f}"


def millis(value):
    try:
        parsed = float(value)
        return round(parsed * 1000) if math.isfinite(parsed) else None
    except (TypeError, ValueError, OverflowError):
        return None


def rotation(video):
    try:
        for item in video.get("side_data_list", []):
            if "rotation" in item:
                return float(item["rotation"]) % 360
        return float(video.get("tags", {}).get("rotate", 0)) % 360
    except (TypeError, ValueError, OverflowError):
        return None


def probe(input_options, budget):
    command = [
        "ffprobe", "-v", "error", *input_options, "-show_entries",
        "format=duration,major_brand,start_time:format_tags=major_brand:"
        "stream=codec_type,codec_name,profile,width,height,field_order,pix_fmt,level,"
        "sample_aspect_ratio,duration,start_time,nb_frames,color_transfer,avg_frame_rate:"
        "stream_tags=rotate:stream_side_data=rotation", "-of", "json"
    ]
    try:
        parsed = json.loads(process(command, budget))
        streams = parsed.get("streams", [])
        video = next((s for s in streams if s.get("codec_type") == "video"), None)
        if not video or not video.get("width") or not video.get("height"):
            raise MediaError("video_stream_missing")
        fmt = parsed.get("format", {})
        duration = millis(video.get("duration")) or millis(fmt.get("duration"))
        return video, fmt, duration, any(s.get("codec_type") == "audio" for s in streams)
    except (ValueError, TypeError, AttributeError):
        raise MediaError("invalid_probe") from None


def compatible(container, video, fmt):
    brand = fmt.get("tags", {}).get("major_brand", "").strip().lower()
    return (container == "mov" and brand in ("isom", "mp41", "mp42", "avc1")
            and video.get("codec_name") == "h264" and video.get("pix_fmt") == "yuv420p"
            and video.get("field_order") == "progressive" and rotation(video) == 0
            and video.get("sample_aspect_ratio") in ("1:1", None)
            and video.get("color_transfer") not in ("smpte2084", "arib-std-b67")
            and max(video["width"], video["height"]) <= 1920 and min(video["width"], video["height"]) <= 1080
            and video.get("level", 99) in range(10, 43))


def encode(url, container, start, span, coarse, output, budget):
    timing = []
    filters = (f"trim=start={seconds(start)}:end={seconds(start+span)},"
               f"showinfo=checksum=0,setpts=PTS-STARTPTS,{FILTER}")
    process([
        "ffmpeg", "-hide_banner", "-v", "info", "-nostats", "-nostdin", "-y", "-filter_threads", "2",
        "-copyts", "-start_at_zero", "-threads", "2", *input_args(url, container, coarse),
        "-t", seconds(span), "-map", "0:V:0", "-an", "-sn", "-dn", "-map_metadata", "-1", "-map_chapters", "-1",
        "-vf", filters, "-c:v", "libx264", "-threads", "2", "-profile:v", "main", "-level", "3.1",
        "-preset", "veryfast", "-crf", "23", "-maxrate", "2500k", "-bufsize", "2500k",
        "-pix_fmt", "yuv420p", "-movflags", "+faststart", "-fs", str(CLIP_LIMIT), str(output),
    ], budget, timing)
    video, fmt, actual, audio = probe(["-i", str(output)], budget)
    valid = (actual is not None and span - 100 <= actual <= span + 100 and not audio
             and (millis(fmt.get("start_time")) or 0) == 0 and rotation(video) == 0
             and video.get("codec_name") == "h264" and video.get("pix_fmt") == "yuv420p"
             and video.get("sample_aspect_ratio") == "1:1" and video.get("avg_frame_rate") == "30/1"
             and video.get("field_order") == "progressive" and int(video.get("nb_frames", "0")) >= max(1, span * .03 - 3)
             and max(video["width"], video["height"]) <= 1280 and min(video["width"], video["height"]) <= 720
             and output.stat().st_size <= CLIP_LIMIT)
    if not valid:
        raise MediaError("segment_validation_failed")
    measured = None
    if len(timing) == 2:
        first, last = timing
        if start - 1 <= first <= start + 125 and first < last <= start + span and last - first + 125 >= actual:
            measured = (max(0,first),last)
    return actual, measured


def poster(input_options, seek, path, budget):
    try:
        process(["ffmpeg", "-v", "error", "-nostdin", "-y", "-threads", "1", *input_options,
                 "-ss", seconds(seek), "-map", "0:V:0", "-frames:v", "1", "-an", "-sn", "-dn",
                 "-vf", "scale=w='min(480,iw)':h=-2", "-c:v", "mjpeg", "-threads", "1",
                 "-q:v", "5", "-fs", str(POSTER_LIMIT), str(path)], budget)
        return path.is_file() and 0 < path.stat().st_size <= POSTER_LIMIT
    except MediaError:
        return False


def prepare(source, job, start, span, replay, force_conversion):
    container = demuxer(source.prefix)
    print(f"job={job.name[:10]} stage=container type={container}", flush=True)
    with relay(source) as url:
        video, fmt, duration, _ = probe(input_args(url, container), source.budget)
        if max(video["width"], video["height"]) > 8192 or video["width"] * video["height"] > 36_000_000:
            raise MediaError("source_geometry_unavailable")
        if duration is not None and duration < 1:
            duration = None
        if start and (duration is None or start >= duration or (not replay and duration - start + 100 < span)):
            if replay:
                raise MediaError("saved_segment_unavailable")
            start = 0
        actual_span = min(span, duration - start) if duration is not None else span
        if actual_span < 100:
            raise MediaError("segment_unavailable")
        still = job / "poster.jpg"
        if not force_conversion and compatible(container, video, fmt):
            coarse = max(0, start - 1500)
            have_poster = poster(input_args(url, container, coarse), start - coarse, still, source.budget)
            source.budget.check()
            return {"mode": "direct", "start_ms": start, "source_duration_ms": duration,
                    "span_ms": actual_span, "poster": have_poster}

        output = job / "clip.mp4"
        coarse = max(0, start - (5000 if container == "mpegts" else 1000))
        try:
            actual, measured = encode(url, container, start, actual_span, coarse, output, source.budget)
        except MediaError as e:
            if e.args[0] not in ("segment_validation_failed", "media_process_failed") or coarse == 0:
                raise
            source.budget.check()
            actual, measured = encode(url, container, start, actual_span, 0, output, source.budget)
        have_poster = poster(["-i", str(output)], 0, still, source.budget)
        source.budget.check()
        return {"mode": "normalized", "start_ms": start, "source_duration_ms": duration,
                "span_ms": actual, "poster": have_poster,
                "source_observed_start_ms": measured[0] if measured else None,
                "source_observed_end_ms": measured[1] if measured else None}
