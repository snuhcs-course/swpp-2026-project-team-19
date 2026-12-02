from collections.abc import Callable
from datetime import datetime
from typing import Annotated

from fastapi import APIRouter, Depends, Path, Query, Response, status
from sqlalchemy.orm import Session

from app.api.deps import get_clock
from app.api.permissions import require_bar_manager
from app.api.routes.bars import Cursor, Limit
from app.core.security import Principal, get_current_user, require_operator
from app.db.session import get_session
from app.models import Bar
from app.schemas.bar_change_request import (
    BarChangeRejectInput,
    BarChangeRequestInput,
    BarChangeRequestListResponse,
    BarChangeRequestPage,
    BarChangeRequestResponse,
)
from app.schemas.errors import AUTH_UNAVAILABLE, error_responses
from app.services.bar_change_requests import (
    StatusFilter,
    approve_change_request,
    cancel_change_request,
    create_change_request,
    dismiss_change_request,
    list_bar_change_requests,
    list_change_requests,
    reject_change_request,
)

router = APIRouter(prefix="/api", tags=["bar change requests"])

ChangeRequestId = Annotated[str, Path(alias="changeRequestId", description="Change request id (UUID)")]

_UNAUTHENTICATED = (401, "`UNAUTHENTICATED`: missing, invalid or expired token.")
_NOT_OPERATOR = (403, "`FORBIDDEN`: the caller is not an operator.")
_NOT_MANAGER = (403, "`FORBIDDEN`: the caller is neither an operator nor the bar's current owner.")
_BAR_NOT_FOUND = (404, "`BAR_NOT_FOUND`: no such bar or a malformed id.")
_REVIEW_NOT_FOUND = (
    404,
    "`USER_NOT_FOUND`: the operator has no users row (only a temporary-login operator can lack one; call "
    "`GET /api/me` and retry). `BAR_CHANGE_REQUEST_NOT_FOUND`: no such request, or a malformed id.",
)
_NOT_PENDING = (
    409,
    "`INVALID_CHANGE_REQUEST_STATE`: the request is not `pending`; `details.status` is its status.",
)


@router.post(
    "/bars/{barId}/change-requests",
    response_model=BarChangeRequestResponse,
    status_code=status.HTTP_201_CREATED,
    summary="Ask an operator to change the bar's name, address, location or phone",
    description=(
        "The bar's current owner; inactive bars too. An owner's change to these fields takes effect only when an "
        "operator approves it (`PATCH /api/bars/{barId}` refuses it with `CHANGE_REQUIRES_APPROVAL`). Operators "
        "change them directly with that PATCH, so an operator who does not own the bar gets `403`.\n\n"
        "- Send only the fields to change, with the rules of `PATCH /api/bars/{barId}`: `latitude` and "
        "`longitude` come together, and a new `address` brings both. Only `phone` may be null or blank, which "
        "asks to remove the bar's phone; `phonePublic` is not part of a request and stays as it is.\n"
        "- Only the values that differ from the bar's are stored, in `requested`; a new address keeps its "
        "coordinates. `requested.phoneRemoved` marks a phone removal. Nothing different is `NO_CHANGES`.\n"
        "- One pending request per bar: cancel it to send another.\n"
        "- Checks, first failure answering: token, bar (`404`), caller is an operator or the owner (`403`), field "
        "rules (`422`), under the bar row lock the caller is the current owner (`403`), no pending request "
        "(`409`), something differs (`422 NO_CHANGES`)."
    ),
    responses=error_responses(
        _UNAUTHENTICATED,
        (403, "`FORBIDDEN`: the caller is not the bar's current owner (operators included)."),
        _BAR_NOT_FOUND,
        (409, "`BAR_CHANGE_REQUEST_EXISTS`: the bar already has a pending request; `details.changeRequestId`."),
        (
            422,
            "`VALIDATION_FAILED`: a field rule (`NULL_NOT_ALLOWED`, `STRING_TOO_SHORT`, `STRING_TOO_LONG`, a "
            "coordinate out of range, `EXTRA_FORBIDDEN`), `LAT_LNG_REQUIRED_TOGETHER`, `COORDINATES_REQUIRED`, "
            "or `NO_CHANGES` (path `\"\"`: nothing sent differs from the bar).",
        ),
        AUTH_UNAVAILABLE,
    ),
)
def post_bar_change_request(
    body: BarChangeRequestInput,
    principal: Principal = Depends(get_current_user),
    session: Session = Depends(get_session),
    bar: Bar = Depends(require_bar_manager),
) -> BarChangeRequestResponse:
    return create_change_request(session, principal, bar, body)


@router.get(
    "/bars/{barId}/change-requests",
    response_model=BarChangeRequestListResponse,
    summary="A bar's change requests",
    description=(
        "Operator or the bar's owner. Newest first, every status, without pages. An operator gets all of the "
        "bar's requests, hidden ones too (`dismissedAt`); an owner only the ones they made and have not hidden, "
        "not a former owner's. The owner screen shows \"in review\" while the first item is `pending`, and the "
        "rejection reason while it is `rejected`."
    ),
    responses=error_responses(_UNAUTHENTICATED, _NOT_MANAGER, _BAR_NOT_FOUND, AUTH_UNAVAILABLE),
)
def read_bar_change_requests(
    principal: Principal = Depends(get_current_user),
    session: Session = Depends(get_session),
    bar: Bar = Depends(require_bar_manager),
) -> BarChangeRequestListResponse:
    return BarChangeRequestListResponse(items=list_bar_change_requests(session, principal, bar))


@router.post(
    "/bar-change-requests/{changeRequestId}/cancel",
    response_model=BarChangeRequestResponse,
    summary="Cancel your pending change request",
    description=(
        "The owner who made the request; no request body. Someone else's request, an operator's call "
        "included, is `404`. A request already approved, rejected or canceled (also by the end of the "
        "ownership, `DELETE /api/bars/{barId}/owner`) is `409`."
    ),
    responses=error_responses(
        _UNAUTHENTICATED,
        (404, "`BAR_CHANGE_REQUEST_NOT_FOUND`: no such request, someone else's, or a malformed id."),
        _NOT_PENDING,
        AUTH_UNAVAILABLE,
    ),
)
def cancel_bar_change_request(
    change_request_id: ChangeRequestId,
    principal: Principal = Depends(get_current_user),
    session: Session = Depends(get_session),
    clock: Callable[[], datetime] = Depends(get_clock),
) -> BarChangeRequestResponse:
    return cancel_change_request(session, principal, change_request_id, now=clock())


@router.post(
    "/bar-change-requests/{changeRequestId}/dismiss",
    status_code=204,
    response_class=Response,
    summary="Hide your rejected or canceled change requests",
    description=(
        "The owner who made the request; no request body. Hides this request and every older rejected or "
        "canceled one of theirs for the bar from their list (on every device), so an older rejection does not "
        "come back as the newest. The requests themselves do not change and operators still see them. "
        "Answers `204` without a body, also when hidden before, since a request carries the bar's current "
        "values. Someone else's request is `404`; a pending or approved one is `409`."
    ),
    responses=error_responses(
        _UNAUTHENTICATED,
        (404, "`BAR_CHANGE_REQUEST_NOT_FOUND`: no such request, someone else's, or a malformed id."),
        (
            409,
            "`INVALID_CHANGE_REQUEST_STATE`: the request is `pending` or `approved`; `details.status` is its status.",
        ),
        AUTH_UNAVAILABLE,
    ),
)
def dismiss_bar_change_request(
    change_request_id: ChangeRequestId,
    principal: Principal = Depends(get_current_user),
    session: Session = Depends(get_session),
    clock: Callable[[], datetime] = Depends(get_clock),
) -> Response:
    dismiss_change_request(session, principal, change_request_id, now=clock())
    return Response(status_code=204)


@router.get(
    "/bar-change-requests",
    response_model=BarChangeRequestPage,
    summary="Change requests for operators to review",
    description=(
        "Operator only. Requests of every bar, each with the bar's `current` values to compare. With the "
        "default `status=pending` they come oldest first, the order to work through them; other statuses come "
        "newest first.\n\n"
        "Pages use a cursor: pass `nextCursor` as `cursor` with the same `status`; it is null on the last page. "
        "A cursor from another `status` is `INVALID_CURSOR`."
    ),
    responses=error_responses(
        _UNAUTHENTICATED,
        _NOT_OPERATOR,
        (
            422,
            "`VALIDATION_FAILED`: `status` not one of the values (`LITERAL_ERROR`); `limit` out of range; "
            "`cursor` `INVALID_CURSOR`.",
        ),
        AUTH_UNAVAILABLE,
    ),
)
def read_change_requests(
    request_status: Annotated[
        StatusFilter, Query(alias="status", description="`pending`, `approved`, `rejected`, `canceled` or `all`")
    ] = "pending",
    limit: Limit = 20,
    cursor: Cursor = None,
    _operator: Principal = Depends(require_operator),
    session: Session = Depends(get_session),
) -> BarChangeRequestPage:
    return list_change_requests(session, status=request_status, limit=limit, cursor=cursor)


@router.post(
    "/bar-change-requests/{changeRequestId}/approve",
    response_model=BarChangeRequestResponse,
    summary="Approve a change request",
    description=(
        "Operator only; no request body. Applies the `requested` values to the bar under its row lock, also when "
        "the bar is inactive or was changed meanwhile, and moves the bar's `updatedAt` when a value changed. "
        "A `phoneRemoved` request removes the bar's phone; `phonePublic` stays. `current` in the response shows "
        "the bar after the change.\n\n"
        "- Checks, first failure answering: operator (`403`), the operator's users row and the request "
        "(`404`), its status (`409`)."
    ),
    responses=error_responses(_UNAUTHENTICATED, _NOT_OPERATOR, _REVIEW_NOT_FOUND, _NOT_PENDING, AUTH_UNAVAILABLE),
)
def approve_bar_change_request(
    change_request_id: ChangeRequestId,
    operator: Principal = Depends(require_operator),
    session: Session = Depends(get_session),
    clock: Callable[[], datetime] = Depends(get_clock),
) -> BarChangeRequestResponse:
    return approve_change_request(session, operator, change_request_id, now=clock())


@router.post(
    "/bar-change-requests/{changeRequestId}/reject",
    response_model=BarChangeRequestResponse,
    summary="Reject a change request",
    description=(
        "Operator only. `reason` is shown to the owner as it is; the bar does not change. The owner may send "
        "a new request."
    ),
    responses=error_responses(
        _UNAUTHENTICATED,
        _NOT_OPERATOR,
        _REVIEW_NOT_FOUND,
        _NOT_PENDING,
        (422, "`VALIDATION_FAILED`: `reason` `MISSING`, `BLANK` (only spaces) or `STRING_TOO_LONG` (over 500)."),
        AUTH_UNAVAILABLE,
    ),
)
def reject_bar_change_request(
    change_request_id: ChangeRequestId,
    request: BarChangeRejectInput,
    operator: Principal = Depends(require_operator),
    session: Session = Depends(get_session),
    clock: Callable[[], datetime] = Depends(get_clock),
) -> BarChangeRequestResponse:
    return reject_change_request(session, operator, change_request_id, request, now=clock())
