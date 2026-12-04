package com.zerotoone.bottlemap.ui.owner

import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockDiscount
import com.zerotoone.bottlemap.data.owner.MockMenuOption
import org.junit.Assert.assertEquals
import org.junit.Test

class OwnerMenuSwitchListTest {
    private fun item(id: String, soldOut: Boolean, vararg options: MockMenuOption) =
        MockBarMenuItem(id, "bar", "prod-$id", options.toList(), soldOut = soldOut)

    @Test fun chipsCountEverySaleState() {
        val items = listOf(item("a", false), item("b", true), item("c", false))
        val counts = ownerMenuStockCounts(items)
        assertEquals(3, counts[OwnerMenuStockFilter.ALL])
        assertEquals(2, counts[OwnerMenuStockFilter.ON_SALE])
        assertEquals(1, counts[OwnerMenuStockFilter.SOLD_OUT])
    }

    @Test fun anUnknownSavedFilterFallsBackToAll() {
        assertEquals(OwnerMenuStockFilter.SOLD_OUT, OwnerMenuStockFilter.fromTag("sold-out"))
        assertEquals(OwnerMenuStockFilter.ALL, OwnerMenuStockFilter.fromTag("whatever"))
    }

    @Test fun thePriceLineJoinsEveryOptionAndUsesTheSalePrice() {
        val row = item("a", false,
            MockMenuOption("o1", pourMl = 30, priceKrw = 13000),
            MockMenuOption("o2", label = "Bottle", priceKrw = 230000,
                discount = MockDiscount(200000, 0L, 10_000L)))
        assertEquals("30ml 13,000원 · Bottle 200,000원", ownerMenuSwitchPriceLine(row, 5_000L))
        assertEquals("30ml 13,000원 · Bottle 230,000원", ownerMenuSwitchPriceLine(row, 20_000L))
        assertEquals("가격 없음", ownerMenuSwitchPriceLine(item("b", false), 0L))
    }
}
