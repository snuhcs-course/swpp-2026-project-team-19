"""deploy/watchdog.sh, run with fake curl and systemctl on PATH."""

import fcntl
import os
import re
import stat
import subprocess
import time
from pathlib import Path

import pytest

DEPLOY_DIR = Path(__file__).resolve().parents[1] / "deploy"
SCRIPT = DEPLOY_DIR / "watchdog.sh"


class Server:
    """Fake commands: `ready` decides curl's result, `state` what `systemctl is-active` prints."""

    def __init__(self, tmp_path: Path) -> None:
        self.bin = tmp_path / "bin"
        self.bin.mkdir()
        self.state_dir = tmp_path / "state"
        self.calls = tmp_path / "calls"
        self.lock_file = tmp_path / "deploy.lock"
        self.calls.touch()
        self.ready = True
        self.state = "active"
        self._command("curl", 'echo "curl $*" >>"$CALLS"; [[ "$READY" == yes ]]')
        self._command(
            "systemctl",
            'echo "systemctl $*" >>"$CALLS"; if [[ "$1" == is-active ]]; then echo "$STATE"; '
            '[[ "$STATE" == active ]]; fi',
        )

    def _command(self, name: str, body: str) -> None:
        path = self.bin / name
        path.write_text(f"#!/usr/bin/env bash\n{body}\n")
        path.chmod(path.stat().st_mode | stat.S_IXUSR)

    def run(self) -> str:
        env = {
            **os.environ,
            "PATH": f"{self.bin}:{os.environ['PATH']}",
            "STATE_DIRECTORY": str(self.state_dir),
            "CALLS": str(self.calls),
            "DEPLOY_LOCK_FILE": str(self.lock_file),
            "READY": "yes" if self.ready else "no",
            "STATE": self.state,
        }
        result = subprocess.run(["bash", str(SCRIPT)], env=env, capture_output=True, text=True, check=True)
        return result.stdout

    def restarts(self) -> list[str]:
        return [line for line in self.calls.read_text().splitlines() if line.startswith("systemctl restart")]


@pytest.fixture
def server(tmp_path: Path) -> Server:
    return Server(tmp_path)


def test_a_ready_server_is_left_alone(server):
    for _ in range(5):
        server.run()

    assert server.restarts() == []


def test_the_check_has_its_own_time_limit(server):
    server.run()

    # /health/ready bounds a hanging query, not a connection that cannot be opened.
    curl = next(line for line in server.calls.read_text().splitlines() if line.startswith("curl"))
    assert re.search(r"--max-time 5\b", curl)
    assert curl.endswith("http://127.0.0.1:8000/health/ready")


def test_restarts_after_three_failed_checks_in_a_row(server):
    server.ready = False

    assert "(1/3)" in server.run()
    assert "(2/3)" in server.run()
    assert server.restarts() == []
    assert "restarting bottlemap-api" in server.run()

    calls = server.calls.read_text().splitlines()
    assert calls[-2:] == ["systemctl reset-failed bottlemap-api", "systemctl restart bottlemap-api"]


def test_a_passing_check_resets_the_count(server):
    server.ready = False
    server.run()
    server.run()
    server.ready = True
    server.run()
    server.ready = False
    server.run()
    server.run()

    assert server.restarts() == []


def test_restarts_at_most_once_per_cooldown(server):
    server.ready = False
    for _ in range(3):
        server.run()
    assert len(server.restarts()) == 1

    # The database is still down: three more failures do not restart again within 10 minutes.
    for _ in range(3):
        output = server.run()
    assert "not restarting: last restart was" in output
    assert len(server.restarts()) == 1

    (server.state_dir / "last-restart").write_text(str(int(time.time()) - 601))
    server.run()
    assert len(server.restarts()) == 2


def test_recovers_a_unit_that_gave_up_after_too_many_failed_starts(server):
    server.ready = False
    server.state = "failed"
    for _ in range(3):
        server.run()

    assert server.restarts() == ["systemctl restart bottlemap-api"]


def test_a_service_stopped_on_purpose_stays_stopped(server):
    server.ready = False
    server.state = "inactive"
    for _ in range(5):
        server.run()

    assert server.restarts() == []
    assert "curl" not in server.calls.read_text()


def test_a_broken_state_file_counts_from_zero(server):
    server.ready = False
    server.state_dir.mkdir()
    (server.state_dir / "failures").write_text("garbage")

    assert "(1/3)" in server.run()


def test_skips_the_check_while_a_deployment_holds_the_lock(server):
    server.ready = False
    server.run()
    server.run()
    server.lock_file.touch()
    with server.lock_file.open() as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        assert "deployment in progress" in server.run()

    # deploy.sh restarts and checks the API itself; the count starts again after it.
    assert "(1/3)" in server.run()
    assert server.restarts() == []


def test_checks_as_usual_when_no_deployment_holds_the_lock(server):
    server.lock_file.touch()
    server.lock_file.chmod(0o444)  # read-only is enough: the file belongs to the deploying user
    server.ready = False

    assert "(1/3)" in server.run()


def test_the_units_run_the_script_every_minute():
    service = (DEPLOY_DIR / "bottlemap-api-watchdog.service").read_text()
    timer = (DEPLOY_DIR / "bottlemap-api-watchdog.timer").read_text()

    assert "ExecStart=/home/ubuntu/swpp-2026-project-team-19/backend/deploy/watchdog.sh" in service
    assert "StateDirectory=bottlemap-api-watchdog" in service
    assert "OnUnitActiveSec=1min" in timer
    assert os.access(SCRIPT, os.X_OK)
