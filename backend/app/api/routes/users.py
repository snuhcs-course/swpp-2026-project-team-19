from collections.abc import Callable
from datetime import datetime
from typing import Annotated

from fastapi import APIRouter, Depends, Path, Response
from sqlalchemy.orm import Session

from app.api.deps import get_base_url, get_clock
from app.core.security import Principal, get_current_user
from app.db.session import get_session
from app.models import User
from app.schemas.bar import MyBarsResponse
from app.schemas.errors import AUTH_UNAVAILABLE, error_responses
from app.schemas.user import CurrentUserResponse, CurrentUserUpdateInput
from app.services.bar_closure import closed_bar_cards, hide_closed_bar_card
from app.services.bar_detail import my_bars
from app.services.users import sync_current_user, update_display_name

router = APIRouter(prefix="/api", tags=["users"])


@router.get(
    "/me",
    response_model=CurrentUserResponse,
    summary="The signed-in user",
    description=(
        "Call after login and when the app starts. The first call creates the user as a customer; "
        "later calls return the same user and update the email from the token. The display name "
        "starts as the Google account name (at most 20 characters) and is not overwritten later."
    ),
    responses=error_responses(
        (401, "`UNAUTHENTICATED`: missing, invalid or expired token."),
        (503, "`SERVICE_UNAVAILABLE`: the server cannot check tokens now (settings or signing keys)."),
    ),
)
def read_current_user(
    # Declared before the session so a request without a valid token never opens a database session.
    principal: Principal = Depends(get_current_user),
    session: Session = Depends(get_session),
) -> CurrentUserResponse:
    return _current_user_response(sync_current_user(session, principal))


@router.patch(
    "/me",
    response_model=CurrentUserResponse,
    summary="Change my display name",
    description=(
        "Any signed-in user with a users row. Only `displayName` can change; it is trimmed, then must be "
        "1-20 characters (code points) on one line. Sending the current name changes nothing, `updatedAt` "
        "included. The email is not synced here (only `GET /api/me` does), and a name set here is not "
        "overwritten by it later. The response is the same as `GET /api/me`."
    ),
    responses=error_responses(
        (401, "`UNAUTHENTICATED`: missing, invalid or expired token."),
        (404, "`USER_NOT_FOUND`: no users row; call `GET /api/me` and retry. This API never creates the user."),
        (
            422,
            "`VALIDATION_FAILED`: `displayName` `MISSING`, `BLANK` (empty or only spaces), `STRING_TOO_LONG`, "
            "`STRING_TYPE` (null or not a string) or `INVALID_CHARACTER` (line break or control character); "
            "any other field `EXTRA_FORBIDDEN`, with that field as the path.",
        ),
        AUTH_UNAVAILABLE,
    ),
)
def update_current_user(
    body: CurrentUserUpdateInput,
    principal: Principal = Depends(get_current_user),
    session: Session = Depends(get_session),
) -> CurrentUserResponse:
    return _current_user_response(update_display_name(session, principal, body.displayName))


@router.get(
    "/me/bars",
    response_model=MyBarsResponse,
    summary="Bars I own",
    description=(
        "Any signed-in user. The bars the caller currently owns (spec 3.11.9), by name, in the format of "
        "`GET /api/bars/{barId}`; empty when the caller owns none or has no users row yet. An operator gets "
        "only bars they own themselves (every bar is `GET /api/bars`). The app shows the owner menu when the "
        "list is not empty.\n\n"
        "`closedBars` are the bars whose ownership by the caller ended when they were closed (spec 3.21.3), "
        "with their name and closing date only, latest first, until the caller hides them."
    ),
    responses=error_responses((401, "`UNAUTHENTICATED`: missing, invalid or expired token."), AUTH_UNAVAILABLE),
)
def read_my_bars(
    principal: Principal = Depends(get_current_user),
    session: Session = Depends(get_session),
    base_url: str = Depends(get_base_url),
) -> MyBarsResponse:
    return MyBarsResponse(
        items=my_bars(session, principal, base_url=base_url), closedBars=closed_bar_cards(session, principal)
    )


@router.post(
    "/me/closed-bars/{barId}/hide",
    status_code=204,
    response_class=Response,
    summary="Hide a closed-bar card from my bars",
    description=(
        "Any signed-in user, for their own card of `closedBars` (spec 3.21.3). No request body. The bar, its "
        "closing and the ownership record stay; only the card leaves `GET /api/me/bars`. Hiding again is `204` "
        "too."
    ),
    responses=error_responses(
        (401, "`UNAUTHENTICATED`: missing, invalid or expired token."),
        (
            404,
            "`CLOSED_BAR_NOT_FOUND`: not one of the caller's closed-bar cards (no such bar, not closed or "
            "reopened, the caller's ownership did not end with this closing, or a malformed id); `details.barId`.",
        ),
        AUTH_UNAVAILABLE,
    ),
)
def hide_my_closed_bar(
    bar_id: Annotated[str, Path(alias="barId", description="Bar id (UUID)")],
    principal: Principal = Depends(get_current_user),
    session: Session = Depends(get_session),
    clock: Callable[[], datetime] = Depends(get_clock),
) -> Response:
    hide_closed_bar_card(session, principal, bar_id, now=clock())
    return Response(status_code=204)


def _current_user_response(user: User) -> CurrentUserResponse:
    return CurrentUserResponse(
        userId=user.id,
        email=user.email,
        displayName=user.display_name,
        userType=user.user_type.value,
        updatedAt=user.updated_at,
    )
