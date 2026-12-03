package com.zerotoone.bottlemap.ui.common

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * True when the user turned animations off (Settings > Accessibility > Remove animations,
 * or developer options "Animator duration scale" = off), i.e. ANIMATOR_DURATION_SCALE is 0.
 *
 * DESIGN.md 9 asks every motion to respect this. The value is read when the caller enters
 * the composition; a settings change applies the next time the screen is composed.
 */
@Composable
internal fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context.contentResolver) { isReducedMotion(context) }
}

/** The same check, read now: for a motion started by a tap (the theme reveal at the app root). */
internal fun isReducedMotion(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)
