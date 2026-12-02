"""Hiding the bar's own phone from customers without removing it (API spec 3.6, 3.7, 3.9, 3.11.2;
migration 8e2b5d7f4a19).

`bars.phone_public` decides whether customers see `phone`. A hidden phone shows them no phone at all, not
the owner's contact phone instead; a bar without a phone follows the contact phone consent as before. The
bar's managers always see `phone`. A new bar takes the applicant's `proposedBar.phonePublic` on approval.
"""

import os
from uuid import UUID

import pytest
from alembic import command
from alembic.config import Config
from sqlalchemy import text

from app.models import Bar, BarOwnerApplication, UserType
from tests.conftest import BACKEND_DIR
from tests.factories import make_bar, make_owner, make_user
from tests.test_customer_phone_api import applying, application_body  # noqa: F401 (fixture)

OWNER_SUBJECT = "owner-subject"
OPERATOR_SUBJECT = "operator-subject"
CUSTOMER_SUBJECT = "customer-subject"
BAR_PHONE = "02-000-0000"
CONTACT = "010-1234-5678"


@pytest.fixture
def operator(db_session):
    return make_user(db_session, OPERATOR_SUBJECT, user_type=UserType.OPERATOR)


@pytest.fixture
def owner_user(db_session):
    return make_user(db_session, OWNER_SUBJECT)


def bearer(supabase, subject: str) -> dict:
    return {"Authorization": f"Bearer {supabase.token(sub=subject)}"}


def owned_bar(db_session, owner_user, operator, *, phone: str | None, public: bool, consented: bool):
    bar = make_bar(db_session)
    bar.phone, bar.phone_public = phone, public
    make_owner(db_session, owner_user, bar, operator, contact_phone=CONTACT, contact_phone_public=consented)
    return bar


def callers(supabase) -> dict[str, dict]:
    return {"guest": {}, "customer": bearer(supabase, CUSTOMER_SUBJECT)}


def customer_phone(client, bar, headers=None) -> tuple[str | None, str | None]:
    """`phone` and `phoneSource` of the customer bar menu (3.9)."""
    body = client.get(f"/api/bars/{bar.id}/menu", headers=headers or {}).json()
    return body["phone"], body["phoneSource"]


def managed(client, headers, bar) -> tuple[str | None, bool, str | None, str | None]:
    """`phone`, `phonePublic`, `customerPhone` and `customerPhoneSource` of the bar detail (3.6)."""
    body = client.get(f"/api/bars/{bar.id}", headers=headers).json()
    return body["phone"], body["phonePublic"], body["customerPhone"], body["customerPhoneSource"]


def patch(client, headers, bar, body):
    return client.patch(f"/api/bars/{bar.id}", headers=headers, json=body)


def field_errors(response) -> list[tuple[str, str]]:
    assert response.status_code == 422, response.text
    error = response.json()["error"]
    assert error["code"] == "VALIDATION_FAILED"
    return [(item["path"], item["code"]) for item in error["fieldErrors"]]


def stored_public(db_session, bar) -> bool:
    db_session.expire_all()
    return db_session.get(Bar, bar.id).phone_public


# ---- what customers see (3.9) ----


@pytest.mark.parametrize("caller", ["guest", "customer"])
@pytest.mark.parametrize("consented", [True, False])
def test_a_public_bar_phone_is_shown(client, db_session, supabase, owner_user, operator, caller, consented):
    bar = owned_bar(db_session, owner_user, operator, phone=BAR_PHONE, public=True, consented=consented)

    assert customer_phone(client, bar, callers(supabase)[caller]) == (BAR_PHONE, "bar")


@pytest.mark.parametrize("caller", ["guest", "customer"])
@pytest.mark.parametrize("consented", [True, False])
def test_a_hidden_bar_phone_shows_no_phone_not_the_contact_phone(
    client, db_session, supabase, owner_user, operator, caller, consented
):
    bar = owned_bar(db_session, owner_user, operator, phone=BAR_PHONE, public=False, consented=consented)

    assert customer_phone(client, bar, callers(supabase)[caller]) == (None, None)


def test_a_hidden_phone_of_a_bar_without_an_owner_shows_no_phone(client, db_session):
    bar = make_bar(db_session)
    bar.phone_public = False
    db_session.flush()

    assert customer_phone(client, bar) == (None, None)


@pytest.mark.parametrize("public", [True, False])
@pytest.mark.parametrize(("consented", "expected"), [(True, (CONTACT, "owner_contact")), (False, (None, None))])
def test_without_a_bar_phone_the_contact_phone_rule_is_unchanged(
    client, db_session, owner_user, operator, public, consented, expected
):
    bar = owned_bar(db_session, owner_user, operator, phone=None, public=public, consented=consented)

    assert customer_phone(client, bar) == expected


# ---- what the bar's managers see (3.6, 3.11.9) ----


def test_managers_still_see_a_hidden_phone(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, phone=BAR_PHONE, public=False, consented=True)

    assert managed(client, bearer(supabase, OWNER_SUBJECT), bar) == (BAR_PHONE, False, None, None)
    assert managed(client, bearer(supabase, OPERATOR_SUBJECT), bar) == (BAR_PHONE, False, None, None)
    [mine] = client.get("/api/me/bars", headers=bearer(supabase, OWNER_SUBJECT)).json()["items"]
    assert (mine["phone"], mine["phonePublic"], mine["customerPhone"]) == (BAR_PHONE, False, None)


def test_a_public_phone_is_what_customers_see(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, phone=BAR_PHONE, public=True, consented=False)

    assert managed(client, bearer(supabase, OWNER_SUBJECT), bar) == (BAR_PHONE, True, BAR_PHONE, "bar")


# ---- changing it (3.7) ----


@pytest.mark.parametrize("subject", [OWNER_SUBJECT, OPERATOR_SUBJECT])
def test_the_owner_and_an_operator_hide_and_show_the_phone(client, db_session, supabase, owner_user, operator, subject):
    bar = owned_bar(db_session, owner_user, operator, phone=BAR_PHONE, public=True, consented=True)
    headers = bearer(supabase, subject)

    hidden = patch(client, headers, bar, {"phonePublic": False})

    assert hidden.status_code == 200, hidden.text
    body = hidden.json()
    assert (body["phone"], body["phonePublic"], body["customerPhone"], body["customerPhoneSource"]) == (
        BAR_PHONE,
        False,
        None,
        None,
    )
    assert stored_public(db_session, bar) is False
    assert customer_phone(client, bar) == (None, None)

    shown = patch(client, headers, bar, {"phonePublic": True})

    assert (shown.json()["phonePublic"], shown.json()["customerPhone"]) == (True, BAR_PHONE)
    assert customer_phone(client, bar) == (BAR_PHONE, "bar")


@pytest.mark.parametrize("body", [{}, {"description": "조용한 바"}, {"phone": "02-111-2222"}, {"phone": None}])
def test_leaving_it_out_keeps_a_hidden_phone_hidden(client, db_session, supabase, owner_user, operator, body):
    bar = owned_bar(db_session, owner_user, operator, phone=BAR_PHONE, public=False, consented=True)
    # Only an operator changes the phone itself (spec 3.20); an owner's is a change request.
    caller = OPERATOR_SUBJECT if "phone" in body else OWNER_SUBJECT

    response = patch(client, bearer(supabase, caller), bar, body)

    assert response.status_code == 200, response.text
    assert response.json()["phonePublic"] is False
    assert stored_public(db_session, bar) is False


def test_a_new_phone_of_a_hidden_bar_stays_hidden(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, phone=BAR_PHONE, public=False, consented=True)

    # By an operator: an owner's new phone is a change request (spec 3.20), applied as an operator's would be.
    assert patch(client, bearer(supabase, OPERATOR_SUBJECT), bar, {"phone": "02-111-2222"}).status_code == 200

    assert customer_phone(client, bar) == (None, None)


def test_removing_a_hidden_phone_brings_back_the_consented_contact_phone(
    client, db_session, supabase, owner_user, operator
):
    bar = owned_bar(db_session, owner_user, operator, phone=BAR_PHONE, public=False, consented=True)

    response = patch(client, bearer(supabase, OPERATOR_SUBJECT), bar, {"phone": None})

    assert (response.json()["customerPhone"], response.json()["customerPhoneSource"]) == (CONTACT, "owner_contact")
    assert customer_phone(client, bar) == (CONTACT, "owner_contact")


def test_another_owner_cannot_change_it(client, db_session, supabase, owner_user, operator):
    bar = owned_bar(db_session, owner_user, operator, phone=BAR_PHONE, public=True, consented=False)
    owner_of_other = make_user(db_session, "other-owner-subject")
    make_owner(db_session, owner_of_other, make_bar(db_session, "다른 바"), operator)

    response = patch(client, bearer(supabase, "other-owner-subject"), bar, {"phonePublic": False})

    assert response.status_code == 403
    assert stored_public(db_session, bar) is True


@pytest.mark.parametrize(("value", "code"), [(None, "NULL_NOT_ALLOWED"), ("false", "BOOL_TYPE"), (0, "BOOL_TYPE")])
def test_it_must_be_a_json_boolean(client, db_session, supabase, owner_user, operator, value, code):
    bar = owned_bar(db_session, owner_user, operator, phone=BAR_PHONE, public=True, consented=False)

    response = patch(client, bearer(supabase, OWNER_SUBJECT), bar, {"phonePublic": value})

    assert field_errors(response) == [("phonePublic", code)]
    assert stored_public(db_session, bar) is True


# ---- the application (3.11.2) and its approval (3.11.7) ----


PROPOSED = {"name": "신림 몰트 하우스", "address": "서울 관악구 신림로 2", "phone": BAR_PHONE}
CONFIRMED = PROPOSED | {"latitude": 37.48, "longitude": 126.93}


def new_bar_body(**proposed) -> dict:
    return {
        "applicationType": "new_bar",
        "proposedBar": PROPOSED | proposed,
        "businessRegistrationNumber": "123-45-67891",
        "representativeName": "김사장",
        "openingDate": "2020-03-02",
        "contactPhone": CONTACT,
    }


def apply(client, supabase, body):
    response = client.post("/api/owner-applications", headers=bearer(supabase, OWNER_SUBJECT), json=body)
    assert response.status_code == 201, response.text
    return response.json()


def approve(client, supabase, application_id, body=None):
    response = client.post(
        f"/api/owner-applications/{application_id}/approve", headers=bearer(supabase, OPERATOR_SUBJECT), json=body
    )
    assert response.status_code == 200, response.text
    return response.json()


def approved_bar(client, db_session, supabase, application_id) -> Bar:
    created = approve(client, supabase, application_id, {"bar": CONFIRMED})
    return db_session.get(Bar, UUID(created["bar"]["barId"]))


def test_left_out_when_applying_the_phone_is_public(client, db_session, supabase, owner_user, operator, applying):
    application = apply(client, supabase, new_bar_body())

    assert application["proposedBar"]["phonePublic"] is True
    assert db_session.get(BarOwnerApplication, UUID(application["applicationId"])).proposed_phone_public is True

    bar = approved_bar(client, db_session, supabase, application["applicationId"])

    assert bar.phone_public is True
    assert customer_phone(client, bar) == (BAR_PHONE, "bar")


def test_a_hidden_phone_is_applied_on_approval(client, db_session, supabase, owner_user, operator, applying):
    application = apply(client, supabase, new_bar_body(phonePublic=False))

    assert application["status"] == "pending"
    assert application["proposedBar"] == PROPOSED | {"phonePublic": False}
    detail = client.get(
        f"/api/owner-applications/{application['applicationId']}", headers=bearer(supabase, OPERATOR_SUBJECT)
    )
    assert detail.json()["proposedBar"]["phonePublic"] is False

    bar = approved_bar(client, db_session, supabase, application["applicationId"])

    assert bar.phone_public is False
    assert customer_phone(client, bar) == (None, None)
    assert managed(client, bearer(supabase, OWNER_SUBJECT), bar) == (BAR_PHONE, False, None, None)


def test_a_hidden_phone_without_a_phone_is_accepted_too(client, db_session, supabase, owner_user, applying):
    application = apply(client, supabase, new_bar_body(phone=None, phonePublic=False))

    assert application["proposedBar"]["phonePublic"] is False


@pytest.mark.parametrize("value", ["false", 0, None])
def test_the_application_value_must_be_a_json_boolean(client, db_session, supabase, owner_user, applying, value):
    response = client.post(
        "/api/owner-applications", headers=bearer(supabase, OWNER_SUBJECT), json=new_bar_body(phonePublic=value)
    )

    assert field_errors(response) == [("proposedBar.phonePublic", "BOOL_TYPE")]
    assert db_session.query(BarOwnerApplication).count() == 0


def test_an_existing_bar_application_proposes_no_phone(client, db_session, supabase, owner_user, applying):
    application = apply(client, supabase, application_body(make_bar(db_session)))

    assert application["proposedBar"] is None
    assert db_session.get(BarOwnerApplication, UUID(application["applicationId"])).proposed_phone_public is None


def test_approving_an_existing_bar_keeps_its_setting(client, db_session, supabase, owner_user, operator, applying):
    bar = make_bar(db_session)
    bar.phone_public = False
    db_session.flush()
    application = apply(client, supabase, application_body(bar))

    approve(client, supabase, application["applicationId"])

    assert stored_public(db_session, bar) is False


# ---- the migration (8e2b5d7f4a19) ----

BEFORE = "3a8f2d6c1e97"
MIGRATION_SUBJECT = "phone-public-migration-subject"


@pytest.fixture
def migrations(monkeypatch):
    monkeypatch.setenv("POSTGRES_DATABASE", os.environ["POSTGRES_TEST_DATABASE"])
    config = Config(str(BACKEND_DIR / "alembic.ini"))
    try:
        yield config
    finally:
        command.upgrade(config, "head")


def columns_of(conn, table: str) -> set[str]:
    return set(
        conn.scalars(text("SELECT column_name FROM information_schema.columns WHERE table_name = :t"), {"t": table})
    )


def insert_application(conn, user_id, application_type: str, bar_id=None) -> UUID:
    return conn.scalar(
        text(
            "INSERT INTO bar_owner_applications (id, applicant_user_id, application_type, bar_id, proposed_bar_name,"
            " proposed_address, business_registration_number_ciphertext, business_registration_number_hmac,"
            " representative_name, opening_date, business_verification_result, business_checked_at,"
            " contact_phone) VALUES (gen_random_uuid(), :user, :type, :bar, :name, :address, '\\x00', :hmac,"
            " '김사장', '2020-03-02', 'unavailable', now(), '010-1234-5678') RETURNING id"
        ),
        {
            "user": user_id,
            "type": application_type,
            "bar": bar_id,
            "name": "바" if application_type == "new_bar" else None,
            "address": "주소" if application_type == "new_bar" else None,
            "hmac": bytes([len(application_type)]) * 32,
        },
    )


def test_existing_rows_keep_what_customers_see(db_engine, migrations):
    command.downgrade(migrations, BEFORE)
    try:
        with db_engine.begin() as conn:
            bar_id = conn.scalar(
                text(
                    "INSERT INTO bars (id, name, address, latitude, longitude, phone) VALUES "
                    "(gen_random_uuid(), 'migration bar', '주소', 37.5, 127.0, '02-000-0000') RETURNING id"
                )
            )
            user_id = conn.scalar(
                text(
                    "INSERT INTO users (id, auth_subject, user_type) VALUES (gen_random_uuid(), :subject, "
                    "'customer') RETURNING id"
                ),
                {"subject": MIGRATION_SUBJECT},
            )
            new_bar = insert_application(conn, user_id, "new_bar")
            existing_bar = insert_application(conn, user_id, "existing_bar", bar_id)

        command.upgrade(migrations, "head")

        with db_engine.connect() as conn:
            assert conn.scalar(text("SELECT phone_public FROM bars WHERE id = :id"), {"id": bar_id}) is True
            stored = dict(
                conn.execute(
                    text("SELECT id, proposed_phone_public FROM bar_owner_applications WHERE applicant_user_id = :u"),
                    {"u": user_id},
                ).all()
            )
            column = conn.execute(
                text(
                    "SELECT is_nullable, column_default FROM information_schema.columns "
                    "WHERE table_name = 'bars' AND column_name = 'phone_public'"
                )
            ).one()
        assert stored == {new_bar: True, existing_bar: None}
        assert tuple(column) == ("NO", "true")

        command.downgrade(migrations, BEFORE)
        with db_engine.connect() as conn:
            assert "phone_public" not in columns_of(conn, "bars")
            assert "proposed_phone_public" not in columns_of(conn, "bar_owner_applications")
    finally:
        command.upgrade(migrations, "head")
        with db_engine.begin() as conn:
            conn.execute(
                text(
                    "DELETE FROM bar_owner_applications WHERE applicant_user_id IN "
                    "(SELECT id FROM users WHERE auth_subject = :subject)"
                ),
                {"subject": MIGRATION_SUBJECT},
            )
            conn.execute(text("DELETE FROM users WHERE auth_subject = :subject"), {"subject": MIGRATION_SUBJECT})
            conn.execute(text("DELETE FROM bars WHERE name = 'migration bar'"))
