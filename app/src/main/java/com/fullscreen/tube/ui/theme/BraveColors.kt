package com.fullscreen.tube.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

@Immutable
data class BrowserColorTokens(
    val isDark: Boolean,
    val isPrivate: Boolean,

    // Brand Colors
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,

    // Background Colors
    val background: Color,
    val onBackground: Color,
    val backgroundGradientStart: Color,
    val backgroundGradientEnd: Color,

    // Surface Colors
    val surface: Color,
    val onSurface: Color,
    val surfaceVariant: Color,
    val onSurfaceVariant: Color,
    val surfaceElevated: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,

    // Border and Interaction Colors
    val outline: Color,
    val outlineVariant: Color,
    val divider: Color,
    val focusedBorder: Color,
    val selectedBorder: Color,
    val pressedOverlay: Color,
    val disabledContent: Color,
    val disabledContainer: Color,

    // Status Colors
    val success: Color,
    val onSuccess: Color,
    val warning: Color,
    val onWarning: Color,
    val error: Color,
    val onError: Color,
    val info: Color,

    // Browser-Specific Colors
    val addressBarBackground: Color,
    val addressBarBorder: Color,
    val tabCardBackground: Color,
    val activeTabBorder: Color,
    val activeTabGlow: Color,
    val downloadProgress: Color,
    val downloadCompleted: Color,
    val bookmarkFavorite: Color,
    val navigationBarBackground: Color,
    val navigationSelected: Color,
    val navigationUnselected: Color,
    val iconActive: Color,
    val iconInactive: Color,

    // Supporting text tokens
    val textMuted: Color
)

private fun readableOnColor(bg: Color): Color =
    if (bg.luminance() > 0.55f) Color(0xFF081121) else Color(0xFFF5F8FF)

fun buildBrowserColorTokens(
    config: AppearanceConfig,
    isSystemDark: Boolean,
    isPrivate: Boolean = false
): BrowserColorTokens {
    val isDark = when {
        isPrivate -> true
        config.themeMode == ThemeMode.DARK -> true
        config.themeMode == ThemeMode.LIGHT -> false
        else -> isSystemDark
    }

    val primary = if (isPrivate && config.accentPreset == AccentPreset.ELECTRIC_BLUE) {
        Color(0xFF8C4BFF)
    } else {
        config.resolvedPrimary
    }
    val secondary = if (isPrivate && config.accentPreset == AccentPreset.ELECTRIC_BLUE) {
        Color(0xFF20C5FF)
    } else {
        config.resolvedSecondary
    }
    val tertiary = config.resolvedTertiary

    return if (isDark) {
        val bg = if (isPrivate) Color(0xFF13101C) else Color(0xFF050914)
        val bgSecondary = if (isPrivate) Color(0xFF110E26) else Color(0xFF080F1D)
        val elevated = if (isPrivate) Color(0xFF171333) else Color(0xFF0D1729)
        val container = if (isPrivate) Color(0xFF1C173D) else Color(0xFF101D32)
        val containerHigh = if (isPrivate) Color(0xFF241E4C) else Color(0xFF15243D)
        val navBg = if (isPrivate) Color(0xFF0D0B1F) else Color(0xFF080D17)

        BrowserColorTokens(
            isDark = true,
            isPrivate = isPrivate,
            primary = primary,
            onPrimary = readableOnColor(primary),
            primaryContainer = primary.copy(alpha = 0.22f),
            onPrimaryContainer = Color(0xFFF5F8FF),
            secondary = secondary,
            onSecondary = readableOnColor(secondary),
            secondaryContainer = secondary.copy(alpha = 0.18f),
            onSecondaryContainer = Color(0xFFF5F8FF),
            tertiary = tertiary,
            onTertiary = readableOnColor(tertiary),
            background = bg,
            onBackground = Color(0xFFF5F8FF),
            backgroundGradientStart = bgSecondary,
            backgroundGradientEnd = bg,
            surface = elevated,
            onSurface = Color(0xFFF5F8FF),
            surfaceVariant = container,
            onSurfaceVariant = Color(0xFFA9B8CF),
            surfaceElevated = elevated,
            surfaceContainer = container,
            surfaceContainerHigh = containerHigh,
            outline = Color(0xFF1E2D47),
            outlineVariant = Color(0xFF152238),
            divider = Color(0xFF1A2840),
            focusedBorder = primary,
            selectedBorder = primary,
            pressedOverlay = primary.copy(alpha = 0.12f),
            disabledContent = Color(0xFF53637C),
            disabledContainer = Color(0xFF0E1626),
            success = Color(0xFF22C55E),
            onSuccess = Color(0xFF052E16),
            warning = Color(0xFFF59E0B),
            onWarning = Color(0xFF2B1902),
            error = Color(0xFFEF4444),
            onError = Color(0xFFFFFFFF),
            info = secondary,
            addressBarBackground = container,
            addressBarBorder = Color(0xFF1E2F4B),
            tabCardBackground = container,
            activeTabBorder = primary,
            activeTabGlow = primary.copy(alpha = 0.35f),
            downloadProgress = primary,
            downloadCompleted = Color(0xFF22C55E),
            bookmarkFavorite = Color(0xFFFBBF24),
            navigationBarBackground = navBg,
            navigationSelected = primary,
            navigationUnselected = Color(0xFF9FB0CA),
            iconActive = primary,
            iconInactive = Color(0xFF9FB0CA),
            textMuted = Color(0xFF71829B)
        )
    } else {
        val bg = Color(0xFFF4F7FC)
        val bgSecondary = Color(0xFFEAF0FA)
        val elevated = Color(0xFFFFFFFF)
        val container = Color(0xFFEFF4FC)
        val containerHigh = Color(0xFFE3EBF8)

        BrowserColorTokens(
            isDark = false,
            isPrivate = false,
            primary = primary,
            onPrimary = readableOnColor(primary),
            primaryContainer = primary.copy(alpha = 0.14f),
            onPrimaryContainer = Color(0xFF0A162B),
            secondary = secondary,
            onSecondary = readableOnColor(secondary),
            secondaryContainer = secondary.copy(alpha = 0.14f),
            onSecondaryContainer = Color(0xFF0A162B),
            tertiary = tertiary,
            onTertiary = readableOnColor(tertiary),
            background = bg,
            onBackground = Color(0xFF0A1426),
            backgroundGradientStart = bgSecondary,
            backgroundGradientEnd = bg,
            surface = elevated,
            onSurface = Color(0xFF0A1426),
            surfaceVariant = container,
            onSurfaceVariant = Color(0xFF4B5C78),
            surfaceElevated = elevated,
            surfaceContainer = container,
            surfaceContainerHigh = containerHigh,
            outline = Color(0xFFD0DCF0),
            outlineVariant = Color(0xFFE1E9F6),
            divider = Color(0xFFD8E2F2),
            focusedBorder = primary,
            selectedBorder = primary,
            pressedOverlay = primary.copy(alpha = 0.08f),
            disabledContent = Color(0xFF95A3BA),
            disabledContainer = Color(0xFFE5ECF7),
            success = Color(0xFF16A34A),
            onSuccess = Color(0xFFFFFFFF),
            warning = Color(0xFFD97706),
            onWarning = Color(0xFFFFFFFF),
            error = Color(0xFFDC2626),
            onError = Color(0xFFFFFFFF),
            info = secondary,
            addressBarBackground = elevated,
            addressBarBorder = Color(0xFFD0DCF0),
            tabCardBackground = elevated,
            activeTabBorder = primary,
            activeTabGlow = primary.copy(alpha = 0.25f),
            downloadProgress = primary,
            downloadCompleted = Color(0xFF16A34A),
            bookmarkFavorite = Color(0xFFF59E0B),
            navigationBarBackground = elevated,
            navigationSelected = primary,
            navigationUnselected = Color(0xFF5D6E8A),
            iconActive = primary,
            iconInactive = Color(0xFF5D6E8A),
            textMuted = Color(0xFF71829B)
        )
    }
}

/**
 * Legacy compatibility projection so existing screens using `LocalBravePalette.current`
 * automatically inherit the centralized semantic BrowserColorTokens.
 */
@Immutable
internal data class BravePalette(
    val isDark: Boolean,
    val isPrivate: Boolean = false,
    val surfaceBackground: Color,
    val toolbarSurface: Color,
    val omniboxPill: Color,
    val omniboxFocused: Color,
    val sheetSurface: Color,
    val cardSurface: Color,
    val divider: Color,
    val braveOrange: Color,
    val accentPrimary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val shieldGreen: Color,
    val warningAmber: Color,
    val ntpGradientTop: Color,
    val ntpGradientBottom: Color
)

internal fun BrowserColorTokens.toLegacyBravePalette(): BravePalette = BravePalette(
    isDark = isDark,
    isPrivate = isPrivate,
    surfaceBackground = background,
    toolbarSurface = navigationBarBackground,
    omniboxPill = addressBarBackground,
    omniboxFocused = surfaceContainerHigh,
    sheetSurface = surface,
    cardSurface = surfaceContainer,
    divider = divider,
    braveOrange = primary,
    accentPrimary = primary,
    textPrimary = onSurface,
    textSecondary = onSurfaceVariant,
    shieldGreen = success,
    warningAmber = warning,
    ntpGradientTop = backgroundGradientStart,
    ntpGradientBottom = backgroundGradientEnd
)

internal val BraveGradientBrush: Brush = Brush.horizontalGradient(
    colors = listOf(
        Color(0xFF0865DB),
        Color(0xFF168BFF),
        Color(0xFF20C5FF)
    )
)

internal val BravePrivateGradientBrush: Brush = Brush.horizontalGradient(
    colors = listOf(
        Color(0xFF8C4BFF),
        Color(0xFF20C5FF)
    )
)

internal val BraveDarkPalette: BravePalette =
    buildBrowserColorTokens(AppearanceConfig(themeMode = ThemeMode.DARK), isSystemDark = true, isPrivate = false).toLegacyBravePalette()

internal val BraveLightPalette: BravePalette =
    buildBrowserColorTokens(AppearanceConfig(themeMode = ThemeMode.LIGHT), isSystemDark = false, isPrivate = false).toLegacyBravePalette()

internal val BravePrivatePalette: BravePalette =
    buildBrowserColorTokens(AppearanceConfig(themeMode = ThemeMode.DARK), isSystemDark = true, isPrivate = true).toLegacyBravePalette()

internal fun selectBravePalette(darkTheme: Boolean, isPrivate: Boolean): BravePalette = when {
    isPrivate -> BravePrivatePalette
    darkTheme -> BraveDarkPalette
    else -> BraveLightPalette
}

internal val LocalBravePalette = staticCompositionLocalOf { BraveDarkPalette }
