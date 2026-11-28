import subprocess
from pathlib import Path

from fastapi.testclient import TestClient
from sqlalchemy.exc import OperationalError

from app.core import version
from app.db.session import get_engine, get_session_factory
from app.main import app

BACKEND_DIR = Path(__file__).resolve().parents[1]


def test_health_reports_the_checked_out_commit():
    head = subprocess.run(
        ["git", "rev-parse", "HEAD"], cwd=BACKEND_DIR, capture_output=True, text=True, check=True
    ).stdout.strip()

    body = TestClient(app).get("/health").json()

    assert body["status"] == "ok"
    assert len(body["version"]) >= 7 and head.startswith(body["version"])


def test_version_is_null_without_a_git_checkout(tmp_path, monkeypatch):
    assert version.read_commit(tmp_path) is None

    monkeypatch.setattr(version, "BACKEND_DIR", tmp_path)
    version.get_version.cache_clear()
    try:
        assert TestClient(app).get("/health").json() == {"status": "ok", "version": None}
    finally:
        version.get_version.cache_clear()


def test_version_is_null_when_git_is_missing(monkeypatch):
    def no_git(*args, **kwargs):
        raise FileNotFoundError("git")

    monkeypatch.setattr(subprocess, "run", no_git)

    assert version.read_commit(BACKEND_DIR) is None


def test_ready_when_the_database_answers(client):
    response = client.get("/health/ready")

    assert response.status_code == 200
    assert response.json()["status"] == "ok"


class BrokenSession:
    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False

    def execute(self, statement):
        raise OperationalError("SELECT 1", {}, Exception("connection refused"))


def test_not_ready_when_the_database_fails(caplog):
    app.dependency_overrides[get_session_factory] = lambda: BrokenSession
    try:
        response = TestClient(app).get("/health/ready")
    finally:
        app.dependency_overrides.pop(get_session_factory, None)

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "DATABASE_UNAVAILABLE"
    assert "Readiness check failed: OperationalError" in caplog.text
    # /health stays up: it checks only the process.
    assert TestClient(app).get("/health").status_code == 200


def test_not_ready_without_database_settings(monkeypatch):
    for name in ("POSTGRES_HOST", "POSTGRES_USER", "POSTGRES_PASSWORD", "POSTGRES_DATABASE"):
        monkeypatch.delenv(name, raising=False)
    get_engine.cache_clear()
    try:
        response = TestClient(app).get("/health/ready")
    finally:
        get_engine.cache_clear()

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "DATABASE_UNAVAILABLE"
