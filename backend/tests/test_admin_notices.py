"""Discord notices of new operator work (I5-A5): a new owner application, a new menu item check, a new bar
change request (spec 3.20).

The notifier is a fake that records messages. The Discord implementation is tested with `httpx.post`
replaced, so no test calls Discord.
"""

import logging
from contextlib import contextmanager
from uuid import uuid4

import httpx
import pytest
from sqlalchemy import select

from app.adapters import admin_notifier
from app.adapters.admin_notifier import DiscordAdminNotifier, load_admin_notifier, send_quietly
from app.adapters.business_verification import BusinessCheck
from app.api import deps
from app.main import app
from app.models import BarMenuItem, BusinessStatus, CheckReason, MenuItemKind, User, UserType
from app.services import admin_notices
from app.services.business_check import RecentBusinessChecks
from app.services.menu_checks import raise_check
from app.services.request_limits import InMemoryDailyLimiter
from tests.factories import make_bar, make_owner, make_user, publish_menu
from tests.review_support import make_glenfiddich
from tests.test_menu_check_api import PUBLISHED, add_unlinked
from tests.test_owner_applications_api import NOW, SUBJECT, FakeVerifier, apply, existing_bar_body, new_bar_body

WEBHOOK = "https://discord.com/api/webhooks/123/secret-token"
ADMIN_URL = "http://testserver/admin/"
# What an application or a menu edit carries that must never reach Discord.
PRIVATE = ["010-1234-5678", "02-1234-5678", "123-45-67891", "1234567891", "김사장", "대표 본인입니다", "owner@example.com"]


class FakeNotifier:
    def __init__(self) -> None:
        self.sent: list[str] = []

    def send(self, text: str) -> None:
        self.sent.append(text)


@pytest.fixture
def verifier():
    fake = FakeVerifier()
    overrides = {
        deps.get_business_verifier: lambda: fake,
        deps.get_request_limiter: lambda: InMemoryDailyLimiter(),
        deps.get_recent_business_checks: lambda: RecentBusinessChecks(),
        deps.get_clock: lambda: lambda: NOW,
    }
    app.dependency_overrides.update(overrides)
    yield fake
    for dependency in overrides:
        app.dependency_overrides.pop(dependency, None)


@pytest.fixture
def auth(db_session, supabase):
    make_user(db_session, SUBJECT, email="owner@example.com", display_name="김사장")
    return {"Authorization": f"Bearer {supabase.token(sub=SUBJECT)}"}


@pytest.fixture
def operator(token_for):
    return {"Authorization": f"Bearer {token_for('operator')}"}


@pytest.fixture
def glenfiddich(db_session):
    return make_glenfiddich(db_session)


@pytest.fixture
def seorosang(db_session, glenfiddich):
    """A bar selling Glenfiddich 12 at menu version 1."""
    bar = make_bar(db_session, "Seorosang")
    publish_menu(db_session, bar, [(glenfiddich[12], "글렌피딕 12년", [("잔", 30, 17000)])], published_at=PUBLISHED)
    db_session.commit()
    return bar


@pytest.fixture
def notifier():
    fake = FakeNotifier()
    app.dependency_overrides[deps.get_admin_notifier] = lambda: fake
    yield fake
    app.dependency_overrides.pop(deps.get_admin_notifier, None)


@pytest.fixture
def no_http(monkeypatch):
    """Fail the test if anything posts over HTTP."""

    def refuse(*args, **kwargs):
        raise AssertionError("no HTTP call expected")

    monkeypatch.setattr(admin_notifier.httpx, "post", refuse)


def assert_no_private_data(message: str) -> None:
    for value in PRIVATE:
        assert value not in message


# Owner applications


def test_a_new_bar_application_sends_one_notice(client, notifier, auth, verifier):
    response = apply(client, auth, new_bar_body(applicantNote="대표 본인입니다"))

    assert response.status_code == 201, response.text
    assert notifier.sent == [
        "[BottleMap 운영] 처리할 일이 생겼습니다.\n- 업주 신청 (새 업장): 신림 몰트 하우스\n" + ADMIN_URL
    ]
    assert_no_private_data(notifier.sent[0])


def test_an_existing_bar_application_names_the_bar(client, db_session, notifier, auth, verifier):
    seorosang = make_bar(db_session, "Seorosang")

    response = apply(client, auth, existing_bar_body(seorosang))

    assert response.status_code == 201, response.text
    assert len(notifier.sent) == 1
    assert "- 업주 신청 (기존 업장): Seorosang" in notifier.sent[0]
    assert_no_private_data(notifier.sent[0])


def test_applying_again_after_canceling_sends_again(client, notifier, auth, verifier):
    first = apply(client, auth, new_bar_body())
    client.post(f"/api/owner-applications/{first.json()['applicationId']}/cancel", headers=auth)

    again = apply(client, auth, new_bar_body())

    assert again.status_code == 201, again.text
    assert len(notifier.sent) == 2


def test_failed_applications_send_nothing(client, db_session, notifier, auth, verifier):
    assert apply(client, auth, new_bar_body(businessRegistrationNumber="1")).status_code == 422
    verifier.answer = BusinessCheck(False)
    assert apply(client, auth, new_bar_body()).status_code == 422  # BUSINESS_VERIFICATION_FAILED
    verifier.answer = BusinessCheck(True, BusinessStatus.ACTIVE)
    assert apply(client, auth, new_bar_body()).status_code == 201
    notifier.sent.clear()

    duplicate = apply(client, auth, new_bar_body())

    assert duplicate.status_code == 409
    assert notifier.sent == []


# Menu item checks


def test_a_new_menu_check_sends_one_notice(client, notifier, operator, seorosang):
    add_unlinked(client, seorosang, operator, name="글렌알라키 10 CS")

    assert notifier.sent == ["[BottleMap 운영] 처리할 일이 생겼습니다.\n- 메뉴 확인 요청 1건: Seorosang\n" + ADMIN_URL]


def test_a_menu_edit_without_a_new_check_sends_nothing(client, notifier, operator, seorosang, glenfiddich):
    menu = client.get(f"/api/bars/{seorosang.id}/menu").json()
    body = {
        "menuVersion": menu["menuVersion"],
        "productId": str(glenfiddich[15].id),
        "options": [{"optionLabel": "잔", "pourMl": 30, "priceKrw": 20000}],
    }

    response = client.post(f"/api/bars/{seorosang.id}/menu/items", json=body, headers=operator)

    assert response.status_code == 201, response.text
    assert notifier.sent == []


def test_a_failed_menu_edit_sends_nothing(client, notifier, operator, seorosang):
    body = {
        "menuVersion": 99,
        "kind": "whisky",
        "displayName": "글렌알라키 10 CS",
        "options": [{"optionLabel": "잔", "pourMl": 30, "priceKrw": 26000}],
    }

    response = client.post(f"/api/bars/{seorosang.id}/menu/items", json=body, headers=operator)

    assert response.status_code == 409, response.text
    assert notifier.sent == []


# Bar change requests (spec 3.20)

NEW_PLACE = {"address": "서울특별시 관악구 신림로 2 3층", "latitude": 37.484102, "longitude": 126.929815}


@pytest.fixture
def owner(db_session, auth):
    """`auth` as the current owner of Seorosang: (headers, bar)."""
    bar = make_bar(db_session, "Seorosang")
    reviewer = make_user(db_session, "reviewer-subject", user_type=UserType.OPERATOR)
    make_owner(db_session, db_session.scalar(select(User).where(User.auth_subject == SUBJECT)), bar, reviewer)
    return auth, bar


@pytest.fixture
def reviewer(db_session, supabase):
    """Headers of a Supabase operator with a users row, who may approve and reject."""
    make_user(db_session, "operator-subject", user_type=UserType.OPERATOR)
    return {"Authorization": f"Bearer {supabase.token(sub='operator-subject')}"}


def request_change(client, owner, body):
    headers, bar = owner
    return client.post(f"/api/bars/{bar.id}/change-requests", headers=headers, json=body)


def test_a_change_request_names_the_bar_and_what_changes(client, notifier, owner):
    response = request_change(client, owner, {"name": "신림 몰트 하우스", **NEW_PLACE})

    assert response.status_code == 201, response.text
    assert notifier.sent == [
        "[BottleMap 운영] 처리할 일이 생겼습니다.\n- 업장 정보 변경 요청 (업장명, 주소, 위치): Seorosang\n" + ADMIN_URL
    ]
    # The current name only: the requested values are for /admin.
    assert "신림" not in notifier.sent[0]
    assert_no_private_data(notifier.sent[0])


def test_a_phone_change_says_phone_without_the_number(client, notifier, owner):
    assert request_change(client, owner, {"phone": "02-111-2222"}).status_code == 201

    assert "- 업장 정보 변경 요청 (전화번호): Seorosang" in notifier.sent[0]
    assert "02-111-2222" not in notifier.sent[0]


def test_a_location_correction_says_only_location(client, notifier, owner):
    assert request_change(client, owner, {"latitude": 37.4791, "longitude": 126.951}).status_code == 201

    assert "- 업장 정보 변경 요청 (위치): Seorosang" in notifier.sent[0]


@pytest.mark.parametrize(
    "body", [{"name": "Seorosang"}, {"address": "새 주소"}], ids=["no changes", "address without coordinates"]
)
def test_a_refused_change_request_sends_nothing(client, notifier, owner, body):
    assert request_change(client, owner, body).status_code == 422

    assert notifier.sent == []


def test_only_a_new_request_sends(client, db_session, notifier, owner, reviewer):
    headers, _ = owner
    first = request_change(client, owner, {"name": "새 이름"}).json()
    # A second request while one is pending is refused; canceling is the owner's own step.
    assert request_change(client, owner, {"name": "또 다른 이름"}).status_code == 409
    assert client.post(f"/api/bar-change-requests/{first['changeRequestId']}/cancel", headers=headers).status_code == 200
    second = request_change(client, owner, {"name": "또 다른 이름"}).json()
    assert len(notifier.sent) == 2

    # Approving and rejecting are the operators' own work and send nothing.
    rejected = client.post(
        f"/api/bar-change-requests/{second['changeRequestId']}/reject", headers=reviewer, json={"reason": "확인 불가"}
    )
    third = request_change(client, owner, {"name": "세 번째 이름"}).json()
    approved = client.post(f"/api/bar-change-requests/{third['changeRequestId']}/approve", headers=reviewer)

    assert (rejected.status_code, approved.status_code) == (200, 200)
    assert len(notifier.sent) == 3


# Off, and failures


def test_without_the_setting_nothing_is_sent(client, no_http, auth, verifier, monkeypatch):
    monkeypatch.setenv("DISCORD_ADMIN_WEBHOOK_URL", "  ")
    deps.get_admin_notifier.cache_clear()

    assert apply(client, auth, new_bar_body()).status_code == 201
    assert load_admin_notifier() is None
    monkeypatch.delenv("DISCORD_ADMIN_WEBHOOK_URL")
    assert load_admin_notifier() is None


def test_a_failed_send_keeps_the_answer_and_logs_no_url(client, auth, verifier, monkeypatch, caplog):
    def timeout(url, **kwargs):
        raise httpx.ConnectTimeout(f"timed out connecting to {url}")

    monkeypatch.setattr(admin_notifier.httpx, "post", timeout)
    app.dependency_overrides[deps.get_admin_notifier] = lambda: DiscordAdminNotifier(WEBHOOK)
    try:
        with caplog.at_level(logging.WARNING, logger=admin_notifier.__name__):
            response = apply(client, auth, new_bar_body())
    finally:
        app.dependency_overrides.pop(deps.get_admin_notifier, None)

    assert response.status_code == 201, response.text
    assert "Admin notice was not sent: timed out after 3 s" in caplog.text
    assert "secret-token" not in caplog.text


def test_the_discord_notifier_posts_the_text_without_mentions(monkeypatch):
    calls = []

    def post(url, **kwargs):
        calls.append((url, kwargs))
        return httpx.Response(204)

    monkeypatch.setattr(admin_notifier.httpx, "post", post)

    DiscordAdminNotifier(WEBHOOK).send("x" * 2500)

    (url, kwargs), = calls
    assert url == WEBHOOK
    assert kwargs["timeout"] == 3.0
    assert kwargs["json"]["allowed_mentions"] == {"parse": []}
    assert len(kwargs["json"]["content"]) == 2000
    assert repr(DiscordAdminNotifier(WEBHOOK)) == "DiscordAdminNotifier()"


@pytest.mark.parametrize(
    ("answer", "logged"),
    [
        (httpx.Response(404), "HTTP 404"),
        # httpx does not follow redirects, so the message never reached Discord.
        (httpx.Response(301, headers={"Location": "https://example.com/elsewhere"}), "HTTP 301"),
        (httpx.ConnectError("could not reach " + WEBHOOK), "ConnectError"),
        (httpx.ReadTimeout("read timeout on " + WEBHOOK), "timed out after 3 s"),
    ],
)
def test_send_failures_are_logged_by_kind_only(monkeypatch, caplog, answer, logged):
    def post(url, **kwargs):
        if isinstance(answer, Exception):
            raise answer
        return answer

    monkeypatch.setattr(admin_notifier.httpx, "post", post)
    with caplog.at_level(logging.WARNING, logger=admin_notifier.__name__):
        send_quietly(DiscordAdminNotifier(WEBHOOK), "text")

    assert f"Admin notice was not sent: {logged}" in caplog.text
    assert "secret-token" not in caplog.text


def test_a_setting_that_is_not_https_stops_the_start(monkeypatch):
    monkeypatch.setenv("DISCORD_ADMIN_WEBHOOK_URL", "http://discord.com/api/webhooks/123/secret-token")

    with pytest.raises(RuntimeError) as error:
        load_admin_notifier()

    assert "secret-token" not in str(error.value)
    monkeypatch.setenv("DISCORD_ADMIN_WEBHOOK_URL", WEBHOOK)
    assert isinstance(load_admin_notifier(), DiscordAdminNotifier)


# The session hooks


@contextmanager
def bound():
    sent: list[str] = []
    token = admin_notices.bind(sent.append, ADMIN_URL)
    try:
        yield sent
    finally:
        admin_notices.unbind(token)


def unlinked_item(session, bar, key) -> BarMenuItem:
    item = BarMenuItem(bar_id=bar.id, kind=MenuItemKind.WHISKY, name_key=key)
    session.add(item)
    session.flush()
    return item


def test_checks_of_one_commit_go_in_one_message(db_session):
    first, second = make_bar(db_session, "Seorosang"), make_bar(db_session, "  Malt\n House  ")
    items = [unlinked_item(db_session, first, "a"), unlinked_item(db_session, first, "b")]
    items.append(unlinked_item(db_session, second, "c"))
    db_session.commit()

    with bound() as sent:
        for item in items:
            raise_check(db_session, item, "이름", CheckReason.UNLINKED)
        db_session.commit()
        # Another reason on a check that is already open is not new work.
        raise_check(db_session, items[0], "이름", CheckReason.PRICE_CONFLICT)
        db_session.commit()

    assert sent == [
        "[BottleMap 운영] 처리할 일이 생겼습니다.\n"
        "- 메뉴 확인 요청 2건: Seorosang\n- 메뉴 확인 요청 1건: Malt House\n" + ADMIN_URL
    ]


def test_a_rolled_back_check_sends_nothing_and_a_savepoint_keeps_the_rest(db_session):
    bar_ = make_bar(db_session, "Seorosang")
    items = [unlinked_item(db_session, bar_, key) for key in ("a", "b", "c")]
    db_session.commit()

    with bound() as sent:
        raise_check(db_session, items[0], "이름", CheckReason.UNLINKED)
        db_session.rollback()
        db_session.commit()
        assert sent == []

        raise_check(db_session, items[1], "이름", CheckReason.UNLINKED)
        savepoint = db_session.begin_nested()
        raise_check(db_session, items[2], "이름", CheckReason.UNLINKED)
        savepoint.rollback()
        db_session.commit()

    assert sent == ["[BottleMap 운영] 처리할 일이 생겼습니다.\n- 메뉴 확인 요청 1건: Seorosang\n" + ADMIN_URL]


def test_a_released_savepoint_waits_for_the_outer_commit(db_session):
    bar_ = make_bar(db_session, "Seorosang")
    items = [unlinked_item(db_session, bar_, key) for key in ("a", "b")]
    db_session.commit()

    with bound() as sent:
        # Released, but the outer transaction rolls back: nothing happened, so nothing is sent.
        with db_session.begin_nested():
            raise_check(db_session, items[0], "이름", CheckReason.UNLINKED)
        assert sent == []
        db_session.rollback()
        assert sent == []

        # Released, then the outer transaction commits: sent once, then.
        with db_session.begin_nested():
            raise_check(db_session, items[1], "이름", CheckReason.UNLINKED)
        assert sent == []
        db_session.commit()

    assert sent == ["[BottleMap 운영] 처리할 일이 생겼습니다.\n- 메뉴 확인 요청 1건: Seorosang\n" + ADMIN_URL]


def test_unbound_commits_send_nothing(db_session):
    item = unlinked_item(db_session, make_bar(db_session), "a")
    with bound() as sent:
        token = admin_notices.bind(None, ADMIN_URL)
        raise_check(db_session, item, "이름", CheckReason.UNLINKED)
        db_session.commit()
        admin_notices.unbind(token)
        db_session.commit()

    assert sent == []
    assert admin_notices.PENDING_KEY not in db_session.info


def test_a_long_or_missing_name_is_shortened():
    notice = admin_notices._Notice("owner_application", None, proposed_bar_name="가" * 100, new_bar=True)
    missing = admin_notices._Notice("menu_check", None)

    message = admin_notices.format_message([notice, missing], {}, ADMIN_URL)

    assert f"- 업주 신청 (새 업장): {'가' * 79}…" in message
    assert "- 메뉴 확인 요청 1건: (이름 없음)" in message


def test_every_kind_of_one_commit_goes_in_one_message_in_order():
    bar_id = uuid4()
    notices = [
        admin_notices._Notice("bar_change_request", bar_id, changed_fields=("업장명",)),
        admin_notices._Notice("menu_check", bar_id),
        admin_notices._Notice("owner_application", bar_id),
    ]

    message = admin_notices.format_message(notices, {bar_id: "Seorosang"}, ADMIN_URL)

    assert message.splitlines() == [
        "[BottleMap 운영] 처리할 일이 생겼습니다.",
        "- 업주 신청 (기존 업장): Seorosang",
        "- 메뉴 확인 요청 1건: Seorosang",
        "- 업장 정보 변경 요청 (업장명): Seorosang",
        ADMIN_URL,
    ]
