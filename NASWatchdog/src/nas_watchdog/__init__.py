"""Monitor NAS and application accessibility without corrective actions."""

import json
from pathlib import Path

_BUILD = json.loads(Path(__file__).with_name("VERSION").read_text(encoding="utf-8"))
__version__ = _BUILD["version"]


def version_info():
    return _BUILD.copy()
