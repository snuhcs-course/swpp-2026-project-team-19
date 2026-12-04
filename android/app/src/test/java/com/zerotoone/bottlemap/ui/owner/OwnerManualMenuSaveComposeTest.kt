package com.zerotoone.bottlemap.ui.owner

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import com.zerotoone.bottlemap.data.OwnerApiFixture
import com.zerotoone.bottlemap.data.owner.LiveOwnerScreenRepository
import com.zerotoone.bottlemap.data.owner.MockOwnerLoadState
import com.zerotoone.bottlemap.network.OwnerCatalogBrandsDto
import com.zerotoone.bottlemap.network.OwnerCatalogProductDto
import com.zerotoone.bottlemap.network.OwnerCatalogProductsDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h1200dp-xhdpi")
class OwnerManualMenuSaveComposeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun acknowledgedAddKeepsSaveDisabledWithoutShowingDuplicateAction() {
        val api = OwnerApiFixture()
        val productId = "11111111-1111-4111-8111-111111111111"
        val published = api.menu.copy(items = listOf(api.menu.items.single().copy(productId = productId)))
        api.menu = published.copy(items = emptyList())
        api.handlers["searchOwnerCatalogProducts"] = {
            OwnerCatalogProductsDto(listOf(
                OwnerCatalogProductDto(productId, "Whisky", "brand", "Brand", "whisky"),
            ))
        }
        api.handlers["searchOwnerCatalogBrands"] = { OwnerCatalogBrandsDto() }
        val allowRefresh = CompletableDeferred<Unit>()
        val acknowledged = CompletableDeferred<Unit>()
        api.handlers["addOwnedMenuItem"] = {
            api.menu = published
            acknowledged.complete(Unit)
            published
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repository = LiveOwnerScreenRepository(
            RuntimeEnvironment.getApplication(), api.repository,
            accessToken = {
                if (acknowledged.isCompleted) allowRefresh.await()
                api.token
            },
            scope = scope,
        )
        val viewModel = OwnerMockViewModel(repository)

        try {
            compose.setContent {
                MaterialTheme {
                    OwnerManualMenuScreen(viewModel.state.collectAsState().value, viewModel, {}, {}, {})
                }
            }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("manual-menu-add").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("manual-menu-add").performClick()
            compose.onNodeWithTag("manual-menu-add-direct").performClick()
            compose.onNodeWithTag("manual-menu-name").performTextReplacement("Whisky")
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("맞아요").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("맞아요").performClick()
            compose.onNodeWithTag("manual-menu-ml-0").performScrollTo().performTextReplacement("30")
            val save = compose.onNodeWithTag("manual-menu-save").performScrollTo()
            save.performClick()
            val priceError = compose.onNodeWithText("가격을 숫자로 입력해 주세요.")
            priceError.assertExists()
            val priceField = compose.onNodeWithTag("manual-menu-price-0").performScrollTo()
            val setPrice = requireNotNull(priceField.fetchSemanticsNode().config[SemanticsActions.SetText].action)
            val submit = requireNotNull(save.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            compose.runOnIdle {
                assertTrue(setPrice(AnnotatedString("12000")))
                assertTrue(submit())
            }

            priceError.assertDoesNotExist()
            compose.waitUntil(10_000) {
                val state = repository.state.value as? MockOwnerLoadState.Ready
                state?.snapshot?.menuItems?.any { it.productId == productId } == true
            }
            save.assertTextEquals("저장 중…").assertIsNotEnabled()
            compose.onNodeWithText("기존 메뉴에서 용량·가격 수정").assertDoesNotExist()
            val request = api.callsTo("addOwnedMenuItem").single().args.last() as Map<*, *>
            val option = (request["options"] as List<*>).single() as Map<*, *>
            assertEquals(12000, option["priceKrw"])

            allowRefresh.complete(Unit)
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("저장 중…").fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithTag("manual-menu-row-row").assertExists()
        } finally {
            allowRefresh.complete(Unit)
            scope.cancel()
        }
    }
}
