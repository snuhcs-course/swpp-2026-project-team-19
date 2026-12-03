from typing import Literal
from uuid import UUID

from pydantic import BaseModel, Field

from app.models.menu import MenuItemKind
from app.schemas.bar import PHONE_SOURCE_DESCRIPTION, BarPhotoResponse, PhoneSource
from app.schemas.bar_hours import OperatingException, WeeklyHours
from app.schemas.common import Latitude, Longitude, UtcDateTime


class DiscountResponse(BaseModel):
    """A time-limited discount that has not ended. The app decides whether it is running from the
    device clock: the discounted price applies while `startsAt <= now < endsAt`."""

    discountedPriceKrw: int = Field(description="Discounted price in KRW; lower than `priceKrw`")
    startsAt: UtcDateTime = Field(description="When the discount starts; may be in the future")
    endsAt: UtcDateTime = Field(description="When the list price applies again")


class MenuOptionResponse(BaseModel):
    menuEntryOptionId: UUID
    optionLabel: str | None = Field(description='Label from the menu such as "잔" or "병"; null when none')
    pourMl: int | None = Field(description="Pour size in ml; null when the menu does not state it")
    priceKrw: int = Field(description="List price, also while a discount is running")
    discount: DiscountResponse | None = Field(description="null when there is no discount or it has ended")
    sortOrder: int = Field(description="Options are returned in this order")


# What a menu item is, for the menu tabs (spec 2.3). `whisky` exactly when `kind` is whisky.
MenuCategory = Literal["whisky", "spirit", "beer", "wine", "sake", "cocktail", "food", "unknown"]
# The categories a request may give a non-whisky item.
OtherMenuCategory = Literal["spirit", "beer", "wine", "sake", "cocktail", "food", "unknown"]
MenuSubtype = Literal["brandy", "gin", "rum", "vodka", "tequila", "other"]
Glass = Literal["rock", "highball", "martini", "coupe", "margarita", "mule", "wine", "tiki"]

MENU_CATEGORY_INPUT = (
    "What a non-whisky item is (spec 2.3). Used only with `kind = other`; null leaves it to the server"
)
MENU_SUBTYPE_INPUT = "The spirit's subtype; kept only with `menuCategory = spirit`, where null means `other`"
GLASS_INPUT = "The cocktail's glass, for its icon; kept only with `menuCategory = cocktail`"


class MenuItemResponse(BaseModel):
    menuBoardEntryId: UUID
    barMenuItemId: UUID = Field(description="Stable id of the item; manual edits address items by it")
    productId: UUID | None = Field(
        description="Canonical catalog product; null for an item without one (spec 3.9): a whisky waiting for "
        "an operator to link it, or a non-whisky menu. Such items are not in product search"
    )
    productName: str | None = Field(description="Canonical product name (products.display_name); null when unlinked")
    brandId: UUID | None = Field(description="null when unlinked")
    brandName: str | None = Field(description="The brand's canonical name; null when unlinked")
    category: str | None = Field(description='Product category, e.g. "whisky"; null when unlinked')
    kind: MenuItemKind = Field(
        description="whisky, or other for a non-whisky menu (spec 2.3). An item with a product is always whisky"
    )
    menuCategory: MenuCategory = Field(
        description="What the item is, for the menu tabs (spec 2.3): `whisky` exactly when `kind` is whisky; "
        "a non-whisky item is spirit, beer, wine, sake, cocktail or food, or `unknown` when nobody said"
    )
    menuSubtype: MenuSubtype | None = Field(
        description="brandy, gin, rum, vodka, tequila or other; set exactly when `menuCategory` is spirit"
    )
    glass: Glass | None = Field(
        description="The glass a cocktail is served in, for its icon; null when not known and for anything "
        "but a cocktail"
    )
    displayName: str = Field(description="Name as written on the bar's menu, not the canonical product name")
    sortOrder: int = Field(description="Items are returned in this order")
    soldOut: bool = Field(
        description="Sold out (spec 3.14.8). Operators and the bar's owner get sold-out items in place; everyone "
        "else gets them in place only with includeSoldOut=true, and otherwise left out, so then this is always false"
    )
    options: list[MenuOptionResponse] = Field(description="Price and pour-size choices")


class BarMenuResponse(BaseModel):
    barId: UUID
    name: str
    address: str
    latitude: Latitude
    longitude: Longitude
    phone: str | None = Field(
        description="The bar's phone unless the bar hides it, or, when it has none, its owner's contact phone if "
        "they agreed to show it (`phoneSource`). null when neither, and while the bar's phone is hidden"
    )
    phoneSource: PhoneSource | None = Field(description=PHONE_SOURCE_DESCRIPTION)
    description: str | None = Field(
        description="One-line introduction; may contain line breaks. Show it as plain text, not HTML. null when none"
    )
    tags: list[str] = Field(description="Up to 5 tags; show them in this order. Empty when none")
    weeklyHours: list[WeeklyHours] = Field(
        description="Regular hours by `dayOfWeek`; a weekday left out has no information. Empty when none"
    )
    operatingException: OperatingException | None = Field(
        description="The temporary closure, also one not started yet or one that ended yesterday (for the status "
        "early that morning); null when none. The open status is computed by the app (spec 3.15.5)"
    )
    photos: list[BarPhotoResponse] = Field(
        description="Bar photos in display order; the first is the cover. Empty when none: show the default image"
    )
    menuBoardId: UUID | None = Field(description="null when the bar has no published menu")
    menuVersion: int | None = Field(
        description="Raised by every review publish and manual edit; send it with a manual edit. null without a menu"
    )
    publishedAt: UtcDateTime | None = Field(
        description="When a review publish or a manual edit last changed the menu; null without one"
    )
    items: list[MenuItemResponse] = Field(
        description="Empty when the bar has no published menu (menuBoardId null), or when its menu has no item "
        "or, without includeSoldOut=true, every item is sold out for a customer (menuBoardId set)"
    )
