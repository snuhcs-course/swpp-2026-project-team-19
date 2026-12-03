package com.zerotoone.bottlemap.ui.customer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.*
import org.junit.Test

/** The division of the bar detail menu by API spec 2.3 menu type (final design 시안 14). */
class CustomerP18MenuSectionsTest {
    private fun item(
        name: String, menuCategory: String, subtype: String? = null, brand: String? = null,
        options: List<BarMenuOptionUiModel> = emptyList(),
    ) = BarMenuItemUiModel(menuBoardEntryId = name, productId = null, menuDisplayName = name,
        options = options, brandName = brand, menuCategory = menuCategory, menuSubtype = subtype)

    private fun option(label: String?, pourMl: Int? = null, price: Int = 9000) =
        BarMenuOptionUiModel(text = "", pourMl = pourMl, label = label, priceKrw = price)

    @Test fun aServerWithoutTheFieldStillSeparatesWhiskyFromTheRest() {
        assertEquals("whisky", p18MenuCategory("whisky", null))
        assertEquals("unknown", p18MenuCategory("other", null))
        assertEquals("unknown", p18MenuCategory("other", " "))
        assertEquals("cocktail", p18MenuCategory("other", "Cocktail"))
        assertEquals("whisky", p18MenuCategory("whisky", "whisky"))
    }

    @Test fun everyCategoryHasATab() {
        val tabs = listOf("whisky", "spirit", "beer", "wine", "sake", "cocktail", "food", "unknown", "mead")
            .associateWith { p18MenuTab(item(it, it)) }
        assertEquals(P18MenuTab.WHISKY, tabs["whisky"])
        assertEquals(P18MenuTab.COCKTAIL, tabs["cocktail"])
        assertEquals(P18MenuTab.FOOD, tabs["food"])
        for (other in listOf("spirit", "beer", "wine", "sake", "unknown", "mead"))
            assertEquals(other, P18MenuTab.OTHER_DRINKS, tabs[other])
    }

    @Test fun countsListEveryTabAlsoAnEmptyOne() {
        val counts = p18TabCounts(listOf(item("a", "whisky"), item("b", "whisky"), item("c", "food")))
        assertEquals(listOf(2, 0, 0, 1), P18MenuTab.entries.map { counts[it] })
    }

    @Test fun otherDrinksStandOnOneShelfPerTypeInAFixedOrder() {
        val shelves = p18OtherShelves(listOf(
            item("콜라", "unknown"), item("카스", "beer"), item("플랜테이션", "spirit", "rum"),
            item("헨드릭스", "spirit", "gin"), item("정체 모를 술", "spirit", "other"),
            item("봄베이", "spirit", "gin"), item("하우스 와인", "wine"), item("닷사이", "sake"),
            item("새 종류", "mead"), item("서브타입 없음", "spirit"),
        ))
        assertEquals(listOf("진", "럼", "와인", "맥주", "사케·전통주", "종류 미확인"), shelves.map { it.title })
        assertEquals(listOf("헨드릭스", "봄베이"), shelves.first().items.map { it.menuDisplayName })
        assertEquals(listOf("콜라", "정체 모를 술", "새 종류", "서브타입 없음"),
            shelves.last().items.map { it.menuDisplayName })
        assertEquals(P18_SHELF_UNKNOWN, shelves.last().key)
    }

    @Test fun whiskyShelvesKeepABrandTogetherTwelveToAShelf() {
        val menu = (1..7).map { item("A$it", "whisky", brand = "A") } +
            item("무명", "whisky") +
            (1..6).map { item("B$it", "whisky", brand = "B") } + item("A8", "whisky", brand = "A")
        val shelves = p18WhiskyShelves(menu)
        assertEquals(listOf(12, 3), shelves.map { it.items.size })
        assertEquals((1..8).map { "A$it" } + (1..4).map { "B$it" }, shelves[0].items.map { it.menuDisplayName })
        assertEquals(listOf("B5", "B6", "무명"), shelves[1].items.map { it.menuDisplayName })
        assertTrue(shelves.all { it.title == null })
        assertTrue(p18WhiskyShelves(emptyList()).isEmpty())
    }

    @Test fun onlyTheBottleTabsHaveShelves() {
        assertEquals(listOf(true, true, false, false), P18MenuTab.entries.map(::p18TabHasShelves))
        assertTrue(p18Shelves(P18MenuTab.COCKTAIL, listOf(item("모히토", "cocktail"))).isEmpty())
        assertEquals(1, p18Shelves(P18MenuTab.OTHER_DRINKS, listOf(item("카스", "beer"))).size)
        assertEquals("선반 2 / 5", p18ShelfPosition(1, 5))
    }

    @Test fun theEightGlassesAreKnownAndAnythingElseIsTheDefault() {
        assertEquals(P18Glass.entries, listOf("rock", "highball", "martini", "coupe", "margarita", "mule",
            "wine", "tiki").map(::p18Glass))
        assertEquals(P18Glass.MULE, p18Glass(" Mule "))
        assertNull(p18Glass(null))
        assertNull(p18Glass("mug"))
    }

    @Test fun aMenuBoardEntryWithOnePlainPriceIsOneLine() {
        assertTrue(p18BoardSingleLine(item("구운 견과류", "food", options = listOf(option(null)))))
        assertTrue(p18BoardSingleLine(item("구운 견과류", "food", options = listOf(option(" ")))))
        assertFalse(p18BoardSingleLine(item("치즈", "food", options = listOf(option("1인"), option("2인")))))
        assertFalse(p18BoardSingleLine(item("치즈", "food", options = listOf(option("1인")))))
        assertFalse(p18BoardSingleLine(item("가격 없음", "food")))
        assertEquals("하프", p18BoardOptionLabel(option(" 하프 ")))
        assertEquals("30ml", p18BoardOptionLabel(option(null, pourMl = 30)))
        assertEquals("", p18BoardOptionLabel(option(null)))
    }

    @Test fun theMenuUpdateDateIsTheSeoulDate() {
        assertEquals("메뉴 갱신 2026.11.29", p18MenuUpdatedText("2026-11-28T15:30:00Z"))
        assertEquals("메뉴 갱신 2026.11.28", p18MenuUpdatedText("2026-11-28T09:00:00Z"))
        assertNull(p18MenuUpdatedText("yesterday"))
    }

    @Test fun aDiscountIsOnOnlyInsideItsPeriod() {
        val discount = com.zerotoone.bottlemap.network.BarMenuDiscountDto(7000, "2026-12-01T00:00:00Z", "2026-12-08T00:00:00Z")
        val discounted = option("잔").copy(discount = discount)
        fun at(time: String) = p18DiscountActive(discounted, java.time.Instant.parse(time))

        assertTrue(at("2026-12-01T00:00:00Z"))
        assertFalse(at("2026-11-30T23:59:59Z"))
        assertFalse(at("2026-12-08T00:00:00Z"))
        assertFalse(p18DiscountActive(option("잔"), java.time.Instant.parse("2026-12-03T00:00:00Z")))
        assertFalse(p18DiscountActive(discounted.copy(discount = discount.copy(startsAt = "soon")),
            java.time.Instant.parse("2026-12-03T00:00:00Z")))
    }

    @Test fun theShelvesOpenOnTheShelfOfTheFoundMenu() {
        val first = P18Shelf("a", null, listOf(item("A", "whisky").copy(productId = "p-a")))
        val second = P18Shelf("b", null, listOf(item("B", "whisky").copy(productId = "p-b"), item("C", "whisky")))
        assertEquals(1, p18FoundShelfIndex(listOf(first, second), "p-b"))
        assertEquals(0, p18FoundShelfIndex(listOf(first, second), null))
        assertEquals(0, p18FoundShelfIndex(listOf(first, second), "p-none"))
        assertTrue(p18IsFoundMenu(second.items[0], "p-b"))
        // A product-less row is never the found menu, even for a null search target.
        assertFalse(p18IsFoundMenu(second.items[1], null))
    }
}
