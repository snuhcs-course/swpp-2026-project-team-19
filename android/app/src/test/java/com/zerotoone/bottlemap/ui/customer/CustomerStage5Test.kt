package com.zerotoone.bottlemap.ui.customer

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.zerotoone.bottlemap.ui.theme.BottleMapTheme
import com.zerotoone.bottlemap.ux.BaselineDiscoverySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Stage 5 critique fixes on the bar detail (call, tags, hours) and the home search error. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h800dp-xhdpi")
class CustomerStage5Test {
    @get:Rule val rule = createComposeRule()

    private fun bar(phone: String? = "02-1234-5678") = BarDetailUiModel(
        barId = "stage5-bar",
        name = "테스트 매장",
        address = "서울특별시 관악구 테스트길 1",
        phone = phone,
        latitude = null,
        longitude = null,
        publishedAtText = null,
        items = emptyList(),
        tags = listOf("싱글몰트", "조용한"),
    )

    @Test fun callButtonDialsTheNumber() {
        var dialed: String? = null
        rule.setContent {
            BottleMapTheme {
                CustomerP18BarDetail(bar(), null, {}, null, dial = { dialed = it; true })
            }
        }
        // The call button is on the 매장 정보 tab (시안 14).
        rule.onNodeWithTag("customer-detail-tab-info").performClick()
        rule.onNodeWithText("전화").performScrollTo().performClick()
        assertEquals("02-1234-5678", dialed)
        rule.onNodeWithText("복사").assertDoesNotExist()
    }

    @Test fun withoutADialerTheNumberPanelOpens() {
        rule.setContent {
            BottleMapTheme {
                CustomerP18BarDetail(bar(), null, {}, null, dial = { false })
            }
        }
        // The call button is on the 매장 정보 tab (시안 14).
        rule.onNodeWithTag("customer-detail-tab-info").performClick()
        rule.onNodeWithText("전화").performScrollTo().performClick()
        rule.onNodeWithText("02-1234-5678").assertIsDisplayed()
    }

    @Test fun noNumberNeverDialsAndShowsTheEmptyPanel() {
        var dialed: String? = null
        rule.setContent {
            BottleMapTheme {
                CustomerP18BarDetail(bar(phone = " "), null, {}, null, dial = { dialed = it; true })
            }
        }
        // The call button is on the 매장 정보 tab (시안 14).
        rule.onNodeWithTag("customer-detail-tab-info").performClick()
        rule.onNodeWithText("전화").performScrollTo().performClick()
        assertNull(dialed)
        rule.onNodeWithText("복사").assertIsNotEnabled()
    }

    @Test fun homeSearchErrorStaysUnderTheFieldUntilTheQueryChanges() {
        val popular = P18PopularViewModel(BaselineDiscoverySource())
        var searched = false
        rule.setContent {
            BottleMapTheme {
                CustomerP18Home(onSearch = { _, _ -> searched = true }, onPopular = {},
                    onAccount = null, onMap = {}, popularViewModel = popular)
            }
        }
        rule.onNodeWithTag("customer-search-field").performTextInput("!!!")
        rule.onNodeWithTag("customer-search-field").performImeAction()
        rule.onNodeWithTag("customer-home-search-error").assertIsDisplayed()
        rule.onNodeWithText("검색할 수 있는 문자가 없습니다. 제품명을 입력해 주세요.").assertIsDisplayed()
        // It does not time out like the old toast did.
        rule.mainClock.advanceTimeBy(5_000)
        rule.onNodeWithTag("customer-home-search-error").assertIsDisplayed()
        rule.onNodeWithTag("customer-search-field").performTextInput("글")
        rule.onNodeWithTag("customer-home-search-error").assertDoesNotExist()
        assertEquals(false, searched)
    }
}
