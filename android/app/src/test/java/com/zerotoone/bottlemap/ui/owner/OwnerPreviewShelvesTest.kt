package com.zerotoone.bottlemap.ui.owner

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerotoone.bottlemap.data.owner.MockBar
import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockBrand
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.data.owner.MockMenuOption
import com.zerotoone.bottlemap.data.owner.MockPreview
import com.zerotoone.bottlemap.data.owner.ownerMenuRows
import com.zerotoone.bottlemap.network.BarMenuItemDto
import com.zerotoone.bottlemap.network.BarMenuOptionDto
import com.zerotoone.bottlemap.network.BarMenuResponseDto
import com.zerotoone.bottlemap.ui.customer.P18MenuTab
import com.zerotoone.bottlemap.ui.customer.p18OtherShelfKey
import com.zerotoone.bottlemap.ui.customer.p18MenuTab
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The owner's customer preview shows the customer screen's shelves and brand bottles. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h2600dp-xhdpi")
class OwnerPreviewShelvesTest {
    @get:Rule val rule = createComposeRule()

    // Ardbeg's catalog brand ID, which has its own bottle (BrandBottles.kt).
    private val ardbeg = MockBrand("3a5e3ef8-5e08-5bbe-b240-5d9497acef86", "Ardbeg")
    private val bar = MockBar("bar-1", "미리보기 바", "서울특별시 관악구 관악로 1")
    private val preview = MockPreview(
        bar = bar,
        visibleMenu = listOf(
            MockBarMenuItem("row-1", "bar-1", "ardbeg-10",
                listOf(MockMenuOption("o1", label = "글라스", pourMl = 30, priceKrw = 18000))),
            MockBarMenuItem("row-2", "bar-1", "ipa",
                listOf(MockMenuOption("o2", priceKrw = 9000)), menuCategory = "beer"),
        ),
        products = listOf(
            MockCatalogProduct("ardbeg-10", ardbeg.brandId, "아드벡 10년"),
            MockCatalogProduct("ipa", "beer-brand", "수제 IPA", category = "otherAlcohol"),
        ),
        generatedAtEpochMs = 0L,
    )

    @Test fun previewRowsCarryTheBrandAndTypeTheCustomerShelvesUse() {
        val items = ownerPreviewMenuItems(preview, listOf(ardbeg))
        val whisky = items.single { it.productId == "ardbeg-10" }
        assertEquals(ardbeg.brandId, whisky.brandId)
        assertEquals("Ardbeg", whisky.brandName)
        assertEquals(P18MenuTab.WHISKY, p18MenuTab(whisky))
        assertEquals(30, whisky.options.single().pourMl)
        assertEquals(P18MenuTab.OTHER_DRINKS, p18MenuTab(items.single { it.productId == "ipa" }))
    }

    @Test fun theShelfToggleShowsTheCustomerBackBar() {
        rule.setContent {
            MaterialTheme { OwnerPreviewV4Menu(bar, preview, listOf(ardbeg), nowEpochMs = 0L) }
        }
        rule.onNodeWithTag("owner-preview-shelves").assertDoesNotExist()

        rule.onNodeWithContentDescription("선반으로 보기").performClick()
        rule.onNodeWithTag("owner-preview-shelves").assertExists()
        rule.onNodeWithTag("customer-back-bar").assertExists()
        rule.onNodeWithContentDescription("아드벡 10년", substring = true).assertExists()

        rule.onNodeWithContentDescription("목록으로 보기").performClick()
        rule.onNodeWithText("아드벡 10년").assertExists()
    }

    @Test fun anUnlinkedPublishedGinStandsOnTheGinShelf() {
        val menu = BarMenuResponseDto("bar-1", bar.name, bar.address, 37.5, 127.0, null, "board-1",
            null, listOf(BarMenuItemDto("entry-1", "row-gin", null, "헨드릭스", 0,
                listOf(BarMenuOptionDto("o1", null, 30, 15000, 0)),
                kind = "otherAlcohol", menuCategory = "spirit", menuSubtype = "gin")))
        val row = ownerMenuRows("bar-1", menu).single()
        assertEquals("gin", row.menuSubtype)
        // A live unlinked row's product says only otherAlcohol (LiveOwnerScreenRepository).
        val gin = ownerPreviewMenuItems(MockPreview(bar = bar, visibleMenu = listOf(row),
            products = listOf(MockCatalogProduct(row.productId, "", "헨드릭스",
                category = "otherAlcohol")), generatedAtEpochMs = 0L), emptyList()).single()
        assertEquals("gin", gin.menuSubtype)
        assertEquals("gin", p18OtherShelfKey(gin))
    }
}
