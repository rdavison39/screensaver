"""UTC outage accounting and atomic JSON publication."""

from datetime import datetime, timezone
import json
import os
from pathlib import Path
import tempfile

SCHEMA_VERSION = 1


def timestamp(now):
    return now.astimezone(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")


def parse_time(value):
    return datetime.fromisoformat(value).astimezone(timezone.utc)


class Tracker:
    def __init__(self, history=None):
        self.data = dict(last_attempted=None, last_success=None, first_failure=None,
                         consecutive_failures=0, confirmed=False, last_recovery=None,
                         outages=0, recoveries=0, classification="UNKNOWN")
        if history is not None:
            try:
                if not isinstance(history, dict) or not self.data.keys() <= history.keys():
                    raise ValueError
                for key in ("outages", "recoveries", "consecutive_failures"):
                    if type(history[key]) is not int or history[key] < 0:
                        raise ValueError
                for key in ("last_attempted", "last_success", "first_failure", "last_recovery"):
                    value = history[key]
                    if value is not None and (not isinstance(value, str) or
                                             datetime.fromisoformat(value).utcoffset() is None):
                        raise ValueError
                if type(history["confirmed"]) is not bool or not isinstance(history["classification"], str):
                    raise ValueError
                self.data.update({key: history[key] for key in self.data})
            except (KeyError, ValueError, TypeError, OverflowError):
                raise ValueError("invalid managed status history") from None

    def observe(self, classification, now, threshold, *, count_failure=True):
        data = self.data
        current = timestamp(now)
        data.update(last_attempted=current, classification=classification)
        if classification == "HEALTHY":
            if data["confirmed"]:
                data.update(last_recovery=current, recoveries=data["recoveries"] + 1)
            data.update(last_success=current, first_failure=None, consecutive_failures=0, confirmed=False)
        elif count_failure:
            data["first_failure"] = data["first_failure"] or current
            data["consecutive_failures"] += 1
            if not data["confirmed"] and data["consecutive_failures"] >= threshold:
                data.update(confirmed=True, outages=data["outages"] + 1)
        duration = max(0, int((now - parse_time(data["first_failure"])).total_seconds())) if data["first_failure"] else 0
        return {**data, "outage_seconds": duration}


class StatusStore:
    def __init__(self, path, config_path=None, mounts=()):
        if any(Path(os.path.abspath(path)).is_relative_to(Path(mount).absolute()) for mount in mounts):
            raise ValueError("status must be a separate local JSON file")
        self.path = Path(path).resolve()
        if (self.path.suffix.lower() != ".json" or
                config_path is not None and self.path == Path(config_path).resolve() or
                any(self.path.is_relative_to(Path(mount).absolute()) for mount in mounts)):
            raise ValueError("status must be a separate local JSON file")

    def load(self):
        try:
            with self.path.open(encoding="utf-8") as stream:
                status = json.load(stream)
        except FileNotFoundError:
            return None
        except (ValueError, OSError):
            raise ValueError("cannot read managed status") from None
        if (not isinstance(status, dict) or type(status.get("schema_version")) is not int or
                status["schema_version"] != SCHEMA_VERSION or
                status.get("component") != "NASWatchdog" or not isinstance(status.get("history"), dict) or
                type(status.get("maintenance")) is not bool or not isinstance(status.get("overall_health"), str)):
            raise ValueError("invalid managed status schema")
        return status

    def write(self, status):
        # Recheck ownership so an unrelated file at this path is never replaced.
        self.load()
        temp = None
        try:
            with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=self.path.parent,
                                             prefix=f".{self.path.name}.", delete=False) as stream:
                temp = Path(stream.name)
                json.dump(status, stream, indent=2, allow_nan=False)
                stream.write("\n")
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temp, self.path)
        finally:
            if temp is not None:
                temp.unlink(missing_ok=True)
