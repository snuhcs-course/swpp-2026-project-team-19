package com.zerotoone.bottlemap.ui.common

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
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
import org.robolectric.annotation.GraphicsMode

/** Stage 4: the theme reveal at the app root (same tree shape as MainActivity). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ThemeRevealHostTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var preference: ThemePreference
    private var underneathClicks = 0
    private var shownDark: Boolean? = null
    private var barsDark: Boolean? = null

    @Before fun setUp() {
        ThemePreference::class.java.getDeclaredField("instance").apply {
            isAccessible = true
            set(null, null)
        }
        preference = ThemePreference.get(context)
        preference.setMode(ThemeMode.DARK)
    }

    private fun setRevealContent(draw: Boolean = true) {
        rule.setContent {
            BottleMapTheme {
                ThemeRevealHost {
                    shownDark = LocalBottleMapColors.current.isDark
                    barsDark = LocalThemeReveal.current?.barsDark(shownDark!!)
                    Box(Modifier.fillMaxSize().testTag("underneath").clickable { underneathClicks++ }) {
                        ThemeToggleButton(Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        }
        rule.waitForIdle()
        if (draw) drawFrame()
    }

    /** Robolectric does not draw frames by itself; a device draws before any tap is possible. */
    private fun drawFrame() {
        rule.onRoot().captureToImage()
    }

    private fun advance(ms: Long) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun overlayShown(): Boolean =
        rule.onAllNodesWithTag(THEME_REVEAL_OVERLAY_TAG).fetchSemanticsNodes().isNotEmpty()

    @Test fun pressRevealsTheNewThemeAndBlocksTouchesUntilItEnds() {
        setRevealContent()
        rule.mainClock.autoAdvance = false
        assertEquals(true, shownDark)

        rule.onNodeWithTag(THEME_TOGGLE_TAG).performClick()
        advance(48)
        // The theme and the stored choice switch at the start; the old frame covers the window.
        assertEquals(ThemeMode.LIGHT, preference.mode.value)
        assertEquals(false, shownDark)
        assertEquals(true, overlayShown())
        // The bars keep the old (dark) look while the saved frame still shows at the edges.
        assertEquals(true, barsDark)

        // A tap on the screen underneath does not reach it.
        rule.onNodeWithTag("underneath").performClick()
        advance(16)
        assertEquals(0, underneathClicks)

        // A second press mid-reveal (touch, then accessibility click past the overlay) is ignored.
        advance(ThemeRevealMotion.DURATION_MS / 2L)
        rule.onNodeWithTag(THEME_TOGGLE_TAG).performClick()
        rule.onNodeWithTag(THEME_TOGGLE_TAG).performSemanticsAction(SemanticsActions.OnClick)
        advance(16)
        assertEquals(ThemeMode.LIGHT, preference.mode.value)
        assertEquals(false, shownDark)
        assertEquals(true, overlayShown())

        advance(ThemeRevealMotion.DURATION_MS.toLong())
        assertEquals(false, overlayShown())
        assertEquals(ThemeMode.LIGHT, preference.mode.value)
        assertEquals(false, shownDark)
        assertEquals(false, barsDark)
        assertEquals(0, underneathClicks)

        // After the reveal, touches reach the screen again and the button works again.
        rule.onNodeWithTag("underneath").performClick()
        advance(16)
        assertEquals(1, underneathClicks)
        rule.onNodeWithTag(THEME_TOGGLE_TAG).performClick()
        advance(ThemeRevealMotion.DURATION_MS + 100L)
        assertEquals(ThemeMode.DARK, preference.mode.value)
        assertEquals(true, shownDark)
        assertEquals(false, overlayShown())
    }

    @Test fun reducedMotionSwitchesInstantly() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            setRevealContent()
            rule.mainClock.autoAdvance = false
            rule.onNodeWithTag(THEME_TOGGLE_TAG).performClick()
            advance(16)
            assertEquals(ThemeMode.LIGHT, preference.mode.value)
            assertEquals(false, shownDark)
            assertEquals(false, barsDark)
            assertEquals(false, overlayShown())
            rule.onNodeWithTag("underneath").performClick()
            advance(16)
            assertEquals(1, underneathClicks)
        } finally {
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    @Test fun withNoFrameToSaveTheSwitchIsInstant() {
        setRevealContent(draw = false)
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag(THEME_TOGGLE_TAG).performClick()
        advance(16)
        assertEquals(ThemeMode.LIGHT, preference.mode.value)
        assertEquals(false, shownDark)
        assertEquals(false, barsDark)
        assertEquals(false, overlayShown())
    }

    @Test fun withoutAHostTheButtonSwitchesInstantly() {
        rule.setContent { BottleMapTheme { shownDark = LocalBottleMapColors.current.isDark; ThemeToggleButton() } }
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag(THEME_TOGGLE_TAG).performClick()
        advance(16)
        assertEquals(ThemeMode.LIGHT, preference.mode.value)
        assertEquals(false, shownDark)
        assertEquals(false, overlayShown())
    }
}
