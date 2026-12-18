"""Read-only deployment preflight. Emits fixed facts, never rendered environment."""
import json
from pathlib import Path
import re
import subprocess
import urllib.request


CONTAINER = "screensaver-video-prep-video-prep-1"
PROJECT = "screensaver-video-prep"
SOCKET = "screensaver-video-prep-vpn.socket"
SUPPORTED = {"2.10.0-dev1-r6", "2.10.0-dev1-r6-r2", "2.10.0-dev1-r6-r3"}


def command(*args):
    return subprocess.check_output(args, stderr=subprocess.DEVNULL, text=True, timeout=8)


def inspect_live():
    live = json.loads(command("docker", "inspect", CONTAINER))[0]
    labels = live["Config"]["Labels"]
    if labels["com.docker.compose.project"] != PROJECT:
        raise ValueError("project")
    working = labels["com.docker.compose.project.working_dir"]
    env_file = labels["com.docker.compose.project.environment_file"]
    files = labels["com.docker.compose.project.config_files"].split(",")
    if not all(Path(path).is_absolute() and Path(path).exists() for path in [working, env_file, *files]):
        raise ValueError("compose paths")
    resolved = ["docker", "compose", "--project-directory", working, "--env-file", env_file, "-p", PROJECT]
    for file in files:
        resolved.extend(("-f", file))
    config = json.loads(command(*resolved, "config", "--format", "json"))
    service = config["services"]["video-prep"]
    live_tag = live["Config"]["Image"]
    version = live_tag.removeprefix("screensaver-video-prep:")
    if version not in SUPPORTED or service["image"] != live_tag:
        raise ValueError("image")
    image_id = live["Image"]
    if not re.fullmatch(r"sha256:[a-f0-9]{64}", image_id):
        raise ValueError("image id")
    binding = command("docker", "port", CONTAINER, "8787/tcp").strip()
    if binding != "127.0.0.1:8787":
        raise ValueError("loopback")
    socket_code = command("systemctl", "cat", SOCKET)
    proxy_code = command("systemctl", "cat", "screensaver-video-prep-vpn.service")
    socket_bound = (command("systemctl", "is-active", SOCKET).strip() == "active"
                    and re.search(r"^BindToDevice=wg0\s*$", socket_code, re.M)
                    and re.search(r"^ListenStream=[^\s]+:8787\s*$", socket_code, re.M)
                    and re.search(r"^ExecStart=.*systemd-socket-proxyd 127\.0\.0\.1:8787\s*$", proxy_code, re.M))
    mounts = {mount["Destination"]: mount for mount in live["Mounts"]}
    token = mounts["/run/secrets/video_prep_token"]
    env = dict(item.split("=", 1) for item in live["Config"]["Env"])
    compatible = (all(env.get(key) == str(value) for key,value in service["environment"].items())
                  and not token["RW"] and mounts["/data"]["Name"] == PROJECT+"_video-prep-data"
                  and any(mount["Source"] == "/var/lib/screensaver-health" and not mount["RW"] for mount in mounts.values()))
    with urllib.request.urlopen("http://127.0.0.1:8787/readyz", timeout=4) as response:
        ready = json.load(response)
    return {"version":version, "image":image_id, "composeFiles":len(files),
            "collectorActive":command("systemctl","is-active","screensaver-health.timer").strip() == "active",
            "healthy":(live["State"]["Health"]["Status"] == "healthy" and
                       ready.get("ready") is True and ready.get("version") == version),
            "compatible":bool(compatible and socket_bound)}


if __name__ == "__main__":
    try:
        print(json.dumps(inspect_live()))
    except Exception:
        raise SystemExit("Pi preflight failed. Review Compose labels, signed image, health and VPN listener privately.") from None
