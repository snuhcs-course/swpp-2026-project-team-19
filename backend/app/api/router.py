from fastapi import APIRouter, Depends

from app.api.deps import bind_admin_notices
from app.api.routes.auth import router as auth_router
from app.api.routes.bar_change_requests import router as bar_change_requests_router
from app.api.routes.bar_photos import router as bar_photos_router
from app.api.routes.bars import router as bars_router
from app.api.routes.business_certificate import router as business_certificate_router
from app.api.routes.catalog import router as catalog_router
from app.api.routes.health import router as health_router
from app.api.routes.media import router as media_router
from app.api.routes.menu_checks import router as menu_checks_router
from app.api.routes.menu_imports import router as menu_imports_router
from app.api.routes.owner_applications import router as owner_applications_router
from app.api.routes.request_limits import router as request_limits_router
from app.api.routes.search import router as search_router
from app.api.routes.users import router as users_router

# Every API request may produce notices of new operator work (I5-A5); this sends them after the response.
api_router = APIRouter(dependencies=[Depends(bind_admin_notices)])
api_router.include_router(auth_router, prefix="/api")
api_router.include_router(users_router)
api_router.include_router(bars_router)
api_router.include_router(bar_photos_router)
api_router.include_router(bar_change_requests_router)
api_router.include_router(search_router)
api_router.include_router(menu_imports_router)
api_router.include_router(menu_checks_router)
api_router.include_router(catalog_router)
api_router.include_router(business_certificate_router)
api_router.include_router(owner_applications_router)
api_router.include_router(request_limits_router)
api_router.include_router(health_router)
api_router.include_router(media_router)
