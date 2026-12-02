"""Changing the owner's consent to show their contact phone after approval (API spec 3.7
`ownerContactPhonePublic`, 3.6).

The consent stays on the owner's approved application (`contact_phone_public`), so the phone customers see
(3.9) follows it at once. The owner may give or withdraw it; an operator may only withdraw it.
"""

from datetime import datetime, timezone

import pytest
from sqlalchemy import select

from app.core.errors import ApiError
from app.core.security import Principal
from app.models import BarOwner, BarOwnerApplication, UserType
from app.schemas.bar import BarUpdateInput
from app.services.bar_detail import update_bar
from tests.factories import make_bar, make_owner, make_user
from tests.sql_support import recorded_statements

OWNER_SUBJECT = "owner-subject"
OPERATOR_SUBJECT = "operator-subject"
CONTACT = "010-1234-5678"


@pytest.fixture
def operator(db_session):
    return make_user(db_session, OPERATOR_SUBJECT, user_type=UserType.OPERATOR)


@pytest.fixture
def owner_user(db_session):
    return make_user(db_session, OWNER_SUBJECT)


def bearer(supabase, subject: str) -> dict:
    return {"Authorization": f"Bearer {supabase.token(sub=subject)}"}


def owned_bar(db_session, owner_user, operator, *, phone: str | None = None, consented: bool = False):
    bar = make_bar(db_session)
    bar.phone = phone
    make_owner(db_session, owner_user, bar, operator, contact_phone=CONTACT, contact_phone_public=consented)
    return bar


def patch(client, headers, bar, body):
    return client.patch(f"/api/bars/{bar.id}", headers=headers, json=body)


def customer_phone(client, bar) -> tuple[str | None, str | None]:
    body = client.get(f"/api/bars/{bar.id}/menu").json()
    return body["phone"], body["phoneSource"]


def stored_consent(db_session, bar) -> bool:
    db_session.expire_all()
    return db_session.scalar(
        select(BarOwnerApplication.contact_phone_public)
        .join(BarOwner, BarOwner.application_id == BarOwnerApplication.id)
        .where(BarOwner.bar_id == bar.id, BarOwner.revoked_at.is_(None))
    )


def field_errors(response) -> list[tuple[str, str]]:
    assert response.status_code == 422, response.text
    error = response.json()["error"]
    assert error["code"] == "VALIDATION_FAILED"
    return [(item["path"], item["code"]) for item in error["fieldErrors"]]


# ---- the owner ----


def test_the_owner_agrees_after_approval_and_customers_see_the_phone(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, consented=False)
    before = client.get(f"/api/bars/{bar.id}", headers=bearer(supabase, OWNER_SUBJECT)).json()
    assert (before["ownerContactPhonePublic"], before["customerPhone"]) == (False, None)
    assert customer_phone(client, bar) == (None, None)

    response = patch(client, bearer(supabase, OWNER_SUBJECT), bar, {"ownerContactPhonePublic": True})

    assert response.status_code == 200, response.text
    body = response.json()
    assert (body["ownerContactPhonePublic"], body["customerPhone"], body["customerPhoneSource"]) == (
        True,
        CONTACT,
        "owner_contact",
    )
    assert body["phone"] is None
    assert body["updatedAt"] != before["updatedAt"]
    assert stored_consent(db_session, bar) is True
    assert customer_phone(client, bar) == (CONTACT, "owner_contact")
    # The application shows the consent as it is now (3.11.1).
    [application] = client.get("/api/me/owner-applications", headers=bearer(supabase, OWNER_SUBJECT)).json()["items"]
    assert application["contactPhonePublic"] is True


def test_the_owner_withdraws_and_the_phone_disappears(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, consented=True)
    assert customer_phone(client, bar) == (CONTACT, "owner_contact")

    response = patch(client, bearer(supabase, OWNER_SUBJECT), bar, {"ownerContactPhonePublic": False})

    assert response.status_code == 200, response.text
    assert (response.json()["ownerContactPhonePublic"], response.json()["customerPhone"]) == (False, None)
    assert stored_consent(db_session, bar) is False
    assert customer_phone(client, bar) == (None, None)


def test_the_bar_phone_still_comes_first(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, phone="02-000-0000", consented=False)

    response = patch(client, bearer(supabase, OWNER_SUBJECT), bar, {"ownerContactPhonePublic": True})

    assert response.status_code == 200, response.text
    assert (response.json()["customerPhone"], response.json()["customerPhoneSource"]) == ("02-000-0000", "bar")
    assert customer_phone(client, bar) == ("02-000-0000", "bar")
    # The consent is kept for when the bar phone is removed (by an operator, or an approved change request).
    response = patch(client, bearer(supabase, OPERATOR_SUBJECT), bar, {"phone": None})
    assert customer_phone(client, bar) == (CONTACT, "owner_contact")


def test_sent_with_other_fields_everything_changes_together(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, consented=False)

    response = patch(
        client, bearer(supabase, OWNER_SUBJECT), bar, {"description": "조용한 바", "ownerContactPhonePublic": True}
    )

    assert response.status_code == 200, response.text
    assert (response.json()["description"], response.json()["ownerContactPhonePublic"]) == ("조용한 바", True)


def test_the_same_value_is_no_change(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, consented=True)
    before = client.get(f"/api/bars/{bar.id}", headers=bearer(supabase, OWNER_SUBJECT)).json()["updatedAt"]

    response = patch(client, bearer(supabase, OWNER_SUBJECT), bar, {"ownerContactPhonePublic": True})

    assert response.status_code == 200, response.text
    assert response.json()["updatedAt"] == before


def test_the_consent_is_changed_under_the_bar_lock(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, consented=False)

    with recorded_statements(db_session) as statements:
        assert patch(client, bearer(supabase, OWNER_SUBJECT), bar, {"ownerContactPhonePublic": True}).status_code == 200

    lock = next(i for i, sql in enumerate(statements) if "FOR UPDATE" in sql)
    assert "FROM bars" in statements[lock]
    write = next(i for i, sql in enumerate(statements) if sql.startswith("UPDATE bar_owner_applications"))
    assert lock < write


def test_an_owner_revoked_before_the_lock_is_forbidden(db_session, owner_user, operator):
    """The route found the caller to be the owner; the check under the lock refuses a removal since."""
    bar = owned_bar(db_session, owner_user, operator, consented=False)
    ownership = db_session.scalar(select(BarOwner).where(BarOwner.bar_id == bar.id))
    ownership.revoked_at, ownership.revoked_by_user_id = datetime.now(timezone.utc), owner_user.id
    db_session.flush()
    caller = Principal(kind="supabase", subject=OWNER_SUBJECT, claims={})

    with pytest.raises(ApiError) as caught:
        update_bar(db_session, bar, BarUpdateInput(ownerContactPhonePublic=True), principal=caller, base_url="")

    assert (caught.value.status_code, caught.value.code) == (403, "FORBIDDEN")
    assert db_session.scalar(
        select(BarOwnerApplication.contact_phone_public).where(BarOwnerApplication.id == ownership.application_id)
    ) is False


def test_a_removed_owner_cannot_change_it(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, consented=False)
    ownership = db_session.scalar(select(BarOwner).where(BarOwner.bar_id == bar.id))
    ownership.revoked_at, ownership.revoked_by_user_id = datetime.now(timezone.utc), owner_user.id
    db_session.flush()

    response = patch(client, bearer(supabase, OWNER_SUBJECT), bar, {"ownerContactPhonePublic": True})

    assert (response.status_code, response.json()["error"]["code"]) == (403, "FORBIDDEN")


# ---- an operator ----


def test_an_operator_withdraws_the_consent(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, consented=True)

    response = patch(client, bearer(supabase, OPERATOR_SUBJECT), bar, {"ownerContactPhonePublic": False})

    assert response.status_code == 200, response.text
    assert response.json()["ownerContactPhonePublic"] is False
    assert customer_phone(client, bar) == (None, None)


def test_an_operator_cannot_give_the_consent(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, consented=False)

    response = patch(
        client, bearer(supabase, OPERATOR_SUBJECT), bar, {"description": "바뀌면 안 됨", "ownerContactPhonePublic": True}
    )

    assert field_errors(response) == [("ownerContactPhonePublic", "OWNER_CONSENT_REQUIRED")]
    assert stored_consent(db_session, bar) is False
    # The whole request is refused.
    db_session.refresh(bar)
    assert bar.description is None


def test_an_operator_who_owns_the_bar_may_give_their_own_consent(client, db_session, supabase, operator):
    bar = owned_bar(db_session, operator, make_user(db_session, "reviewer-subject"), consented=False)

    response = patch(client, bearer(supabase, OPERATOR_SUBJECT), bar, {"ownerContactPhonePublic": True})

    assert response.status_code == 200, response.text
    assert response.json()["ownerContactPhonePublic"] is True


@pytest.mark.parametrize("consent", [True, False])
def test_a_bar_without_an_owner_has_no_consent_to_change(client, db_session, supabase, operator, consent):
    bar = make_bar(db_session)
    assert client.get(f"/api/bars/{bar.id}", headers=bearer(supabase, OPERATOR_SUBJECT)).json()[
        "ownerContactPhonePublic"
    ] is None

    response = patch(client, bearer(supabase, OPERATOR_SUBJECT), bar, {"ownerContactPhonePublic": consent})

    assert field_errors(response) == [("ownerContactPhonePublic", "BAR_OWNER_NOT_FOUND")]


def test_the_consent_error_comes_with_the_other_field_errors(client, db_session, supabase, operator):
    bar = make_bar(db_session)

    response = patch(
        client, bearer(supabase, OPERATOR_SUBJECT), bar, {"latitude": 37.5, "ownerContactPhonePublic": False}
    )

    assert field_errors(response) == [
        ("longitude", "LAT_LNG_REQUIRED_TOGETHER"),
        ("ownerContactPhonePublic", "BAR_OWNER_NOT_FOUND"),
    ]


# ---- validation ----


@pytest.mark.parametrize(
    ("value", "code"),
    [("true", "BOOL_TYPE"), (1, "BOOL_TYPE"), (0, "BOOL_TYPE"), ("yes", "BOOL_TYPE"), (None, "NULL_NOT_ALLOWED")],
)
def test_the_consent_must_be_a_json_boolean(client, db_session, supabase, owner_user, operator, value, code):
    bar = owned_bar(db_session, owner_user, operator, consented=False)

    response = patch(client, bearer(supabase, OWNER_SUBJECT), bar, {"ownerContactPhonePublic": value})

    assert field_errors(response) == [("ownerContactPhonePublic", code)]
    assert stored_consent(db_session, bar) is False


def test_leaving_it_out_changes_nothing(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, consented=True)

    response = patch(client, bearer(supabase, OWNER_SUBJECT), bar, {"description": "소개"})

    assert response.status_code == 200, response.text
    assert response.json()["ownerContactPhonePublic"] is True
    assert stored_consent(db_session, bar) is True
