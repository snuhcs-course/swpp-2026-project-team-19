package com.zerotoone.bottlemap.ui.owner

import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.data.owner.MockDiscount
import com.zerotoone.bottlemap.data.owner.MockMenuOption
import com.zerotoone.bottlemap.ui.customer.P18MenuTab
import org.junit.Assert.assertEquals
import org.junit.Test

class OwnerMenuSwitchListTest {
    private fun item(id: String, soldOut: Boolean, vararg options: MockMenuOption) =
        MockBarMenuItem(id, "bar", "prod-$id", options.toList(), soldOut = soldOut)

    @Test fun stockDropdownFiltersEachSaleState() {
        val items = listOf(item("a", false), item("b", true), item("c", false))
        assertEquals(3, items.count(OwnerMenuStockFilter.ALL::accepts))
        assertEquals(2, items.count(OwnerMenuStockFilter.ON_SALE::accepts))
        assertEquals(1, items.count(OwnerMenuStockFilter.SOLD_OUT::accepts))
    }

    @Test fun anUnknownSavedFilterFallsBackToAll() {
        assertEquals(OwnerMenuStockFilter.SOLD_OUT, OwnerMenuStockFilter.fromTag("sold-out"))
        assertEquals(OwnerMenuStockFilter.ALL, OwnerMenuStockFilter.fromTag("whatever"))
    }

    @Test fun publishedMenuCategoryTakesPrecedenceOverTheCatalogFallback() {
        val row = item("a", false)
        val product = MockCatalogProduct("prod-a", "brand", "상품", category = "otherAlcohol")
        assertEquals(P18MenuTab.COCKTAIL, ownerMenuTab(row.copy(menuCategory = "cocktail"), product))
        assertEquals(P18MenuTab.FOOD, ownerMenuTab(row.copy(menuCategory = "food"), product))
        assertEquals(P18MenuTab.OTHER_DRINKS, ownerMenuTab(row.copy(menuCategory = "unknown"), product))
        assertEquals(P18MenuTab.OTHER_DRINKS, ownerMenuTab(row, product))
    }

    @Test fun aMiddleOptionAloneShowsItsActiveDiscountAndSalePrice() {
        val row = item("a", false,
            MockMenuOption("o1", pourMl = 15, priceKrw = 9000),
            MockMenuOption("o2", pourMl = 30, priceKrw = 13000,
                discount = MockDiscount(11000, 0L, 10_000L)),
            MockMenuOption("o3", label = "Bottle", priceKrw = 230000))
        assertEquals(listOf(
            OwnerMenuPriceOption("15ml", "9,000원", false),
            OwnerMenuPriceOption("30ml", "11,000원", true),
            OwnerMenuPriceOption("Bottle", "230,000원", false),
        ), ownerMenuPriceOptions(row, 5_000L))
        assertEquals(OwnerMenuPriceOption("30ml", "13,000원", false), ownerMenuPriceOptions(row, 10_000L)[1])
        assertEquals(emptyList<OwnerMenuPriceOption>(), ownerMenuPriceOptions(item("b", false), 0L))
    }
}
