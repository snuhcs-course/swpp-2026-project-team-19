package com.zerotoone.bottlemap.ui.owner

import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import com.zerotoone.bottlemap.data.owner.InMemoryMockOwnerStateStore
import com.zerotoone.bottlemap.data.owner.LocalOwnerMockRepository
import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockBrand
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.data.owner.MockMenuOption
import com.zerotoone.bottlemap.data.owner.MockOwnerLoadState
import com.zerotoone.bottlemap.data.owner.OwnerMockFixtures
import com.zerotoone.bottlemap.ui.theme.BottleMapTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Stage 5 critique fixes on the owner menu list: one-tap sold-out with undo, row tap opens the
 * editor, the discount entry lives in the price option, and reset still asks first.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h800dp-xhdpi")
class OwnerMenuStage5Test {
    @get:Rule val rule = createComposeRule()

    private fun fixture(extraWhiskies: Int = 0, includeCocktail: Boolean = false): OwnerMockViewModel {
        val repo = LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar()))
        repo.saveBrand(MockBrand("brand-lagavulin", "라가불린"))
        repo.saveCatalogProduct(MockCatalogProduct("prod-10", "brand-lagavulin", "라가불린 10년"))
        repo.saveMenuItem(MockBarMenuItem("bar-10", "fixture-bar", "prod-10",
            listOf(MockMenuOption("opt30", pourMl = 30, priceKrw = 13000))))
        repeat(extraWhiskies) { index ->
            repo.saveCatalogProduct(MockCatalogProduct("prod-extra-$index", "brand-lagavulin", "위스키 $index"))
            repo.saveMenuItem(MockBarMenuItem("menu-$index", "fixture-bar", "prod-extra-$index",
                listOf(MockMenuOption("opt-$index", pourMl = 30, priceKrw = 13000))))
        }
        if (includeCocktail) {
            repo.saveCatalogProduct(MockCatalogProduct("prod-cocktail", "brand-lagavulin", "네그로니",
                category = "cocktail"))
            repo.saveMenuItem(MockBarMenuItem("menu-cocktail", "fixture-bar", "prod-cocktail",
                listOf(MockMenuOption("opt-cocktail", priceKrw = 13000))))
        }
        return OwnerMockViewModel(repo)
    }

    private fun show(vm: OwnerMockViewModel, onPhoto: () -> Unit = {}) = rule.setContent {
        BottleMapTheme {
            OwnerManualMenuScreen(vm.state.collectAsState().value, vm, {}, onPhoto, {})
        }
    }

    private fun soldOut(vm: OwnerMockViewModel) =
        (vm.state.value as MockOwnerLoadState.Ready).snapshot.menuItems.single().soldOut

    @Test fun saleSwitchMarksSoldOutInOneTapAndOffersUndo() {
        val vm = fixture()
        show(vm)
        rule.onNodeWithTag("manual-menu-row-stock").assertIsOn()
        rule.onNodeWithTag("manual-menu-row-stock").performClick()
        rule.waitForIdle()
        assertEquals(true, soldOut(vm))
        rule.onNodeWithText("품절로 표시했어요.").assertIsDisplayed()
        rule.onNodeWithTag("manual-menu-row-stock").assertIsOff()
        // No confirmation sheet any more.
        rule.onNodeWithTag("owner-menu-action-sheet").assertDoesNotExist()

        rule.onNodeWithText("되돌리기").performClick()
        rule.waitForIdle()
        assertEquals(false, soldOut(vm))
        rule.onNodeWithTag("manual-menu-row-stock").assertIsOn()
    }

    @Test fun stockDropdownFiltersTheListWithoutResizingSearch() {
        val vm = fixture()
        show(vm)
        val search = rule.onNodeWithTag("manual-menu-search")
        val initialBounds = search.fetchSemanticsNode().boundsInRoot
        rule.onNodeWithText("전체").assertIsDisplayed()
        rule.onNodeWithText("위스키 1").assertIsDisplayed()
        selectStock("sold-out")
        assertEquals(initialBounds, search.fetchSemanticsNode().boundsInRoot)
        rule.onNodeWithTag("manual-menu-row-bar-10").assertDoesNotExist()
        rule.onNodeWithText("품절인 메뉴가 없어요.").assertIsDisplayed()
        selectStock("all")
        rule.onNodeWithTag("manual-menu-row-stock").performClick()
        rule.waitForIdle()
        selectStock("sold-out")
        rule.onNodeWithText("위스키 1").assertIsDisplayed()
        rule.onNodeWithTag("manual-menu-row-bar-10").assertIsDisplayed()
        selectStock("on-sale")
        assertEquals(initialBounds, search.fetchSemanticsNode().boundsInRoot)
        rule.onNodeWithTag("manual-menu-row-bar-10").assertDoesNotExist()
    }

    private fun selectStock(tag: String) {
        rule.onNodeWithTag("manual-menu-stock-dropdown").performClick()
        rule.onNodeWithTag("manual-menu-filter-$tag").performClick()
    }

    @Test fun categoriesAndSearchStayFixedWhileOnlyMenuRowsScroll() {
        show(fixture(extraWhiskies = 14, includeCocktail = true))
        val search = rule.onNodeWithTag("manual-menu-search")
        val whisky = rule.onNodeWithTag("manual-menu-type-WHISKY")
        val searchBounds = search.fetchSemanticsNode().boundsInRoot
        val chipBounds = whisky.fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("manual-menu-list").performScrollToIndex(14)
        rule.onNodeWithTag("manual-menu-row-menu-13").assertIsDisplayed()
        assertEquals(searchBounds, search.fetchSemanticsNode().boundsInRoot)
        assertEquals(chipBounds, whisky.fetchSemanticsNode().boundsInRoot)
        rule.onNodeWithText("칵테일 1").performClick()
        rule.onNodeWithTag("manual-menu-row-menu-cocktail").assertIsDisplayed()
        rule.onNodeWithTag("manual-menu-row-bar-10").assertDoesNotExist()
    }

    @Test fun listShowsTheSectionGuidanceAndTheAddButton() {
        val vm = fixture()
        show(vm)
        rule.onNodeWithText("메뉴를 눌러 수정").assertIsDisplayed()
        rule.onNodeWithText("판매/품절").assertIsDisplayed()
        rule.onNodeWithText("13,000원", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("메뉴 추가").assertIsDisplayed()
        rule.onNodeWithText("+ 직접 추가").assertDoesNotExist()
    }

    @Test fun soldOutChipTurnsSaleBackOn() {
        val vm = fixture()
        show(vm)
        rule.onNodeWithTag("manual-menu-row-stock").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("manual-menu-row-stock").performClick()
        rule.waitForIdle()
        assertEquals(false, soldOut(vm))
        rule.onNodeWithText("다시 판매 중으로 바꿨어요.").assertIsDisplayed()
    }

    @Test fun rowTapOpensTheEditorWithItsDiscountEntry() {
        val vm = fixture()
        show(vm)
        // The leading edge (the name); the sale switch sits at the right edge.
        rule.onNodeWithTag("manual-menu-row-bar-10").performTouchInput { click(percentOffset(0.05f, 0.5f)) }
        rule.onNodeWithText("메뉴 수정").assertIsDisplayed()
        assertEquals(false, soldOut(vm))
        // The discount entry sits inside the price option, not beside the title.
        rule.onNodeWithTag("manual-menu-promo-0").performScrollTo().performClick()
        rule.onNodeWithTag("manual-menu-discount-price").assertExists()
    }

    @Test fun addFormSaysTheOptionLimitInWords() {
        val vm = fixture()
        show(vm)
        rule.onNodeWithTag("manual-menu-add").performClick()
        rule.onNodeWithTag("manual-menu-add-direct").performClick()
        rule.onNodeWithText("최대 3개 중 1개").assertIsDisplayed()
        rule.onNodeWithText("할인 설정").assertExists()
    }

    @Test fun photoIntakeStartsFromTheAddMenuInsteadOfAnIdleStatusCard() {
        var opened = false
        show(fixture(), onPhoto = { opened = true })
        rule.onNodeWithText("메뉴판 사진으로 추가하기").assertDoesNotExist()
        rule.onNodeWithTag("manual-menu-add").performClick()
        rule.onNodeWithTag("manual-menu-add-photo").performClick()
        rule.runOnIdle { assertEquals(true, opened) }
    }

    @Test fun fullResetStillAsksForConfirmation() {
        val vm = fixture()
        show(vm)
        rule.onNodeWithTag("manual-menu-list").performScrollToIndex(1)
        rule.onNodeWithTag("manual-menu-reset").performClick()
        rule.onNodeWithText("전체 메뉴를 초기화할까요?").assertIsDisplayed()
        assertEquals(1, (vm.state.value as MockOwnerLoadState.Ready).snapshot.menuItems.size)
    }
}
