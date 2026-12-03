package com.zerotoone.bottlemap.ui.common

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.ui.theme.BottleMapTheme
import com.zerotoone.bottlemap.ui.theme.LocalBottleMapColors
import com.zerotoone.bottlemap.ui.theme.ThemeMode
import com.zerotoone.bottlemap.ui.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeToggleButtonTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun resetSingleton() {
        ThemePreference::class.java.getDeclaredField("instance").apply {
            isAccessible = true
            set(null, null)
        }
    }

    @Test fun buttonSwitchesTheAppThemeAndStoresTheChoice() {
        val preference = ThemePreference.get(context)
        preference.setMode(ThemeMode.DARK)
        var shownDark: Boolean? = null
        rule.setContent {
            BottleMapTheme {
                shownDark = LocalBottleMapColors.current.isDark
                ThemeToggleButton()
            }
        }
        val button = rule.onNodeWithTag(THEME_TOGGLE_TAG)
        button.assertContentDescriptionEquals("라이트 테마로 바꾸기")
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        assertEquals(true, shownDark)

        button.performClick()
        rule.waitForIdle()
        assertEquals(ThemeMode.LIGHT, preference.mode.value)
        assertEquals(false, shownDark)
        button.assertContentDescriptionEquals("다크 테마로 바꾸기")

        button.performClick()
        rule.waitForIdle()
        assertEquals(ThemeMode.DARK, preference.mode.value)
        assertEquals(true, shownDark)
    }

    @Test fun nestedThemeInheritsTheOuterChoice() {
        ThemePreference.get(context).setMode(ThemeMode.DARK)
        var innerDark: Boolean? = null
        var innerBackground: androidx.compose.ui.graphics.Color? = null
        rule.setContent {
            BottleMapTheme(darkTheme = false) {
                // A screen that wraps itself in BottleMapTheme again (I2CustomerSearchTheme).
                BottleMapTheme {
                    innerDark = LocalBottleMapColors.current.isDark
                    innerBackground = MaterialTheme.colorScheme.background
                    Text("x", Modifier.testTag("inner"))
                }
            }
        }
        rule.waitForIdle()
        assertEquals(false, innerDark)
        assertEquals(com.zerotoone.bottlemap.ui.theme.BottleMapLightPalette.canvas, innerBackground)
    }
}
