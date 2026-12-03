package com.zerotoone.bottlemap.ui.customer

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Shared public/owner-preview detail copy behavior. A missing map coordinate
 * intentionally renders the offline fallback rather than starting Kakao GL.
 */
@RunWith(AndroidJUnit4::class)
class BarCopyFeedbackComposeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun bar(
        phone: String? = "02-1234-5678",
        phoneSource: BarPhoneSource? = null,
    ) = BarDetailUiModel(
        barId = "test-bar",
        name = "테스트 매장",
        address = "서울특별시 관악구 테스트길 1",
        phone = phone,
        phoneSource = phoneSource,
        latitude = null,
        longitude = null,
        publishedAtText = null,
        items = emptyList(),
    )

    @Suppress("DEPRECATION")
    @Test fun addressAndPhoneCopyUseOnlySystemClipboard() {
        val copied = mutableListOf<String>()
        val clipboard = object : ClipboardManager {
            override fun setText(annotatedString: AnnotatedString) {
                copied.add(annotatedString.text)
            }

            override fun getText(): AnnotatedString? = copied.lastOrNull()?.let(::AnnotatedString)
        }
        compose.setContent {
            CompositionLocalProvider(LocalClipboardManager provides clipboard) {
                MaterialTheme {
                    CustomerP18BarDetail(
                        bar = bar(),
                        empty = null,
                        onBack = {},
                        highlightProductId = null,
                        // No dialer: "전화" opens the number panel with its copy button.
                        dial = { false },
                    )
                }
            }
        }
        // Address and phone are on the 매장 정보 tab since the menu and info tabs (시안 14).
        compose.onNodeWithTag("customer-detail-tab-info").performClick()
        compose.onNodeWithText("지도").performScrollTo().performClick()
        compose.onNodeWithText("복사").performScrollTo().performClick()
        compose.onNodeWithTag("ux-toast").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf("서울특별시 관악구 테스트길 1"), copied)
        }
        compose.onNodeWithText("전화").performScrollTo().performClick()
        compose.onNodeWithText("복사").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf("서울특별시 관악구 테스트길 1", "02-1234-5678"), copied)
        }
        compose.onNodeWithTag("ux-toast").assertDoesNotExist()
    }

    @Test fun missingPhoneHasNoCallButton() {
        compose.setContent {
            MaterialTheme {
                CustomerP18BarDetail(
                    bar = bar(phone = null),
                    empty = null,
                    onBack = {},
                    highlightProductId = null,
                    // No dialer: "전화" opens the number panel with its copy button.
                    dial = { false },
                )
            }
        }
        // Address and phone are on the 매장 정보 tab since the menu and info tabs (시안 14).
        compose.onNodeWithTag("customer-detail-tab-info").performClick()
        compose.onNodeWithText("전화").performScrollTo().performClick()
        compose.onNodeWithText("복사").assertIsNotEnabled()
        compose.onNodeWithTag("ux-toast").assertDoesNotExist()
    }

    @Test fun updatedPhoneReplacesItsLabelAndClearingItDisablesCopy() {
        val detail = mutableStateOf(bar("010-0000-1234", BarPhoneSource.OWNER_CONTACT))
        compose.setContent {
            MaterialTheme {
                CustomerP18BarDetail(
                    bar = detail.value, empty = null, onBack = {}, highlightProductId = null,
                    dial = { false },
                )
            }
        }
        // Address and phone are on the 매장 정보 tab since the menu and info tabs (시안 14).
        compose.onNodeWithTag("customer-detail-tab-info").performClick()
        compose.onNodeWithText("전화").performScrollTo().performClick()
        compose.onNodeWithText("사장님 연락처").assertExists()
        compose.onNodeWithText("010-0000-1234").assertExists()

        compose.runOnIdle { detail.value = bar(phone = null) }
        compose.onNodeWithText("사장님 연락처").assertDoesNotExist()
        compose.onNodeWithText("010-0000-1234").assertDoesNotExist()
        compose.onNodeWithText("복사").assertIsNotEnabled()

        compose.runOnIdle { detail.value = bar(phoneSource = BarPhoneSource.BAR) }
        compose.onNodeWithText("매장 전화번호").assertExists()
        compose.onNodeWithText("02-1234-5678").assertExists()

        compose.runOnIdle { detail.value = bar() }
        compose.onNodeWithText("연락처").assertExists()
        compose.onNodeWithText("매장 전화번호").assertDoesNotExist()
    }
}
