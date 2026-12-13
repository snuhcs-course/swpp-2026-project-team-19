package com.zerotoone.bottlemap.ui.owner

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.zerotoone.bottlemap.data.owner.InMemoryMockOwnerStateStore
import com.zerotoone.bottlemap.data.owner.LocalOwnerMockRepository
import com.zerotoone.bottlemap.data.owner.OwnerMockFixtures
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Spec 3.14.2: a new glass option starts with the bar's default glass size. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h1200dp-xhdpi")
class OwnerManualMenuDefaultPourTest {
    @get:Rule val compose = createComposeRule()

    private fun openNewMenu(defaultPourMl: Int?) {
        val fixture = OwnerMockFixtures.registeredBar()
        val snapshot = fixture.copy(bars = fixture.bars.map { it.copy(defaultPourMl = defaultPourMl) })
        val vm = OwnerMockViewModel(LocalOwnerMockRepository(InMemoryMockOwnerStateStore(snapshot)))
        compose.setContent { MaterialTheme {
            OwnerManualMenuScreen(vm.state.collectAsState().value, vm, {}, {}, {})
        } }
        compose.onNodeWithTag("manual-menu-add").performClick()
        compose.onNodeWithTag("manual-menu-add-direct").performClick()
    }

    @Test fun aNewGlassOptionStartsWithTheBarsDefaultGlassSize() {
        openNewMenu(defaultPourMl = 45)
        compose.onNodeWithTag("manual-menu-ml-0").performScrollTo().assertTextContains("45")
        compose.onNodeWithTag("manual-menu-ml-default-0").assertExists()

        compose.onNodeWithTag("manual-menu-option-add").performScrollTo().performClick()
        compose.onNodeWithTag("manual-menu-ml-1").performScrollTo().assertTextContains("45")
    }

    @Test fun aBarWithoutADefaultStartsAt30mlAndTheHintGoesOnceChanged() {
        openNewMenu(defaultPourMl = null)
        compose.onNodeWithTag("manual-menu-ml-0").performScrollTo().assertTextContains("30")
        compose.onNodeWithTag("manual-menu-ml-0").performTextReplacement("50")
        compose.onNodeWithTag("manual-menu-ml-default-0").assertDoesNotExist()
    }

    @Test fun aBottleOptionShowsNoGlassSize() {
        openNewMenu(defaultPourMl = 45)
        compose.onNodeWithText("Bottle 판매").performScrollTo().performClick()
        compose.onNodeWithTag("manual-menu-ml-0").assertDoesNotExist()
        compose.onNodeWithTag("manual-menu-ml-default-0").assertDoesNotExist()
    }
}
