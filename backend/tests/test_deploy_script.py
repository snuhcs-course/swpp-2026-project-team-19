"""deploy/deploy.sh on a throwaway clone, with fake uv, sudo and curl on PATH.

Each commit in the clone carries files that tell the fakes what to do: `ready` (whether the API
started from it answers /health/ready), `revision` (the migration head) and `fail-migrations`.
"""

import fcntl
import os
import shutil
import stat
import subprocess
from pathlib import Path

import pytest

SCRIPT = Path(__file__).resolve().parents[1] / "deploy" / "deploy.sh"

FAKE_UV = r"""
echo "uv $*" >>"$CALLS"
case "$*" in
	*"alembic current"*) [[ -f "$DB_REVISION" ]] && echo "$(cat "$DB_REVISION") (head)" ;;
	*"alembic upgrade"*)
		[[ -f fail-migrations ]] && exit 1
		cp revision "$DB_REVISION" ;;
esac
exit 0
"""
# `systemctl restart` starts the code checked out now: its `ready` file decides what curl sees.
# `ready` = crash is code that dies at start-up until systemd hits the start limit and refuses
# every start until `reset-failed`.
FAKE_SUDO = r"""
echo "sudo $*" >>"$CALLS"
case "$*" in
	"systemctl restart bottlemap-api")
		[[ -f "$START_LIMIT_HIT" ]] && exit 1
		cp ready "$RUNNING_READY"
		[[ "$(cat ready)" == crash ]] && touch "$START_LIMIT_HIT"
		exit 0 ;;
	"systemctl reset-failed bottlemap-api") rm -f "$START_LIMIT_HIT" ;;
	journalctl*) echo "fake service log" ;;
esac
"""
FAKE_CURL = r"""
echo "curl $*" >>"$CALLS"
[[ -z "${DATABASE_DOWN:-}" && "$(cat "$RUNNING_READY" 2>/dev/null)" == yes ]]
"""


def git(cwd: Path, *args: str) -> str:
    return subprocess.run(["git", *args], cwd=cwd, capture_output=True, text=True, check=True).stdout.strip()


class Server:
    def __init__(self, tmp_path: Path) -> None:
        self.tmp = tmp_path
        self.calls = tmp_path / "calls"
        self.lock_file = tmp_path / "deploy.lock"
        self.env = {
            **os.environ,
            # deploy.sh puts $HOME/.local/bin first; keep a real uv there out of the way.
            "HOME": str(tmp_path / "home"),
            "GIT_AUTHOR_NAME": "test",
            "GIT_AUTHOR_EMAIL": "test@example.test",
            "GIT_COMMITTER_NAME": "test",
            "GIT_COMMITTER_EMAIL": "test@example.test",
            "GIT_CONFIG_NOSYSTEM": "1",
            "CALLS": str(self.calls),
            "DB_REVISION": str(tmp_path / "db-revision"),
            "RUNNING_READY": str(tmp_path / "running-ready"),
            "START_LIMIT_HIT": str(tmp_path / "start-limit-hit"),
            "DEPLOY_LOCK_FILE": str(self.lock_file),
            "DEPLOY_READY_WAIT_SECONDS": "2",
        }
        bin_dir = self.bin = tmp_path / "bin"
        bin_dir.mkdir()
        for name, body in (("uv", FAKE_UV), ("sudo", FAKE_SUDO), ("curl", FAKE_CURL)):
            path = bin_dir / name
            path.write_text(f"#!/usr/bin/env bash\n{body}")
            path.chmod(path.stat().st_mode | stat.S_IXUSR)
        self.env["PATH"] = f"{bin_dir}:{os.environ['PATH']}"

        origin = tmp_path / "origin.git"
        subprocess.run(["git", "init", "-q", "--bare", "-b", "main", str(origin)], check=True)
        self.work = tmp_path / "work"
        subprocess.run(["git", "clone", "-q", str(origin), str(self.work)], check=True, env=self.env)
        (self.work / "backend" / "deploy").mkdir(parents=True)
        shutil.copy(SCRIPT, self.work / "backend" / "deploy" / "deploy.sh")
        self.commit("first", ready="yes", revision="r1")

        self.clone = tmp_path / "server"
        subprocess.run(["git", "clone", "-q", str(origin), str(self.clone)], check=True, env=self.env)
        self.backend = self.clone / "backend"
        # The server is running the first commit, migrated.
        (tmp_path / "running-ready").write_text("yes")
        (tmp_path / "db-revision").write_text("r1")
        self.first = self.head()

    def commit(self, message: str, *, ready: str, revision: str, fail_migrations: bool = False) -> str:
        backend = self.work / "backend"
        (backend / "ready").write_text(ready)
        (backend / "revision").write_text(revision)
        (backend / "message").write_text(message)  # every commit changes something
        failing = backend / "fail-migrations"
        if fail_migrations:
            failing.write_text("")
        elif failing.exists():
            failing.unlink()
        self._git(self.work, "add", "-A")
        self._git(self.work, "commit", "-q", "-m", message)
        self._git(self.work, "push", "-q", "origin", "main")
        return self._git(self.work, "rev-parse", "HEAD")

    def _git(self, cwd: Path, *args: str) -> str:
        result = subprocess.run(["git", *args], cwd=cwd, capture_output=True, text=True, check=True, env=self.env)
        return result.stdout.strip()

    def branch(self) -> str:
        return self._git(self.clone, "symbolic-ref", "--short", "HEAD")

    def head(self) -> str:
        return self._git(self.clone, "rev-parse", "HEAD")

    def deploy(self, **env: str) -> subprocess.CompletedProcess[str]:
        return self.deploy_branch("main", **env)

    def deploy_branch(self, branch: str, **env: str) -> subprocess.CompletedProcess[str]:
        self.calls.write_text("")
        return subprocess.run(
            ["bash", str(self.backend / "deploy" / "deploy.sh"), branch],
            env={**self.env, **env},
            capture_output=True,
            text=True,
        )

    def restarts(self) -> int:
        return self.calls.read_text().splitlines().count("sudo systemctl restart bottlemap-api")


@pytest.fixture
def server(tmp_path: Path) -> Server:
    return Server(tmp_path)


def test_a_ready_deployment_keeps_the_new_commit(server):
    new = server.commit("good", ready="yes", revision="r2")

    result = server.deploy()

    assert result.returncode == 0, result.stderr
    assert "==> ready" in result.stdout
    assert server.head() == new
    assert server.restarts() == 1


def test_the_readiness_check_has_its_own_time_limit(server):
    server.commit("good", ready="yes", revision="r1")

    server.deploy()

    curl = next(line for line in server.calls.read_text().splitlines() if line.startswith("curl"))
    assert "--max-time 5" in curl
    assert curl.endswith("http://127.0.0.1:8000/health/ready")


def test_rolls_back_when_the_new_commit_is_not_ready(server):
    server.commit("broken", ready="no", revision="r1")

    result = server.deploy()

    assert result.returncode == 1
    assert "deployment failed: readiness" in result.stderr
    assert "fake service log" in result.stderr
    assert "rolled back and ready" in result.stderr
    assert (server.branch(), server.head()) == ("main", server.first)
    # Restarted once with the new commit and once with the previous one, which is running now.
    assert server.restarts() == 2
    assert (server.tmp / "running-ready").read_text() == "yes"
    # No migration ran, so there is nothing to warn about.
    assert "migrations are not rolled back" not in result.stderr


def test_rolls_back_after_the_new_commit_hit_the_start_limit(server):
    server.commit("crashes at start-up", ready="crash", revision="r1")

    result = server.deploy()

    assert result.returncode == 1
    assert "rolled back and ready" in result.stderr, result.stderr
    assert server.head() == server.first
    assert (server.tmp / "running-ready").read_text() == "yes"


def test_a_deployment_starts_a_unit_that_hit_the_start_limit(server):
    (server.tmp / "start-limit-hit").touch()
    new = server.commit("good", ready="yes", revision="r1")

    result = server.deploy()

    assert result.returncode == 0, result.stderr
    assert server.head() == new


def test_says_so_when_systemd_refuses_the_restart(server):
    server.commit("good", ready="yes", revision="r1")
    # A refusal that reset-failed does not clear.
    (server.bin / "sudo").write_text(
        '#!/usr/bin/env bash\necho "sudo $*" >>"$CALLS"\n[[ "$*" == "systemctl restart bottlemap-api" ]] && exit 1\nexit 0\n'
    )

    result = server.deploy()

    assert result.returncode == 1
    assert "deployment failed: restart" in result.stderr
    assert "systemctl refused to start the previous commit" in result.stderr
    assert server.head() == server.first


def test_a_rollback_from_another_branch_leaves_main_alone(server):
    server._git(server.work, "checkout", "-q", "-b", "feature")
    feature = server.commit("feature", ready="yes", revision="r1")
    server._git(server.work, "push", "-q", "origin", "feature")
    assert server.deploy_branch("feature").returncode == 0
    server._git(server.work, "checkout", "-q", "main")
    broken = server.commit("broken", ready="no", revision="r1")

    result = server.deploy()

    assert result.returncode == 1
    assert (server.branch(), server.head()) == ("feature", feature)
    # main stays at origin's commit, never at feature's, so the next deployment fast-forwards.
    assert server._git(server.clone, "rev-parse", "main") == broken
    fixed = server.commit("fixed", ready="yes", revision="r1")
    assert server.deploy().returncode == 0
    assert (server.branch(), server.head()) == ("main", fixed)


def test_the_next_deployment_fast_forwards_after_a_rollback(server):
    server.commit("broken", ready="no", revision="r1")
    server.deploy()
    fixed = server.commit("fixed", ready="yes", revision="r1")

    result = server.deploy()

    assert result.returncode == 0, result.stderr
    assert server.head() == fixed


def test_rolls_back_when_the_migrations_fail(server):
    server.commit("bad migration", ready="yes", revision="r2", fail_migrations=True)

    result = server.deploy()

    assert result.returncode == 1
    assert "deployment failed: migrations" in result.stderr
    assert server.head() == server.first
    # Only the rollback restarts: the new code never ran.
    assert server.restarts() == 1
    assert "migrations are not rolled back" not in result.stderr


def test_warns_that_migrations_stay_after_a_rollback(server):
    server.commit("migrated but broken", ready="no", revision="r2")

    result = server.deploy()

    assert result.returncode == 1
    assert server.head() == server.first
    assert "the database stays at r2, r1 before" in result.stderr


def test_says_so_when_the_previous_commit_is_not_ready_either(server):
    server.commit("broken", ready="no", revision="r1")
    result = server.deploy(DATABASE_DOWN="yes")  # no commit answers

    assert result.returncode == 1
    assert "the previous commit is not ready either" in result.stderr
    assert server.head() == server.first


def test_nothing_to_roll_back_without_a_new_commit(server):
    (server.tmp / "running-ready").write_text("no")
    (server.backend / "ready").write_text("no")

    result = server.deploy()

    assert result.returncode == 1
    assert "no new commit to roll back from" in result.stderr
    assert server.head() == server.first
    assert server.restarts() == 1


def test_waits_for_another_deployment_and_then_gives_up(server):
    server.commit("good", ready="yes", revision="r1")
    server.lock_file.touch()

    with server.lock_file.open() as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        result = server.deploy(DEPLOY_LOCK_WAIT_SECONDS="1")

    assert result.returncode == 1
    assert "another deployment has held" in result.stderr
    assert server.head() == server.first
    assert server.calls.read_text() == ""
