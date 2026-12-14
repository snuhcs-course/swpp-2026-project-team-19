"""The menu type of non-whisky lines and items: `menuCategory`, `menuSubtype` and `glass` (API spec 2.3, 3.9,
3.14.3, 3.14.4, 5.4, 8.10).

The mock extractor's "mixed" photo: a header, 글렌피딕 12년 (whisky), 글렌피딕 하이볼 (cocktail, highball
glass) and 하우스 와인 (wine); its food line, 치즈 플래터, is not stored (flow doc 5).
"""

import pytest
from sqlalchemy import select, text
from sqlalchemy.exc import IntegrityError

from app.models import BarMenuItem, MenuItemKind, ReviewStatus
from tests.test_menu_check_api import resolve
from tests.test_menu_edit_api import (  # noqa: F401  (fixtures)
    add,
    bar,
    edit,
    field_errors,
    glenfiddich,
    operator,
    option,
)
from tests.test_menu_import_kinds_api import imported  # noqa: F401  (fixture)

WHISKY = {"menuCategory": "whisky", "menuSubtype": None, "glass": None}


def menu_type(item: dict) -> tuple:
    return item["menuCategory"], item["menuSubtype"], item["glass"]


def unlinked(kind: str, name: str, menu_version: int = 4, **fields) -> dict:
    return {"menuVersion": menu_version, "kind": kind, "displayName": name, "options": [option()], **fields}


def decisions_for(items, glenfiddich, **other_fields) -> list[dict]:  # noqa: F811
    """The header confirmed, the whisky linked to the 12, the other lines published without a product."""

    def options(item):
        return [
            {"extractedOptionId": str(o.id), "optionLabel": o.extracted_option_label, "pourMl": o.extracted_pour_ml,
             "priceKrw": o.extracted_price_krw}
            for o in item.options
        ]

    decisions = []
    for item in items:
        base = {"extractedItemId": str(item.id)}
        if item.extracted_kind is None:
            decisions.append({**base, "action": "confirm_non_product", "finalLineType": "section_header"})
        elif item.extracted_kind == MenuItemKind.WHISKY:
            decisions.append({**base, "action": "select_existing_product", "finalLineType": "product",
                              "productId": str(glenfiddich[12].id), "options": options(item)})
        else:
            decisions.append({**base, "action": "publish_without_product", "finalLineType": "product",
                              "kind": "other", "options": options(item), **other_fields.get(item.raw_text[:4], {})})
    return decisions


def publish(client, operator, menu_import, decisions):  # noqa: F811
    review = client.get(f"/api/menu-imports/{menu_import.id}", headers=operator).json()
    body = {
        "reviewVersion": review["reviewVersion"],
        "itemDecisions": decisions,
        "changeDecisions": [{"changeId": c["changeId"], "decision": "apply"} for c in review["proposedChanges"]],
    }
    response = client.post(f"/api/menu-imports/{menu_import.id}/review-and-apply", json=body, headers=operator)
    assert response.status_code == 200, response.text


# ---- extraction and review ----


def test_what_the_ai_said_a_non_whisky_line_is_is_stored_with_the_line(imported):  # noqa: F811
    _, _, items = imported

    assert [(i.extracted_menu_category, i.extracted_menu_subtype, i.extracted_glass) for i in items] == [
        (None, None, None),  # the header
        (None, None, None),  # a whisky has no stored type
        (None, None, None),
        ("cocktail", None, "highball"),  # the fixture's subtype "cocktail" is not a spirit's subtype
        ("wine", None, None),
    ]


def test_the_review_data_returns_each_lines_menu_type(client, operator, imported):  # noqa: F811
    _, menu_import, items = imported

    review = client.get(f"/api/menu-imports/{menu_import.id}", headers=operator).json()

    lines = {line["extractedItemId"]: line for image in review["images"] for line in image["items"]}
    assert [
        (lines[str(i.id)]["extractedMenuCategory"], lines[str(i.id)]["extractedMenuSubtype"],
         lines[str(i.id)]["extractedGlass"])
        for i in items
    ] == [
        (None, None, None),
        ("whisky", None, None),
        (None, None, None),
        ("cocktail", None, "highball"),
        ("wine", None, None),
    ]


def test_a_line_published_without_the_fields_takes_what_the_ai_said(
    client, operator, imported, glenfiddich  # noqa: F811
):
    bar, menu_import, items = imported  # noqa: F811

    publish(client, operator, menu_import, decisions_for(items, glenfiddich))

    menu = client.get(f"/api/bars/{bar.id}/menu").json()["items"]
    assert [(i["displayName"], i["kind"], *menu_type(i)) for i in menu] == [
        ("글렌피딕 12년", "whisky", "whisky", None, None),
        ("글렌피딕 하이볼", "other", "cocktail", None, "highball"),
        ("하우스 와인", "other", "wine", None, None),
    ]


def test_the_reviewers_menu_type_wins_and_is_made_consistent(
    client, db_session, operator, imported, glenfiddich  # noqa: F811
):
    bar, menu_import, items = imported  # noqa: F811
    decisions = decisions_for(
        items,
        glenfiddich,
        # a spirit without a subtype is `other`; a glass is kept only for a cocktail
        **{"글렌피딕": {"menuCategory": "spirit", "glass": "rock"}, "하우스 ": {"menuCategory": "unknown"}},
    )

    publish(client, operator, menu_import, decisions)

    menu = client.get(f"/api/bars/{bar.id}/menu").json()["items"]
    assert [menu_type(i) for i in menu] == [
        ("whisky", None, None),
        ("spirit", "other", None),
        ("unknown", None, None),
    ]
    stored = db_session.scalars(select(BarMenuItem).where(BarMenuItem.bar_id == bar.id, BarMenuItem.product_id.is_(None)))
    assert sorted((i.menu_category, i.menu_subtype, i.glass) for i in stored if i.menu_category) == [
        ("spirit", "other", None)
    ]


def test_a_line_published_as_a_whisky_has_no_menu_type_of_its_own(
    client, operator, imported, glenfiddich  # noqa: F811
):
    bar, menu_import, items = imported  # noqa: F811
    decisions = decisions_for(items, glenfiddich)
    highball = next(d for d in decisions if d.get("kind") == "other")
    highball.update(kind="whisky", menuCategory="cocktail", glass="highball")

    publish(client, operator, menu_import, decisions)

    menu = client.get(f"/api/bars/{bar.id}/menu").json()["items"]
    assert [(i["kind"], *menu_type(i)) for i in menu][1] == ("whisky", "whisky", None, None)


def test_a_menu_type_the_reviewer_changed_makes_the_line_corrected(
    client, db_session, operator, imported, glenfiddich  # noqa: F811
):
    _, menu_import, items = imported
    decisions = decisions_for(
        items,
        glenfiddich,
        # the AI read a cocktail in a highball glass and a wine; only the first is changed
        **{"글렌피딕": {"menuCategory": "spirit", "menuSubtype": "gin"}, "하우스 ": {"menuCategory": "wine"}},
    )

    publish(client, operator, menu_import, decisions)

    db_session.expire_all()
    assert [(i.extracted_menu_category, i.review_status) for i in items if i.extracted_kind == MenuItemKind.OTHER] == [
        ("cocktail", ReviewStatus.CORRECTED),
        ("wine", ReviewStatus.CONFIRMED),
    ]


def test_a_line_published_without_the_fields_is_confirmed(client, db_session, operator, imported, glenfiddich):  # noqa: F811
    _, menu_import, items = imported

    publish(client, operator, menu_import, decisions_for(items, glenfiddich))

    db_session.expire_all()
    assert {i.review_status for i in items if i.extracted_kind == MenuItemKind.OTHER} == {ReviewStatus.CONFIRMED}


@pytest.mark.parametrize("fields, path", [
    ({"menuCategory": "whisky"}, "menuCategory"),  # a whisky is said with `kind`
    ({"menuCategory": "soju"}, "menuCategory"),
    ({"menuCategory": "spirit", "menuSubtype": "whisky"}, "menuSubtype"),
    ({"menuCategory": "cocktail", "glass": "mug"}, "glass"),
])
def test_a_menu_type_the_api_does_not_know_is_refused(client, operator, imported, glenfiddich, fields, path):  # noqa: F811
    _, menu_import, items = imported
    decisions = decisions_for(items, glenfiddich)
    next(d for d in decisions if d.get("kind") == "other").update(fields)
    review = client.get(f"/api/menu-imports/{menu_import.id}", headers=operator).json()
    body = {"reviewVersion": review["reviewVersion"], "itemDecisions": decisions, "changeDecisions": []}

    response = client.post(f"/api/menu-imports/{menu_import.id}/review-and-apply", json=body, headers=operator)

    assert response.status_code == 422, response.text
    assert any(e["path"].endswith(path) for e in response.json()["error"]["fieldErrors"])


# ---- the bar's menu and manual edits ----


def test_items_linked_to_a_product_are_whisky(client, bar):  # noqa: F811
    menu = client.get(f"/api/bars/{bar.id}/menu").json()["items"]

    assert [{key: i[key] for key in WHISKY} for i in menu] == [WHISKY, WHISKY]


def test_an_item_added_by_hand_carries_its_menu_type(client, bar, operator):  # noqa: F811
    gin = add(client, bar.id, unlinked("other", "헨드릭스", menuCategory="spirit", menuSubtype="gin"), operator)
    assert gin.status_code == 201, gin.text
    mule = add(client, bar.id, unlinked("other", "모스코 뮬", 5, menuCategory="cocktail", glass="mule",
                                       menuSubtype="gin"), operator)
    plain = add(client, bar.id, unlinked("other", "콜라", 6), operator)
    whisky = add(client, bar.id, unlinked("whisky", "글렌알라키 10 CS", 7, menuCategory="beer"), operator)

    assert whisky.status_code == 201, whisky.text
    assert [(i["displayName"], *menu_type(i)) for i in whisky.json()["items"][2:]] == [
        ("헨드릭스", "spirit", "gin", None),
        ("모스코 뮬", "cocktail", None, "mule"),  # a subtype is a spirit's
        ("콜라", "unknown", None, None),
        ("글렌알라키 10 CS", "whisky", None, None),  # the category of a whisky is its kind
    ]
    assert plain.status_code == 201


def test_an_edit_changes_the_menu_type_only_when_it_sends_a_category(client, bar, operator):  # noqa: F811
    added = add(client, bar.id, unlinked("other", "하우스 와인", menuCategory="wine"), operator).json()
    item = added["items"][-1]
    body = {"menuVersion": 5, "displayName": "하우스 와인", "options": [option(9000)]}

    kept = edit(client, bar.id, item["barMenuItemId"], body, operator)
    changed = edit(client, bar.id, item["barMenuItemId"],
                   {**body, "menuVersion": 6, "menuCategory": "cocktail", "glass": "wine"}, operator)
    cleared = edit(client, bar.id, item["barMenuItemId"], {**body, "menuVersion": 7, "menuCategory": "unknown"},
                   operator)

    assert kept.status_code == 200, kept.text
    assert menu_type(kept.json()["items"][-1]) == ("wine", None, None)
    assert menu_type(changed.json()["items"][-1]) == ("cocktail", None, "wine")
    assert menu_type(cleared.json()["items"][-1]) == ("unknown", None, None)


def test_an_edit_cannot_give_a_whisky_another_category(client, bar, operator, glenfiddich):  # noqa: F811
    item = client.get(f"/api/bars/{bar.id}/menu").json()["items"][0]
    body = {"menuVersion": 4, "displayName": item["displayName"], "options": [option()], "menuCategory": "beer"}

    response = edit(client, bar.id, item["barMenuItemId"], body, operator)

    assert response.status_code == 200, response.text
    assert menu_type(response.json()["items"][0]) == ("whisky", None, None)


def test_adding_with_a_category_the_api_does_not_know_is_refused(client, bar, operator):  # noqa: F811
    response = add(client, bar.id, unlinked("other", "맥주 1", menuCategory="whisky"), operator)

    assert ("menuCategory", "LITERAL_ERROR") in field_errors(response)


def test_an_unlinked_whisky_marked_as_other_is_unknown_until_someone_says(client, db_session, bar, operator):  # noqa: F811
    added = add(client, bar.id, unlinked("whisky", "정체 모를 술"), operator).json()
    checks = client.get("/api/menu-item-checks", headers=operator).json()["items"]

    response = resolve(client, checks[0]["checkId"], {"resolution": "mark_as_other"}, operator)

    assert response.status_code == 200, response.text
    assert added["items"][-1]["menuCategory"] == "whisky"
    assert menu_type(client.get(f"/api/bars/{bar.id}/menu").json()["items"][-1]) == ("unknown", None, None)


@pytest.mark.parametrize("change", [
    "menu_category = 'spirit', menu_subtype = NULL",  # a spirit always has a subtype
    "menu_category = 'beer', menu_subtype = 'gin'",  # and nothing else has one
    "menu_category = NULL, menu_subtype = 'gin'",
    "menu_category = 'food', glass = 'rock'",
    "kind = 'whisky'",  # only a non-whisky item has a category
])
def test_the_database_refuses_a_menu_type_that_does_not_agree(client, db_session, bar, operator, change):  # noqa: F811
    added = add(client, bar.id, unlinked("other", "헨드릭스", menuCategory="spirit", menuSubtype="gin"), operator)
    item_id = added.json()["items"][-1]["barMenuItemId"]

    with pytest.raises(IntegrityError, match="ck_bar_menu_items_"), db_session.begin_nested():
        db_session.execute(text(f"UPDATE bar_menu_items SET {change} WHERE id = :id"), {"id": item_id})
