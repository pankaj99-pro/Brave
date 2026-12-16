package com.fullscreen.tube.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class BrowserShapes(
    val smallCard: RoundedCornerShape = RoundedCornerShape(12.dp),
    val standardCard: RoundedCornerShape = RoundedCornerShape(16.dp),
    val largeContainer: RoundedCornerShape = RoundedCornerShape(20.dp),
    val button: RoundedCornerShape = RoundedCornerShape(14.dp),
    val pill: RoundedCornerShape = RoundedCornerShape(50),
    val bottomSheet: RoundedCornerShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
)

@Immutable
data class BrowserDimensions(
    val smallControlHeight: Dp = 38.dp,
    val standardButtonHeight: Dp = 46.dp,
    val primaryButtonHeight: Dp = 50.dp,
    val iconButtonSize: Dp = 40.dp,
    val navIconSize: Dp = 22.dp,
    val standardIconSize: Dp = 20.dp,
    val supportingIconSize: Dp = 16.dp,
    val sectionSpacing: Dp = 20.dp,
    val cardPadding: Dp = 14.dp,
    val itemSpacing: Dp = 10.dp,
    val bottomNavHeight: Dp = 64.dp
)
