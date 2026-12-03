package com.zerotoone.bottlemap.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily

/** Whether the nearest [BottleMapTheme] is dark; null outside any BottleMapTheme. */
val LocalBottleMapDarkTheme = staticCompositionLocalOf<Boolean?> { null }

/** The theme the user's [ThemePreference] asks for, resolving SYSTEM with the device setting. */
@Composable
fun bottleMapDarkThemePreference(): Boolean {
    val context = LocalContext.current
    val preference = remember(context) { ThemePreference.get(context) }
    val mode by preference.mode.collectAsState()
    return ThemeRules.isDark(mode, isSystemInDarkTheme())
}

/**
 * Cocoa Charcoal (dark, approved) or warm whisky paper (light, stage 3 proposal).
 * By default the app-level theme follows [ThemePreference]; a nested BottleMapTheme inherits the
 * outer choice instead of resetting it. Font binaries are not yet in the design branch.
 */
@Composable
fun BottleMapTheme(
    darkTheme: Boolean = LocalBottleMapDarkTheme.current ?: bottleMapDarkThemePreference(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalBottleMapDarkTheme provides darkTheme,
        LocalBottleMapColors provides if (darkTheme) BottleMapDarkColors else BottleMapLightColors,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) BottleMapDarkColorScheme else BottleMapLightColorScheme,
            typography = bottleMapTypography(
                fontFamily = FontFamily.SansSerif,
                headingFontFamily = FontFamily.Serif,
            ),
            content = content,
        )
    }
}
