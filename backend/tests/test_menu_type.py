"""The menu type rules (API spec 2.3) without a database: what is stored for what extraction or a
request says, what the API returns for what is stored, and how a publish carries the type."""

from dataclasses import replace
from uuid import uuid4

import pytest

from app.adapters.extraction import ExtractionError, parse_extraction_response
from app.adapters.hybrid_extraction import in_menu_order
from app.models import BarMenuItem, ImportMode, MenuItemKind
from app.models.menu import GLASSES, MENU_CATEGORIES, MENU_SUBTYPES, STORED_MENU_CATEGORIES
from app.services.menu_publish import BoardEntry, Proposal, PublishedOption, merge_proposals, plan_publish
from app.services.menu_type import MenuType, menu_type, response_fields, set_menu_type, stored
from tests.test_extraction_adapter import VALID_ITEM

OTHER, WHISKY = MenuItemKind.OTHER, MenuItemKind.WHISKY


@pytest.mark.parametrize(("said", "kept"), [
    (("spirit", "gin", None), ("spirit", "gin", None)),
    (("spirit", None, None), ("spirit", "other", None)),
    (("spirit", "whisky", "rock"), ("spirit", "other", None)),  # not a spirit's subtype; no glass
    (("beer", "beer", None), ("beer", None, None)),  # prompt v2.2 repeats the category as the subtype
    (("cocktail", "cocktail", "coupe"), ("cocktail", None, "coupe")),
    (("cocktail", None, "mug"), ("cocktail", None, None)),
    (("food", "food", "wine"), ("food", None, None)),
    (("whisky", None, None), (None, None, None)),  # a whisky is its kind
    (("unknown", "gin", "rock"), (None, None, None)),
    (("soju", None, None), (None, None, None)),
    ((None, "gin", "rock"), (None, None, None)),
])
def test_what_is_stored_for_what_was_said(said, kept):
    assert menu_type(*said) == MenuType(*kept)


def test_the_stored_values_are_the_api_values():
    assert set(STORED_MENU_CATEGORIES) == set(MENU_CATEGORIES) - {"whisky", "unknown"}
    assert "other" in MENU_SUBTYPES and "whisky" not in MENU_SUBTYPES
    assert len(GLASSES) == 8


def test_only_a_non_whisky_item_keeps_a_type():
    whisky = BarMenuItem(kind=WHISKY)
    other = BarMenuItem(kind=OTHER)

    set_menu_type(whisky, MenuType("beer"))
    set_menu_type(other, MenuType("cocktail", None, "mule"))

    assert stored(whisky) == MenuType()
    assert stored(other) == MenuType("cocktail", None, "mule")


def test_a_type_that_is_not_known_keeps_a_known_one_only_when_asked():
    item = BarMenuItem(kind=OTHER)
    set_menu_type(item, MenuType("wine"))

    set_menu_type(item, MenuType(), keep_known=True)
    assert stored(item) == MenuType("wine")
    set_menu_type(item, MenuType("beer"), keep_known=True)
    assert stored(item) == MenuType("beer")
    set_menu_type(item, MenuType())
    assert stored(item) == MenuType()


def test_what_the_api_returns_for_each_kind():
    gin = MenuType("spirit", "gin")

    assert response_fields(None, gin) == {"menuCategory": None, "menuSubtype": None, "glass": None}
    assert response_fields(WHISKY, gin) == {"menuCategory": "whisky", "menuSubtype": None, "glass": None}
    assert response_fields(OTHER, gin) == {"menuCategory": "spirit", "menuSubtype": "gin", "glass": None}
    assert response_fields(OTHER, MenuType()) == {"menuCategory": "unknown", "menuSubtype": None, "glass": None}


# ---- extraction ----


def other_line(**fields) -> dict:
    return {**VALID_ITEM, "kind": "other", **fields}


def test_the_menu_type_of_a_non_whisky_line_is_read():
    [item] = parse_extraction_response(
        {"items": [other_line(menuCategory="cocktail", menuSubtype="cocktail", glass="highball")]}
    )

    assert (item.menu_category, item.menu_subtype, item.glass) == ("cocktail", "cocktail", "highball")


def test_a_line_without_the_fields_and_a_whisky_line_have_no_menu_type():
    plain, whisky = parse_extraction_response(
        {"items": [other_line(), {**VALID_ITEM, "itemOrder": 2, "kind": "whisky", "menuCategory": "beer"}]}
    )

    assert (plain.menu_category, plain.menu_subtype, plain.glass) == (None, None, None)
    assert (whisky.menu_category, whisky.menu_subtype, whisky.glass) == (None, None, None)


def test_a_menu_type_that_is_not_text_is_an_extraction_error():
    with pytest.raises(ExtractionError):
        parse_extraction_response({"items": [other_line(menuCategory=3)]})


def test_the_other_lines_of_prompt_v2_2_carry_their_menu_type():
    meta = {
        "otherItems": [
            {"itemOrder": 1, "menuOrder": 1, "name": "모스코 뮬", "rawText": "모스코 뮬 15,000", "options": [],
             "category": "cocktail", "subtype": "cocktail", "glass": "mule"},
            {"itemOrder": 2, "menuOrder": 2, "name": "콜라", "rawText": "콜라 3,000", "options": []},  # prompt v2
        ],
    }

    items, _ = in_menu_order([], meta)

    assert [(i["kind"], i["menuCategory"], i["menuSubtype"], i["glass"]) for i in items] == [
        ("other", "cocktail", "cocktail", "mule"),
        ("other", None, None, None),
    ]


# ---- publishing ----


def line(name, price, menu_type=MenuType(), kind=OTHER):  # noqa: A002
    return Proposal(uuid4(), None, name, (PublishedOption(None, None, price, None),), kind=kind, name_key=name,
                    menu_type=menu_type)


def plan(proposals, current=()):
    return plan_publish(proposals, list(current), mode=ImportMode.FULL_REPLACE, ignored_items=set(),
                        approved_removals=set())


def test_merged_lines_take_the_first_known_menu_type():
    merged, _ = merge_proposals([line("하이볼", 9000), line("하이볼", 9000, MenuType("cocktail", None, "highball")),
                                 line("하이볼", 9000, MenuType("beer"))])

    assert [p.menu_type for p in merged] == [MenuType("cocktail", None, "highball")]


def test_a_published_line_carries_its_menu_type_to_the_board():
    result = plan([line("헨드릭스", 14000, MenuType("spirit", "gin")), line("콜라", 3000)])

    assert [e.menu_type for e in result.entries] == [MenuType("spirit", "gin"), MenuType()]


def test_a_line_whose_type_is_not_known_keeps_the_boards_type_and_is_no_change():
    proposal = line("하우스 와인", 9000)
    board = BoardEntry(None, "하우스 와인", proposal.options, uuid4(), kind=OTHER, name_key="하우스 와인",
                       menu_type=MenuType("wine"))

    result = plan([proposal], [board])

    assert result.changes == []
    assert result.entries == [replace(board, extracted_item_id=proposal.extracted_item_id)]


def test_a_line_that_differs_only_in_its_type_is_no_change_but_takes_the_type():
    proposal = line("하우스 와인", 9000, MenuType("wine"))
    board = BoardEntry(None, "하우스 와인", proposal.options, uuid4(), kind=OTHER, name_key="하우스 와인")

    result = plan([proposal], [board])

    assert result.changes == []
    assert [e.menu_type for e in result.entries] == [MenuType("wine")]
