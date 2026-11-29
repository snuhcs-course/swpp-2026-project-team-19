"""MENU_EXTRACTOR=off, the kill switch for AI menu extraction (I5-P40, DEPLOY.md section 7).

New photo uploads answer `503 MENU_IMPORT_DISABLED` after the auth, permission and bar checks and
store nothing; owner applications are approved without their first menu import; the start-up
recovery leaves unfinished imports alone. The other import APIs and direct menu entry still work.
"""

import logging
from contextlib import nullcontext

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import func, select

import app.main
from app.api import deps
from app.main import recover_unfinished_imports
from app.models import BarOwner, BarOwnerApplicationMenuImage, ImportStatus, MenuImport, UserType
from app.services.request_limits import InMemoryDailyLimiter
from tests.factories import make_application, make_bar, make_user
from tests.review_support import upload_sample_review, valid_body
from tests.test_import_recovery import new_import
from tests.test_menu_edit_api import add, bar, glenfiddich, make_glenfiddich_18, menu_of, operator, option  # noqa: F401
from tests.test_menu_import_upload_api import JPEG, upload
from tests.test_owner_application_review_api import (
    APPLICANT_SUBJECT,
    OPERATOR_SUBJECT,
    approve,
    imports_of,
    with_stored_photos,
)


def turn_off(monkeypatch) -> None:
    monkeypatch.setenv("MENU_EXTRACTOR", "off")
    deps.get_menu_extractor.cache_clear()


@pytest.fixture
def off(monkeypatch):
    turn_off(monkeypatch)


class CountingLimiter(InMemoryDailyLimiter):
    def __init__(self) -> None:
        super().__init__()
        self.acquired = 0

    def acquire_units(self, *args, **kwargs):
        self.acquired += 1
        return super().acquire_units(*args, **kwargs)


@pytest.fixture
def limiter():
    counting = CountingLimiter()
    app.main.app.dependency_overrides[deps.get_request_limiter] = lambda: counting
    yield counting
    app.main.app.dependency_overrides.pop(deps.get_request_limiter, None)


def import_count(db_session) -> int:
    return db_session.scalar(select(func.count()).select_from(MenuImport))


def stored_files(storage) -> list:
    return sorted(path for path in storage.root.rglob("*") if path.is_file()) if storage.root.exists() else []


def test_off_selects_no_extractor(off):
    assert deps.get_menu_extractor() is None


def test_an_unknown_value_names_off_among_the_supported_ones(monkeypatch):
    monkeypatch.setenv("MENU_EXTRACTOR", "of")
    deps.get_menu_extractor.cache_clear()

    with pytest.raises(RuntimeError, match="supported: mock, gemini, openrouter, off"):
        deps.get_menu_extractor()


def test_the_server_starts_with_extraction_off(off):
    with TestClient(app.main.app) as client:
        assert client.get("/health").status_code == 200


# ---- POST /api/bars/{barId}/menu-imports ----


def test_an_upload_is_refused_and_stores_nothing(client, db_session, image_storage, operator, off, limiter):
    bar = make_bar(db_session, "Seorosang")

    response = upload(client, bar.id, operator)

    assert response.status_code == 503
    error = response.json()["error"]
    assert error["code"] == "MENU_IMPORT_DISABLED"
    assert "직접 입력" in error["message"]
    assert import_count(db_session) == 0
    assert stored_files(image_storage) == []
    # Not counted against the caller's daily photo limit.
    assert limiter.acquired == 0


def test_auth_permission_and_bar_come_first(client, db_session, image_storage, token_for, off):
    bar = make_bar(db_session, "Seorosang")
    customer = {"Authorization": f"Bearer {token_for('customer')}"}

    assert upload(client, bar.id, {}).status_code == 401
    assert upload(client, bar.id, customer).json()["error"]["code"] == "FORBIDDEN"
    operator_headers = {"Authorization": f"Bearer {token_for('operator')}"}
    missing = "99999999-9999-4999-8999-999999999999"
    assert upload(client, missing, operator_headers).json()["error"]["code"] == "BAR_NOT_FOUND"


def test_a_retry_of_an_upload_accepted_before_is_refused_too(client, db_session, image_storage, operator, monkeypatch):
    bar = make_bar(db_session, "Seorosang")
    assert upload(client, bar.id, operator).status_code == 202
    turn_off(monkeypatch)

    response = upload(client, bar.id, operator)

    assert response.status_code == 503
    assert import_count(db_session) == 1


def test_uploads_work_again_once_it_is_on(client, db_session, image_storage, operator, monkeypatch):
    bar = make_bar(db_session, "Seorosang")
    turn_off(monkeypatch)
    assert upload(client, bar.id, operator).status_code == 503

    monkeypatch.setenv("MENU_EXTRACTOR", "mock")
    deps.get_menu_extractor.cache_clear()

    assert upload(client, bar.id, operator).status_code == 202


# ---- the other import APIs and direct entry ----


def test_an_import_made_before_can_still_be_read_and_canceled(
    client, db_session, image_storage, operator, monkeypatch
):
    bar = make_bar(db_session, "Seorosang")
    menu_import_id = upload(client, bar.id, operator).json()["menuImportId"]
    turn_off(monkeypatch)

    status = client.get(f"/api/menu-imports/{menu_import_id}", headers=operator)
    canceled = client.post(f"/api/menu-imports/{menu_import_id}/cancel", headers=operator)

    assert status.status_code == 200, status.text
    assert status.json()["status"] == "ready_for_review"
    assert canceled.status_code == 200, canceled.text
    db_session.expire_all()
    assert db_session.get(MenuImport, menu_import_id).status == ImportStatus.CANCELED


def test_an_import_made_before_can_still_be_reviewed_and_applied(
    client, db_session, image_storage, operator, glenfiddich, monkeypatch  # noqa: F811
):
    sample = upload_sample_review(client, db_session, operator, glenfiddich)
    turn_off(monkeypatch)

    response = client.post(
        f"/api/menu-imports/{sample.menu_import.id}/review-and-apply",
        headers=operator,
        json=valid_body(sample, glenfiddich),
    )

    assert response.status_code == 200, response.text
    db_session.expire_all()
    assert db_session.get(MenuImport, sample.menu_import.id).status == ImportStatus.APPLIED


def test_direct_entry_still_works(client, db_session, operator, bar, glenfiddich, off):  # noqa: F811
    eighteen = make_glenfiddich_18(db_session, glenfiddich)

    response = add(client, bar.id, {"menuVersion": 4, "productId": str(eighteen.id), "options": [option(32000)]}, operator)

    assert response.status_code == 201, response.text
    assert response.json()["menuVersion"] == 5
    assert response.json() == menu_of(client, bar, operator)


# ---- owner application approval ----


def test_an_application_is_approved_without_its_first_menu_import(client, db_session, image_storage, supabase, off):
    make_user(db_session, OPERATOR_SUBJECT, user_type=UserType.OPERATOR)
    applicant = make_user(db_session, APPLICANT_SUBJECT)
    bar = make_bar(db_session)
    application = make_application(db_session, applicant, bar)
    with_stored_photos(db_session, image_storage, application)

    response = approve(client, {"Authorization": f"Bearer {supabase.token(sub=OPERATOR_SUBJECT)}"}, application.id)

    assert response.status_code == 200, response.text
    assert response.json()["status"] == "approved"
    assert db_session.scalar(select(BarOwner).where(BarOwner.bar_id == bar.id)) is not None
    assert imports_of(db_session, bar.id) == []
    # The photos stay with the application and in storage, as when the bar already has an unfinished import.
    assert len(response.json()["menuPhotos"]) == 2
    keys = db_session.scalars(
        select(BarOwnerApplicationMenuImage.storage_key).where(
            BarOwnerApplicationMenuImage.application_id == application.id
        )
    ).all()
    assert len(keys) == 2 and all(image_storage.read(key) == JPEG for key in keys)


# ---- start-up recovery ----


def test_start_up_leaves_unfinished_imports_alone(db_session, image_storage, monkeypatch, caplog):
    menu_import = new_import(db_session, image_storage)
    monkeypatch.setattr(app.main, "get_session_factory", lambda: (lambda: nullcontext(db_session)))
    turn_off(monkeypatch)

    with caplog.at_level(logging.WARNING):
        assert recover_unfinished_imports() is None

    assert f"not recovering 1 unfinished menu imports: {menu_import.id}" in caplog.text
    db_session.refresh(menu_import)
    assert (menu_import.status, menu_import.recovery_count) == (ImportStatus.UPLOADED, 0)
