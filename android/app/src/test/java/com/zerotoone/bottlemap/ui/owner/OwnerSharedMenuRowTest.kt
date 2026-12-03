package com.zerotoone.bottlemap.ui.owner

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.data.owner.MockDiscount
import com.zerotoone.bottlemap.data.owner.MockMenuOption
import com.zerotoone.bottlemap.ui.theme.BottleMapTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #247 follow-up: the full whisky name stays readable beside (or above) its prices at any font scale. */
// NATIVE graphics: real text measurement, so the price column has its real width.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h800dp-xhdpi")
class OwnerSharedMenuRowTest {
    @get:Rule val rule = createComposeRule()

    private val now = 1_800_000_000_000L
    private val product = MockCatalogProduct("product-scotch-blue-21", "brand-scotch-blue",
        "스카치블루 21", category = "whisky", ageYears = 21)
    private val item = MockBarMenuItem("row-1", "bar", product.productId, listOf(
        MockMenuOption("glass", label = null, pourMl = 30, priceKrw = 17_000,
            discount = MockDiscount(15_000, now - 1_000, now + 1_000)),
        MockMenuOption("bottle", label = "Bottle", pourMl = null, priceKrw = 160_000),
    ))

    /** Returns the rendered name width in dp. */
    private fun renderAt(fontScale: Float): Float {
        var densityValue = 1f
        rule.setContent {
            val base = LocalDensity.current
            densityValue = base.density
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                BottleMapTheme {
                    // Same horizontal space as the owner menu screen (20dp screen padding).
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                        OwnerMenuFlatRow(item = item, product = product, nowEpochMs = now,
                            showStatus = true)
                    }
                }
            }
        }
        rule.waitForIdle()
        val name = rule.onNodeWithTag("owner-menu-row-name", useUnmergedTree = true)
        name.assertIsDisplayed()
        // Prices are shown in full at every scale (never cut to nothing).
        rule.onNodeWithText("160,000원", substring = true, useUnmergedTree = true).assertIsDisplayed()
        return name.fetchSemanticsNode().size.width / densityValue
    }

    @Test fun nameKeepsItsWidthBesidePricesAtNormalFontScale() {
        val width = renderAt(1f)
        assertTrue("name width $width dp", width > 0f)
    }

    @Test fun nameStaysVisibleAtDoubleFontScale() {
        val width = renderAt(2f)
        assertTrue("name width $width dp", width >= ownerMenuNameMinWidth.value)
    }

    @Test fun pricesStackOnlyWhenTheNameWouldGetTooNarrow() {
        assertFalse(ownerMenuStackPrices(ownerMenuNameMinWidth))
        assertFalse(ownerMenuStackPrices(160.dp))
        assertTrue(ownerMenuStackPrices(ownerMenuNameMinWidth - 1.dp))
        assertTrue(ownerMenuStackPrices((-20).dp))
    }
}
