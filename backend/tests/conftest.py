"""Shared fixtures for tests that need PostgreSQL.

Tests that use `db_session` or `client` run against the database named by
POSTGRES_TEST_DATABASE (same host and credentials as the app). When it is not set,
those tests are skipped and the rest still run:

    uv run --env-file .env pytest

The schema is rebuilt from the Alembic migrations once per test run, and every test
runs inside a transaction that is rolled back afterwards.
"""

import os
from collections.abc import Iterator
from contextlib import nullcontext
from pathlib import Path

import pytest
from alembic import command
from alembic.config import Config
from fastapi.testclient import TestClient
from sqlalchemy import Engine, create_engine, text
from sqlalchemy.orm import Session

BACKEND_DIR = Path(__file__).resolve().parents[1]


@pytest.fixture(autouse=True)
def roomy_menu_photo_limit(monkeypatch: pytest.MonkeyPatch) -> None:
    """Keep the daily menu photo limit (I5-A2) out of the way of tests that are not about it.

    The limiter is one per process and temporary-login tokens all share one `sub` (spec 3.11.14), so
    with the real limit of 30 the uploads of the whole test run would add up and later tests would get
    `429`. Tests of the limit build their own limiter or set MENU_PHOTO_DAILY_LIMIT themselves.
    """
    monkeypatch.setenv("MENU_PHOTO_DAILY_LIMIT", "1000000")


@pytest.fixture(autouse=True)
def mock_extractor(monkeypatch: pytest.MonkeyPatch) -> Iterator[None]:
    """Use the mock extractor, no LLM matching layer, no embedding step and no similar-products search
    step even when .env selects gemini or turns them on, so no test calls the real API and matching and
    search results do not depend on .env.

    Tests that need other settings set them on top of this.
    """
    from app.api.deps import get_matching_llm_layer, get_menu_extractor
    from app.matching.embedding import get_embedding_step
    from app.services.search_similar import get_similar_products

    monkeypatch.setenv("MENU_EXTRACTOR", "mock")
    monkeypatch.delenv("GEMINI_API_KEY", raising=False)
    # the hybrid adapter tests fake prompt v1 answers; the prompt v2 tests ask for v2 themselves
    monkeypatch.delenv("EXTRACTION_HYBRID_PROMPT", raising=False)
    for name in ("MATCHING_LLM_ENABLED", "MATCHING_LLM_MAX_CALLS", "MATCHING_LLM_M3B_ENABLED", "MATCHING_LLM_MODE"):
        monkeypatch.delenv(name, raising=False)
    for name in ("EMBEDDING_ENABLED", "EMBEDDING_MODEL", "EMBEDDING_MIN_SIMILARITY"):
        monkeypatch.delenv(name, raising=False)
    for name in ("SEARCH_SIMILAR_ENABLED", "SEARCH_SIMILAR_MIN_SIMILARITY"):
        monkeypatch.delenv(name, raising=False)
    get_menu_extractor.cache_clear()
    get_matching_llm_layer.cache_clear()
    get_embedding_step.cache_clear()
    get_similar_products.cache_clear()
    yield
    get_menu_extractor.cache_clear()
    get_matching_llm_layer.cache_clear()
    get_embedding_step.cache_clear()
    get_similar_products.cache_clear()


@pytest.fixture(autouse=True)
def no_startup_recovery(monkeypatch: pytest.MonkeyPatch) -> None:
    """Tests that start the app (`with TestClient(app)`) must not resume imports in the database
    configured in .env; test_import_recovery.py calls the recovery directly."""
    monkeypatch.setattr("app.main.recover_unfinished_imports", lambda: None)


@pytest.fixture(autouse=True)
def business_number_keys(monkeypatch: pytest.MonkeyPatch) -> Iterator[None]:
    """The test keys for stored business numbers, whatever .env sets. Tests that change them clear the cache."""
    from app.core.business_number_crypto import ENCRYPTION_KEYS_ENV, HMAC_KEY_ENV, get_business_number_cipher
    from tests.crypto_support import TEST_BUSINESS_NUMBER_ENCRYPTION_KEY, TEST_BUSINESS_NUMBER_HMAC_KEY

    monkeypatch.setenv(ENCRYPTION_KEYS_ENV, TEST_BUSINESS_NUMBER_ENCRYPTION_KEY)
    monkeypatch.setenv(HMAC_KEY_ENV, TEST_BUSINESS_NUMBER_HMAC_KEY)
    get_business_number_cipher.cache_clear()
    yield
    get_business_number_cipher.cache_clear()


@pytest.fixture(autouse=True)
def no_nts_key(monkeypatch: pytest.MonkeyPatch) -> None:
    """Never call the NTS business check, even when .env has its key; tests fake the verifier."""
    monkeypatch.delenv("NTS_SERVICE_KEY", raising=False)


@pytest.fixture(autouse=True)
def no_discord_webhook(monkeypatch: pytest.MonkeyPatch) -> Iterator[None]:
    """Never post to Discord, even when .env has the webhook; tests that need notices fake the notifier."""
    from app.api.deps import get_admin_notifier

    monkeypatch.delenv("DISCORD_ADMIN_WEBHOOK_URL", raising=False)
    get_admin_notifier.cache_clear()
    yield
    get_admin_notifier.cache_clear()


@pytest.fixture(scope="session")
def db_engine() -> Iterator[Engine]:
    test_database = os.getenv("POSTGRES_TEST_DATABASE")
    if not test_database:
        pytest.skip("POSTGRES_TEST_DATABASE is not set")
    # The schema is dropped below, so never point this at a development database.
    if not test_database.endswith("_test"):
        pytest.exit(f"POSTGRES_TEST_DATABASE must end with '_test', got {test_database!r}", returncode=1)

    # Alembic's env.py and get_database_url() read POSTGRES_DATABASE.
    with pytest.MonkeyPatch.context() as patch:
        patch.setenv("POSTGRES_DATABASE", test_database)
        from app.core.config import get_database_url

        engine = create_engine(get_database_url())
        with engine.begin() as conn:
            conn.execute(text("DROP SCHEMA public CASCADE"))
            conn.execute(text("CREATE SCHEMA public"))
        command.upgrade(Config(str(BACKEND_DIR / "alembic.ini")), "head")

    yield engine
    engine.dispose()


@pytest.fixture
def db_session(db_engine: Engine) -> Iterator[Session]:
    """A session whose changes, including commits made by the code under test, are rolled back."""
    with db_engine.connect() as conn:
        transaction = conn.begin()
        session = Session(bind=conn, join_transaction_mode="create_savepoint")
        try:
            yield session
        finally:
            session.close()
            transaction.rollback()


TEST_JWT_SECRET = "test-secret-for-temporary-auth-0123456789"


@pytest.fixture
def client(db_session: Session) -> Iterator[TestClient]:
    """API client whose requests use `db_session`."""
    from app.db.session import get_serializable_session_factory, get_session, get_session_factory
    from app.main import app

    app.dependency_overrides[get_session] = lambda: db_session
    # Background work (run by TestClient right after the response) uses the same session.
    app.dependency_overrides[get_session_factory] = lambda: (lambda: nullcontext(db_session))
    app.dependency_overrides[get_serializable_session_factory] = lambda: (lambda: nullcontext(db_session))
    try:
        yield TestClient(app)
    finally:
        app.dependency_overrides.pop(get_session, None)
        app.dependency_overrides.pop(get_session_factory, None)
        app.dependency_overrides.pop(get_serializable_session_factory, None)


@pytest.fixture
def token_for(client: TestClient, monkeypatch: pytest.MonkeyPatch):
    """Issue a temporary-auth access token for a user type: token_for("operator")."""
    monkeypatch.setenv("TEMP_AUTH_ENABLED", "true")
    monkeypatch.setenv("TEMP_AUTH_JWT_SECRET", TEST_JWT_SECRET)

    def issue(user_type: str) -> str:
        monkeypatch.setenv("TEMP_AUTH_USER_TYPE", user_type)
        return client.post("/api/auth/temp-login").json()["accessToken"]

    return issue


@pytest.fixture
def supabase(monkeypatch: pytest.MonkeyPatch) -> Iterator["SupabaseTokens"]:
    """Supabase login served from memory: SUPABASE_URL is set and the API reads signing keys from a fake JWKS."""
    from app.adapters.auth_keys import JwksSigningKeyProvider
    from app.core.security import get_signing_key_provider_factory
    from app.main import app
    from tests.auth_support import SUPABASE_TEST_URL, SupabaseTokens

    monkeypatch.setenv("SUPABASE_URL", SUPABASE_TEST_URL)
    monkeypatch.delenv("SUPABASE_JWT_AUDIENCE", raising=False)
    monkeypatch.delenv("SUPABASE_JWT_ALGORITHMS", raising=False)
    tokens = SupabaseTokens()
    provider = JwksSigningKeyProvider(tokens.jwks)

    def provider_for(jwks_url: str) -> JwksSigningKeyProvider:
        tokens.requested_jwks_urls.append(jwks_url)
        return provider

    app.dependency_overrides[get_signing_key_provider_factory] = lambda: provider_for
    try:
        yield tokens
    finally:
        app.dependency_overrides.pop(get_signing_key_provider_factory, None)


@pytest.fixture
def image_storage(tmp_path: Path) -> Iterator["LocalImageStorage"]:
    """Image storage in a temporary directory, used by the API instead of the configured one."""
    from app.adapters.storage import LocalImageStorage
    from app.api.deps import get_image_storage
    from app.main import app

    storage = LocalImageStorage(tmp_path / "images")
    app.dependency_overrides[get_image_storage] = lambda: storage
    try:
        yield storage
    finally:
        app.dependency_overrides.pop(get_image_storage, None)
