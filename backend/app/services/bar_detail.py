"""Bars with their management state (API spec 3.6), editing a bar (3.7), and the bars the caller owns (3.11.9).

`bar_details` loads the unfinished imports, current menus, current owners, weekly hours,
operating exceptions and photos of many bars with one query each, so a list of bars costs the same few
queries as one bar.
"""

from collections.abc import Sequence
from decimal import Decimal

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.errors import validation_failed_fields
from app.core.security import Principal
from app.models import Bar, BarOwner, BarOwnerApplication, BarStatus, MenuBoard, MenuImport, User
from app.schemas.bar import (
    ActiveMenuImport,
    BarCloser,
    BarDetail,
    BarOwnerSummary,
    BarPhotoResponse,
    BarUpdateInput,
    CurrentMenu,
)
from app.schemas.bar_hours import OperatingException, WeeklyHours
from app.services.bar_access import is_operator, lock_bar_for_manager
from app.services.bar_change_requests import APPROVAL_FIELDS, approval_errors, location_errors
from app.services.bar_closure import bar_closed
from app.services.bar_hours import (
    operating_exceptions_by_bar,
    replace_weekly_hours,
    seoul_today,
    tag_errors,
    weekly_hours_by_bar,
    weekly_hours_errors,
)
from app.services.bar_photo_links import photos_by_bar
from app.services.customer_phone import CustomerPhone, customer_phones
from app.services.menu_import_upload import UNFINISHED_STATUSES


def my_bars(session: Session, principal: Principal, *, base_url: str) -> list[BarDetail]:
    """Bars the caller currently owns, by name; empty for a caller without a users row. Operators get
    only bars they own themselves, not every bar (that is 3.4)."""
    bars = session.scalars(
        select(Bar)
        .join(BarOwner, BarOwner.bar_id == Bar.id)
        .join(User, User.id == BarOwner.user_id)
        .where(User.auth_subject == principal.subject, BarOwner.revoked_at.is_(None))
        .order_by(Bar.name, Bar.id)
    ).all()
    return bar_details(session, bars, base_url=base_url)


def get_bar_detail(session: Session, bar: Bar, *, base_url: str) -> BarDetail:
    """One bar, inactive ones included (3.6)."""
    return bar_details(session, [bar], base_url=base_url)[0]


def update_bar(
    session: Session, bar: Bar, patch: BarUpdateInput, *, principal: Principal, base_url: str
) -> BarDetail:
    """Change the fields that were sent (3.7). An operator and the owner may both change `status`, but not of a
    closed bar (3.21); the name, address, coordinates and phone only an operator, as an owner's change needs
    approval (3.20)."""
    sent = patch.model_fields_set
    errors = location_errors(sent)
    # An owner changes the name, address and location through a change request (3.20); a value equal to the
    # bar's is no change, so a form that sends every field still saves the others. Such a value is never
    # written: it can only restore what the owner last saw, over an operator's change made since.
    writable = sent if is_operator(session, principal) else sent - set(APPROVAL_FIELDS)
    if sent:
        # Every change is decided under the bar row lock, as closing (3.21) and owner removal (3.11.10) take it,
        # with the bar read again as committed now, not as the route read it before. An owner whose ownership a
        # closing or a removal ended meanwhile is refused (403) instead of writing to a bar no longer theirs, and
        # an operator's change or an approval (3.20.6) committed meanwhile counts in the comparison below.
        lock_bar_for_manager(session, principal, bar.id)
        session.refresh(bar)
    if approval_sent := (set(APPROVAL_FIELDS) & sent) - writable:
        errors += approval_errors(bar, patch.model_dump(include=approval_sent))
    if "status" in sent and bar.status == BarStatus.CLOSED:
        # A status written over a closing would leave a bar both reopened and closed. Only an operator can get
        # here for a closed bar, which has no owner.
        raise bar_closed(bar)
    if patch.tags is not None:
        errors += tag_errors(patch.tags)
    if patch.weeklyHours is not None:
        errors += weekly_hours_errors(patch.weeklyHours)
    consent_application = None
    if patch.ownerContactPhonePublic is not None:
        consent_application, error = _consent_application(session, bar, principal, patch.ownerContactPhonePublic)
        if error is not None:
            errors.append(error)
    if errors:
        raise validation_failed_fields(errors)
    for field, column in (
        ("name", "name"),
        ("address", "address"),
        ("phone", "phone"),
        ("phonePublic", "phone_public"),
        ("description", "description"),
        ("defaultPourMl", "default_pour_ml"),
        ("tags", "tags"),
    ):
        if field in writable:
            setattr(bar, column, getattr(patch, field))
    if "latitude" in writable:
        bar.latitude = Decimal(str(patch.latitude))
        bar.longitude = Decimal(str(patch.longitude))
    if "status" in sent:
        bar.status = BarStatus(patch.status)
    if patch.weeklyHours is not None:
        # The bar row lock orders concurrent replacements, which would otherwise insert the same days twice.
        session.execute(select(Bar.id).where(Bar.id == bar.id).with_for_update())
        if replace_weekly_hours(session, bar.id, patch.weeklyHours):
            # The hours live in their own table, so the bars row would not change by itself. clock_timestamp(),
            # not now(): a request that waited for the lock must not look older than the one it waited for.
            bar.updated_at = func.clock_timestamp()
    if consent_application is not None and consent_application.contact_phone_public != patch.ownerContactPhonePublic:
        consent_application.contact_phone_public = patch.ownerContactPhonePublic
        # Stored on the owner's application, but it changes the phone customers see (`customerPhone`).
        bar.updated_at = func.clock_timestamp()
    # A value equal to the stored one is no change, so `updatedAt` moves only when something changed.
    session.commit()
    return bar_details(session, [bar], base_url=base_url)[0]


def _consent_application(
    session: Session, bar: Bar, principal: Principal, consent: bool
) -> tuple[BarOwnerApplication | None, dict | None]:
    """The current owner's application whose `contact_phone_public` the PATCH changes, or the field error.

    The bar row is locked first, as an owner removal (3.11.10) locks it, so the owner read here is still the
    owner when the change is saved; a caller removed meanwhile is refused (`403`). Only the owner may agree:
    an operator may withdraw the consent (`false`) on the owner's request but not give it."""
    lock_bar_for_manager(session, principal, bar.id)
    found = session.execute(
        select(BarOwnerApplication, User.auth_subject)
        .join(BarOwner, BarOwner.application_id == BarOwnerApplication.id)
        .join(User, User.id == BarOwner.user_id)
        .where(BarOwner.bar_id == bar.id, BarOwner.revoked_at.is_(None))
    ).one_or_none()
    path = "ownerContactPhonePublic"
    if found is None:
        return None, {"path": path, "code": "BAR_OWNER_NOT_FOUND", "message": "업장에 현재 업주가 없습니다."}
    application, owner_subject = found
    if consent and owner_subject != principal.subject:
        return None, {
            "path": path,
            "code": "OWNER_CONSENT_REQUIRED",
            "message": "연락처 공개 동의는 업주 본인만 할 수 있습니다.",
        }
    return application, None


def bar_details(session: Session, bars: Sequence[Bar], *, base_url: str) -> list[BarDetail]:
    if not bars:
        return []
    bar_ids = [bar.id for bar in bars]
    unfinished = dict(
        session.execute(
            select(MenuImport.bar_id, MenuImport).where(
                MenuImport.bar_id.in_(bar_ids), MenuImport.status.in_(UNFINISHED_STATUSES)
            )
        ).all()
    )
    boards = {board.bar_id: board for board in session.scalars(select(MenuBoard).where(MenuBoard.bar_id.in_(bar_ids)))}
    owners = {
        owner.bar_id: (owner, user, consent)
        for owner, user, consent in session.execute(
            select(BarOwner, User, BarOwnerApplication.contact_phone_public)
            .join(User, User.id == BarOwner.user_id)
            .join(BarOwnerApplication, BarOwnerApplication.id == BarOwner.application_id)
            .where(BarOwner.bar_id.in_(bar_ids), BarOwner.revoked_at.is_(None))
        ).all()
    }
    hours = weekly_hours_by_bar(session, bar_ids)
    exceptions = operating_exceptions_by_bar(session, bar_ids, seoul_today())
    photos = photos_by_bar(session, bar_ids, base_url)
    phones = customer_phones(session, bars)
    closer_ids = {bar.closed_by_user_id for bar in bars if bar.closed_by_user_id is not None}
    closers = (
        {user.id: user for user in session.scalars(select(User).where(User.id.in_(closer_ids)))} if closer_ids else {}
    )
    return [
        _detail(
            bar,
            hours[bar.id],
            exceptions.get(bar.id),
            photos[bar.id],
            unfinished.get(bar.id),
            boards.get(bar.id),
            owners.get(bar.id),
            phones[bar.id],
            closers.get(bar.closed_by_user_id),
        )
        for bar in bars
    ]


def _detail(
    bar: Bar,
    hours: list[WeeklyHours],
    operating_exception: OperatingException | None,
    photos: list[BarPhotoResponse],
    menu_import: MenuImport | None,
    board: MenuBoard | None,
    owner: tuple[BarOwner, User, bool] | None,
    customer_phone: CustomerPhone,
    closer: User | None,
) -> BarDetail:
    return BarDetail(
        barId=bar.id,
        name=bar.name,
        address=bar.address,
        latitude=float(bar.latitude),
        longitude=float(bar.longitude),
        phone=bar.phone,
        description=bar.description,
        defaultPourMl=bar.default_pour_ml,
        tags=list(bar.tags),
        weeklyHours=hours,
        operatingException=operating_exception,
        photos=photos,
        status=bar.status.value,
        activeMenuImport=(
            ActiveMenuImport(menuImportId=menu_import.id, status=menu_import.status.value)
            if menu_import is not None
            else None
        ),
        currentMenu=(
            CurrentMenu(
                menuBoardId=board.id,
                menuVersion=board.version,
                publishedAt=board.published_at,
                confirmedAt=board.confirmed_at,
            )
            if board is not None
            else None
        ),
        owner=(
            BarOwnerSummary(
                userId=owner[1].id,
                email=owner[1].email,
                displayName=owner[1].display_name,
                ownerSince=owner[0].created_at,
            )
            if owner is not None
            else None
        ),
        customerPhone=customer_phone[0],
        customerPhoneSource=customer_phone[1],
        phonePublic=bar.phone_public,
        ownerContactPhonePublic=owner[2] if owner is not None else None,
        closedAt=bar.closed_at,
        closedBy=(
            BarCloser(userId=closer.id, email=closer.email, displayName=closer.display_name)
            if closer is not None
            else None
        ),
        createdAt=bar.created_at,
        updatedAt=bar.updated_at,
    )
