"""Shared dependencies for adapters, chosen by environment variables. Tests override them."""

import logging
import os
from collections.abc import Callable
from datetime import datetime, timedelta
from functools import lru_cache
from pathlib import Path

import boto3
from botocore.config import Config
from fastapi import BackgroundTasks, Depends, Request

from app.adapters.admin_notifier import AdminNotifier, load_admin_notifier, send_quietly
from app.adapters.business_verification import BusinessVerifier
from app.adapters.certificate_ocr import CertificateOcr
from app.adapters.extraction import MenuExtractor, MockMenuExtractor
from app.adapters.matching_llm import load_matching_llm_settings
from app.adapters.matching_llm_mode import TOOLS_MODEL, TOOLS_THINKING_LEVEL, load_matching_llm_mode
from app.adapters.storage import ImageStorage, LocalImageStorage, S3ImageStorage
from app.core.errors import ApiError
from app.matching.llm_layer import LLMLayerConfig
from app.matching.tool_config import MatchingLayerConfig, ToolLayerConfig
from app.services import admin_notices
from app.services.business_check import RecentBusinessChecks
from app.services.image_links import ImageLinks
from app.services.request_limits import DailyRequestLimiter, InMemoryDailyLimiter, utc_now

logger = logging.getLogger(__name__)

BACKEND_DIR = Path(__file__).resolve().parents[2]
DEFAULT_IMAGE_STORAGE_DIR = BACKEND_DIR / "var" / "images"


def s3_client(region: str):
    """A boto3 S3 client for presigned URLs that open right away.

    Credentials come from the default chain: the EC2 instance role, or AWS_* variables
    locally. The regional virtual-hosted endpoint avoids the redirect a new bucket gets
    through the global endpoint, and SigV4 is the only signature newer regions accept.
    """
    return boto3.client(
        "s3",
        region_name=region,
        endpoint_url=f"https://s3.{region}.amazonaws.com",
        config=Config(signature_version="s3v4", s3={"addressing_style": "virtual"}),
    )


@lru_cache(maxsize=1)
def get_image_storage() -> ImageStorage:
    kind = os.getenv("IMAGE_STORAGE", "local")
    if kind == "local":
        return LocalImageStorage(Path(os.getenv("IMAGE_STORAGE_DIR", str(DEFAULT_IMAGE_STORAGE_DIR))))
    if kind == "s3":
        bucket = os.getenv("S3_BUCKET")
        if not bucket:
            raise RuntimeError("IMAGE_STORAGE=s3 needs S3_BUCKET")
        client = s3_client(os.getenv("AWS_REGION", "ap-northeast-2"))
        ttl = timedelta(seconds=int(os.getenv("S3_URL_TTL_SECONDS", "900")))
        return S3ImageStorage(client, bucket, url_ttl=ttl)
    raise RuntimeError(f"Unsupported IMAGE_STORAGE: {kind!r} (supported: local, s3)")


def get_image_links(request: Request, storage: ImageStorage = Depends(get_image_storage)) -> ImageLinks:
    """Viewing URLs for stored photos, joined with this request's base URL for local storage."""
    return ImageLinks(storage, str(request.base_url))


def get_base_url(request: Request) -> str:
    """The address the request came in on, for absolute URLs such as the bar photo URLs (spec 3.16.5).

    Behind the deployed proxy it is the public https address (uvicorn trusts its forwarded headers);
    on an emulator it is 10.0.2.2, so the URLs open on the device that asked.
    """
    return str(request.base_url)


MENU_IMPORT_DISABLED_MESSAGE = "지금은 메뉴판 사진으로 메뉴를 등록할 수 없습니다. 메뉴를 직접 입력해 주세요."


@lru_cache(maxsize=1)
def get_menu_extractor() -> MenuExtractor | None:
    """The server's menu extractor, or None with MENU_EXTRACTOR=off (I5-P40, the kill switch).

    Off, no menu photo reaches an AI service: a new upload answers 503 (`require_menu_extractor`),
    an owner application is approved without its first menu import, and the start-up recovery
    leaves unfinished imports as they are. Everything else, direct menu entry included, works.
    """
    kind = os.getenv("MENU_EXTRACTOR", "mock")
    if kind == "off":
        return None
    if kind == "mock":
        return MockMenuExtractor()
    if kind == "gemini":
        # Imported here so the mock does not load the Gemini SDK.
        from app.adapters.gemini_extraction import GeminiMenuExtractor
        from app.extraction import ExtractionConfigError

        # P35: EXTRACTION_MODE=hybrid adds CLOVA OCR lines to the Gemini call; gemini (default) is unchanged.
        mode = os.getenv("EXTRACTION_MODE", "gemini")
        if mode not in ("gemini", "hybrid"):
            raise RuntimeError(f"Unsupported EXTRACTION_MODE: {mode!r} (supported: gemini, hybrid)")
        setting = "MENU_EXTRACTOR=gemini" + (" with EXTRACTION_MODE=hybrid" if mode == "hybrid" else "")
        try:
            if mode == "hybrid":
                from app.adapters.hybrid_extraction import HybridMenuExtractor

                return HybridMenuExtractor()
            return GeminiMenuExtractor()
        except ExtractionConfigError as error:
            raise RuntimeError(f"{setting} is not configured: {error}") from error
    if kind == "openrouter":
        # I5-P19: CLOVA OCR lines + the photo through OpenRouter, then the Gemini API when OpenRouter
        # fails. Imported here so the other extractors never load it; MENU_EXTRACTOR=gemini is unchanged.
        from app.adapters.openrouter_extraction import OpenRouterMenuExtractor
        from app.db.session import get_session_factory
        from app.extraction import ExtractionConfigError
        from app.extraction.routed import load_route_settings
        from app.services.paid_photo_budget import DailyPaidBudget, stored_count_loader

        try:
            route = load_route_settings()
            # The server-wide daily limit on photos read through OpenRouter, counted from the stored
            # extraction runs so that a restart keeps it. The database is first read on the first photo.
            budget = DailyPaidBudget(route.daily_paid_limit, stored_count_loader(get_session_factory()))
            return OpenRouterMenuExtractor(route, budget=budget)
        except ExtractionConfigError as error:
            raise RuntimeError(f"MENU_EXTRACTOR=openrouter is not configured: {error}") from error
    raise RuntimeError(f"Unsupported MENU_EXTRACTOR: {kind!r} (supported: mock, gemini, openrouter, off)")


def require_menu_extractor(extractor: MenuExtractor | None = Depends(get_menu_extractor)) -> MenuExtractor:
    """The extractor for a new menu upload, or `503 MENU_IMPORT_DISABLED` with MENU_EXTRACTOR=off.

    Declare it after the route's auth and bar dependencies: FastAPI resolves them in order, so
    401, 403 and 404 still come first, and nothing has been stored when it refuses.
    """
    if extractor is None:
        raise ApiError(503, "MENU_IMPORT_DISABLED", MENU_IMPORT_DISABLED_MESSAGE)
    return extractor


@lru_cache(maxsize=1)
def get_matching_llm_layer() -> MatchingLayerConfig | None:
    """The LLM matching layer for menu import, or None when it is off (the default).

    MATCHING_LLM_ENABLED=true turns it on with GEMINI_API_KEY; MATCHING_LLM_MAX_CALLS caps the
    model requests per import (default 30) and MATCHING_LLM_M3B_ENABLED=true adds M3b. Without
    a key the layer stays off with a warning instead of stopping the server: imports then keep
    the rule results, as they would after a failed call.

    MATCHING_LLM_MODE picks the layer: m3a (default, `LLMLayerConfig`) or tools (E10,
    `ToolLayerConfig`; every conversation turn counts toward MATCHING_LLM_MAX_CALLS, and M3b
    does not apply).
    """
    settings = load_matching_llm_settings()  # RuntimeError for an invalid cap stops the server
    mode = load_matching_llm_mode()  # and for an unknown mode, even with the layer off
    if not settings.enabled:
        return None
    api_key = os.getenv("GEMINI_API_KEY")
    if not api_key:
        logger.warning("MATCHING_LLM_ENABLED=true but GEMINI_API_KEY is not set; the LLM matching layer is off")
        return None
    if mode == "tools":
        if settings.m3b_enabled:
            logger.warning("MATCHING_LLM_M3B_ENABLED=true is ignored with MATCHING_LLM_MODE=tools")
        # Imported here so a server with the layer off does not load the Gemini SDK for it.
        from app.adapters.gemini_tool_llm import GeminiToolLLM

        def make_tool_llm() -> GeminiToolLLM:
            return GeminiToolLLM(api_key, TOOLS_MODEL, TOOLS_THINKING_LEVEL)

        # A new client per import and after an abandoned turn (tool_config.CappedToolLLM).
        return ToolLayerConfig(llm=make_tool_llm(), max_calls=settings.max_calls, make_llm=make_tool_llm)
    # Imported here so a server with the layer off does not load the Gemini SDK for it.
    from app.adapters.gemini_matching_llm import GeminiMatchingLLM

    return LLMLayerConfig(llm=GeminiMatchingLLM(api_key), max_calls=settings.max_calls, use_m3b=settings.m3b_enabled)


def get_certificate_ocr() -> CertificateOcr | None:
    """CLOVA OCR for business certificates (spec 3.11.12), or None when CLOVA_OCR_* is not set.

    Read on each request: the endpoint answers `503 OCR_UNAVAILABLE` without the settings
    instead of stopping the server, since the OCR is optional.
    """
    # Imported here, like the Gemini extractor, so start-up does not load the extraction SDKs.
    from app.adapters.clova_certificate_ocr import ClovaCertificateOcr
    from app.extraction.clova import load_clova_settings
    from app.extraction.errors import ExtractionConfigError

    try:
        return ClovaCertificateOcr(load_clova_settings())
    except ExtractionConfigError:
        return None


def get_business_verifier() -> BusinessVerifier | None:
    """The NTS business registration check (spec 3.11.2), or None when NTS_SERVICE_KEY is not set.

    Read on each request like the certificate OCR: without the key, applications are still accepted
    with the result `unavailable`, and nothing is counted against the daily limit.
    """
    from app.adapters.nts_business_verification import NtsBusinessVerifier, load_nts_settings

    settings = load_nts_settings()
    return NtsBusinessVerifier(settings) if settings is not None else None


@lru_cache(maxsize=1)
def get_request_limiter() -> DailyRequestLimiter:
    """The one per-process limiter of spec 3.11.14 (the API runs as a single process)."""
    return InMemoryDailyLimiter()


@lru_cache(maxsize=1)
def get_recent_business_checks() -> RecentBusinessChecks:
    """The per-process store of recent matches from the check before applying (spec 3.11.16)."""
    return RecentBusinessChecks()


def get_clock() -> Callable[[], datetime]:
    """The current time (aware, UTC). Tests override it to move across midnight KST."""
    return utc_now


@lru_cache(maxsize=1)
def get_admin_notifier() -> AdminNotifier | None:
    """Discord notices of new operator work (I5-A5), or None when DISCORD_ADMIN_WEBHOOK_URL is empty.
    Read once and checked at start-up; change the setting with a restart. Tests override it."""
    return load_admin_notifier()


async def bind_admin_notices(
    request: Request, background_tasks: BackgroundTasks, notifier: AdminNotifier | None = Depends(get_admin_notifier)
) -> None:
    """Send the notices this request's commits produce (app.services.admin_notices) as background tasks,
    after the response. An async dependency so that the binding is set in the request's own context,
    which the endpoint (run in a worker thread) inherits."""
    schedule = None if notifier is None else (lambda message: background_tasks.add_task(send_quietly, notifier, message))
    admin_notices.bind(schedule, f"{request.base_url}admin/")
