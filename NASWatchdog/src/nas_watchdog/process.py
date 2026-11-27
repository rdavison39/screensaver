"""One bounded subprocess lane. A stalled child retains its slot."""

from dataclasses import dataclass
import subprocess


@dataclass(frozen=True)
class CommandResult:
    outcome: str
    code: int | None = None
    stdout: str = ""
    stderr: str = ""


class CommandLane:
    def __init__(self, popen=subprocess.Popen):
        self.popen = popen
        self.child = None

    def run(self, args, timeout):
        if self.child is not None:
            if self.child.poll() is None:
                return CommandResult("BUSY")
            self.child.stdout.close()
            self.child.stderr.close()
            self.child = None
        try:
            self.child = self.popen(args, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                                    stderr=subprocess.PIPE, text=True, encoding="utf-8", errors="replace")
        except OSError:
            return CommandResult("UNAVAILABLE")
        try:
            stdout, stderr = self.child.communicate(timeout=timeout)
        except subprocess.TimeoutExpired:
            self.stop()
            return CommandResult("TIMEOUT")
        result = CommandResult("COMPLETE", self.child.returncode, stdout, stderr)
        self.child = None
        return result

    def stop(self):
        if self.child is not None and self.child.poll() is None:
            try:
                self.child.kill()
            except OSError:
                pass
