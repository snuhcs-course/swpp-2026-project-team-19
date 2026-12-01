"""Notices to the team when the operator dashboard (/admin) gets new work (I5-A5): a new owner
application, a new menu item check (spec 3.18), or an owner's request to change the bar's name, address
or location (3.20).

Services note the work on their session (`note_owner_application`, `note_menu_check`,
`note_bar_change_request`). The notices are
sent only after that session's transaction commits, so a request that fails or is rolled back sends
nothing, and a transaction retried on a write conflict (app.services.serializable) sends once. All
notices of one commit go in one message.

Where to send them is bound per request by the API (`bind`, from app.api.deps): it hands the message to
the request's background tasks, which run after the response, so the notice never delays or changes the
answer. Without a binding (the setting is empty, or the work runs outside a request) nothing is sent.

The message has only the kind of work, the bar's name (for a change request its current name and which
fields are to change, not the new values) and a link to /admin: no e-mail, phone, business number or photo.
"""

from collections import Counter
from collections.abc import Callable
from contextvars import ContextVar, Token
from dataclasses import dataclass
from uuid import UUID

from sqlalchemy import event, select
from sqlalchemy.orm import Session, SessionTransaction

from app.models import Bar, BarOwnerApplication, OwnerApplicationType

PENDING_KEY = "admin_notices"
MESSAGE_KEY = "admin_notice_message"
MAX_BAR_NAME_LENGTH = 80


@dataclass(frozen=True)
class _Notice:
    kind: str  # "owner_application", "menu_check" or "bar_change_request"
    bar_id: UUID | None
    proposed_bar_name: str | None = None
    new_bar: bool = False
    changed_fields: tuple[str, ...] = ()


@dataclass(frozen=True)
class _Binding:
    schedule: Callable[[str], None]
    admin_url: str


_binding: ContextVar[_Binding | None] = ContextVar("admin_notice_binding", default=None)


def bind(schedule: Callable[[str], None] | None, admin_url: str) -> Token:
    """Send this context's notices with `schedule(message)`, or none when `schedule` is None (notices
    off). Set by the API for each request."""
    return _binding.set(None if schedule is None else _Binding(schedule, admin_url))


def unbind(token: Token) -> None:
    _binding.reset(token)


def _note(session: Session, notice: _Notice) -> None:
    # Kept with the transaction it was made in, so that rolling back a savepoint drops only its own.
    transaction = session.get_nested_transaction() or session.get_transaction()
    session.info.setdefault(PENDING_KEY, []).append((transaction, notice))


def _within(transaction: SessionTransaction | None, ancestor: SessionTransaction) -> bool:
    while transaction is not None:
        if transaction is ancestor:
            return True
        transaction = transaction.parent
    return False


def note_owner_application(session: Session, application: BarOwnerApplication) -> None:
    """A new pending owner application, a reapplication included."""
    new_bar = application.application_type == OwnerApplicationType.NEW_BAR
    _note(
        session,
        _Notice(
            "owner_application",
            None if new_bar else application.bar_id,
            proposed_bar_name=application.proposed_bar_name if new_bar else None,
            new_bar=new_bar,
        ),
    )


def note_menu_check(session: Session, bar_id: UUID) -> None:
    """A newly opened menu item check (not a reason added to a check that is already open)."""
    _note(session, _Notice("menu_check", bar_id))


def note_bar_change_request(session: Session, bar_id: UUID, changed_fields: tuple[str, ...]) -> None:
    """A new pending change request; `changed_fields` are the words for what it changes, e.g. ("업장명",)."""
    _note(session, _Notice("bar_change_request", bar_id, changed_fields=changed_fields))


def _short(name: str | None) -> str:
    name = " ".join((name or "").split()) or "(이름 없음)"
    return name if len(name) <= MAX_BAR_NAME_LENGTH else name[: MAX_BAR_NAME_LENGTH - 1] + "…"


def format_message(notices: list[_Notice], bar_names: dict[UUID, str], admin_url: str) -> str:
    lines = ["[BottleMap 운영] 처리할 일이 생겼습니다."]
    for notice in notices:
        if notice.kind == "owner_application":
            if notice.new_bar:
                lines.append(f"- 업주 신청 (새 업장): {_short(notice.proposed_bar_name)}")
            else:
                lines.append(f"- 업주 신청 (기존 업장): {_short(bar_names.get(notice.bar_id))}")
    checks = Counter(notice.bar_id for notice in notices if notice.kind == "menu_check")
    for bar_id, count in checks.items():
        lines.append(f"- 메뉴 확인 요청 {count}건: {_short(bar_names.get(bar_id))}")
    for notice in notices:
        if notice.kind == "bar_change_request":
            fields = ", ".join(notice.changed_fields)
            lines.append(f"- 업장 정보 변경 요청 ({fields}): {_short(bar_names.get(notice.bar_id))}")
    lines.append(admin_url)
    return "\n".join(lines)


@event.listens_for(Session, "before_commit")
def _prepare(session: Session) -> None:
    # The bar names are read here, while the transaction can still run queries, and only when the
    # notices will be sent. Releasing a savepoint fires this too; only the outermost commit counts,
    # as the outer transaction can still roll back.
    if session.in_nested_transaction():
        return
    pending = session.info.get(PENDING_KEY)
    binding = _binding.get()
    if not pending or binding is None:
        return
    notices = [notice for _, notice in pending]
    ids = {notice.bar_id for notice in notices if notice.bar_id is not None}
    names = {row.id: row.name for row in session.execute(select(Bar.id, Bar.name).where(Bar.id.in_(ids)))} if ids else {}
    session.info[MESSAGE_KEY] = format_message(notices, names, binding.admin_url)


@event.listens_for(Session, "after_commit")
def _send(session: Session) -> None:
    if session.in_nested_transaction():  # a released savepoint, not the outermost commit
        return
    session.info.pop(PENDING_KEY, None)
    message = session.info.pop(MESSAGE_KEY, None)
    binding = _binding.get()
    if message is not None and binding is not None:
        binding.schedule(message)


@event.listens_for(Session, "after_soft_rollback")
def _discard(session: Session, previous_transaction: SessionTransaction) -> None:
    # Drop what was noted in the transaction rolled back; a savepoint keeps the outer transaction's.
    session.info.pop(MESSAGE_KEY, None)
    pending = session.info.get(PENDING_KEY)
    if pending:
        session.info[PENDING_KEY] = [
            (transaction, notice) for transaction, notice in pending if not _within(transaction, previous_transaction)
        ]

