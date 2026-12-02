"""Closing a bar for good, reopening it, and the former owner's closed-bar card (API spec 3.21).

Who may call each route is also covered by test_route_permissions.py.
"""

from datetime import datetime, timedelta, timezone

import pytest
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError

from app.api import deps
from app.api.permissions import BarId, require_bar_manager
from app.main import app
from app.models import (
    Bar,
    BarChangeRequest,
    BarChangeRequestStatus,
    BarMenuItem,
    BarOwner,
    BarStatus,
    CheckReason,
    CheckStatus,
    ImportMode,
    ImportStatus,
    MenuImport,
    MenuItemCheck,
    MenuItemKind,
    UserType,
)
from app.services.menu_checks import raise_check
from tests.factories import make_application, make_bar, make_owner, make_user, publish_menu

OPERATOR_SUBJECT = "0b6b3f5e-6f1f-4c2a-9a55-6d3e2f1a7c10"
OWNER_SUBJECT = "5d1c2b3a-0000-4000-8000-000000000002"
NEXT_OWNER_SUBJECT = "5d1c2b3a-0000-4000-8000-000000000003"
MISSING_ID = "99999999-9999-4999-8999-999999999999"
NOW = datetime(2026, 12, 2, 9, tzinfo=timezone.utc)
clock = {"now": NOW}


@pytest.fixture(autouse=True)
def fixed_clock():
    clock["now"] = NOW
    app.dependency_overrides[deps.get_clock] = lambda: lambda: clock["now"]
    yield
    app.dependency_overrides.pop(deps.get_clock, None)


@pytest.fixture
def operator(db_session):
    return make_user(db_session, OPERATOR_SUBJECT, user_type=UserType.OPERATOR, email="op@example.com")


@pytest.fixture
def auth(supabase, operator):
    return {"Authorization": f"Bearer {supabase.token(sub=OPERATOR_SUBJECT)}"}


@pytest.fixture
def owner_user(db_session):
    return make_user(db_session, OWNER_SUBJECT, email="owner@example.com", display_name="김사장")


@pytest.fixture
def owner_auth(supabase, owner_user):
    return {"Authorization": f"Bearer {supabase.token(sub=OWNER_SUBJECT)}"}


@pytest.fixture
def bar(db_session):
    return make_bar(db_session, "관악 위스키 바")


@pytest.fixture
def ownership(db_session, bar, owner_user, operator):
    return make_owner(db_session, owner_user, bar, operator)


def close(client, headers, bar_id):
    return client.post(f"/api/bars/{bar_id}/close", headers=headers)


def reopen(client, headers, bar_id):
    return client.post(f"/api/bars/{bar_id}/reopen", headers=headers)


def error_of(response) -> tuple[int, str]:
    return response.status_code, response.json()["error"]["code"]


def my_bars(client, headers) -> dict:
    response = client.get("/api/me/bars", headers=headers)
    assert response.status_code == 200, response.text
    return response.json()


def card(bar, closed_at="2026-12-02T09:00:00Z") -> dict:
    return {"barId": str(bar.id), "name": bar.name, "closedAt": closed_at}


# ---- closing ----


def test_the_owner_closes_the_bar(client, db_session, owner_auth, auth, bar, ownership, owner_user):
    response = close(client, owner_auth, bar.id)

    assert response.status_code == 200, response.text
    body = response.json()
    assert (body["status"], body["owner"], body["closedAt"]) == ("closed", None, "2026-12-02T09:00:00Z")
    assert body["closedBy"] == {"userId": str(owner_user.id), "email": "owner@example.com", "displayName": "김사장"}
    db_session.expire_all()
    stored = db_session.get(Bar, bar.id)
    ended = db_session.get(BarOwner, ownership.id)
    assert (stored.status, stored.closed_at, stored.closed_by_user_id) == (BarStatus.CLOSED, NOW, owner_user.id)
    # The ownership ends at the very same time value, which is how the card is found.
    assert (ended.revoked_at, ended.revoked_by_user_id, ended.ended_by_closure) == (NOW, owner_user.id, True)
    # The former owner manages it no more and sees a card instead.
    assert error_of(client.get(f"/api/bars/{bar.id}", headers=owner_auth)) == (403, "FORBIDDEN")
    assert my_bars(client, owner_auth) == {"items": [], "closedBars": [card(bar)]}
    # Operators still read it.
    assert client.get(f"/api/bars/{bar.id}", headers=auth).json()["status"] == "closed"


def test_customers_no_longer_find_a_closed_bar(client, db_session, auth, bar):
    assert client.get("/api/search/bar-names", params={"query": "관악"}).json()["items"] != []

    close(client, auth, bar.id)

    assert client.get("/api/search/bar-names", params={"query": "관악"}).json()["items"] == []
    assert error_of(client.get(f"/api/bars/{bar.id}/menu")) == (404, "BAR_NOT_FOUND")
    assert client.get("/api/search/all-bars").json()["items"] == []


def test_an_operator_closes_a_bar_without_an_owner(client, db_session, auth, bar, operator):
    response = close(client, auth, bar.id)

    assert response.status_code == 200, response.text
    assert response.json()["closedBy"]["userId"] == str(operator.id)


def test_an_inactive_bar_can_be_closed(client, db_session, auth, bar):
    bar.status = BarStatus.INACTIVE
    db_session.flush()

    assert close(client, auth, bar.id).json()["status"] == "closed"


def test_closing_ends_the_pending_work_of_the_bar(client, db_session, auth, bar, ownership, owner_user, operator):
    pending = BarChangeRequest(bar_id=bar.id, requested_by_user_id=owner_user.id, name="새 이름")
    menu_import = MenuImport(
        idempotency_key="closing-import",
        request_fingerprint="0" * 64,
        bar_id=bar.id,
        mode=ImportMode.FULL_REPLACE,
        status=ImportStatus.READY_FOR_REVIEW,
    )
    db_session.add_all([pending, menu_import])
    publish_menu(db_session, bar, [(MenuItemKind.WHISKY, "글렌알라키 10 CS", [("잔", 30, 26000)])])
    item = db_session.scalar(select(BarMenuItem).where(BarMenuItem.bar_id == bar.id))
    check = raise_check(db_session, item, "글렌알라키 10 CS", CheckReason.UNLINKED)
    db_session.flush()

    assert close(client, auth, bar.id).status_code == 200

    db_session.expire_all()
    assert (pending.status, pending.canceled_by_user_id, pending.canceled_at) == (
        BarChangeRequestStatus.CANCELED,
        operator.id,
        NOW,
    )
    assert (menu_import.status, menu_import.completed_at) == (ImportStatus.CANCELED, NOW)
    assert db_session.get(MenuItemCheck, check.id).status == CheckStatus.DISMISSED
    # The menu itself stays.
    assert db_session.get(BarMenuItem, item.id) is not None


def test_closing_twice_is_a_conflict(client, auth, bar):
    close(client, auth, bar.id)

    response = close(client, auth, bar.id)

    assert error_of(response) == (409, "BAR_CLOSED")
    assert response.json()["error"]["details"] == {"closedAt": "2026-12-02T09:00:00Z"}


def test_an_owner_sending_close_again_is_forbidden(client, owner_auth, bar, ownership):
    close(client, owner_auth, bar.id)

    # The owner is no longer the owner; closedBars tells the app it worked.
    assert error_of(close(client, owner_auth, bar.id)) == (403, "FORBIDDEN")


def test_a_missing_bar_is_not_found(client, auth):
    assert error_of(close(client, auth, MISSING_ID)) == (404, "BAR_NOT_FOUND")


def test_the_table_keeps_closed_fields_with_the_status(db_session, bar, operator):
    with pytest.raises(IntegrityError), db_session.begin_nested():
        bar.closed_at = NOW
        bar.closed_by_user_id = operator.id
        db_session.flush()


# ---- what a closed bar refuses ----


def test_patch_cannot_change_a_closed_bars_status(client, auth, bar):
    close(client, auth, bar.id)

    response = client.patch(f"/api/bars/{bar.id}", headers=auth, json={"status": "active"})

    assert error_of(response) == (409, "BAR_CLOSED")
    assert response.json()["error"]["details"] == {"closedAt": "2026-12-02T09:00:00Z"}


def test_patch_cannot_close_a_bar(client, auth, bar):
    response = client.patch(f"/api/bars/{bar.id}", headers=auth, json={"status": "closed"})

    assert error_of(response) == (422, "VALIDATION_FAILED")
    assert response.json()["error"]["fieldErrors"][0]["code"] == "LITERAL_ERROR"


def test_an_operator_can_still_correct_a_closed_bar(client, auth, bar):
    close(client, auth, bar.id)

    response = client.patch(f"/api/bars/{bar.id}", headers=auth, json={"description": "2026년 12월 폐업"})

    assert response.status_code == 200, response.text
    assert (response.json()["status"], response.json()["description"]) == ("closed", "2026년 12월 폐업")


def test_an_owner_patch_that_passed_its_check_before_a_closing_writes_nothing(
    client, db_session, owner_auth, auth, bar, ownership
):
    # The route's check ran before the closing committed; the service checks again under the bar row lock, so
    # even a change needing no approval is refused instead of written to a bar the caller no longer owns.
    def checked_before_the_closing(bar_id: BarId) -> Bar:
        return db_session.get(Bar, bar_id)

    app.dependency_overrides[require_bar_manager] = checked_before_the_closing
    try:
        assert close(client, auth, bar.id).status_code == 200
        response = client.patch(f"/api/bars/{bar.id}", headers=owner_auth, json={"description": "새 소개"})
    finally:
        app.dependency_overrides.pop(require_bar_manager, None)

    assert error_of(response) == (403, "FORBIDDEN")
    db_session.expire_all()
    assert db_session.get(Bar, bar.id).description is None


def test_an_application_for_a_bar_closed_since_cannot_be_approved(client, db_session, auth, bar):
    applicant = make_user(db_session, NEXT_OWNER_SUBJECT)
    application = make_application(db_session, applicant, bar)
    close(client, auth, bar.id)

    response = client.post(f"/api/owner-applications/{application.id}/approve", headers=auth)

    assert error_of(response) == (409, "BAR_CLOSED")
    # The operator rejects it instead.
    rejected = client.post(f"/api/owner-applications/{application.id}/reject", headers=auth, json={"reason": "폐업"})
    assert rejected.status_code == 200, rejected.text


def test_the_bar_list_filters_closed_bars(client, db_session, auth, bar):
    open_bar = make_bar(db_session, "열린 바")
    close(client, auth, bar.id)

    closed = client.get("/api/bars", headers=auth, params={"status": "closed"}).json()["items"]
    active = client.get("/api/bars", headers=auth, params={"status": "active"}).json()["items"]

    assert [item["barId"] for item in closed] == [str(bar.id)]
    assert [item["barId"] for item in active] == [str(open_bar.id)]
    assert closed[0]["status"] == "closed"


# ---- reopening ----


def test_an_operator_reopens_a_closed_bar_as_inactive(client, db_session, auth, owner_auth, bar, ownership):
    publish_menu(db_session, bar, [(MenuItemKind.WHISKY, "글렌알라키 10 CS", [("잔", 30, 26000)])])
    item = db_session.scalar(select(BarMenuItem).where(BarMenuItem.bar_id == bar.id))
    raise_check(db_session, item, "글렌알라키 10 CS", CheckReason.UNLINKED)
    close(client, owner_auth, bar.id)

    response = reopen(client, auth, bar.id)

    assert response.status_code == 200, response.text
    body = response.json()
    assert (body["status"], body["closedAt"], body["closedBy"], body["owner"]) == ("inactive", None, None, None)
    # The former owner's card is gone, and the ownership is not restored.
    assert my_bars(client, owner_auth) == {"items": [], "closedBars": []}
    # The unlinked whisky has an open check again.
    reopened = db_session.scalars(
        select(MenuItemCheck).where(MenuItemCheck.bar_menu_item_id == item.id, MenuItemCheck.status == CheckStatus.OPEN)
    ).all()
    assert len(reopened) == 1


def test_reopening_an_open_bar_is_a_conflict(client, auth, bar):
    response = reopen(client, auth, bar.id)

    assert error_of(response) == (409, "BAR_NOT_CLOSED")
    assert response.json()["error"]["details"] == {"status": "active"}


@pytest.mark.parametrize("bar_id", [MISSING_ID, "not-a-uuid"])
def test_reopening_a_missing_bar_is_not_found(client, auth, bar_id):
    assert error_of(reopen(client, auth, bar_id)) == (404, "BAR_NOT_FOUND")


def test_only_the_latest_closing_shows_a_card(client, db_session, supabase, auth, owner_auth, bar, ownership, operator):
    close(client, owner_auth, bar.id)
    reopen(client, auth, bar.id)
    next_owner = make_user(db_session, NEXT_OWNER_SUBJECT)
    make_owner(db_session, next_owner, bar, operator)
    next_auth = {"Authorization": f"Bearer {supabase.token(sub=NEXT_OWNER_SUBJECT)}"}
    clock["now"] = NOW + timedelta(days=30)

    close(client, next_auth, bar.id)

    # The first owner's ownership ended at the first closing, so the second one shows them no card.
    assert my_bars(client, owner_auth)["closedBars"] == []
    assert my_bars(client, next_auth)["closedBars"] == [card(bar, "2027-01-01T09:00:00Z")]


# ---- the closed-bar card ----


def hide(client, headers, bar_id):
    return client.post(f"/api/me/closed-bars/{bar_id}/hide", headers=headers)


def test_the_former_owner_hides_the_card(client, db_session, owner_auth, bar, ownership):
    close(client, owner_auth, bar.id)

    assert hide(client, owner_auth, bar.id).status_code == 204

    assert my_bars(client, owner_auth)["closedBars"] == []
    db_session.expire_all()
    assert db_session.get(BarOwner, ownership.id).closure_card_hidden_at == NOW
    # Hiding again is fine and keeps the first time.
    clock["now"] = NOW + timedelta(hours=1)
    assert hide(client, owner_auth, bar.id).status_code == 204
    db_session.expire_all()
    assert db_session.get(BarOwner, ownership.id).closure_card_hidden_at == NOW


def test_cards_come_latest_closing_first(client, db_session, owner_auth, bar, ownership, operator, owner_user):
    other = make_bar(db_session, "두 번째 바")
    make_owner(db_session, owner_user, other, operator)
    close(client, owner_auth, bar.id)
    clock["now"] = NOW + timedelta(days=1)
    close(client, owner_auth, other.id)

    assert my_bars(client, owner_auth)["closedBars"] == [card(other, "2026-12-03T09:00:00Z"), card(bar)]


def test_someone_elses_card_is_not_found(client, db_session, supabase, auth, owner_auth, bar, ownership):
    close(client, owner_auth, bar.id)
    make_user(db_session, NEXT_OWNER_SUBJECT)
    stranger = {"Authorization": f"Bearer {supabase.token(sub=NEXT_OWNER_SUBJECT)}"}

    response = hide(client, stranger, bar.id)

    assert error_of(response) == (404, "CLOSED_BAR_NOT_FOUND")
    assert response.json()["error"]["details"] == {"barId": str(bar.id)}
    # Nor is a bar an operator closed without the caller's ownership, or one reopened since.
    assert error_of(hide(client, auth, bar.id)) == (404, "CLOSED_BAR_NOT_FOUND")
    reopen(client, auth, bar.id)
    assert error_of(hide(client, owner_auth, bar.id)) == (404, "CLOSED_BAR_NOT_FOUND")


@pytest.mark.parametrize("bar_id", [MISSING_ID, "not-a-uuid"])
def test_a_missing_card_is_not_found(client, owner_auth, owner_user, bar_id):
    assert error_of(hide(client, owner_auth, bar_id)) == (404, "CLOSED_BAR_NOT_FOUND")


def test_the_table_keeps_a_hidden_card_with_a_closure(db_session, ownership):
    with pytest.raises(IntegrityError), db_session.begin_nested():
        ownership.closure_card_hidden_at = NOW
        db_session.flush()
