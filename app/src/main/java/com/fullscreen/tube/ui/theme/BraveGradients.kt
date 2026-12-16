package com.fullscreen.tube.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Immutable
data class BrowserGradients(
    val mainBackground: Brush,
    val primaryButton: Brush,
    val selectedCard: Brush,
    val activeTabHighlight: Brush,
    val navigationSelection: Brush,
    val premiumAccentSurface: Brush,
    val progressIndicator: Brush
)

fun buildBrowserGradients(tokens: BrowserColorTokens): BrowserGradients = BrowserGradients(
    mainBackground = Brush.verticalGradient(
        colors = listOf(
            tokens.backgroundGradientStart,
            tokens.background,
            tokens.backgroundGradientEnd
        )
    ),
    primaryButton = Brush.horizontalGradient(
        colors = listOf(
            tokens.tertiary,
            tokens.primary,
            tokens.secondary
        )
    ),
    selectedCard = Brush.linearGradient(
        colors = listOf(
            tokens.surfaceContainerHigh,
            tokens.primary.copy(alpha = if (tokens.isDark) 0.18f else 0.10f)
        )
    ),
    activeTabHighlight = Brush.verticalGradient(
        colors = listOf(
            tokens.primary.copy(alpha = if (tokens.isDark) 0.22f else 0.12f),
            tokens.tabCardBackground
        )
    ),
    navigationSelection = Brush.verticalGradient(
        colors = listOf(
            tokens.primary.copy(alpha = 0.20f),
            Color.Transparent
        )
    ),
    premiumAccentSurface = Brush.horizontalGradient(
        colors = listOf(
            tokens.primary.copy(alpha = 0.20f),
            tokens.secondary.copy(alpha = 0.16f)
        )
    ),
    progressIndicator = Brush.horizontalGradient(
        colors = listOf(
            tokens.primary,
            tokens.secondary
        )
    )
)
