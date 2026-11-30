package com.zerotoone.bottlemap.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.theme.BottleMapSizes
import com.zerotoone.bottlemap.ui.theme.LocalBottleMapColors
import com.zerotoone.bottlemap.ui.theme.ThemePreference

/** Test tag of the one theme button (stage 4 starts its circular reveal from this node). */
const val THEME_TOGGLE_TAG = "theme-toggle"

/**
 * The app's single theme switch: a 48dp icon button showing the theme it switches TO (sun in the
 * dark theme, moon in the light one). Tapping stores the opposite of the theme now shown, so the
 * choice survives a restart and no longer follows the system setting.
 */
@Composable
fun ThemeToggleButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val preference = remember(context) { ThemePreference.get(context) }
    val showingDark = LocalBottleMapColors.current.isDark
    Box(
        modifier.size(BottleMapSizes.minTouchTarget)
            .clickable(role = Role.Button) { preference.toggle(showingDark) }
            .testTag(THEME_TOGGLE_TAG),
        contentAlignment = Alignment.Center,
    ) {
        BmIcon(
            icon = if (showingDark) BmIconId.SUN else BmIconId.MOON,
            contentDescription = if (showingDark) "라이트 테마로 바꾸기" else "다크 테마로 바꾸기",
            modifier = Modifier.size(24.dp),
            tint = BottleMapColors.textPrimary,
        )
    }
}
