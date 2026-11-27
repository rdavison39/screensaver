import errno
import socket
import sys

from .process import CommandLane


def check_smb(host, port, timeout, connect=socket.create_connection):
    try:
        with connect((host, port), timeout=timeout):
            return "CONNECTED"
    except ConnectionRefusedError:
        return "CONNECTION_REFUSED"
    except TimeoutError:
        return "CONNECTION_TIMEOUT"
    except socket.gaierror:
        return "NAME_RESOLUTION_FAILED"
    except OSError as error:
        if error.errno in (errno.ENETUNREACH, errno.EHOSTUNREACH, 10051, 10065):
            return "NETWORK_UNREACHABLE"
        return "UNEXPECTED_ERROR"


class Network:
    def __init__(self, lane=None):
        self.lane = lane or CommandLane()

    def __call__(self, host, port, timeout):
        result = self.lane.run([sys.executable, "-m", "nas_watchdog.network", host, str(port),
                                str(timeout)], timeout)
        if result.outcome in ("TIMEOUT", "BUSY"):
            return "CONNECTION_TIMEOUT"
        value = result.stdout.strip()
        if result.outcome == "COMPLETE" and result.code == 0 and value in (
            "CONNECTED", "CONNECTION_TIMEOUT", "CONNECTION_REFUSED", "NAME_RESOLUTION_FAILED",
            "NETWORK_UNREACHABLE", "UNEXPECTED_ERROR"
        ):
            return value
        return "PROBE_ERROR"


if __name__ == "__main__":
    print(check_smb(sys.argv[1], int(sys.argv[2]), float(sys.argv[3])))
