package com.zerotoone.bottlemap

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.zerotoone.bottlemap.ui.common.dismissKeyboardOnOutsideTap
import com.zerotoone.bottlemap.navigation.BottleMapNavHost
import com.zerotoone.bottlemap.BuildConfig
import com.zerotoone.bottlemap.ui.theme.BottleMapTheme
import com.zerotoone.bottlemap.ui.common.LocalThemeReveal
import com.zerotoone.bottlemap.ui.common.ThemeRevealHost
import com.zerotoone.bottlemap.ui.theme.BottleMapDarkColors
import com.zerotoone.bottlemap.ui.theme.BottleMapLightColors
import com.zerotoone.bottlemap.ui.theme.LocalBottleMapColors
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.SystemClock
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.zerotoone.bottlemap.telemetry.AppDiscoveryJourney

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            BottleMapTheme {
                // Theme switches spread as a circle from the theme button over the whole window.
                ThemeRevealHost {
                SystemBarAppearance(window)
                // All customer and owner interactions are quiet: no flash, highlight or ripple.
                CompositionLocalProvider(
                    LocalIndication provides QuietIndication,
                    LocalOverscrollFactory provides null,
                    LocalRippleConfiguration provides null,
                ) {
                Surface(
                    modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding()
                        .dismissKeyboardOnOutsideTap(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    // QA-only first-launch reset; no preview/mock OCR route.
                    BottleMapNavHost(
                        resetWelcome = BuildConfig.DEBUG &&
                            intent?.getBooleanExtra("bm_ux_reset_welcome", false) == true,
                    )
                }
                }
                }
            }
        }
    }

    // The app has one Activity, so its start and stop mark the app's foreground and background
    // for the search episode's 30-minute limit (beta plan 4.2).
    override fun onStart() {
        super.onStart()
        AppDiscoveryJourney.current.foregrounded(SystemClock.elapsedRealtime())
    }

    override fun onStop() {
        AppDiscoveryJourney.current.backgrounded(SystemClock.elapsedRealtime())
        super.onStop()
    }
}

/**
 * Keeps the system bars readable in both themes: the window background behind the (edge-to-edge)
 * bars is the theme canvas, and the bar icons are dark on the light theme and light on the dark one.
 * During a theme reveal the bars keep the old theme, which the saved frame still shows at the
 * window edges, and switch when the circle covers the window.
 */
@Composable
private fun SystemBarAppearance(window: Window) {
    val view = LocalView.current
    val themeDark = LocalBottleMapColors.current.isDark
    val dark = LocalThemeReveal.current?.barsDark(themeDark) ?: themeDark
    val canvas = if (dark) BottleMapDarkColors.canvas else BottleMapLightColors.canvas
    SideEffect {
        window.setBackgroundDrawable(ColorDrawable(canvas.toArgb()))
        @Suppress("DEPRECATION") // Ignored on API 35+, where the bars are always transparent.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.statusBarColor = canvas.toArgb()
            window.navigationBarColor = canvas.toArgb()
        }
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

/**
 * Compose LocalIndication is non-null. A drawing-through no-op node suppresses
 * foundation click feedback while preserving accessibility/click semantics.
 */
private object QuietIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : Modifier.Node(), DrawModifierNode {
            override fun ContentDrawScope.draw() { drawContent() }
        }

    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 0
}
