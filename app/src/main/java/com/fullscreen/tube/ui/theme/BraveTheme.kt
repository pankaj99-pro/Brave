package com.fullscreen.tube.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

private val DefaultDarkTokens = buildBrowserColorTokens(
    config = AppearanceConfig(themeMode = ThemeMode.DARK),
    isSystemDark = true,
    isPrivate = false
)

val LocalBrowserColors = staticCompositionLocalOf { DefaultDarkTokens }
val LocalBrowserGradients = staticCompositionLocalOf { buildBrowserGradients(DefaultDarkTokens) }
val LocalBrowserShapes = staticCompositionLocalOf { BrowserShapes() }
val LocalBrowserDimensions = staticCompositionLocalOf { BrowserDimensions() }
val LocalAppearanceConfig = staticCompositionLocalOf { AppearanceConfig() }

object BrowserTheme {
    val colors: BrowserColorTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalBrowserColors.current

    val gradients: BrowserGradients
        @Composable
        @ReadOnlyComposable
        get() = LocalBrowserGradients.current

    val shapes: BrowserShapes
        @Composable
        @ReadOnlyComposable
        get() = LocalBrowserShapes.current

    val dimensions: BrowserDimensions
        @Composable
        @ReadOnlyComposable
        get() = LocalBrowserDimensions.current

    val appearance: AppearanceConfig
        @Composable
        @ReadOnlyComposable
        get() = LocalAppearanceConfig.current
}

@Composable
fun BraveTheme(
    appearanceConfig: AppearanceConfig = AppearanceConfig(),
    isPrivate: Boolean = false,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val tokens = buildBrowserColorTokens(
        config = appearanceConfig,
        isSystemDark = systemDark,
        isPrivate = isPrivate
    )
    val gradients = buildBrowserGradients(tokens)
    val legacyPalette = tokens.toLegacyBravePalette()
    val shapes = BrowserShapes()
    val dimensions = BrowserDimensions()

    val colorScheme = if (tokens.isDark) {
        darkColorScheme(
            primary = tokens.primary,
            onPrimary = tokens.onPrimary,
            primaryContainer = tokens.primaryContainer,
            onPrimaryContainer = tokens.onPrimaryContainer,
            secondary = tokens.secondary,
            onSecondary = tokens.onSecondary,
            secondaryContainer = tokens.secondaryContainer,
            onSecondaryContainer = tokens.onSecondaryContainer,
            tertiary = tokens.tertiary,
            onTertiary = tokens.onTertiary,
            background = tokens.background,
            onBackground = tokens.onBackground,
            surface = tokens.surface,
            onSurface = tokens.onSurface,
            surfaceVariant = tokens.surfaceVariant,
            onSurfaceVariant = tokens.onSurfaceVariant,
            outline = tokens.outline,
            outlineVariant = tokens.outlineVariant,
            error = tokens.error,
            onError = tokens.onError
        )
    } else {
        lightColorScheme(
            primary = tokens.primary,
            onPrimary = tokens.onPrimary,
            primaryContainer = tokens.primaryContainer,
            onPrimaryContainer = tokens.onPrimaryContainer,
            secondary = tokens.secondary,
            onSecondary = tokens.onSecondary,
            secondaryContainer = tokens.secondaryContainer,
            onSecondaryContainer = tokens.onSecondaryContainer,
            tertiary = tokens.tertiary,
            onTertiary = tokens.onTertiary,
            background = tokens.background,
            onBackground = tokens.onBackground,
            surface = tokens.surface,
            onSurface = tokens.onSurface,
            surfaceVariant = tokens.surfaceVariant,
            onSurfaceVariant = tokens.onSurfaceVariant,
            outline = tokens.outline,
            outlineVariant = tokens.outlineVariant,
            error = tokens.error,
            onError = tokens.onError
        )
    }

    CompositionLocalProvider(
        LocalBrowserColors provides tokens,
        LocalBrowserGradients provides gradients,
        LocalBrowserShapes provides shapes,
        LocalBrowserDimensions provides dimensions,
        LocalAppearanceConfig provides appearanceConfig,
        LocalBravePalette provides legacyPalette
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = BrowserTypography,
            content = content
        )
    }
}

/**
 * Backward-compatible overload for callers passing a simple darkTheme boolean.
 */
@Composable
fun BraveTheme(
    darkTheme: Boolean,
    isPrivate: Boolean = false,
    content: @Composable () -> Unit
) {
    BraveTheme(
        appearanceConfig = AppearanceConfig(
            themeMode = if (darkTheme) ThemeMode.DARK else ThemeMode.LIGHT
        ),
        isPrivate = isPrivate,
        content = content
    )
}
