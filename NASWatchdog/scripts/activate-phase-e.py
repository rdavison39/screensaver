"""Activate the production guard after explicit Build 003 Phase E approval."""
import copy
import json
import os
from pathlib import Path
import pwd
import re
import shutil
import stat
import subprocess
import sys
import tempfile

COMPOSE = Path("/home/rdavison/immich/docker-compose.yml")
CONFIG = Path("/etc/nas-watchdog/watchdog.json")
UNIT = Path("/etc/systemd/system/nas-watchdog.service")
STATUS = Path("/var/lib/nas-watchdog/status.json")
SERVER = "immich_server"
CLI = ["/usr/bin/python3", "-m", "nas_watchdog", "--config", str(CONFIG)]
ENV = {**os.environ, "PYTHONPATH": "/opt/nas-watchdog/current/src"}


def run(*args, timeout=35):
    result = subprocess.run(args, env=ENV, capture_output=True, text=True, timeout=timeout)
    if result.returncode:
        raise RuntimeError(f"{Path(args[0]).name} returned {result.returncode} (output withheld)")
    return result.stdout.strip()


def compose_candidate(text):
    matches = list(re.finditer(r"(?m)^  immich-server:[ \t]*(?:#[^\r\n]*)?\r?$", text))
    if len(matches) != 1:
        raise ValueError("Expected exactly one immich-server service block")
    start = matches[0].end()
    next_block = re.search(r"(?m)^(?: {0,2})[^\s#][^\r\n]*:", text[start:])
    end = start + next_block.start() if next_block else len(text)
    section = text[start:end]
    selected = re.findall(r'''(?m)^    restart:[ \t]*(?:always|"always"|'always')[ \t]*(?:#[^\r\n]*)?\r?$''', section)
    if len(selected) != 1:
        raise ValueError("Expected a single explicit always restart policy")
    replacement = re.sub(r"""(?m)^(    restart:[ \t]*)(?:always|"always"|'always')""",
                         r'\g<1>"no"', section)
    return text[:start] + replacement + text[end:]


def compose_model(path):
    return json.loads(run("runuser", "-u", "rdavison", "--", "docker", "compose",
                          "--project-directory", str(COMPOSE.parent),
                          "--env-file", str(COMPOSE.parent / ".env"), "-f", str(path),
                          "config", "--format", "json"))


def fsync_dir(path):
    fd = os.open(path, os.O_RDONLY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)


def text_replace(path, value):
    metadata = path.stat()
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", newline="", dir=path.parent,
                                     prefix=".nas-watchdog-", delete=False) as stream:
        temp = Path(stream.name)
        try:
            os.fchown(stream.fileno(), metadata.st_uid, metadata.st_gid)
            os.fchmod(stream.fileno(), stat.S_IMODE(metadata.st_mode))
            stream.write(value)
            stream.flush()
            os.fsync(stream.fileno())
            os.replace(temp, path)
            fsync_dir(path.parent)
        finally:
            temp.unlink(missing_ok=True)


def snapshot():
    return json.loads(STATUS.read_text())


def activate():
    if os.geteuid() != 0 or sys.argv != [sys.argv[0], "--apply-phase-e"]:
        raise RuntimeError("Phase E requires root and --apply-phase-e")
    state = snapshot()
    if (state["overall_health"] != "HEALTHY" or state["mode"] != "MONITORING_ONLY"
            or state["maintenance"] or any(state["docker_exec"][key]
                 for key in ("pending", "uncertain_or_stalled"))):
        raise RuntimeError("Preflight watchdog evidence does not permit activation")
    existing = COMPOSE.read_bytes().decode("utf-8")
    revised = compose_candidate(existing)
    before = compose_model(COMPOSE)
    desired = copy.deepcopy(before)
    service = desired["services"]["immich-server"]
    if service.get("container_name") != SERVER or service.get("restart") != "always":
        raise RuntimeError("Running Compose configuration was unexpected")
    service["restart"] = "no"
    with tempfile.NamedTemporaryFile(mode="w", dir=COMPOSE.parent, prefix=".nas-watchdog-validation-",
                                     encoding="utf-8") as temp:
        operator = pwd.getpwnam("rdavison")
        os.fchown(temp.fileno(), operator.pw_uid, operator.pw_gid)
        temp.write(revised)
        temp.flush()
        if compose_model(temp.name) != desired:
            raise RuntimeError("Rendered Compose changed beyond the Immich server restart policy")

    current = json.loads(CONFIG.read_text())
    app = next(a for a in current["applications"] if a["container"] == SERVER)
    if app["restart_policy"] != "always":
        raise RuntimeError("Unexpected monitored restart policy")
    app["restart_policy"] = "no"
    current["monitoring_only"] = False
    current["recovery"]["mode"] = "AUTOMATIC_RECOVERY"
    current["recovery"].update(initial_retry=60, max_retry=300, restart_cooldown=120, restart_window=3600,
                               restart_limit=3)
    if current.get("interval", 60) != 60 or current.get("confirmation", 2) != 2:
        raise RuntimeError("Phase E timing defaults were unexpected")
    current_text = json.dumps(current, indent=2) + "\n"
    with tempfile.NamedTemporaryFile(mode="w", dir=CONFIG.parent, encoding="utf-8") as temp:
        temp.write(current_text)
        temp.flush()
        run("/usr/bin/python3", "-m", "nas_watchdog", "--config", temp.name, "--validate-config")

    unit = UNIT.read_text()
    if unit.count("--run --monitor-only") != 1:
        raise RuntimeError("Expected the installed Phase C unit")
    revised_unit = unit.replace("--run --monitor-only", "--run").replace(
        "monitoring-only (Phase C)", "automatic recovery (Phase E)")
    cid = run("docker", "inspect", "--format", "{{.Id}}", SERVER)
    if not re.fullmatch(r"[0-9a-f]{64}", cid):
        raise RuntimeError("Unexpected immutable Docker container ID")
    inspect = "{{.Id}} {{.HostConfig.RestartPolicy.Name}} {{.State.StartedAt}} {{.State.Health.Status}}"
    actual_before = run("docker", "inspect", "--format", inspect, cid).split()
    if actual_before[0:2] != [cid, "always"] or actual_before[-1] != "healthy":
        raise RuntimeError("Live Immich identity, health or restart policy changed")
    backup = Path(tempfile.mkdtemp(prefix="nas-watchdog-phase-e.", dir="/var/backups"))
    for source, label in ((COMPOSE, "docker-compose.yml"), (CONFIG, "watchdog.json"), (UNIT, "nas-watchdog.service")):
        target = backup / label
        shutil.copy2(source, target)
        target.chmod(0o600)
        if source.read_bytes() != target.read_bytes():
            raise RuntimeError("Configuration backup verification failed")
    (backup / "immich-restart-policy").write_text("always\n")
    print("phase_e_backup=" + str(backup), flush=True)
    if json.loads(run(*CLI, "--maintenance", "enable"))["maintenance"] is not True:
        raise RuntimeError("Could not suspend actions for activation")
    print("activation_maintenance=enabled", flush=True)
    text_replace(COMPOSE, revised)
    if compose_model(COMPOSE) != desired:
        raise RuntimeError("Published Compose model failed verification")
    run("docker", "update", "--restart=no", cid)
    actual_after = run("docker", "inspect", "--format", inspect, cid).split()
    if actual_after != [cid, "no", actual_before[2], "healthy"]:
        raise RuntimeError("Live Immich changed beyond restart policy")
    text_replace(CONFIG, current_text)
    text_replace(UNIT, revised_unit)
    run("systemctl", "daemon-reload")
    run("systemctl", "restart", "nas-watchdog.service")
    run("systemctl", "is-active", "nas-watchdog.service")
    run("systemctl", "is-enabled", "nas-watchdog.service")
    if json.loads(run(*CLI, "--maintenance", "status"))["maintenance"] is not True:
        raise RuntimeError("Activation maintenance marker did not survive service restart")
    print("activation_prepared=policy_no,compose_no,watchdog_active,maintenance_true,immich_not_restarted",
          flush=True)


if __name__ == "__main__":
    try:
        activate()
    except (OSError, ValueError, KeyError, IndexError, RuntimeError, subprocess.TimeoutExpired) as error:
        message = str(error) if type(error) in (ValueError, RuntimeError) else type(error).__name__
        print(f"Phase E stopped: {message}", file=sys.stderr)
        sys.exit(1)
