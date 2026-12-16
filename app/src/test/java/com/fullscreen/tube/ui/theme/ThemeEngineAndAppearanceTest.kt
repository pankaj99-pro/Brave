package com.fullscreen.tube.ui.theme

import androidx.compose.ui.graphics.Color
import io.braveo.ui.components.BrowserDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryAppearanceStorage : AppearanceStorage {
    private val strings = mutableMapOf<String, String>()
    private val booleans = mutableMapOf<String, Boolean>()
    private val longs = mutableMapOf<String, Long>()

    override fun getString(key: String, defaultValue: String?): String? = strings[key] ?: defaultValue
    override fun putString(key: String, value: String) { strings[key] = value }
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = booleans[key] ?: defaultValue
    override fun putBoolean(key: String, value: Boolean) { booleans[key] = value }
    override fun getLong(key: String, defaultValue: Long): Long = longs[key] ?: defaultValue
    override fun putLong(key: String, value: Long) { longs[key] = value }
    override fun contains(key: String): Boolean =
        strings.containsKey(key) || booleans.containsKey(key) || longs.containsKey(key)
}

class ThemeEngineAndAppearanceTest {

    @Test
    fun `all theme modes and accent presets build distinct, readable semantic tokens`() {
        for (preset in AccentPreset.entries) {
            if (preset != AccentPreset.CUSTOM) {
                assertNotEquals(
                    "Primary and secondary must be distinct for ${preset.name}",
                    preset.primary,
                    preset.secondary
                )
            }
            val darkTokens = buildBrowserColorTokens(
                config = AppearanceConfig(themeMode = ThemeMode.DARK, accentPreset = preset),
                isSystemDark = false,
                isPrivate = false
            )
            assertTrue(darkTokens.isDark)
            assertEquals(Color(0xFF050914), darkTokens.background)

            val lightTokens = buildBrowserColorTokens(
                config = AppearanceConfig(themeMode = ThemeMode.LIGHT, accentPreset = preset),
                isSystemDark = true,
                isPrivate = false
            )
            assertFalse(lightTokens.isDark)
            assertEquals(Color(0xFFF4F7FC), lightTokens.background)

            val autoDark = buildBrowserColorTokens(
                config = AppearanceConfig(themeMode = ThemeMode.AUTO, accentPreset = preset),
                isSystemDark = true
            )
            assertTrue(autoDark.isDark)

            val autoLight = buildBrowserColorTokens(
                config = AppearanceConfig(themeMode = ThemeMode.AUTO, accentPreset = preset),
                isSystemDark = false
            )
            assertFalse(autoLight.isDark)
        }
    }

    @Test
    fun `appearance repository persists theme, custom accents, layout, and migrates legacy key`() {
        val storage = InMemoryAppearanceStorage()
        storage.putBoolean("dark_premium_mode", false)
        val repo = AppearancePreferencesRepository(storage)
        assertEquals(ThemeMode.LIGHT, repo.config.value.themeMode)
        assertEquals(AccentPreset.ELECTRIC_BLUE, repo.config.value.accentPreset)

        repo.setThemeMode(ThemeMode.AUTO)
        repo.setCustomAccent(primary = Color(0xFF00AAFF), secondary = Color(0xFF7C3AED))
        repo.setLayoutMode(BrowserLayoutMode.FULL)
        repo.setShowTabCount(false)
        repo.setShowStatusBar(false)

        val reloaded = AppearancePreferencesRepository(storage).config.value
        assertEquals(ThemeMode.AUTO, reloaded.themeMode)
        assertEquals(AccentPreset.CUSTOM, reloaded.accentPreset)
        assertEquals(Color(0xFF00AAFF), reloaded.resolvedPrimary)
        assertEquals(Color(0xFF7C3AED), reloaded.resolvedSecondary)
        assertEquals(BrowserLayoutMode.FULL, reloaded.layoutMode)
        assertFalse(reloaded.showTabCount)
        assertFalse(reloaded.showStatusBar)
    }

    @Test
    fun `bottom navigation has exactly 5 destinations and excludes VPN`() {
        val names = BrowserDestination.entries.map { it.label }
        assertEquals(listOf("Home", "Tabs", "Bookmarks", "Downloads", "Settings"), names)
        assertFalse(names.any { it.contains("VPN", ignoreCase = true) })
    }
}
