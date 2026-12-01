package com.zerotoone.bottlemap.ui.owner

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerotoone.bottlemap.data.owner.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h2600dp-xhdpi")
class DrinkCategoryMenuComposeTest {
    @get:Rule val compose = createComposeRule()

    private fun fixture(): LocalOwnerMockRepository {
        val repo = LocalOwnerMockRepository(InMemoryMockOwnerStateStore(OwnerMockFixtures.registeredBar()))
        repo.saveBrand(MockBrand("drinks", "기타 브랜드"))
        for ((i, kind) in listOf("맥주", "와인", "사케", "우리 술").withIndex()) {
            repo.saveCatalogProduct(MockCatalogProduct("drink-$i", "drinks", "메뉴-$i",
                category = "otherAlcohol", otherAlcoholKind = kind, catalogMatched = false))
            repo.saveMenuItem(MockBarMenuItem("row-$i", "fixture-bar", "drink-$i",
                listOf(MockMenuOption("option-$i", priceKrw = 12000))))
        }
        return repo
    }

    @Test fun ownerMenuShowsSeparateSubtypeHeadersWithIconsAndKeepsAccordionWorking() {
        val repo = fixture()
        val vm = OwnerMockViewModel(repo)
        compose.setContent { MaterialTheme {
            OwnerManualMenuScreen(vm.state.collectAsState().value, vm, {}, {}, {})
        } }
        for (id in listOf("BEER", "WINE", "SAKE", "OTHER")) {
            compose.onNodeWithTag("drink-category-icon-$id", useUnmergedTree = true).assertExists()
        }
        compose.onNodeWithText("기타 주류", substring = false).assertDoesNotExist()
        compose.onNodeWithText("맥주", substring = false).performClick()
        compose.onNodeWithText("메뉴-0", substring = false).assertExists()
        compose.onNodeWithText("맥주", substring = false).performClick()
        compose.onNodeWithText("메뉴-0", substring = false).assertDoesNotExist()
    }

    @Test fun ownerPreviewUsesTheSameSubtypeIconsIncludingCustomFallback() {
        val repo = fixture()
        val snapshot = (repo.state.value as MockOwnerLoadState.Ready).snapshot
        compose.setContent { MaterialTheme { Column {
            OwnerPreviewV4Menu(snapshot.bars.single(), repo.preview("fixture-bar", 0L),
                snapshot.brands, nowEpochMs = 0L)
        } } }
        for (id in listOf("BEER", "WINE", "SAKE", "OTHER")) {
            compose.onNodeWithTag("drink-category-icon-$id", useUnmergedTree = true).assertExists()
        }
        compose.onNodeWithText("와인", substring = false).assertExists()
        compose.onNodeWithText("기타 주류", substring = false).assertDoesNotExist()
    }
}
