package com.fullscreen.tube.ui.theme

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val key: String, val label: String) {
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    AUTO("auto", "Auto");

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: DARK
    }
}

enum class BrowserLayoutMode(val key: String, val label: String) {
    COMPACT("compact", "Compact"),
    FULL("full", "Full");

    companion object {
        fun fromKey(key: String?): BrowserLayoutMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: COMPACT
    }
}

enum class AccentPreset(
    val key: String,
    val displayName: String,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color
) {
    ELECTRIC_BLUE(
        key = "electric_blue",
        displayName = "Electric Blue",
        primary = Color(0xFF168BFF),
        secondary = Color(0xFF20C5FF),
        tertiary = Color(0xFF0865DB)
    ),
    PURPLE(
        key = "purple",
        displayName = "Purple",
        primary = Color(0xFF8B5CF6),
        secondary = Color(0xFFC084FC),
        tertiary = Color(0xFF6D28D9)
    ),
    PINK(
        key = "pink",
        displayName = "Pink",
        primary = Color(0xFFEC4899),
        secondary = Color(0xFFF472B6),
        tertiary = Color(0xFFBE185D)
    ),
    ORANGE(
        key = "orange",
        displayName = "Orange",
        primary = Color(0xFFFF6B1A),
        secondary = Color(0xFFFFB020),
        tertiary = Color(0xFFD9480F)
    ),
    EMERALD(
        key = "emerald",
        displayName = "Emerald Green",
        primary = Color(0xFF10B981),
        secondary = Color(0xFF34D399),
        tertiary = Color(0xFF047857)
    ),
    CYAN(
        key = "cyan",
        displayName = "Cyan",
        primary = Color(0xFF06B6D4),
        secondary = Color(0xFF67E8F9),
        tertiary = Color(0xFF0E7490)
    ),
    INDIGO(
        key = "indigo",
        displayName = "Indigo",
        primary = Color(0xFF6366F1),
        secondary = Color(0xFF818CF8),
        tertiary = Color(0xFF4338CA)
    ),
    VIOLET(
        key = "violet",
        displayName = "Violet",
        primary = Color(0xFF7C3AED),
        secondary = Color(0xFFA78BFA),
        tertiary = Color(0xFF5B21B6)
    ),
    TEAL(
        key = "teal",
        displayName = "Teal",
        primary = Color(0xFF14B8A6),
        secondary = Color(0xFF5EEAD4),
        tertiary = Color(0xFF0F766E)
    ),
    CUSTOM(
        key = "custom",
        displayName = "Custom",
        primary = Color(0xFF168BFF),
        secondary = Color(0xFF20C5FF),
        tertiary = Color(0xFF0865DB)
    );

    companion object {
        fun fromKey(key: String?): AccentPreset =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: ELECTRIC_BLUE
    }
}

@Immutable
data class AppearanceConfig(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentPreset: AccentPreset = AccentPreset.ELECTRIC_BLUE,
    val customPrimaryArgb: Long? = null,
    val customSecondaryArgb: Long? = null,
    val layoutMode: BrowserLayoutMode = BrowserLayoutMode.COMPACT,
    val showTabCount: Boolean = true,
    val showStatusBar: Boolean = true
) {
    val resolvedPrimary: Color
        get() = if (accentPreset == AccentPreset.CUSTOM && customPrimaryArgb != null) {
            Color(customPrimaryArgb.toULong())
        } else {
            accentPreset.primary
        }

    val resolvedSecondary: Color
        get() = if (accentPreset == AccentPreset.CUSTOM && customSecondaryArgb != null) {
            Color(customSecondaryArgb.toULong())
        } else {
            accentPreset.secondary
        }

    val resolvedTertiary: Color
        get() = accentPreset.tertiary
}

interface AppearanceStorage {
    fun getString(key: String, defaultValue: String? = null): String?
    fun putString(key: String, value: String)
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getLong(key: String, defaultValue: Long): Long
    fun putLong(key: String, value: Long)
    fun contains(key: String): Boolean
}

class SharedPreferencesAppearanceStorage(context: Context) : AppearanceStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getString(key: String, defaultValue: String?): String? =
        prefs.getString(key, defaultValue)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun getLong(key: String, defaultValue: Long): Long =
        prefs.getLong(key, defaultValue)

    override fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    override fun contains(key: String): Boolean = prefs.contains(key)

    companion object {
        const val PREFS_NAME = "braveo_ui_preferences"
    }
}

class AppearancePreferencesRepository(
    private val storage: AppearanceStorage
) {
    constructor(context: Context) : this(SharedPreferencesAppearanceStorage(context))

    private val _config = MutableStateFlow(loadInitial())
    val config: StateFlow<AppearanceConfig> = _config.asStateFlow()

    private fun loadInitial(): AppearanceConfig {
        val themeMode = if (storage.contains(KEY_THEME_MODE)) {
            ThemeMode.fromKey(storage.getString(KEY_THEME_MODE))
        } else if (storage.contains(LEGACY_KEY_DARK_PREMIUM)) {
            if (storage.getBoolean(LEGACY_KEY_DARK_PREMIUM, true)) ThemeMode.DARK else ThemeMode.LIGHT
        } else {
            ThemeMode.DARK
        }

        val accentPreset = AccentPreset.fromKey(storage.getString(KEY_ACCENT_PRESET))
        val customPrimary = if (storage.contains(KEY_CUSTOM_PRIMARY)) {
            storage.getLong(KEY_CUSTOM_PRIMARY, AccentPreset.ELECTRIC_BLUE.primary.value.toLong())
        } else {
            null
        }
        val customSecondary = if (storage.contains(KEY_CUSTOM_SECONDARY)) {
            storage.getLong(KEY_CUSTOM_SECONDARY, AccentPreset.ELECTRIC_BLUE.secondary.value.toLong())
        } else {
            null
        }

        return AppearanceConfig(
            themeMode = themeMode,
            accentPreset = accentPreset,
            customPrimaryArgb = customPrimary,
            customSecondaryArgb = customSecondary,
            layoutMode = BrowserLayoutMode.fromKey(storage.getString(KEY_LAYOUT_MODE)),
            showTabCount = storage.getBoolean(KEY_SHOW_TAB_COUNT, true),
            showStatusBar = storage.getBoolean(KEY_SHOW_STATUS_BAR, true)
        )
    }

    fun setThemeMode(mode: ThemeMode) {
        storage.putString(KEY_THEME_MODE, mode.key)
        storage.putBoolean(LEGACY_KEY_DARK_PREMIUM, mode != ThemeMode.LIGHT)
        _config.value = _config.value.copy(themeMode = mode)
    }

    fun setAccentPreset(preset: AccentPreset) {
        storage.putString(KEY_ACCENT_PRESET, preset.key)
        _config.value = _config.value.copy(accentPreset = preset)
    }

    fun setCustomAccent(primary: Color, secondary: Color) {
        val pVal = primary.value.toLong()
        val sVal = secondary.value.toLong()
        storage.putString(KEY_ACCENT_PRESET, AccentPreset.CUSTOM.key)
        storage.putLong(KEY_CUSTOM_PRIMARY, pVal)
        storage.putLong(KEY_CUSTOM_SECONDARY, sVal)
        _config.value = _config.value.copy(
            accentPreset = AccentPreset.CUSTOM,
            customPrimaryArgb = pVal,
            customSecondaryArgb = sVal
        )
    }

    fun setLayoutMode(mode: BrowserLayoutMode) {
        storage.putString(KEY_LAYOUT_MODE, mode.key)
        _config.value = _config.value.copy(layoutMode = mode)
    }

    fun setShowTabCount(show: Boolean) {
        storage.putBoolean(KEY_SHOW_TAB_COUNT, show)
        _config.value = _config.value.copy(showTabCount = show)
    }

    fun setShowStatusBar(show: Boolean) {
        storage.putBoolean(KEY_SHOW_STATUS_BAR, show)
        _config.value = _config.value.copy(showStatusBar = show)
    }

    companion object {
        private const val KEY_THEME_MODE = "appearance_theme_mode"
        private const val LEGACY_KEY_DARK_PREMIUM = "dark_premium_mode"
        private const val KEY_ACCENT_PRESET = "appearance_accent_preset"
        private const val KEY_CUSTOM_PRIMARY = "appearance_custom_primary_argb"
        private const val KEY_CUSTOM_SECONDARY = "appearance_custom_secondary_argb"
        private const val KEY_LAYOUT_MODE = "appearance_layout_mode"
        private const val KEY_SHOW_TAB_COUNT = "appearance_show_tab_count"
        private const val KEY_SHOW_STATUS_BAR = "appearance_show_status_bar"
    }
}
