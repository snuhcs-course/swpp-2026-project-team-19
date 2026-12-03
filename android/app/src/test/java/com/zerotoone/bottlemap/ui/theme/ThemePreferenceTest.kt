package com.zerotoone.bottlemap.ui.theme

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemePreferenceTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun prefs() = context.getSharedPreferences(ThemePreference.PREFS, Context.MODE_PRIVATE)

    @Before fun resetSingleton() {
        // Each Robolectric test owns a new Application and preference store.
        ThemePreference::class.java.getDeclaredField("instance").apply {
            isAccessible = true
            set(null, null)
        }
    }

    @Test fun defaultIsDarkEvenOnALightDevice() {
        val mode = ThemePreference(prefs()).mode.value
        assertEquals(ThemeMode.DARK, mode)
        assertTrue(ThemeRules.isDark(mode, systemDark = false))
    }

    @Test fun choiceIsWrittenAndANewInstanceReadsItBack() {
        val first = ThemePreference(prefs())
        first.setMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, first.mode.value)
        assertEquals("LIGHT", prefs().getString(ThemePreference.KEY, null))
        // A restarted app reads the stored choice.
        assertEquals(ThemeMode.LIGHT, ThemePreference(prefs()).mode.value)
        first.setMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, ThemePreference(prefs()).mode.value)
    }

    @Test fun singletonUsesTheApplicationStore() {
        prefs().edit().putString(ThemePreference.KEY, "DARK").commit()
        val preference = ThemePreference.get(context)
        assertSame(preference, ThemePreference.get(context))
        assertEquals(ThemeMode.DARK, preference.mode.value)
    }

    @Test fun unknownStoredValueFallsBackToDark() {
        prefs().edit().putString(ThemePreference.KEY, "SEPIA").commit()
        assertEquals(ThemeMode.DARK, ThemePreference(prefs()).mode.value)
        assertEquals(ThemeMode.DARK, ThemeRules.parse(null))
        assertEquals(ThemeMode.SYSTEM, ThemeRules.parse("SYSTEM"))
        assertEquals(ThemeMode.DARK, ThemeRules.parse("DARK"))
    }

    @Test fun effectiveThemeResolvesSystemAndExplicitChoices() {
        assertTrue(ThemeRules.isDark(ThemeMode.SYSTEM, systemDark = true))
        assertFalse(ThemeRules.isDark(ThemeMode.SYSTEM, systemDark = false))
        assertFalse(ThemeRules.isDark(ThemeMode.LIGHT, systemDark = true))
        assertFalse(ThemeRules.isDark(ThemeMode.LIGHT, systemDark = false))
        assertTrue(ThemeRules.isDark(ThemeMode.DARK, systemDark = false))
        assertTrue(ThemeRules.isDark(ThemeMode.DARK, systemDark = true))
    }

    @Test fun toggleSwitchesToTheOppositeOfTheShownThemeAndStoresItExplicitly() {
        assertEquals(ThemeMode.LIGHT, ThemeRules.toggled(showingDark = true))
        assertEquals(ThemeMode.DARK, ThemeRules.toggled(showingDark = false))

        // The default dark theme is shown, so one tap stores LIGHT.
        val preference = ThemePreference(prefs())
        assertEquals(ThemeMode.LIGHT, preference.toggle(showingDark = ThemeRules.isDark(preference.mode.value, true)))
        assertEquals(ThemeMode.LIGHT, preference.mode.value)
        // The next tap goes back to DARK, regardless of the system setting.
        assertEquals(ThemeMode.DARK, preference.toggle(showingDark = ThemeRules.isDark(preference.mode.value, true)))
        assertEquals(ThemeMode.DARK, ThemePreference(prefs()).mode.value)
    }
}
