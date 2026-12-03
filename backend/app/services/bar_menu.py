from collections.abc import Callable
from datetime import datetime, timezone
from uuid import UUID

from sqlalchemy import select
from sqlalchemy.orm import Session, selectinload

from app.core.errors import ApiError
from app.models import Bar, BarMenuItem, BarStatus, MenuBoard, MenuBoardEntry, MenuEntryOption, Product
from app.schemas.menu import BarMenuResponse, DiscountResponse, MenuItemResponse, MenuOptionResponse
from app.services.bar_hours import operating_exceptions_by_bar, seoul_today, weekly_hours_by_bar
from app.services.bar_photo_links import photos_by_bar
from app.services.customer_phone import customer_phones
from app.services.menu_type import response_fields, stored


def bar_not_found(bar_id: str) -> ApiError:
    return ApiError(404, "BAR_NOT_FOUND", "업장을 찾을 수 없습니다.", details={"barId": bar_id})


def discount_response(option: MenuEntryOption, now: datetime) -> DiscountResponse | None:
    """The option's discount unless it has ended; one that has not started yet is sent too.
    Ended discounts stay in the database and are only left out here (spec 3.14.2)."""
    if option.discount_ends_at is None or option.discount_ends_at <= now:
        return None
    return DiscountResponse(
        discountedPriceKrw=option.discount_price_krw,
        startsAt=option.discount_starts_at,
        endsAt=option.discount_ends_at,
    )


def _item_response(entry: MenuBoardEntry, now: datetime) -> MenuItemResponse:
    """One board entry. An item without a product (spec 3.9) has no product, brand or category."""
    item, product = entry.bar_menu_item, entry.bar_menu_item.product
    return MenuItemResponse(
        menuBoardEntryId=entry.id,
        barMenuItemId=entry.bar_menu_item_id,
        productId=item.product_id,
        productName=product.display_name if product else None,
        brandId=product.brand_id if product else None,
        brandName=product.brand.canonical_name if product else None,
        category=product.category if product else None,
        kind=item.kind,
        **response_fields(item.kind, stored(item)),
        displayName=entry.display_name,
        sortOrder=entry.sort_order,
        soldOut=item.sold_out_at is not None,
        options=[
            MenuOptionResponse(
                menuEntryOptionId=option.id,
                optionLabel=option.option_label,
                pourMl=option.pour_ml,
                priceKrw=option.price_krw,
                discount=discount_response(option, now),
                sortOrder=option.sort_order,
            )
            for option in entry.options
        ],
    )


def get_bar_menu(
    session: Session,
    bar_id: str,
    *,
    can_manage: Callable[[Bar], bool],
    base_url: str,
    include_sold_out: bool = False,
) -> BarMenuResponse:
    """The bar and its current menu board, as the caller may see it (spec 3.9). Unless can_manage(bar),
    an inactive bar looks missing, and sold-out items are left out unless include_sold_out; a manager,
    or anyone with include_sold_out, gets them in place with `soldOut = true`. can_manage is asked at
    most once and only when the answer matters, so a public request for an active bar without sold-out
    items, or with include_sold_out, costs no permission query."""
    try:
        bar = session.get(Bar, UUID(bar_id))
    except ValueError:
        bar = None
    manages: list[bool] = []

    def is_manager() -> bool:
        if not manages:
            manages.append(can_manage(bar))
        return manages[0]

    if bar is None or (bar.status != BarStatus.ACTIVE and not is_manager()):
        raise bar_not_found(bar_id)

    board = session.scalar(
        select(MenuBoard)
        .where(MenuBoard.bar_id == bar.id)
        .options(
            selectinload(MenuBoard.entries).selectinload(MenuBoardEntry.options),
            selectinload(MenuBoard.entries)
            .selectinload(MenuBoardEntry.bar_menu_item)
            .selectinload(BarMenuItem.product)
            .selectinload(Product.brand),
        )
    )
    entries = board.entries if board else []
    # Customers are not shown what the bar does not sell right now unless they ask (spec 3.9, 3.14.8).
    if (
        not include_sold_out
        and any(e.bar_menu_item.sold_out_at is not None for e in entries)
        and not is_manager()
    ):
        entries = [e for e in entries if e.bar_menu_item.sold_out_at is None]
    now = datetime.now(timezone.utc)
    items = [_item_response(entry, now) for entry in entries]
    phone, phone_source = customer_phones(session, [bar])[bar.id]
    return BarMenuResponse(
        barId=bar.id,
        name=bar.name,
        address=bar.address,
        latitude=float(bar.latitude),
        longitude=float(bar.longitude),
        phone=phone,
        phoneSource=phone_source,
        description=bar.description,
        tags=list(bar.tags),
        weeklyHours=weekly_hours_by_bar(session, [bar.id])[bar.id],
        operatingException=operating_exceptions_by_bar(session, [bar.id], seoul_today()).get(bar.id),
        photos=photos_by_bar(session, [bar.id], base_url)[bar.id],
        menuBoardId=board.id if board else None,
        menuVersion=board.version if board else None,
        publishedAt=board.published_at if board else None,
        items=items,
    )
