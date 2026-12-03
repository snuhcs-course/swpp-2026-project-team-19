"""What a non-whisky menu item is: its category, the subtype of a spirit and the glass of a cocktail
(API spec 2.3). One place turns what extraction or a request says into what is stored, and what is stored
into what the API returns, so the three values always agree with each other and with the item's kind."""

from dataclasses import dataclass

from app.models import BarMenuItem, ExtractedItem, MenuItemKind
from app.models.menu import GLASSES, MENU_SUBTYPES, STORED_MENU_CATEGORIES

WHISKY, SPIRIT, COCKTAIL, UNKNOWN = "whisky", "spirit", "cocktail", "unknown"


@dataclass(frozen=True)
class MenuType:
    """The stored values. All null: not known, or not a non-whisky item."""

    category: str | None = None
    subtype: str | None = None
    glass: str | None = None

    @property
    def known(self) -> bool:
        return self.category is not None


def menu_type(category: str | None, subtype: str | None = None, glass: str | None = None) -> MenuType:
    """The values to store for a non-whisky item. `whisky`, `unknown` and anything else that is not a
    stored category are not known. A spirit always has a subtype (`other` when none or not one of them),
    only a spirit has one, and only a cocktail has a glass: extraction also writes a subtype for the other
    categories (prompt v2.2: beer / beer), which is left out here."""
    if category not in STORED_MENU_CATEGORIES:
        return MenuType()
    return MenuType(
        category,
        (subtype if subtype in MENU_SUBTYPES else "other") if category == SPIRIT else None,
        glass if category == COCKTAIL and glass in GLASSES else None,
    )


def stored(item: BarMenuItem) -> MenuType:
    return MenuType(item.menu_category, item.menu_subtype, item.glass)


def extracted(item: ExtractedItem) -> MenuType:
    return MenuType(item.extracted_menu_category, item.extracted_menu_subtype, item.extracted_glass)


def set_menu_type(item: BarMenuItem, new: MenuType, *, keep_known: bool = False) -> None:
    """Write the item's type. A whisky item has none. With `keep_known`, a type that is not known leaves
    a known one as it is: a later photo the AI could not classify does not undo what is on the menu."""
    if item.kind != MenuItemKind.OTHER:
        new = MenuType()
    elif keep_known and not new.known:
        return
    item.menu_category, item.menu_subtype, item.glass = new.category, new.subtype, new.glass


def response_fields(kind: MenuItemKind | None, value: MenuType) -> dict[str, str | None]:
    """`menuCategory`, `menuSubtype` and `glass` as the API returns them: a whisky is `whisky`, a
    non-whisky item without a stored category is `unknown`, and a line that is not a product has none."""
    if kind is None:
        return {"menuCategory": None, "menuSubtype": None, "glass": None}
    if kind == MenuItemKind.WHISKY:
        return {"menuCategory": WHISKY, "menuSubtype": None, "glass": None}
    return {"menuCategory": value.category or UNKNOWN, "menuSubtype": value.subtype, "glass": value.glass}
