"""Accept a menu photo upload: validate, deduplicate retries, store images, and create the import rows.

Order of checks: bar → image count, size and type → idempotency key → bar row lock → the bar
and the caller again → one unfinished import per bar → the caller's daily photo limit → store
images → insert rows. Processing is scheduled by the caller after the commit.

The daily photo limit (I5-A2) counts the photos of accepted uploads per caller. It is counted
here, once, when the upload is accepted: a retry of the same request returns the existing import
before the count, an upload refused by an earlier check is not counted, and photos read again
after a restart (import recovery) or by another extraction route are never counted again. When
storing or inserting fails after the count, the photos are given back.
"""

import hashlib
import json
import logging
from collections.abc import Callable
from dataclasses import dataclass
from datetime import datetime
from typing import BinaryIO
from uuid import UUID, uuid4

from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.adapters.extraction import MenuExtractor
from app.adapters.storage import ImageStorage
from app.core.errors import ApiError
from app.core.security import Principal
from app.models import (
    Bar,
    BarStatus,
    ExtractionRun,
    ImportMode,
    ImportStatus,
    MenuImage,
    MenuImport,
)
from app.services.bar_access import can_manage_bar, forbidden
from app.services.bar_menu import bar_not_found
from app.services.request_limits import MENU_IMPORT_PHOTOS, DailyRequestLimiter, acquire_menu_photos

logger = logging.getLogger(__name__)

MAX_IMAGES = 15
MAX_IMAGE_BYTES = 10 * 1024 * 1024
MAX_TOTAL_BYTES = 60 * 1024 * 1024
# The original_filename columns are varchar(255); the name is only kept for reference, so a longer one is cut.
MAX_FILENAME_LENGTH = 255
UNFINISHED_STATUSES = (ImportStatus.UPLOADED, ImportStatus.PROCESSING, ImportStatus.READY_FOR_REVIEW)
# Declared types that say nothing about the format, so only the detected type counts.
_GENERIC_CONTENT_TYPES = {None, "", "application/octet-stream"}


@dataclass
class ImageUpload:
    filename: str | None
    content_type: str | None
    stream: BinaryIO


@dataclass
class CheckedImage:
    filename: str | None
    data: bytes
    extension: str
    content_type: str


def detect_image_type(data: bytes) -> tuple[str, str] | None:
    """(file extension, MIME type) from the file signature, or None if not JPEG or PNG.

    HEIC is not accepted because extraction sends only JPEG and PNG to the model; the app
    converts other formats to JPEG before uploading.
    """
    if data.startswith(b"\xff\xd8\xff"):
        return "jpg", "image/jpeg"
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return "png", "image/png"
    return None


def check_image_type(data: bytes, declared_content_type: str | None) -> tuple[str, str] | None:
    """(file extension, MIME type) if the bytes are JPEG or PNG and a specific declared type agrees.

    Shared with the business certificate OCR (spec 3.11.12), which checks its photo like 4.1.
    """
    detected = detect_image_type(data)
    declared = (declared_content_type or "").lower() or None
    if detected is None or (declared not in _GENERIC_CONTENT_TYPES and declared != detected[1]):
        return None
    return detected


def request_fingerprint(bar_id: UUID, mode: ImportMode, owner_note: str | None, images: list[bytes]) -> str:
    """SHA-256 of the canonical request: bar, mode, note, and each image's hash in upload order.

    Values that differ between retries of the same request (multipart boundary, file names,
    upload time) are left out.
    """
    return fingerprint_from_hashes(bar_id, mode, owner_note, [hashlib.sha256(data).hexdigest() for data in images])


def fingerprint_from_hashes(bar_id: UUID, mode: ImportMode, owner_note: str | None, image_hashes: list[str]) -> str:
    """`request_fingerprint` from the images' SHA-256 hex digests, for photos already stored."""
    canonical = {
        "barId": str(bar_id),
        "mode": mode.value,
        "ownerNote": owner_note,
        "images": image_hashes,
    }
    encoded = json.dumps(canonical, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
    return hashlib.sha256(encoded.encode("utf-8")).hexdigest()


def _too_large(message: str) -> ApiError:
    details = {"maxImages": MAX_IMAGES, "maxImageBytes": MAX_IMAGE_BYTES, "maxTotalBytes": MAX_TOTAL_BYTES}
    return ApiError(413, "UPLOAD_TOO_LARGE", message, details=details)


def check_images(uploads: list[ImageUpload]) -> list[CheckedImage]:
    """Read and check photos against the limits of spec 4.1. Shared with owner application menu photos
    (spec 3.11.15), which follow the same limits."""
    if len(uploads) > MAX_IMAGES:
        raise _too_large(f"사진은 최대 {MAX_IMAGES}장까지 올릴 수 있습니다.")
    checked = []
    total = 0
    for order, upload in enumerate(uploads, start=1):
        # Read one byte past the limit to tell "exactly at the limit" from "over it".
        data = upload.stream.read(MAX_IMAGE_BYTES + 1)
        if len(data) > MAX_IMAGE_BYTES:
            raise _too_large("사진 한 장의 크기가 너무 큽니다.")
        total += len(data)
        if total > MAX_TOTAL_BYTES:
            raise _too_large("사진 전체 크기가 너무 큽니다.")
        detected = check_image_type(data, upload.content_type)
        if detected is None:
            raise ApiError(
                415,
                "UNSUPPORTED_IMAGE_TYPE",
                "JPEG, PNG 사진만 올릴 수 있습니다.",
                details={"imageOrder": order, "filename": upload.filename, "contentType": upload.content_type},
            )
        filename = upload.filename[:MAX_FILENAME_LENGTH] if upload.filename is not None else None
        checked.append(CheckedImage(filename, data, detected[0], detected[1]))
    return checked


def add_images(
    session: Session, menu_import_id: UUID, images: list[tuple[str, str | None]], extractor: MenuExtractor
) -> None:
    """Add the import's image rows, (storage key, original file name) in display order, each with a
    queued extraction run for `extractor`."""
    for order, (key, filename) in enumerate(images, start=1):
        menu_image = MenuImage(
            menu_import_id=menu_import_id, storage_key=key, original_filename=filename, image_order=order
        )
        session.add(menu_image)
        session.flush()
        session.add(
            ExtractionRun(
                menu_image_id=menu_image.id,
                approach=extractor.approach,
                provider=extractor.provider,
                model_name=extractor.model_name,
                pipeline_version=extractor.pipeline_version,
            )
        )


def _replay_or_reject(existing: MenuImport, fingerprint: str) -> MenuImport:
    """Same key and content is a retry: return the existing import. Same key, other content: reject."""
    if existing.request_fingerprint != fingerprint:
        raise ApiError(
            409,
            "IDEMPOTENCY_KEY_REUSED",
            "같은 요청 키로 다른 내용을 보냈습니다. 새 키로 다시 요청해 주세요.",
            details={"menuImportId": str(existing.id)},
        )
    return existing


def check_no_unfinished_import(session: Session, bar_id: UUID) -> None:
    """409 ACTIVE_IMPORT_EXISTS when the bar has an unfinished import. The caller holds the bar row lock,
    so none can be created until it commits (spec 3.14.1)."""
    unfinished = session.scalar(
        select(MenuImport)
        .where(MenuImport.bar_id == bar_id, MenuImport.status.in_(UNFINISHED_STATUSES))
        .order_by(MenuImport.created_at.desc())
        .limit(1)
    )
    if unfinished is not None:
        raise ApiError(
            409,
            "ACTIVE_IMPORT_EXISTS",
            "이 업장에 진행 중인 메뉴 등록 작업이 있습니다.",
            details={"menuImportId": str(unfinished.id), "status": unfinished.status.value},
        )


def _find_by_key(session: Session, idempotency_key: str) -> MenuImport | None:
    return session.scalar(select(MenuImport).where(MenuImport.idempotency_key == idempotency_key))


def create_menu_import(
    session: Session,
    storage: ImageStorage,
    extractor: MenuExtractor,
    *,
    principal: Principal,
    bar: Bar,
    idempotency_key: str,
    mode: ImportMode,
    owner_note: str | None,
    uploads: list[ImageUpload],
    limiter: DailyRequestLimiter | None = None,
    clock: Callable[[], datetime] | None = None,
) -> tuple[MenuImport, bool]:
    """Returns the import and whether it was created now (False for a retried request). The route
    has checked that `bar` is active and that the caller may manage it.

    With `limiter` and `clock`, the photos are counted against the caller's daily photo limit and an
    upload over it is refused with `429 RATE_LIMITED` (the route always passes them). The clock is read
    when the photos are counted, after the images are checked and the bar row is locked: both can take
    a while, and a request that arrives just before midnight KST must count against the day it is
    accepted on."""
    # The API sends null, not an empty string, for "no value".
    if owner_note is not None:
        owner_note = owner_note.strip() or None
    images = check_images(uploads)
    fingerprint = request_fingerprint(bar.id, mode, owner_note, [image.data for image in images])

    existing = _find_by_key(session, idempotency_key)
    if existing is not None:
        return _replay_or_reject(existing, fingerprint), False

    # Lock the bar so two uploads for it cannot both pass the unfinished-import check, and so the
    # import is ordered with manual edits and review publishes (spec 3.14.1). The bar may have been
    # deactivated, or the owner revoked, after the route checked them, so check both again.
    status = session.scalar(select(Bar.status).where(Bar.id == bar.id).with_for_update())
    if status != BarStatus.ACTIVE:
        raise bar_not_found(str(bar.id))
    if not can_manage_bar(session, principal, bar.id):
        raise forbidden()
    # Look again under the lock: a request with the same key may have committed while this one
    # waited for it, and its import is unfinished, so the check below would answer 409 instead of
    # replaying it (Idempotency-Key rules in the API spec).
    existing = _find_by_key(session, idempotency_key)
    if existing is not None:
        return _replay_or_reject(existing, fingerprint), False
    check_no_unfinished_import(session, bar.id)
    counted_day = None
    if limiter is not None and clock is not None:
        counted_day = acquire_menu_photos(limiter, principal.subject, len(images), clock())

    import_id = uuid4()
    keys = [f"menus/{bar.id}/{import_id}/page-{order}.{image.extension}" for order, image in enumerate(images, start=1)]
    saved: list[str] = []
    try:
        for key, image in zip(keys, images):
            storage.save(key, image.data, image.content_type)
            saved.append(key)

        menu_import = MenuImport(
            id=import_id,
            idempotency_key=idempotency_key,
            request_fingerprint=fingerprint,
            bar_id=bar.id,
            mode=mode,
            status=ImportStatus.UPLOADED,
            owner_note=owner_note,
        )
        session.add(menu_import)
        add_images(session, import_id, [(key, image.filename) for key, image in zip(keys, images)], extractor)
        session.commit()
    except Exception as error:
        # Storage and the database share no transaction: undo the stored images by hand.
        session.rollback()
        if limiter is not None and counted_day is not None:
            # Nothing was accepted, so the photos do not count (a lost insert race included: the
            # request that won counted them).
            limiter.release_units(principal.subject, MENU_IMPORT_PHOTOS, counted_day, len(images))
        for key in saved:
            try:
                storage.delete(key)
            except Exception:
                # Keep the original error; an orphaned object is only wasted space.
                logger.warning("Could not delete %s after a failed upload", key, exc_info=True)
        if isinstance(error, IntegrityError):
            # A concurrent request with the same key committed first.
            existing = _find_by_key(session, idempotency_key)
            if existing is not None:
                return _replay_or_reject(existing, fingerprint), False
        raise
    return menu_import, True
