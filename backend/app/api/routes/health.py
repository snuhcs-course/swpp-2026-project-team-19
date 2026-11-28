import logging
from collections.abc import Callable
from contextlib import AbstractContextManager

from fastapi import APIRouter, Depends
from sqlalchemy import text
from sqlalchemy.orm import Session

from app.core.errors import ApiError
from app.core.version import get_version
from app.db.session import get_session_factory
from app.schemas.errors import error_responses

logger = logging.getLogger(__name__)

router = APIRouter(tags=["health"])

DATABASE_UNAVAILABLE = "DATABASE_UNAVAILABLE"


@router.get("/health")
def health_check() -> dict[str, str | None]:
    # version: the commit the server started from, or null outside a git checkout.
    return {"status": "ok", "version": get_version()}


@router.get(
    "/health/ready",
    summary="Whether the server can serve requests now",
    description=(
        "Runs one query on the database through the same connection pool as the API. `200` means "
        "the process is up and the database answers; `/health` checks only the process. "
        "Used by `deploy.sh` and the watchdog timer, not by the apps."
    ),
    responses=error_responses(
        (503, f"`{DATABASE_UNAVAILABLE}`: the database did not answer (connection, settings or timeout)."),
    ),
)
def readiness_check(
    session_factory: Callable[[], AbstractContextManager[Session]] = Depends(get_session_factory),
) -> dict[str, str | None]:
    try:
        with session_factory() as session:
            # A query that hangs (a locked or overloaded database) fails here instead of holding
            # the probe; a connection that cannot be opened is bounded by the caller's timeout.
            session.execute(text("SET LOCAL statement_timeout = '3s'"))
            session.execute(text("SELECT 1"))
    except Exception as exc:  # any failure, missing settings included, means not ready
        logger.warning("Readiness check failed: %s", type(exc).__name__)
        raise ApiError(503, DATABASE_UNAVAILABLE, "The database is not available.") from exc
    return {"status": "ok", "version": get_version()}
