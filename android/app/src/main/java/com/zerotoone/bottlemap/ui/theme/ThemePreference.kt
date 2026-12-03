package com.zerotoone.bottlemap.ui.theme

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which theme the user chose. Dark is the approved default (DESIGN.md); light is shown only after
 * the user picks it. [SYSTEM] follows the device setting and is never chosen by default.
 */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Pure theme rules, kept outside composables so they are unit-tested. */
object ThemeRules {
    /** The theme to show for [mode] while the device's dark-mode setting is [systemDark]. */
    fun isDark(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    /** The one theme button always switches to the opposite of what is shown, stored explicitly. */
    fun toggled(showingDark: Boolean): ThemeMode = if (showingDark) ThemeMode.LIGHT else ThemeMode.DARK

    /** Stored value -> mode; nothing stored or anything unknown (a corrupt file) is the dark default. */
    fun parse(stored: String?): ThemeMode = ThemeMode.entries.firstOrNull { it.name == stored } ?: ThemeMode.DARK
}

/**
 * The in-app theme choice, kept across restarts in SharedPreferences (same pattern as
 * UserPrivacySettings). One instance per process; screens observe [mode].
 */
class ThemePreference internal constructor(private val prefs: SharedPreferences) {
    private val mutable = MutableStateFlow(ThemeRules.parse(prefs.getString(KEY, null)))
    val mode: StateFlow<ThemeMode> = mutable.asStateFlow()

    fun setMode(mode: ThemeMode) {
        prefs.edit().putString(KEY, mode.name).apply()
        mutable.value = mode
    }

    /** Switches to the opposite of the theme currently shown and returns the stored mode. */
    fun toggle(showingDark: Boolean): ThemeMode = ThemeRules.toggled(showingDark).also(::setMode)

    companion object {
        internal const val PREFS = "bottlemap-theme"
        internal const val KEY = "theme-mode"
        @Volatile private var instance: ThemePreference? = null
        fun get(context: Context): ThemePreference = instance ?: synchronized(this) {
            instance ?: ThemePreference(
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
            ).also { instance = it }
        }
    }
}
