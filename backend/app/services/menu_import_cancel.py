"""Canceling an unfinished menu import (spec 5.7).

The import becomes `canceled` without changing the menu board or the catalog, and its images and
AI records are kept. A run being extracted is ended here, so it does not stay `running` if the
server restarts; the background job sees the cancel at its next commit and stores nothing.
"""

from datetime import datetime, timezone
from uuid import UUID

from sqlalchemy.orm import Session

from app.core.errors import ApiError
from app.models import ImportStatus, MenuImport, PipelineStatus
from app.schemas.menu_import import ImportCanceledResponse
from app.services.menu_import_review import canceled_response
from app.services.menu_review_draft import clear_review_draft
from app.services.menu_import_upload import UNFINISHED_STATUSES


def cancel_menu_import(session: Session, import_id: UUID) -> ImportCanceledResponse:
    # The route has checked that the import exists. The same row lock as review-and-apply and the
    # background job, so only one of them wins.
    menu_import = session.get(MenuImport, import_id, with_for_update=True)
    if menu_import.status == ImportStatus.CANCELED:
        # A retried request gets the same response.
        return canceled_response(menu_import)
    if menu_import.status not in UNFINISHED_STATUSES:
        raise ApiError(
            409,
            "INVALID_IMPORT_STATE",
            "이미 끝난 메뉴 등록 작업은 취소할 수 없습니다.",
            details={"menuImportId": str(menu_import.id), "status": menu_import.status.value},
        )
    end_import(menu_import, datetime.now(timezone.utc))
    session.commit()
    return canceled_response(menu_import)


def end_import(menu_import: MenuImport, now: datetime) -> None:
    """Cancel an unfinished import, which the caller has locked, without committing: also used when the bar is
    closed (spec 3.21.1)."""
    for image in menu_import.images:
        run = image.extraction_run
        if run is not None and run.status == PipelineStatus.RUNNING:
            run.status = PipelineStatus.FAILED
            run.raw_output = {"error": "Canceled", "message": "The import was canceled during extraction"}
            run.completed_at = now
    menu_import.status = ImportStatus.CANCELED
    menu_import.completed_at = now
    # Whatever was entered in review goes with the import (spec 5.7, 5.9).
    clear_review_draft(menu_import)
