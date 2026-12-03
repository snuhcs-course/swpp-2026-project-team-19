package com.zerotoone.bottlemap.ui.owner

import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

    private fun fixture(): OwnerMockViewModel {
        val repo = LocalOwnerMockRepository(
            InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar()))
        repo.saveBrand(MockBrand("brand-lagavulin", "라가불린"))
        repo.saveCatalogProduct(MockCatalogProduct("prod-10", "brand-lagavulin", "라가불린 10년"))
        repo.saveMenuItem(MockBarMenuItem("bar-10", "fixture-bar", "prod-10",
            listOf(MockMenuOption("opt30", pourMl = 30, priceKrw = 13000))))
        return OwnerMockViewModel(repo)
    }

    private fun show(vm: OwnerMockViewModel) = rule.setContent {
        BottleMapTheme {
            OwnerManualMenuScreen(vm.state.collectAsState().value, vm, {}, {}, {})
        }
    }

    private fun soldOut(vm: OwnerMockViewModel) =
        (vm.state.value as MockOwnerLoadState.Ready).snapshot.menuItems.single().soldOut

    @Test fun statusChipMarksSoldOutInOneTapAndOffersUndo() {
        val vm = fixture()
        show(vm)
        rule.onNodeWithText("판매 중").assertIsDisplayed()
        rule.onNodeWithTag("manual-menu-row-stock").performClick()
        rule.waitForIdle()
        assertEquals(true, soldOut(vm))
        rule.onNodeWithText("품절로 표시했어요.").assertIsDisplayed()
        rule.onNodeWithText("품절").assertIsDisplayed()
        // No confirmation sheet any more.
        rule.onNodeWithTag("owner-menu-action-sheet").assertDoesNotExist()

        rule.onNodeWithText("되돌리기").performClick()
        rule.waitForIdle()
        assertEquals(false, soldOut(vm))
        rule.onNodeWithText("판매 중").assertIsDisplayed()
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
        // The leading edge (bottle and name); the status chip in the middle is the sold-out switch.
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
        rule.onNodeWithText("최대 3개 중 1개").assertIsDisplayed()
        rule.onNodeWithText("할인 설정").assertExists()
    }

    @Test fun fullResetStillAsksForConfirmation() {
        val vm = fixture()
        show(vm)
        rule.onNodeWithTag("manual-menu-reset").performScrollTo().performClick()
        rule.onNodeWithText("전체 메뉴를 초기화할까요?").assertIsDisplayed()
        assertEquals(1, (vm.state.value as MockOwnerLoadState.Ready).snapshot.menuItems.size)
    }
}
