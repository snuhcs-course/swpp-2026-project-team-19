"""Bar change requests (API spec 3.20) and the owner's limits on PATCH /api/bars/{barId} (3.7): an owner's
change to the bar's name, address or location takes effect only when an operator approves it.

Who may call each route is also covered by test_route_permissions.py.
"""

from datetime import datetime, timedelta, timezone
from decimal import Decimal

import pytest
from sqlalchemy import event, select, update
from sqlalchemy.exc import IntegrityError

from app.api import deps
from app.core.errors import ApiError
from app.core.security import Principal
from app.main import app
from app.models import Bar, BarChangeRequest, BarChangeRequestStatus, BarStatus, UserType
from app.schemas.bar import BarUpdateInput
from app.services.bar_detail import update_bar
from tests.factories import make_bar, make_owner, make_user

OPERATOR_SUBJECT = "0b6b3f5e-6f1f-4c2a-9a55-6d3e2f1a7c10"
OWNER_SUBJECT = "5d1c2b3a-0000-4000-8000-000000000002"
OTHER_SUBJECT = "5d1c2b3a-0000-4000-8000-000000000003"
MISSING_ID = "99999999-9999-4999-8999-999999999999"
NOW = datetime(2026, 12, 1, 9, tzinfo=timezone.utc)
NEW_PLACE = {"address": "서울특별시 관악구 신림로 2 3층", "latitude": 37.484102, "longitude": 126.929815}


@pytest.fixture(autouse=True)
def fixed_clock():
    app.dependency_overrides[deps.get_clock] = lambda: lambda: NOW
    yield
    app.dependency_overrides.pop(deps.get_clock, None)


@pytest.fixture
def operator(db_session):
    return make_user(db_session, OPERATOR_SUBJECT, user_type=UserType.OPERATOR)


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
def other_user(db_session):
    return make_user(db_session, OTHER_SUBJECT)


@pytest.fixture
def other_auth(supabase, other_user):
    return {"Authorization": f"Bearer {supabase.token(sub=OTHER_SUBJECT)}"}


@pytest.fixture
def bar(db_session):
    return make_bar(db_session, "관악 위스키 바")


@pytest.fixture
def ownership(db_session, bar, owner_user, operator):
    return make_owner(db_session, owner_user, bar, operator)


def request_change(client, headers, bar_id, body):
    return client.post(f"/api/bars/{bar_id}/change-requests", headers=headers, json=body)


def error_of(response) -> tuple[int, str]:
    return response.status_code, response.json()["error"]["code"]


def field_errors(response) -> list[tuple[str, str]]:
    assert response.status_code == 422, response.text
    return [(error["path"], error["code"]) for error in response.json()["error"]["fieldErrors"]]


def stored(db_session, change_request_id) -> BarChangeRequest:
    db_session.expire_all()
    return db_session.get(BarChangeRequest, change_request_id)


def pending_request(db_session, bar, user, **values) -> BarChangeRequest:
    change_request = BarChangeRequest(bar_id=bar.id, requested_by_user_id=user.id, **(values or {"name": "새 이름"}))
    db_session.add(change_request)
    db_session.flush()
    return change_request


# ---- the owner asks ----


def test_the_owner_asks_for_a_new_name(client, db_session, owner_auth, bar, ownership, owner_user):
    response = request_change(client, owner_auth, bar.id, {"name": "  신림 몰트 하우스 "})

    assert response.status_code == 201, response.text
    body = response.json()
    assert body["status"] == "pending"
    assert body["barId"] == str(bar.id)
    assert body["requested"] == {"name": "신림 몰트 하우스", "address": None, "latitude": None, "longitude": None, "phone": None, "phoneRemoved": False}
    assert body["current"] == {
        "name": "관악 위스키 바",
        "address": "관악 위스키 바 address",
        "latitude": 37.478,
        "longitude": 126.951,
        "phone": "02-000-0000",
        "status": "active",
    }
    assert body["requestedBy"] == {
        "userId": str(owner_user.id),
        "email": "owner@example.com",
        "displayName": "김사장",
    }
    assert (body["rejectionReason"], body["reviewedAt"], body["canceledAt"]) == (None, None, None)
    row = stored(db_session, body["changeRequestId"])
    assert (row.status, row.requested_by_user_id, row.name) == (BarChangeRequestStatus.PENDING, owner_user.id, "신림 몰트 하우스")
    # Nothing changes before an operator approves.
    db_session.refresh(bar)
    assert bar.name == "관악 위스키 바"


def test_a_new_address_comes_with_its_coordinates(client, db_session, owner_auth, bar, ownership):
    response = request_change(client, owner_auth, bar.id, NEW_PLACE)

    assert response.status_code == 201, response.text
    assert response.json()["requested"] == {"name": None, **NEW_PLACE, "phone": None, "phoneRemoved": False}
    row = stored(db_session, response.json()["changeRequestId"])
    assert (row.latitude, row.longitude) == (Decimal("37.484102"), Decimal("126.929815"))


def test_a_new_address_keeps_coordinates_equal_to_the_bars(client, owner_auth, bar, ownership):
    body = {"address": "관악구 관악로 1 2층", "latitude": 37.478, "longitude": 126.951}

    response = request_change(client, owner_auth, bar.id, body)

    assert response.json()["requested"] == {"name": None, **body, "phone": None, "phoneRemoved": False}


def test_coordinates_alone_correct_the_position(client, owner_auth, bar, ownership):
    response = request_change(client, owner_auth, bar.id, {"latitude": 37.4791, "longitude": 126.951})

    assert response.json()["requested"] == {
        "name": None,
        "address": None,
        "latitude": 37.4791,
        "longitude": 126.951,
        "phone": None, "phoneRemoved": False,
    }


def test_only_the_values_that_differ_are_stored(client, owner_auth, bar, ownership):
    body = {"name": "관악 위스키 바", "address": "관악 위스키 바 address", "latitude": 37.4791, "longitude": 126.951}

    response = request_change(client, owner_auth, bar.id, body)

    # The address is the bar's, so only the coordinates are asked for.
    assert response.json()["requested"] == {
        "name": None,
        "address": None,
        "latitude": 37.4791,
        "longitude": 126.951,
        "phone": None, "phoneRemoved": False,
    }


@pytest.mark.parametrize(
    "body",
    [
        {},
        {"name": "관악 위스키 바"},
        # Coordinates are compared at the 6 decimal places stored.
        {"latitude": 37.4780004, "longitude": 126.9509996},
        {"name": "관악 위스키 바", "address": "관악 위스키 바 address", "latitude": 37.478, "longitude": 126.951},
    ],
    ids=["empty", "same name", "same coordinates", "everything the same"],
)
def test_nothing_different_is_no_changes(client, db_session, owner_auth, bar, ownership, body):
    response = request_change(client, owner_auth, bar.id, body)

    assert field_errors(response) == [("", "NO_CHANGES")]
    assert db_session.scalar(select(BarChangeRequest.id)) is None


@pytest.mark.parametrize(
    ("body", "errors"),
    [
        ({"address": "새 주소"}, [("latitude", "COORDINATES_REQUIRED"), ("longitude", "COORDINATES_REQUIRED")]),
        ({"latitude": 37.5}, [("longitude", "LAT_LNG_REQUIRED_TOGETHER")]),
        ({"longitude": 127.0}, [("latitude", "LAT_LNG_REQUIRED_TOGETHER")]),
        ({"name": None}, [("name", "NULL_NOT_ALLOWED")]),
        ({"name": "   "}, [("name", "STRING_TOO_SHORT")]),
        ({"name": "가" * 151}, [("name", "STRING_TOO_LONG")]),
        ({"latitude": 91, "longitude": 127.0}, [("latitude", "LESS_THAN_EQUAL")]),
        ({"phonePublic": False}, [("phonePublic", "EXTRA_FORBIDDEN")]),
    ],
)
def test_the_field_rules_of_patch_apply(client, owner_auth, bar, ownership, body, errors):
    assert field_errors(request_change(client, owner_auth, bar.id, body)) == errors


def test_one_pending_request_per_bar(client, owner_auth, bar, ownership):
    first = request_change(client, owner_auth, bar.id, {"name": "첫 이름"}).json()

    response = request_change(client, owner_auth, bar.id, {"name": "둘째 이름"})

    assert error_of(response) == (409, "BAR_CHANGE_REQUEST_EXISTS")
    assert response.json()["error"]["details"] == {"changeRequestId": first["changeRequestId"]}


def test_the_pending_index_keeps_one_per_bar(db_session, bar, owner_user):
    pending_request(db_session, bar, owner_user)

    with pytest.raises(IntegrityError, match="uq_bar_change_requests_pending_bar_id"), db_session.begin_nested():
        pending_request(db_session, bar, owner_user, name="둘째 이름")


@pytest.mark.parametrize(
    "values",
    [
        {},
        {"address": "새 주소"},
        {"latitude": Decimal("37.5")},
        {"name": "새 이름", "status": BarChangeRequestStatus.REJECTED},
        {"name": "새 이름", "status": BarChangeRequestStatus.CANCELED},
    ],
    ids=["nothing", "address without coordinates", "latitude alone", "rejected without review", "canceled alone"],
)
def test_the_table_checks_the_request_rules(db_session, bar, owner_user, values):
    with pytest.raises(IntegrityError), db_session.begin_nested():
        db_session.add(BarChangeRequest(bar_id=bar.id, requested_by_user_id=owner_user.id, **values))
        db_session.flush()


def test_an_operator_changes_the_bar_directly_instead(client, auth, bar, ownership):
    assert error_of(request_change(client, auth, bar.id, {"name": "새 이름"})) == (403, "FORBIDDEN")


def test_an_operator_who_owns_the_bar_may_ask(client, db_session, auth, operator):
    own_bar = make_bar(db_session, "Operator Bar")
    make_owner(db_session, operator, own_bar, operator)

    assert request_change(client, auth, own_bar.id, {"name": "새 이름"}).status_code == 201


def test_an_inactive_bar_takes_requests(client, db_session, owner_auth, bar, ownership):
    bar.status = BarStatus.INACTIVE
    db_session.flush()

    response = request_change(client, owner_auth, bar.id, {"name": "새 이름"})

    assert response.status_code == 201
    assert response.json()["current"]["status"] == "inactive"


def test_asking_locks_the_bar(client, db_session, owner_auth, bar, ownership):
    statements = []

    def listen(conn, cursor, statement, *args):
        statements.append(statement)

    event.listen(db_session.get_bind(), "before_cursor_execute", listen)
    try:
        assert request_change(client, owner_auth, bar.id, {"name": "새 이름"}).status_code == 201
    finally:
        event.remove(db_session.get_bind(), "before_cursor_execute", listen)

    assert any("FOR UPDATE" in s and "FROM bars" in s for s in statements)


# ---- listing a bar's requests ----


def test_the_owner_sees_their_requests_newest_first(client, db_session, owner_auth, bar, ownership, owner_user):
    older = pending_request(db_session, bar, owner_user)
    older.status, older.canceled_by_user_id, older.canceled_at = BarChangeRequestStatus.CANCELED, owner_user.id, NOW
    older.created_at = NOW - timedelta(days=1)
    newer = pending_request(db_session, bar, owner_user, name="둘째 이름")

    response = client.get(f"/api/bars/{bar.id}/change-requests", headers=owner_auth)

    assert response.status_code == 200
    items = response.json()["items"]
    assert [item["changeRequestId"] for item in items] == [str(newer.id), str(older.id)]
    assert [item["status"] for item in items] == ["pending", "canceled"]
    assert items[1]["canceledAt"] == "2026-12-01T09:00:00Z"


def test_a_new_owner_does_not_see_the_former_owners_requests(
    client, db_session, auth, owner_auth, other_auth, bar, ownership, other_user, operator
):
    former = request_change(client, owner_auth, bar.id, {"name": "새 이름"}).json()
    assert client.delete(f"/api/bars/{bar.id}/owner", headers=auth).status_code == 204
    make_owner(db_session, other_user, bar, operator)

    assert client.get(f"/api/bars/{bar.id}/change-requests", headers=other_auth).json() == {"items": []}
    [seen] = client.get(f"/api/bars/{bar.id}/change-requests", headers=auth).json()["items"]
    assert seen["changeRequestId"] == former["changeRequestId"]


def test_a_bar_without_requests_has_none(client, auth, bar):
    assert client.get(f"/api/bars/{bar.id}/change-requests", headers=auth).json() == {"items": []}


# ---- the owner cancels ----


def test_the_owner_cancels_and_may_ask_again(client, db_session, owner_auth, bar, ownership, owner_user):
    first = request_change(client, owner_auth, bar.id, {"name": "첫 이름"}).json()

    response = client.post(f"/api/bar-change-requests/{first['changeRequestId']}/cancel", headers=owner_auth)

    assert response.status_code == 200, response.text
    assert (response.json()["status"], response.json()["canceledAt"]) == ("canceled", "2026-12-01T09:00:00Z")
    row = stored(db_session, first["changeRequestId"])
    assert (row.canceled_by_user_id, row.canceled_at) == (owner_user.id, NOW)
    assert request_change(client, owner_auth, bar.id, {"name": "둘째 이름"}).status_code == 201


def test_cancel_twice_is_a_conflict(client, owner_auth, bar, ownership):
    change_request_id = request_change(client, owner_auth, bar.id, {"name": "첫 이름"}).json()["changeRequestId"]
    client.post(f"/api/bar-change-requests/{change_request_id}/cancel", headers=owner_auth)

    response = client.post(f"/api/bar-change-requests/{change_request_id}/cancel", headers=owner_auth)

    assert error_of(response) == (409, "INVALID_CHANGE_REQUEST_STATE")
    assert response.json()["error"]["details"] == {"changeRequestId": change_request_id, "status": "canceled"}


@pytest.mark.parametrize("caller", ["operator", "other user", "user without a row"])
def test_only_the_requester_may_cancel(client, supabase, db_session, auth, other_auth, bar, ownership, owner_user, caller):
    change_request = pending_request(db_session, bar, owner_user)
    headers = {
        "operator": auth,
        "other user": other_auth,
        "user without a row": {"Authorization": f"Bearer {supabase.token(sub='no-row-subject')}"},
    }[caller]

    response = client.post(f"/api/bar-change-requests/{change_request.id}/cancel", headers=headers)

    assert error_of(response) == (404, "BAR_CHANGE_REQUEST_NOT_FOUND")
    assert response.json()["error"]["details"] == {"changeRequestId": str(change_request.id)}
    assert stored(db_session, change_request.id).status == BarChangeRequestStatus.PENDING


@pytest.mark.parametrize("change_request_id", [MISSING_ID, "not-a-uuid"])
def test_cancel_of_a_missing_request_is_not_found(client, owner_auth, ownership, change_request_id):
    response = client.post(f"/api/bar-change-requests/{change_request_id}/cancel", headers=owner_auth)

    assert error_of(response) == (404, "BAR_CHANGE_REQUEST_NOT_FOUND")


# ---- operators list them ----


def make_requests(db_session, operator, count: int) -> list[BarChangeRequest]:
    """`count` pending requests of different bars, oldest first."""
    requests = []
    for index in range(count):
        owned = make_bar(db_session, f"Bar {index}")
        user = make_user(db_session, f"owner-{index}")
        make_owner(db_session, user, owned, operator)
        change_request = pending_request(db_session, owned, user, name=f"New {index}")
        change_request.created_at = NOW - timedelta(hours=count - index)
        requests.append(change_request)
    db_session.flush()
    return requests


def test_pending_requests_come_oldest_first_in_pages(client, db_session, auth, operator):
    requests = make_requests(db_session, operator, 3)

    first = client.get("/api/bar-change-requests", headers=auth, params={"limit": 2}).json()
    second = client.get(
        "/api/bar-change-requests", headers=auth, params={"limit": 2, "cursor": first["nextCursor"]}
    ).json()

    assert [item["changeRequestId"] for item in first["items"] + second["items"]] == [str(r.id) for r in requests]
    assert second["nextCursor"] is None
    assert first["items"][0]["current"]["name"] == "Bar 0"


def test_other_statuses_come_newest_first(client, db_session, auth, operator):
    requests = make_requests(db_session, operator, 3)
    requests[0].status = BarChangeRequestStatus.REJECTED
    requests[0].rejection_reason = "확인할 수 없습니다."
    requests[0].reviewed_by_user_id, requests[0].reviewed_at = operator.id, NOW
    db_session.flush()

    rejected = client.get("/api/bar-change-requests", headers=auth, params={"status": "rejected"}).json()
    everything = client.get("/api/bar-change-requests", headers=auth, params={"status": "all", "limit": 2}).json()
    rest = client.get(
        "/api/bar-change-requests", headers=auth, params={"status": "all", "limit": 2, "cursor": everything["nextCursor"]}
    ).json()

    assert [item["changeRequestId"] for item in rejected["items"]] == [str(requests[0].id)]
    assert rejected["items"][0]["rejectionReason"] == "확인할 수 없습니다."
    assert [item["changeRequestId"] for item in everything["items"] + rest["items"]] == [
        str(r.id) for r in reversed(requests)
    ]


@pytest.mark.parametrize(
    "params",
    [{"status": "open"}, {"limit": 0}, {"cursor": "not-a-cursor"}],
)
def test_bad_list_filters_are_rejected(client, auth, params):
    assert error_of(client.get("/api/bar-change-requests", headers=auth, params=params)) == (422, "VALIDATION_FAILED")


def test_a_cursor_from_another_status_is_invalid(client, db_session, auth, operator):
    make_requests(db_session, operator, 2)
    cursor = client.get("/api/bar-change-requests", headers=auth, params={"limit": 1}).json()["nextCursor"]

    response = client.get("/api/bar-change-requests", headers=auth, params={"status": "all", "cursor": cursor})

    assert field_errors(response) == [("cursor", "INVALID_CURSOR")]


# ---- operators approve ----


def test_approval_applies_the_new_name(client, db_session, auth, owner_auth, bar, ownership, operator):
    change_request_id = request_change(client, owner_auth, bar.id, {"name": "신림 몰트 하우스"}).json()["changeRequestId"]
    updated_before = client.get(f"/api/bars/{bar.id}", headers=auth).json()["updatedAt"]

    response = client.post(f"/api/bar-change-requests/{change_request_id}/approve", headers=auth)

    assert response.status_code == 200, response.text
    body = response.json()
    assert (body["status"], body["reviewedAt"]) == ("approved", "2026-12-01T09:00:00Z")
    assert body["current"]["name"] == "신림 몰트 하우스"
    detail = client.get(f"/api/bars/{bar.id}", headers=owner_auth).json()
    assert (detail["name"], detail["address"]) == ("신림 몰트 하우스", "관악 위스키 바 address")
    assert detail["updatedAt"] > updated_before
    row = stored(db_session, change_request_id)
    assert (row.reviewed_by_user_id, row.reviewed_at) == (operator.id, NOW)
    # The pending request is gone, so the owner may ask again.
    assert request_change(client, owner_auth, bar.id, {"name": "또 다른 이름"}).status_code == 201


def test_approval_moves_the_bar(client, db_session, auth, owner_auth, bar, ownership):
    change_request_id = request_change(client, owner_auth, bar.id, NEW_PLACE).json()["changeRequestId"]

    client.post(f"/api/bar-change-requests/{change_request_id}/approve", headers=auth)

    db_session.expire_all()
    assert (bar.name, bar.address, bar.latitude, bar.longitude) == (
        "관악 위스키 바",
        NEW_PLACE["address"],
        Decimal("37.484102"),
        Decimal("126.929815"),
    )
    [found] = client.get("/api/search/bar-names", params={"query": "관악"}).json()["items"]
    assert found["address"] == NEW_PLACE["address"]


def test_approval_of_values_the_bar_already_has_keeps_updated_at(client, db_session, auth, owner_auth, bar, ownership):
    change_request_id = request_change(client, owner_auth, bar.id, {"name": "새 이름"}).json()["changeRequestId"]
    # An operator made the same change directly meanwhile.
    client.patch(f"/api/bars/{bar.id}", headers=auth, json={"name": "새 이름"})
    updated_before = client.get(f"/api/bars/{bar.id}", headers=auth).json()["updatedAt"]

    response = client.post(f"/api/bar-change-requests/{change_request_id}/approve", headers=auth)

    assert response.json()["status"] == "approved"
    assert client.get(f"/api/bars/{bar.id}", headers=auth).json()["updatedAt"] == updated_before


def test_an_inactive_bar_keeps_its_pending_request_and_may_be_changed(client, auth, owner_auth, bar, ownership):
    change_request_id = request_change(client, owner_auth, bar.id, {"name": "새 이름"}).json()["changeRequestId"]
    assert client.patch(f"/api/bars/{bar.id}", headers=owner_auth, json={"status": "inactive"}).status_code == 200

    [item] = client.get(f"/api/bars/{bar.id}/change-requests", headers=owner_auth).json()["items"]
    assert item["status"] == "pending"
    response = client.post(f"/api/bar-change-requests/{change_request_id}/approve", headers=auth)

    assert response.json()["current"] == {**response.json()["current"], "name": "새 이름", "status": "inactive"}


@pytest.mark.parametrize("action", ["approve", "reject"])
@pytest.mark.parametrize("status", ["approved", "rejected", "canceled"])
def test_only_a_pending_request_is_reviewed(client, db_session, auth, bar, ownership, owner_user, operator, action, status):
    change_request = pending_request(db_session, bar, owner_user)
    change_request.status = BarChangeRequestStatus(status)
    if status == "canceled":
        change_request.canceled_by_user_id, change_request.canceled_at = owner_user.id, NOW
    else:
        change_request.reviewed_by_user_id, change_request.reviewed_at = operator.id, NOW
        change_request.rejection_reason = "확인할 수 없습니다." if status == "rejected" else None
    db_session.flush()

    response = client.post(
        f"/api/bar-change-requests/{change_request.id}/{action}", headers=auth, json={"reason": "다시 확인"}
    )

    assert error_of(response) == (409, "INVALID_CHANGE_REQUEST_STATE")
    assert response.json()["error"]["details"]["status"] == status


@pytest.mark.parametrize("action", ["approve", "reject"])
def test_review_of_a_malformed_id_is_not_found(client, auth, action):
    response = client.post(f"/api/bar-change-requests/not-a-uuid/{action}", headers=auth, json={"reason": "확인"})

    assert error_of(response) == (404, "BAR_CHANGE_REQUEST_NOT_FOUND")


# ---- operators reject ----


def test_rejection_keeps_the_bar_and_tells_the_owner_why(client, db_session, auth, owner_auth, bar, ownership, operator):
    change_request_id = request_change(client, owner_auth, bar.id, {"name": "새 이름"}).json()["changeRequestId"]

    response = client.post(
        f"/api/bar-change-requests/{change_request_id}/reject",
        headers=auth,
        json={"reason": "  간판의 이름과 다릅니다. "},
    )

    assert response.status_code == 200, response.text
    assert (response.json()["status"], response.json()["rejectionReason"]) == ("rejected", "간판의 이름과 다릅니다.")
    [seen] = client.get(f"/api/bars/{bar.id}/change-requests", headers=owner_auth).json()["items"]
    assert (seen["rejectionReason"], seen["reviewedAt"]) == ("간판의 이름과 다릅니다.", "2026-12-01T09:00:00Z")
    db_session.expire_all()
    assert bar.name == "관악 위스키 바"
    assert stored(db_session, change_request_id).reviewed_by_user_id == operator.id


@pytest.mark.parametrize(
    ("body", "code"),
    [({}, "MISSING"), ({"reason": "   "}, "BLANK"), ({"reason": "가" * 501}, "STRING_TOO_LONG")],
)
def test_rejection_needs_a_reason(client, db_session, auth, bar, ownership, owner_user, body, code):
    change_request = pending_request(db_session, bar, owner_user)

    response = client.post(f"/api/bar-change-requests/{change_request.id}/reject", headers=auth, json=body)

    assert field_errors(response) == [("reason", code)]


# ---- the ownership ends ----


@pytest.mark.parametrize("caller", ["operator", "owner"])
def test_ending_the_ownership_cancels_the_pending_request(
    client, db_session, auth, owner_auth, bar, ownership, owner_user, operator, caller
):
    change_request_id = request_change(client, owner_auth, bar.id, {"name": "새 이름"}).json()["changeRequestId"]

    assert client.delete(f"/api/bars/{bar.id}/owner", headers=auth if caller == "operator" else owner_auth).status_code == 204

    row = stored(db_session, change_request_id)
    revoker = operator if caller == "operator" else owner_user
    assert (row.status, row.canceled_by_user_id, row.canceled_at) == (BarChangeRequestStatus.CANCELED, revoker.id, NOW)
    response = client.post(f"/api/bar-change-requests/{change_request_id}/approve", headers=auth)
    assert error_of(response) == (409, "INVALID_CHANGE_REQUEST_STATE")


def test_ending_the_ownership_leaves_closed_requests(client, db_session, auth, bar, ownership, owner_user, operator):
    change_request = pending_request(db_session, bar, owner_user)
    change_request.status = BarChangeRequestStatus.APPROVED
    change_request.reviewed_by_user_id, change_request.reviewed_at = operator.id, NOW - timedelta(days=1)
    db_session.flush()

    client.delete(f"/api/bars/{bar.id}/owner", headers=auth)

    assert stored(db_session, change_request.id).status == BarChangeRequestStatus.APPROVED


# ---- PATCH /api/bars/{barId} (3.7) ----


def test_an_owner_cannot_rename_the_bar_with_patch(client, db_session, owner_auth, bar, ownership):
    response = client.patch(
        f"/api/bars/{bar.id}", headers=owner_auth, json={"name": "새 이름", "description": "조용한 바"}
    )

    assert field_errors(response) == [("name", "CHANGE_REQUIRES_APPROVAL")]
    db_session.expire_all()
    # The whole request is refused, the description too.
    assert (bar.name, bar.description) == ("관악 위스키 바", None)


def test_an_owner_cannot_move_the_bar_with_patch(client, owner_auth, bar, ownership):
    response = client.patch(f"/api/bars/{bar.id}", headers=owner_auth, json=NEW_PLACE)

    assert field_errors(response) == [
        ("address", "CHANGE_REQUIRES_APPROVAL"),
        ("latitude", "CHANGE_REQUIRES_APPROVAL"),
        ("longitude", "CHANGE_REQUIRES_APPROVAL"),
    ]


def test_patch_reports_every_error_at_once(client, owner_auth, bar, ownership):
    response = client.patch(f"/api/bars/{bar.id}", headers=owner_auth, json={"name": "새 이름", "latitude": 37.5})

    assert field_errors(response) == [("longitude", "LAT_LNG_REQUIRED_TOGETHER"), ("name", "CHANGE_REQUIRES_APPROVAL")]


def test_an_owner_may_send_the_bars_own_values(client, db_session, owner_auth, bar, ownership):
    body = {
        "name": "관악 위스키 바",
        "address": "관악 위스키 바 address",
        # Rounds to the stored 37.478000 and 126.951000.
        "latitude": 37.4780004,
        "longitude": 126.9509996,
        "description": "조용한 바",
    }

    response = client.patch(f"/api/bars/{bar.id}", headers=owner_auth, json=body)

    assert response.status_code == 200, response.text
    assert (response.json()["name"], response.json()["latitude"], response.json()["description"]) == (
        "관악 위스키 바",
        37.478,
        "조용한 바",
    )


def test_an_operator_still_changes_them_directly(client, db_session, auth, bar, ownership):
    response = client.patch(f"/api/bars/{bar.id}", headers=auth, json={"name": "새 이름", **NEW_PLACE})

    assert response.status_code == 200, response.text
    assert (response.json()["name"], response.json()["address"], response.json()["latitude"]) == (
        "새 이름",
        NEW_PLACE["address"],
        37.484102,
    )


def test_an_owner_patch_compares_with_the_bar_as_committed(db_session, bar, ownership):
    # The route read the bar, then an operator renamed it before the owner's PATCH went on.
    db_session.execute(
        update(Bar).where(Bar.id == bar.id).values(name="운영자가 바꾼 이름").execution_options(synchronize_session=False)
    )
    assert bar.name == "관악 위스키 바"
    owner = Principal(kind="supabase", subject=OWNER_SUBJECT, claims={})
    # The owner's form still holds the name they saw, sent with a description edit.
    patch = BarUpdateInput(name="관악 위스키 바", description="조용한 바")

    with pytest.raises(ApiError) as raised:
        update_bar(db_session, bar, patch, principal=owner, base_url="http://testserver/")

    assert [(e["path"], e["code"]) for e in raised.value.field_errors] == [("name", "CHANGE_REQUIRES_APPROVAL")]
    db_session.expire_all()
    assert (bar.name, bar.description) == ("운영자가 바꾼 이름", None)


def test_an_owner_patch_never_writes_the_name_address_or_location(client, db_session, owner_auth, bar, ownership):
    statements = []

    def listen(conn, cursor, statement, *args):
        statements.append(statement)

    body = {"name": "관악 위스키 바", "address": "관악 위스키 바 address", "latitude": 37.478, "longitude": 126.951}
    event.listen(db_session.get_bind(), "before_cursor_execute", listen)
    try:
        response = client.patch(f"/api/bars/{bar.id}", headers=owner_auth, json={**body, "description": "조용한 바"})
    finally:
        event.remove(db_session.get_bind(), "before_cursor_execute", listen)

    assert response.status_code == 200, response.text
    assert any("FOR UPDATE" in s and "FROM bars" in s for s in statements)
    [written] = [s for s in statements if s.startswith("UPDATE bars")]
    assert "description" in written
    assert not any(column in written for column in ("name=", "address=", "latitude=", "longitude="))


# ---- the phone (spec 3.20.2, 3.7) ----


def test_the_owner_asks_for_a_new_phone(client, owner_auth, bar, ownership):
    response = request_change(client, owner_auth, bar.id, {"phone": " 02-111-2222 "})

    assert response.status_code == 201, response.text
    body = response.json()
    assert body["requested"] == {
        "name": None,
        "address": None,
        "latitude": None,
        "longitude": None,
        "phone": "02-111-2222",
        "phoneRemoved": False,
    }
    assert body["current"]["phone"] == "02-000-0000"


@pytest.mark.parametrize("phone", [None, "", "   "])
def test_the_owner_asks_to_remove_the_phone(client, db_session, owner_auth, bar, ownership, phone):
    response = request_change(client, owner_auth, bar.id, {"phone": phone})

    assert response.status_code == 201, response.text
    assert (response.json()["requested"]["phone"], response.json()["requested"]["phoneRemoved"]) == (None, True)
    row = stored(db_session, response.json()["changeRequestId"])
    assert (row.phone_requested, row.phone) == (True, None)


@pytest.mark.parametrize(
    ("bar_phone", "sent"), [("02-000-0000", "02-000-0000"), (None, None)], ids=["same phone", "removing none"]
)
def test_a_phone_like_the_bars_is_no_change(client, db_session, owner_auth, bar, ownership, bar_phone, sent):
    bar.phone = bar_phone
    db_session.flush()

    assert field_errors(request_change(client, owner_auth, bar.id, {"phone": sent})) == [("", "NO_CHANGES")]


def test_a_phone_too_long_is_refused(client, owner_auth, bar, ownership):
    assert field_errors(request_change(client, owner_auth, bar.id, {"phone": "0" * 31})) == [("phone", "STRING_TOO_LONG")]


def test_approval_sets_the_phone_with_the_name(client, db_session, auth, owner_auth, bar, ownership):
    change_request_id = request_change(client, owner_auth, bar.id, {"name": "새 이름", "phone": "02-111-2222"}).json()[
        "changeRequestId"
    ]

    response = client.post(f"/api/bar-change-requests/{change_request_id}/approve", headers=auth)

    assert response.status_code == 200, response.text
    assert (response.json()["current"]["name"], response.json()["current"]["phone"]) == ("새 이름", "02-111-2222")
    db_session.expire_all()
    assert (bar.name, bar.phone) == ("새 이름", "02-111-2222")


def test_approving_a_removal_drops_the_phone_and_keeps_its_visibility(client, db_session, auth, owner_auth, bar, ownership):
    bar.phone_public = False
    db_session.flush()
    change_request_id = request_change(client, owner_auth, bar.id, {"phone": None}).json()["changeRequestId"]

    client.post(f"/api/bar-change-requests/{change_request_id}/approve", headers=auth)

    db_session.expire_all()
    assert (bar.phone, bar.phone_public) == (None, False)


def test_an_owner_cannot_change_the_phone_with_patch(client, db_session, owner_auth, bar, ownership):
    for phone in ("02-111-2222", None, "  "):
        response = client.patch(f"/api/bars/{bar.id}", headers=owner_auth, json={"phone": phone, "description": "새 소개"})

        assert field_errors(response) == [("phone", "CHANGE_REQUIRES_APPROVAL")]
    db_session.expire_all()
    assert (bar.phone, bar.description) == ("02-000-0000", None)


def test_an_owner_may_still_hide_the_phone_with_patch(client, owner_auth, bar, ownership):
    response = client.patch(f"/api/bars/{bar.id}", headers=owner_auth, json={"phone": "02-000-0000", "phonePublic": False})

    assert response.status_code == 200, response.text
    assert (response.json()["phone"], response.json()["phonePublic"]) == ("02-000-0000", False)


# ---- hiding (spec 3.20.9) ----


def finished_request(db_session, bar, user, status, *, created_at, reviewer=None, **values) -> BarChangeRequest:
    change_request = pending_request(db_session, bar, user, **(values or {"name": "새 이름"}))
    change_request.status = status
    change_request.created_at = created_at
    if status == BarChangeRequestStatus.REJECTED:
        change_request.rejection_reason = "확인할 수 없습니다."
    if status == BarChangeRequestStatus.CANCELED:
        change_request.canceled_by_user_id, change_request.canceled_at = user.id, created_at
    else:
        change_request.reviewed_by_user_id, change_request.reviewed_at = reviewer.id, created_at
    db_session.flush()
    return change_request


def dismiss(client, headers, change_request_id):
    return client.post(f"/api/bar-change-requests/{change_request_id}/dismiss", headers=headers)


def test_hiding_a_rejection_hides_it_and_older_ones(client, db_session, auth, owner_auth, bar, ownership, owner_user, operator):
    day = lambda n: NOW - timedelta(days=n)  # noqa: E731
    oldest = finished_request(db_session, bar, owner_user, BarChangeRequestStatus.REJECTED, created_at=day(4), reviewer=operator)
    approved = finished_request(db_session, bar, owner_user, BarChangeRequestStatus.APPROVED, created_at=day(3), reviewer=operator)
    canceled = finished_request(db_session, bar, owner_user, BarChangeRequestStatus.CANCELED, created_at=day(2))
    newest = finished_request(db_session, bar, owner_user, BarChangeRequestStatus.REJECTED, created_at=day(1), reviewer=operator)

    response = dismiss(client, owner_auth, canceled.id)

    assert response.status_code == 204
    assert response.content == b""
    seen = client.get(f"/api/bars/{bar.id}/change-requests", headers=owner_auth).json()["items"]
    # The newer rejection stays; the approved request is not hidden, so no older reason comes back on top.
    assert [item["changeRequestId"] for item in seen] == [str(newest.id), str(approved.id)]
    for change_request in (oldest, canceled):
        assert stored(db_session, change_request.id).dismissed_at == NOW
    # Operators see everything, with when it was hidden.
    by_operator = client.get(f"/api/bars/{bar.id}/change-requests", headers=auth).json()["items"]
    assert [item["dismissedAt"] for item in by_operator] == [None, "2026-12-01T09:00:00Z", None, "2026-12-01T09:00:00Z"]

    dismiss(client, owner_auth, newest.id)

    seen = client.get(f"/api/bars/{bar.id}/change-requests", headers=owner_auth).json()["items"]
    assert [item["status"] for item in seen] == ["approved"]


def test_hiding_again_keeps_the_first_time(client, db_session, owner_auth, bar, ownership, owner_user, operator):
    rejected = finished_request(db_session, bar, owner_user, BarChangeRequestStatus.REJECTED, created_at=NOW, reviewer=operator)
    rejected.dismissed_at = NOW - timedelta(days=1)
    db_session.flush()

    assert dismiss(client, owner_auth, rejected.id).status_code == 204

    assert stored(db_session, rejected.id).dismissed_at == NOW - timedelta(days=1)


def test_only_rejected_or_canceled_requests_are_hidden(client, db_session, owner_auth, bar, ownership, owner_user, operator):
    approved = finished_request(db_session, bar, owner_user, BarChangeRequestStatus.APPROVED, created_at=NOW, reviewer=operator)
    pending = pending_request(db_session, bar, owner_user, name="다른 이름")

    for change_request, status in ((approved, "approved"), (pending, "pending")):
        response = dismiss(client, owner_auth, change_request.id)

        assert error_of(response) == (409, "INVALID_CHANGE_REQUEST_STATE")
        assert response.json()["error"]["details"]["status"] == status


def test_only_the_requester_may_hide(client, db_session, auth, bar, ownership, owner_user, operator):
    rejected = finished_request(db_session, bar, owner_user, BarChangeRequestStatus.REJECTED, created_at=NOW, reviewer=operator)

    assert error_of(dismiss(client, auth, rejected.id)) == (404, "BAR_CHANGE_REQUEST_NOT_FOUND")
    assert error_of(dismiss(client, auth, "not-a-uuid")) == (404, "BAR_CHANGE_REQUEST_NOT_FOUND")
    assert stored(db_session, rejected.id).dismissed_at is None


def test_a_former_owner_may_hide_their_request(client, db_session, auth, owner_auth, bar, ownership, owner_user, operator):
    rejected = finished_request(db_session, bar, owner_user, BarChangeRequestStatus.REJECTED, created_at=NOW, reviewer=operator)
    client.delete(f"/api/bars/{bar.id}/owner", headers=auth)

    assert dismiss(client, owner_auth, rejected.id).status_code == 204


def test_the_table_hides_only_finished_requests(db_session, bar, owner_user):
    with pytest.raises(IntegrityError), db_session.begin_nested():
        pending_request(db_session, bar, owner_user, name="새 이름", dismissed_at=NOW)
