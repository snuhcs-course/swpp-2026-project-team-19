"""The API for the E2E run: the real app on the E2E database, with no outside service.

    cd backend
    SUPABASE_URL=http://127.0.0.1:54399 E2E_API_PORT=18000 uv run python ../e2e/backend/serve.py

Playwright starts it (e2e/playwright.config.ts). What differs from a deployed server, and why:

- Sign-in: SUPABASE_URL must be the local Supabase stub (e2e/stub/supabase.mjs). The API reads the stub's
  public keys from `{SUPABASE_URL}/auth/v1/.well-known/jwks.json` exactly as it reads Supabase's, so the
  token check itself is not replaced.
- Menu photos: MENU_EXTRACTOR=mock and local image storage (e2e_env.configure).
- NTS business check: the API calls a fixed URL (api.odcloud.kr) when NTS_SERVICE_KEY is set, so the key is
  never set here, and `get_business_verifier` is overridden with `E2eBusinessVerifier`, the way backend
  tests fake it. No server code changes.
- Certificate OCR (CLOVA): left unset, so the API answers 503 OCR_UNAVAILABLE and the tests use manual entry.

The request log (one line per request) goes to e2e/.run/api-requests.log; warnings and errors stay in the output.
"""

import logging
import os
import sys
from datetime import date
from urllib.parse import urlsplit

from e2e_env import LOCAL_HOSTS, RUN_DIR, configure

configure()

supabase_url = os.getenv("SUPABASE_URL", "")
if urlsplit(supabase_url).hostname not in LOCAL_HOSTS:
    sys.exit(f"SUPABASE_URL must be the local Supabase stub, got {supabase_url!r}")
os.environ.setdefault("SUPABASE_PUBLISHABLE_KEY", "e2e-publishable-key")

import uvicorn  # noqa: E402

from app.core.request_log import HANDLER_NAME, REQUEST_LOGGER  # noqa: E402

# One line per request goes to e2e/.run/api-requests.log instead of the test output. Set before the app is
# imported: install_request_logger then keeps this handler, which has its name, and adds no stderr one.
# Appending, because uvicorn's logging setup closes existing handlers and a closed "w" handler never reopens.
RUN_DIR.mkdir(parents=True, exist_ok=True)
(RUN_DIR / "api-requests.log").write_text("", encoding="utf-8")
request_log = logging.FileHandler(RUN_DIR / "api-requests.log", mode="a", encoding="utf-8")
request_log.name = HANDLER_NAME
request_log.setFormatter(logging.Formatter("%(message)s"))
logging.getLogger(REQUEST_LOGGER).addHandler(request_log)

from app.adapters.business_verification import BusinessCheck  # noqa: E402
from app.api.deps import get_business_verifier  # noqa: E402
from app.main import app  # noqa: E402
from app.models import BusinessStatus  # noqa: E402


class E2eBusinessVerifier:
    """Stands in for the NTS check: every number the API lets through (valid check digit, past opening date)
    matches, as an active business."""

    def verify(self, business_registration_number: str, representative_name: str, opening_date: date) -> BusinessCheck:
        return BusinessCheck(matched=True, business_status=BusinessStatus.ACTIVE)


app.dependency_overrides[get_business_verifier] = lambda: E2eBusinessVerifier()

if __name__ == "__main__":
    uvicorn.run(app, host="127.0.0.1", port=int(os.getenv("E2E_API_PORT", "18000")), log_level="warning")
