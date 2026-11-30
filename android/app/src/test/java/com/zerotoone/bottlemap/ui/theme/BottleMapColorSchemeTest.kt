package com.zerotoone.bottlemap.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the two colour schemes: dark stays the stage 2 palette, light keeps WCAG AA text. */
class BottleMapColorSchemeTest {
    private fun contrast(fg: Color, bg: Color): Double {
        val a = fg.compositeOver(bg).luminance() + 0.05
        val b = bg.luminance() + 0.05
        return (maxOf(a, b) / minOf(a, b)).toDouble()
    }

    private val surfaces = { s: BottleMapColorScheme ->
        listOf(s.canvas, s.surface, s.surfaceElevated, s.surfaceVariant)
    }
    private val texts = { s: BottleMapColorScheme ->
        mapOf("textPrimary" to s.textPrimary, "textSecondary" to s.textSecondary, "textMuted" to s.textMuted,
            "primary" to s.primary, "error" to s.error, "success" to s.success,
            "legacyInputHint" to s.legacyInputHint, "legacySoldOutTextPrimary" to s.legacySoldOutTextPrimary,
            "legacySoldOutTextSecondary" to s.legacySoldOutTextSecondary,
            "legacyReviewMergeNoticeText" to s.legacyReviewMergeNoticeText,
            "legacyBarCardChevron" to s.legacyBarCardChevron)
    }

    @Test fun darkSchemeIsTheStageTwoPalette() {
        val d = BottleMapDarkColors
        assertTrue(d.isDark)
        assertEquals(BottleMapPalette.canvas, d.canvas)
        assertEquals(BottleMapPalette.surface, d.surface)
        assertEquals(BottleMapPalette.primary, d.primary)
        assertEquals(BottleMapPalette.textPrimary, d.textPrimary)
        assertEquals(BottleMapPalette.outline, d.scrollTopButtonBorder)
        assertEquals(Color(0xFF483829), d.legacyToastBg)
        assertEquals(Color(0xFFADADAD), d.legacySoldOutTextSecondary)
        assertEquals(Color.White, d.legacyBarCardChevron)
        assertEquals(BottleMapPalette.canvas, BottleMapDarkColorScheme.background)
    }

    @Test fun lightSchemeUsesTheLightPalette() {
        val l = BottleMapLightColors
        assertFalse(l.isDark)
        assertEquals(BottleMapLightPalette.canvas, l.canvas)
        assertEquals(BottleMapLightPalette.canvas, BottleMapLightColorScheme.background)
        assertEquals(BottleMapLightPalette.textPrimary, BottleMapLightColorScheme.onSurface)
        assertNotEquals(BottleMapDarkColors.canvas, l.canvas)
        // Photos and map tiles do not change with the theme, so neither does what sits on them.
        assertEquals(BottleMapDarkColors.legacyPhotoViewerBackdrop, l.legacyPhotoViewerBackdrop)
        assertEquals(BottleMapDarkColors.legacyMapControlBg, l.legacyMapControlBg)
    }

    @Test fun everyTextRolePassesAaOnEverySurfaceInBothThemes() {
        for (scheme in listOf(BottleMapDarkColors, BottleMapLightColors)) {
            for ((name, text) in texts(scheme)) for (bg in surfaces(scheme)) {
                val ratio = contrast(text, bg)
                assertTrue("$name ${if (scheme.isDark) "dark" else "light"} $ratio", ratio >= 4.5)
            }
            assertTrue(contrast(scheme.onPrimary, scheme.primary) >= 4.5)
            assertTrue(contrast(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5)
            assertTrue(contrast(scheme.onErrorContainer, scheme.errorContainer) >= 4.5)
            assertTrue(contrast(scheme.onSuccessContainer, scheme.successContainer) >= 4.5)
            // Non-text: the scroll-to-top ring against the page.
            assertTrue(contrast(scheme.scrollTopButtonBorder, scheme.canvas) >= 3.0)
        }
    }

    @Test fun darkGoldIsNeverLightThemeText() {
        val darkGold = BottleMapPalette.primary
        texts(BottleMapLightColors).forEach { (name, color) -> assertNotEquals(name, darkGold, color) }
        assertTrue(contrast(darkGold, BottleMapLightColors.canvas) < 4.5)
    }
}
