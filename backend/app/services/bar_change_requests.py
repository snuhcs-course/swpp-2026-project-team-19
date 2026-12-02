"""Bar change requests (API spec 3.20): an owner's change to the bar's name, address, coordinates or phone
takes effect only when an operator approves it. `PATCH /api/bars/{barId}` (3.7) refuses those changes from an
owner and keeps applying an operator's at once.

Every write takes the bar row lock first and only then the request's row, the order an owner removal
(3.11.10) uses too: a request is made, canceled, approved or rejected in turn with the other requests of the
bar and with the removal or the closing of the bar (3.21.1), which cancel the pending request of the owner
they remove. So a pending request always belongs to the bar's current owner.
"""

from collections.abc import Sequence
from datetime import datetime
from decimal import ROUND_HALF_UP, Decimal
from typing import Literal
from uuid import UUID

from sqlalchemy import func, select, tuple_, update
from sqlalchemy.orm import Session

from app.core.errors import ApiError, validation_failed, validation_failed_fields
from app.core.pagination import decode_cursor, encode_cursor
from app.core.security import Principal
from app.models import Bar, BarChangeRequest, BarChangeRequestStatus, BarOwner, User
from app.schemas.bar_change_request import (
    BarChangeRejectInput,
    BarChangeRequestInput,
    BarChangeRequestPage,
    BarChangeRequestResponse,
    ChangeRequester,
    CurrentBarValues,
    RequestedBarValues,
)
from app.services.admin_notices import note_bar_change_request
from app.services.bar_access import forbidden, is_operator
from app.services.users import caller_user_id, user_not_found

StatusFilter = Literal["pending", "approved", "rejected", "canceled", "all"]
# The fields whose change needs an operator's approval when an owner makes it.
APPROVAL_FIELDS = ("name", "address", "latitude", "longitude", "phone")
_SCALE = Decimal("0.000001")


def change_request_not_found(change_request_id: str) -> ApiError:
    return ApiError(
        404,
        "BAR_CHANGE_REQUEST_NOT_FOUND",
        "변경 요청을 찾을 수 없습니다.",
        details={"changeRequestId": change_request_id},
    )


def change_request_exists(pending: BarChangeRequest) -> ApiError:
    return ApiError(
        409,
        "BAR_CHANGE_REQUEST_EXISTS",
        "이미 검토 중인 변경 요청이 있습니다.",
        details={"changeRequestId": str(pending.id)},
    )


def invalid_change_request_state(change_request: BarChangeRequest) -> ApiError:
    return ApiError(
        409,
        "INVALID_CHANGE_REQUEST_STATE",
        "이미 처리된 변경 요청입니다.",
        details={"changeRequestId": str(change_request.id), "status": change_request.status.value},
    )


# ---- rules shared with PATCH /api/bars/{barId} ----


def coordinate(value: float) -> Decimal:
    """A coordinate as the bars table stores it: 6 decimal places, a half rounded away from zero like
    PostgreSQL's numeric."""
    return Decimal(str(value)).quantize(_SCALE, rounding=ROUND_HALF_UP)


def location_errors(sent: set[str]) -> list[dict[str, str]]:
    """The coordinates come as a pair, and a new address brings them so the map position follows it (3.7)."""
    if ("latitude" in sent) != ("longitude" in sent):
        missing = "longitude" if "latitude" in sent else "latitude"
        return [{"path": missing, "code": "LAT_LNG_REQUIRED_TOGETHER", "message": "위도와 경도는 함께 보내야 합니다."}]
    if "address" in sent and "latitude" not in sent:
        # A new address without coordinates would leave the bar's map position at the old address.
        return [
            {"path": path, "code": "COORDINATES_REQUIRED", "message": "주소를 바꾸면 위도와 경도도 함께 보내야 합니다."}
            for path in ("latitude", "longitude")
        ]
    return []


def changed_approval_fields(bar: Bar, values: dict[str, object]) -> list[str]:
    """Which of the sent name, address, coordinates and phone differ from the bar's. Text is compared as sent
    after removing surrounding spaces (the schemas do that, and make a blank phone null), coordinates at the 6
    decimal places stored."""
    changed = [
        field for field in ("name", "address", "phone") if field in values and values[field] != getattr(bar, field)
    ]
    if "latitude" in values and "longitude" in values:
        changed += [
            field for field in ("latitude", "longitude") if coordinate(values[field]) != getattr(bar, field)
        ]
    return changed


def approval_errors(bar: Bar, values: dict[str, object]) -> list[dict[str, str]]:
    """For an owner's PATCH: each sent name, address, coordinate or phone that differs from the bar's needs a
    change request instead. One equal to the bar's is no change and is accepted."""
    return [
        {
            "path": field,
            "code": "CHANGE_REQUIRES_APPROVAL",
            "message": "업장 이름, 주소, 위치, 전화번호는 운영자 승인을 받아 바꿉니다. 변경 요청을 보내 주세요.",
        }
        for field in changed_approval_fields(bar, values)
    ]


# ---- the owner ----


def create_change_request(
    session: Session, principal: Principal, bar: Bar, request: BarChangeRequestInput
) -> BarChangeRequestResponse:
    """A pending request with the sent values that differ from the bar's. Checks, first failure answering:
    the field pairs (`422`), under the bar row lock the caller is the bar's current owner (`403`), no other
    pending request (`409`), something differs (`422 NO_CHANGES`)."""
    values = request.model_dump(exclude_unset=True)
    errors = location_errors(set(values))
    if errors:
        raise validation_failed_fields(errors)
    bar = _lock_bar(session, bar.id)
    requester_id = _owner_id(session, principal, bar.id)
    if requester_id is None:
        # Operators who do not own the bar change it directly with PATCH /api/bars/{barId}.
        raise forbidden()
    pending = session.scalar(
        select(BarChangeRequest).where(
            BarChangeRequest.bar_id == bar.id, BarChangeRequest.status == BarChangeRequestStatus.PENDING
        )
    )
    if pending is not None:
        raise change_request_exists(pending)
    changed = changed_approval_fields(bar, values)
    if not changed:
        raise validation_failed("", "NO_CHANGES", "지금 업장 정보와 다른 값이 없습니다.")
    # A new address keeps its coordinates even when they equal the bar's, so approving it never leaves the
    # map position at an address it was not checked against.
    with_coordinates = "address" in changed or "latitude" in changed or "longitude" in changed
    change_request = BarChangeRequest(
        bar_id=bar.id,
        requested_by_user_id=requester_id,
        name=values["name"] if "name" in changed else None,
        address=values["address"] if "address" in changed else None,
        latitude=coordinate(values["latitude"]) if with_coordinates else None,
        longitude=coordinate(values["longitude"]) if with_coordinates else None,
        phone_requested="phone" in changed,
        # None with phone_requested asks to remove the bar's phone.
        phone=values["phone"] if "phone" in changed else None,
    )
    session.add(change_request)
    # Sent to the team after the commit, with the bar's current name (I5-A5).
    note_bar_change_request(session, bar.id, _field_words(change_request))
    session.commit()
    return change_request_responses(session, [change_request])[0]


def _field_words(change_request: BarChangeRequest) -> tuple[str, ...]:
    words = []
    if change_request.name is not None:
        words.append("업장명")
    if change_request.address is not None:
        words.append("주소")
    if change_request.latitude is not None:
        words.append("위치")
    if change_request.phone_requested:
        words.append("전화번호")
    return tuple(words)


def list_bar_change_requests(
    session: Session, principal: Principal, bar: Bar
) -> list[BarChangeRequestResponse]:
    """The bar's requests, newest first. An operator sees all of them, hidden ones too; an owner only the ones
    they made and have not hidden (3.20.9), not those of a former owner."""
    stmt = select(BarChangeRequest).where(BarChangeRequest.bar_id == bar.id)
    if not is_operator(session, principal):
        stmt = stmt.where(
            BarChangeRequest.requested_by_user_id == caller_user_id(session, principal),
            BarChangeRequest.dismissed_at.is_(None),
        )
    requests = session.scalars(stmt.order_by(BarChangeRequest.created_at.desc(), BarChangeRequest.id.desc()))
    return change_request_responses(session, list(requests))


def cancel_change_request(
    session: Session, principal: Principal, change_request_id: str, *, now: datetime
) -> BarChangeRequestResponse:
    """The owner withdraws their pending request. Someone else's request, an operator's call included, is
    `404`, as for owner applications (3.11.5)."""
    caller_id = caller_user_id(session, principal)
    found = _find(session, change_request_id)
    if found is None or caller_id is None or found.requested_by_user_id != caller_id:
        raise change_request_not_found(change_request_id)
    change_request = _lock_pending(session, found)
    change_request.status = BarChangeRequestStatus.CANCELED
    change_request.canceled_by_user_id = caller_id
    change_request.canceled_at = now
    session.commit()
    return change_request_responses(session, [change_request])[0]


HIDEABLE_STATUSES = (BarChangeRequestStatus.REJECTED, BarChangeRequestStatus.CANCELED)


def dismiss_change_request(session: Session, principal: Principal, change_request_id: str, *, now: datetime) -> None:
    """The requester hides a rejected or canceled request, and with it every older rejected or canceled one of
    theirs for the bar (3.20.9): the owner screen shows the reason of the first rejected request, so hiding only
    the newest would bring back an older one. Someone else's request is `404`; hiding again keeps the first time.
    Nothing is returned, since a request carries the bar's current values and the requester may own it no more."""
    caller_id = caller_user_id(session, principal)
    found = _find(session, change_request_id)
    if found is None or caller_id is None or found.requested_by_user_id != caller_id:
        raise change_request_not_found(change_request_id)
    # The bar first, then the request, as every other write here: a cancel or a closing is ordered with this.
    _lock_bar(session, found.bar_id)
    change_request = session.get(BarChangeRequest, found.id, with_for_update=True, populate_existing=True)
    if change_request.status not in HIDEABLE_STATUSES:
        raise invalid_change_request_state(change_request)
    session.execute(
        update(BarChangeRequest)
        .where(
            BarChangeRequest.bar_id == change_request.bar_id,
            BarChangeRequest.requested_by_user_id == caller_id,
            BarChangeRequest.status.in_(HIDEABLE_STATUSES),
            BarChangeRequest.dismissed_at.is_(None),
            tuple_(BarChangeRequest.created_at, BarChangeRequest.id)
            <= tuple_(change_request.created_at, change_request.id),
        )
        .values(dismissed_at=now)
    )
    session.commit()


def cancel_pending_for_bar(session: Session, bar_id: UUID, *, by_user_id: UUID, now: datetime) -> None:
    """When the bar's ownership ends (3.11.10, or the bar is closed, 3.21.1), its pending request ends with it: a
    next owner does not take over the former owner's request. The caller holds the bar row lock and commits."""
    session.execute(
        update(BarChangeRequest)
        .where(BarChangeRequest.bar_id == bar_id, BarChangeRequest.status == BarChangeRequestStatus.PENDING)
        .values(status=BarChangeRequestStatus.CANCELED, canceled_by_user_id=by_user_id, canceled_at=now)
    )


# ---- operators ----


def list_change_requests(
    session: Session, *, status: StatusFilter = "pending", limit: int = 20, cursor: str | None = None
) -> BarChangeRequestPage:
    """Requests of every bar. Pending ones come oldest first, the order an operator works through them;
    the other filters show the newest first. The cursor carries the filter, as in 3.11.6."""
    oldest_first = status == "pending"
    stmt = select(BarChangeRequest)
    if status != "all":
        stmt = stmt.where(BarChangeRequest.status == BarChangeRequestStatus(status))
    key = tuple_(BarChangeRequest.created_at, BarChangeRequest.id)
    if cursor is not None:
        after = tuple_(*decode_cursor(cursor, lambda values: _cursor_key(values, status)))
        stmt = stmt.where(key > after if oldest_first else key < after)
    if oldest_first:
        stmt = stmt.order_by(BarChangeRequest.created_at, BarChangeRequest.id)
    else:
        stmt = stmt.order_by(BarChangeRequest.created_at.desc(), BarChangeRequest.id.desc())
    requests = list(session.scalars(stmt.limit(limit + 1)))
    page, more = requests[:limit], len(requests) > limit
    last = page[-1] if page else None
    return BarChangeRequestPage(
        items=change_request_responses(session, page),
        nextCursor=encode_cursor([status, last.created_at.isoformat(), str(last.id)]) if more else None,
    )


def _cursor_key(values: list, status: str) -> tuple[datetime, UUID]:
    stored_status, created_at, change_request_id = values
    if stored_status != status or not isinstance(created_at, str) or not isinstance(change_request_id, str):
        raise ValueError("cursor from another filter")
    return datetime.fromisoformat(created_at), UUID(change_request_id)


def approve_change_request(
    session: Session, principal: Principal, change_request_id: str, *, now: datetime
) -> BarChangeRequestResponse:
    """Apply the requested values to the bar under its row lock. Checks, first failure answering: the
    operator's users row (`404 USER_NOT_FOUND`), the request (`404`), its status (`409`)."""
    reviewer_id = _reviewer_id(session, principal)
    found = _find(session, change_request_id)
    if found is None:
        raise change_request_not_found(change_request_id)
    change_request = _lock_pending(session, found)
    bar = session.get(Bar, change_request.bar_id)
    changed = False
    for field in ("name", "address", "latitude", "longitude"):
        value = getattr(change_request, field)
        if value is not None and value != getattr(bar, field):
            setattr(bar, field, value)
            changed = True
    # A null phone with phone_requested removes it; phonePublic is not part of a request and stays.
    if change_request.phone_requested and change_request.phone != bar.phone:
        bar.phone = change_request.phone
        changed = True
    if changed:
        # clock_timestamp(), not now(): a request that waited for the lock must not look older than the
        # one it waited for. Equal values (the bar was changed to them meanwhile) leave `updatedAt`.
        bar.updated_at = func.clock_timestamp()
    change_request.status = BarChangeRequestStatus.APPROVED
    change_request.reviewed_by_user_id = reviewer_id
    change_request.reviewed_at = now
    session.commit()
    return change_request_responses(session, [change_request])[0]


def reject_change_request(
    session: Session, principal: Principal, change_request_id: str, request: BarChangeRejectInput, *, now: datetime
) -> BarChangeRequestResponse:
    """Close the request with a reason shown to the owner; the bar does not change. Checks as for approval."""
    reviewer_id = _reviewer_id(session, principal)
    found = _find(session, change_request_id)
    if found is None:
        raise change_request_not_found(change_request_id)
    change_request = _lock_pending(session, found)
    change_request.status = BarChangeRequestStatus.REJECTED
    change_request.rejection_reason = request.reason
    change_request.reviewed_by_user_id = reviewer_id
    change_request.reviewed_at = now
    session.commit()
    return change_request_responses(session, [change_request])[0]


# ---- helpers ----


def change_request_responses(
    session: Session, requests: Sequence[BarChangeRequest]
) -> list[BarChangeRequestResponse]:
    if not requests:
        return []
    bars = {bar.id: bar for bar in session.scalars(select(Bar).where(Bar.id.in_({r.bar_id for r in requests})))}
    users = {
        user.id: user
        for user in session.scalars(select(User).where(User.id.in_({r.requested_by_user_id for r in requests})))
    }
    responses = []
    for change_request in requests:
        bar, requester = bars[change_request.bar_id], users[change_request.requested_by_user_id]
        responses.append(
            BarChangeRequestResponse(
                changeRequestId=change_request.id,
                barId=bar.id,
                status=change_request.status.value,
                requested=RequestedBarValues(
                    name=change_request.name,
                    address=change_request.address,
                    latitude=_float(change_request.latitude),
                    longitude=_float(change_request.longitude),
                    phone=change_request.phone,
                    phoneRemoved=change_request.phone_requested and change_request.phone is None,
                ),
                current=CurrentBarValues(
                    name=bar.name,
                    address=bar.address,
                    latitude=float(bar.latitude),
                    longitude=float(bar.longitude),
                    phone=bar.phone,
                    status=bar.status.value,
                ),
                requestedBy=ChangeRequester(
                    userId=requester.id, email=requester.email, displayName=requester.display_name
                ),
                rejectionReason=change_request.rejection_reason,
                reviewedAt=change_request.reviewed_at,
                canceledAt=change_request.canceled_at,
                dismissedAt=change_request.dismissed_at,
                createdAt=change_request.created_at,
            )
        )
    return responses


def _float(value: Decimal | None) -> float | None:
    return None if value is None else float(value)


def _lock_bar(session: Session, bar_id: UUID) -> Bar:
    """The bar row, locked and read again, so values compared or changed are those under the lock."""
    return session.scalar(
        select(Bar).where(Bar.id == bar_id).with_for_update().execution_options(populate_existing=True)
    )


def _owner_id(session: Session, principal: Principal, bar_id: UUID) -> UUID | None:
    """The caller's users id when they are the bar's current owner."""
    return session.scalar(
        select(BarOwner.user_id)
        .join(User, User.id == BarOwner.user_id)
        .where(User.auth_subject == principal.subject, BarOwner.bar_id == bar_id, BarOwner.revoked_at.is_(None))
    )


def _reviewer_id(session: Session, principal: Principal) -> UUID:
    """The operator's users id, recorded as the reviewer. Only a temporary-login operator can lack one."""
    reviewer_id = caller_user_id(session, principal)
    if reviewer_id is None:
        raise user_not_found()
    return reviewer_id


def _find(session: Session, change_request_id: str) -> BarChangeRequest | None:
    try:
        return session.get(BarChangeRequest, UUID(change_request_id))
    except ValueError:
        return None


def _lock_pending(session: Session, found: BarChangeRequest) -> BarChangeRequest:
    """Lock the bar, then the request read again, and check it is still pending."""
    _lock_bar(session, found.bar_id)
    change_request = session.get(BarChangeRequest, found.id, with_for_update=True, populate_existing=True)
    if change_request.status != BarChangeRequestStatus.PENDING:
        raise invalid_change_request_state(change_request)
    return change_request
