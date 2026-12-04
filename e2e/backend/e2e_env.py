"""The settings every E2E backend process shares, and the checks that keep it away from real services.

The E2E run never reads backend/.env as a whole: that file may hold API keys (Gemini, OpenRouter, NTS,
CLOVA, Discord). Only the PostgreSQL connection (host, port, user, password, sslmode) is taken from it,
or from E2E_POSTGRES_* in the environment, and the database is always a separate one whose name ends
with `_e2e` on a local host. Everything else is set here, so a key in .env can never reach these runs.
"""

import base64
import os
import sys
from pathlib import Path

E2E_DIR = Path(__file__).resolve().parents[1]
REPO_DIR = E2E_DIR.parent
BACKEND_DIR = REPO_DIR / "backend"
RUN_DIR = E2E_DIR / ".run"

DEFAULT_DATABASE = "bottlemap_e2e"
LOCAL_HOSTS = {"localhost", "127.0.0.1", "::1"}
CONNECTION_NAMES = ("POSTGRES_HOST", "POSTGRES_PORT", "POSTGRES_USER", "POSTGRES_PASSWORD", "POSTGRES_SSLMODE")

# Settings that would call an outside service, or that change what the run tests. They are removed from the
# environment before the app is imported, whatever the shell or .env says.
CLEARED = (
    "GEMINI_API_KEY",
    "OPENROUTER_API_KEY",
    "OPENROUTER_EXTRACTION_MODEL",
    "OPENROUTER_FALLBACK_MODELS",
    "EXTRACTION_DIRECT_MODEL",
    "EXTRACTION_MODE",
    "CLOVA_OCR_INVOKE_URL",
    "CLOVA_OCR_SECRET",
    "NTS_SERVICE_KEY",
    "DISCORD_ADMIN_WEBHOOK_URL",
    "KAKAO_JAVASCRIPT_KEY",
    "S3_BUCKET",
    "MATCHING_LLM_ENABLED",
    "EMBEDDING_ENABLED",
    "SEARCH_SIMILAR_ENABLED",
    "OWNER_WEB_DIR",
    "POSTGRES_TEST_DATABASE",
)

sys.path.insert(0, str(BACKEND_DIR))


def _dotenv(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    if not path.is_file():
        return values
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        name, value = line.split("=", 1)
        value = value.split(" #", 1)[0].strip().strip('"').strip("'")
        values[name.strip()] = value
    return values


def _fernet_key() -> str:
    return base64.urlsafe_b64encode(os.urandom(32)).decode("ascii")


def configure() -> str:
    """Set the environment of an E2E backend process and return the database name. Exits on an unsafe setting."""
    dotenv = _dotenv(BACKEND_DIR / ".env")
    for name in CONNECTION_NAMES:
        value = os.getenv(f"E2E_{name}") or dotenv.get(name)
        if value:
            os.environ[name] = value
        else:
            os.environ.pop(name, None)

    host = os.getenv("POSTGRES_HOST", "")
    if host not in LOCAL_HOSTS and not host.startswith("/"):
        sys.exit(f"E2E runs only against a local PostgreSQL; POSTGRES_HOST is {host!r}. Set E2E_POSTGRES_HOST.")

    database = os.getenv("E2E_POSTGRES_DATABASE", DEFAULT_DATABASE)
    if not database.endswith("_e2e"):
        sys.exit(f"The E2E database name must end with '_e2e', got {database!r}")
    os.environ["POSTGRES_DATABASE"] = database

    for name in CLEARED:
        os.environ.pop(name, None)
    os.environ.update(
        {
            "MENU_EXTRACTOR": "mock",
            "IMAGE_STORAGE": "local",
            "IMAGE_STORAGE_DIR": str(RUN_DIR / "images"),
            "TEMP_AUTH_ENABLED": "false",
            "MATCHING_LLM_ENABLED": "false",
            "EMBEDDING_ENABLED": "false",
            "SEARCH_SIMILAR_ENABLED": "false",
            "OWNER_WEB_DIR": str(REPO_DIR / "owner-web" / "dist"),
        }
    )
    # The stored business numbers only live as long as the E2E database, which every test resets.
    os.environ.setdefault("BUSINESS_NUMBER_ENCRYPTION_KEYS", _fernet_key())
    os.environ.setdefault("BUSINESS_NUMBER_HMAC_KEY", _fernet_key())
    return database
