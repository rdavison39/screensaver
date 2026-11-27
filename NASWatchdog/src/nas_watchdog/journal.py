"""Local durable state and exclusive writer lease for one configured watchdog."""
from contextlib import contextmanager
import json
import os
from pathlib import Path
import sqlite3


class Journal:
    def __init__(self, path):
        self.path = Path(path)
        self.db = sqlite3.connect(self.path, timeout=3)
        self.db.execute("CREATE TABLE IF NOT EXISTS state (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        self.db.commit()

    def get(self, key, default=None):
        row = self.db.execute("SELECT value FROM state WHERE key = ?", (key,)).fetchone()
        return json.loads(row[0]) if row else default

    def put(self, key, value):
        with self.db:
            self.db.execute("INSERT INTO state VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                            (key, json.dumps(value, allow_nan=False)))

    def delete(self, key):
        with self.db:
            self.db.execute("DELETE FROM state WHERE key = ?", (key,))

    def entries(self, prefix):
        return {key[len(prefix):]: json.loads(value) for key, value in
                self.db.execute("SELECT key,value FROM state WHERE key LIKE ?", (prefix + "%",))}

    def close(self):
        self.db.close()

    def action_lease(self):
        return lease(self.path.with_suffix(self.path.suffix + ".action.lock"))


@contextmanager
def lease(path):
    """An OS-held lock releases on process death, including after SIGKILL."""
    with Path(path).open("a+b") as handle:
        handle.seek(0)
        if os.name == "nt":
            import msvcrt
            msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
            try:
                yield
            finally:
                handle.seek(0)
                msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)
        else:
            import fcntl
            fcntl.flock(handle.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            yield
