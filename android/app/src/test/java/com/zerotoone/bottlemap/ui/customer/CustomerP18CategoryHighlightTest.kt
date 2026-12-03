package com.zerotoone.bottlemap.ui.customer

import org.junit.Assert.*
import org.junit.Test

/** Which tab a visit opens, and that only a real product-search hit counts as a highlight. */
class CustomerP18CategoryHighlightTest {
    private fun row(id: String, productId: String?, menuCategory: String, category: String = menuCategory) =
        BarMenuItemUiModel(menuBoardEntryId = id, productId = productId, menuDisplayName = id,
            options = emptyList(), category = category, menuCategory = menuCategory)

    private val rows = listOf(
        row("cocktail", null, "cocktail"),
        row("whisky", "whisky-a", "whisky"),
        row("gin", null, "spirit"),
    )

    @Test fun normalVisitOpensTheFirstTabThatHasAMenu() {
        assertEquals(P18MenuTab.WHISKY, p18InitialMenuTab(rows, null))
        assertEquals(P18MenuTab.OTHER_DRINKS, p18InitialMenuTab(rows.filter { it.menuCategory == "spirit" }, null))
        assertEquals(P18MenuTab.COCKTAIL, p18InitialMenuTab(rows.take(1), null))
        assertEquals(P18MenuTab.WHISKY, p18InitialMenuTab(emptyList(), null))
    }

    @Test fun productSearchOpensTheTabOfTheFoundProduct() {
        val linkedElsewhere = rows + row("brandy", "brandy-a", "spirit")
        assertEquals(P18MenuTab.OTHER_DRINKS, p18InitialMenuTab(linkedElsewhere, "brandy-a"))
        assertEquals(P18MenuTab.WHISKY, p18InitialMenuTab(linkedElsewhere, "whisky-a"))
    }

    @Test fun aSearchedProductThatIsNotOnTheMenuOpensTheNormalTab() {
        val cocktailsOnly = rows.take(1)
        assertEquals(P18MenuTab.COCKTAIL, p18InitialMenuTab(cocktailsOnly, "missing-id"))
        assertEquals(P18MenuTab.COCKTAIL, p18InitialMenuTab(cocktailsOnly, ""))
    }

    @Test fun normalBarVisitDoesNotSelectProductlessCategoryAsSearchHighlight() {
        assertNull(p18HighlightedCategory(rows, null))
        assertNull(p18HighlightedCategory(rows, "missing-id"))
        assertEquals("whisky", p18HighlightedCategory(rows, "whisky-a"))
        assertNull(p18HighlightedCategory(rows, ""))
    }
}
