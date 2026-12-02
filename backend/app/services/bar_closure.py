"""Closing a bar for good, reopening it, and the former owner's closed-bar card (API spec 3.21).

A closed bar is like an inactive one for customers, owner applications and menu changes (every check there
asks whether the bar is active), but it has no owner: closing ends the ownership, so the usual permission
checks keep the former owner out of every management API. Nothing is deleted.

Closing ends the ownership with `revoked_at` set to the bar's `closed_at`, the same value. That equality is
how the former owner's card is found, so after closing, reopening and closing again, only the latest closing
shows a card.
"""

from datetime import datetime, timezone
from uuid import UUID

from sqlalchemy import func, select, update
from sqlalchemy.orm import Session

from app.core.errors import ApiError
from app.core.security import Principal
from app.models import (
    Bar,
    BarMenuItem,
    BarOwner,
    BarStatus,
    CheckReason,
    CheckStatus,
    MenuBoard,
    MenuBoardEntry,
    MenuImport,
    MenuItemCheck,
    MenuItemKind,
    User,
)
from app.schemas.bar import ClosedBarCard
from app.services.bar_access import lock_bar_for_manager
from app.services.bar_change_requests import cancel_pending_for_bar
from app.services.bar_menu import bar_not_found
from app.services.menu_checks import raise_check
from app.services.menu_import_cancel import end_import
from app.services.menu_import_upload import UNFINISHED_STATUSES
from app.services.users import caller_user_id, user_not_found


def bar_closed(bar: Bar) -> ApiError:
    closed_at = bar.closed_at.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")
    return ApiError(409, "BAR_CLOSED", "폐업한 업장입니다.", details={"closedAt": closed_at})


def closed_bar_not_found(bar_id: str) -> ApiError:
    return ApiError(404, "CLOSED_BAR_NOT_FOUND", "폐업한 내 매장을 찾을 수 없습니다.", details={"barId": bar_id})


def close_bar(session: Session, principal: Principal, bar_id: UUID, *, now: datetime) -> Bar:
    """Close the bar in one transaction (3.21.1). The route has found the bar and checked the caller (an
    operator or the current owner). Checks, first failure answering: the caller again under the bar row lock
    (`403`), the caller's users row (`404 USER_NOT_FOUND`), already closed (`409 BAR_CLOSED`)."""
    lock_bar_for_manager(session, principal, bar_id)
    closer_id = caller_user_id(session, principal)
    if closer_id is None:
        raise user_not_found()
    bar = session.get(Bar, bar_id, populate_existing=True)
    if bar.status == BarStatus.CLOSED:
        raise bar_closed(bar)
    bar.status = BarStatus.CLOSED
    bar.closed_at = now
    bar.closed_by_user_id = closer_id
    bar.updated_at = func.clock_timestamp()
    ownership = session.scalar(select(BarOwner).where(BarOwner.bar_id == bar_id, BarOwner.revoked_at.is_(None)))
    if ownership is not None:
        # The same value as closed_at, never a second reading of the clock: the card is found by it.
        ownership.revoked_at = now
        ownership.revoked_by_user_id = closer_id
        ownership.ended_by_closure = True
    cancel_pending_for_bar(session, bar_id, by_user_id=closer_id, now=now)
    # Locked after the bar, as review-and-apply and the menu edits lock them.
    for menu_import in session.scalars(
        select(MenuImport)
        .where(MenuImport.bar_id == bar_id, MenuImport.status.in_(UNFINISHED_STATUSES))
        .with_for_update()
    ):
        end_import(menu_import, now)
    # A closed bar's checks cannot be resolved (3.18.3), so they leave the operators' queue.
    session.execute(
        update(MenuItemCheck)
        .where(MenuItemCheck.bar_id == bar_id, MenuItemCheck.status == CheckStatus.OPEN)
        .values(status=CheckStatus.DISMISSED, resolved_at=func.clock_timestamp())
    )
    session.commit()
    return bar


def reopen_bar(session: Session, bar_id: str) -> Bar:
    """Make a closed bar inactive again (3.21.2); operators only, checked by the route. The ownership is not
    restored. Whisky items without a product on the current board get an open check again, which closing
    dismissed (3.18.1)."""
    try:
        key = UUID(bar_id)
    except ValueError:
        raise bar_not_found(bar_id) from None
    bar = session.scalar(select(Bar).where(Bar.id == key).with_for_update().execution_options(populate_existing=True))
    if bar is None:
        raise bar_not_found(bar_id)
    if bar.status != BarStatus.CLOSED:
        raise ApiError(
            409, "BAR_NOT_CLOSED", "폐업한 업장이 아닙니다.", details={"status": bar.status.value}
        )
    bar.status = BarStatus.INACTIVE
    bar.closed_at = None
    bar.closed_by_user_id = None
    bar.updated_at = func.clock_timestamp()
    unlinked = session.execute(
        select(BarMenuItem, MenuBoardEntry.display_name)
        .join(MenuBoardEntry, MenuBoardEntry.bar_menu_item_id == BarMenuItem.id)
        .join(MenuBoard, MenuBoard.id == MenuBoardEntry.menu_board_id)
        .where(
            MenuBoard.bar_id == key,
            BarMenuItem.product_id.is_(None),
            BarMenuItem.kind == MenuItemKind.WHISKY,
        )
        .order_by(MenuBoardEntry.sort_order)
    ).all()
    for item, display_name in unlinked:
        raise_check(session, item, display_name, CheckReason.UNLINKED)
    session.commit()
    return bar


def _card_rows(principal: Principal):
    """The caller's ownerships that ended with the bar's current closing."""
    return (
        select(BarOwner, Bar)
        .join(Bar, Bar.id == BarOwner.bar_id)
        .join(User, User.id == BarOwner.user_id)
        .where(
            User.auth_subject == principal.subject,
            BarOwner.ended_by_closure,
            Bar.status == BarStatus.CLOSED,
            BarOwner.revoked_at == Bar.closed_at,
        )
    )


def closed_bar_cards(session: Session, principal: Principal) -> list[ClosedBarCard]:
    """The former owner's closed-bar cards not hidden, latest closing first (3.21.3)."""
    rows = session.execute(
        _card_rows(principal)
        .where(BarOwner.closure_card_hidden_at.is_(None))
        .order_by(Bar.closed_at.desc(), Bar.id)
    ).all()
    return [ClosedBarCard(barId=bar.id, name=bar.name, closedAt=bar.closed_at) for _, bar in rows]


def hide_closed_bar_card(session: Session, principal: Principal, bar_id: str, *, now: datetime) -> None:
    """Hide the caller's card of a closed bar (3.21.3). Hiding again keeps the first time."""
    try:
        key = UUID(bar_id)
    except ValueError:
        raise closed_bar_not_found(bar_id) from None
    found = session.execute(_card_rows(principal).where(BarOwner.bar_id == key)).first()
    if found is None:
        raise closed_bar_not_found(bar_id)
    ownership = found[0]
    if ownership.closure_card_hidden_at is None:
        ownership.closure_card_hidden_at = now
        session.commit()
