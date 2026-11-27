"""Command-line interface for NASWatchdog."""

import argparse
from contextlib import ExitStack
import json
import logging
import sqlite3
import signal
import sys
import threading

from . import version_info
from .config import ConfigError, load_config
from .engine import Engine, EngineDocker
from .filesystem import Filesystem
from .journal import Journal, lease
from .logging_config import emit, make_logger
from .monitor import Monitor
from .network import Network
from .recovery import Actions, Recovery
from .status import StatusStore


def main(argv=None):
    parser = argparse.ArgumentParser(description="Monitoring-only NAS and Immich diagnostics")
    parser.add_argument("--config", default="config/watchdog.json", help="JSON configuration file")
    parser.add_argument("--dry-run", action="store_true", help="evaluate corrective actions without issuing them")
    parser.add_argument("--monitor-only", action="store_true", help="force observation even if recovery is configured")
    actions = parser.add_mutually_exclusive_group(required=True)
    for flag in ("version", "validate-config", "check-once", "status", "run"):
        actions.add_argument("--" + flag, action="store_true")
    actions.add_argument("--maintenance", choices=("enable", "disable", "status"))
    args = parser.parse_args(argv)
    if args.dry_run and not (args.run or args.check_once):
        parser.error("--dry-run requires --run or --check-once")
    if args.version:
        print(json.dumps(version_info()))
        return 0
    logger = make_logger("INFO", sys.stderr)
    try:
        cfg = load_config(args.config)
        logger.setLevel(cfg.log_level)
        store = StatusStore(cfg.status_path, args.config,
                            [share.mount for device in cfg.devices for share in device.shares])
        if args.run:
            logger = make_logger(cfg.log_level, sys.stdout)
        emit(logger, "configuration_valid")
    except (ConfigError, OSError, ValueError) as error:
        emit(logger, "configuration_invalid", level=logging.ERROR, reason=str(error) if isinstance(error, ConfigError)
             else "invalid_status_location")
        return 2
    if args.validate_config:
        return 0
    state_path = store.path.with_name(store.path.name + ".state.sqlite3")
    if args.maintenance:
        try:
            journal = Journal(state_path)
            try:
                if args.maintenance != "status":
                    with journal.action_lease():
                        marker = journal.get("maintenance", False)
                        generation = marker.get("generation", 0) if isinstance(marker, dict) else 0
                        journal.put("maintenance", {"enabled": args.maintenance == "enable",
                                                    "generation": generation + 1})
                marker = journal.get("maintenance", False)
                enabled = marker["enabled"] if isinstance(marker, dict) else marker
                print(json.dumps({"maintenance": cfg.maintenance or bool(enabled),
                                  "config_override": cfg.maintenance}))
            finally:
                journal.close()
            return 0
        except (OSError, sqlite3.Error, ValueError):
            emit(logger, "monitor_error", level=logging.ERROR, operation="maintenance")
            return 3
    if args.status:
        try:
            status = store.load()
            if status is None:
                print("No status available", file=sys.stderr)
                return 3
            print(json.dumps(status, indent=2))
            return 0 if status.get("overall_health") == "HEALTHY" else 1
        except ValueError:
            emit(logger, "monitor_error", level=logging.ERROR, operation="read_status")
            return 3

    stop = threading.Event()
    old_handlers = {sig: signal.signal(sig, lambda *_: stop.set()) for sig in (signal.SIGINT, signal.SIGTERM)}
    filesystem, network = Filesystem(), Network()
    stack = ExitStack()
    lanes = [filesystem.lane, network.lane]
    audit_only = args.check_once or args.monitor_only
    emit(logger, "startup", **version_info(), mode="MONITOR_ONLY" if audit_only else cfg.recovery.mode)
    try:
        stack.enter_context(lease(store.path.with_name(store.path.name + ".lock")))
        journal = Journal(state_path)
        stack.callback(journal.close)
        docker = EngineDocker(Engine(cfg.recovery.socket), journal)
        actions = Actions(docker, filesystem, cfg)
        lanes.extend((docker.lane, actions.lane))
        monitor = Monitor(cfg, network, filesystem, docker, store, logger)
        monitor.recovery = Recovery(cfg, journal, actions, docker, logger, args.dry_run, audit_only=audit_only)
        if args.run:
            monitor.run(stop)
            return 0
        status = monitor.check_once(stop)
        print(f"NASWatchdog {status['version']} build {status['build']} | {status['overall_health']}")
        for device in status["devices"]:
            print(f"  {device['id']} SMB {device['network']}")
            for share in device["shares"]:
                refs = ", ".join(f"{r['id']}={r['result']}" for r in share["references"])
                print(f"    {share['id']} {share['mount']} | {refs}")
        for app in status["applications"]:
            print(f"  {app['id']} {app['state']} | Docker health {app['health']}")
            for ref in app["references"]:
                print(f"    {ref['share']}/{ref['reference']} {ref['bind']} {ref['accessibility']}")
        if status["diagnostics"]:
            print("  Diagnostics: " + ", ".join(status["diagnostics"]))
        return 0 if status["overall_health"] == "HEALTHY" else 1
    except (OSError, ValueError, sqlite3.Error):
        emit(logger, "monitor_error", level=logging.ERROR, operation="status")
        return 3
    finally:
        for lane in lanes:
            lane.stop()
        stack.close()
        for sig, previous in old_handlers.items():
            signal.signal(sig, previous)
        emit(logger, "shutdown")


if __name__ == "__main__":
    raise SystemExit(main())
