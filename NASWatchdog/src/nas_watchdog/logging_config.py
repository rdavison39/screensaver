import json
import logging
from datetime import datetime, timezone

from .status import timestamp


class JsonFormatter(logging.Formatter):
    def format(self, record):
        return json.dumps({"time": timestamp(datetime.fromtimestamp(record.created, timezone.utc)),
                           "level": record.levelname, **record.event})


def make_logger(level, stream):
    logger = logging.Logger("nas_watchdog", level)
    handler = logging.StreamHandler(stream)
    handler.setFormatter(JsonFormatter())
    logger.addHandler(handler)
    return logger


def emit(logger, event, *, level=logging.INFO, **fields):
    logger.log(level, event, extra={"event": {"event": event, **fields}})
