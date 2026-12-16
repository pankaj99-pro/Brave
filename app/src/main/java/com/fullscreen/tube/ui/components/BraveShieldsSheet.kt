package com.fullscreen.tube.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.browser.AdBlockStats
import com.fullscreen.tube.browser.AdBlockUiState
import com.fullscreen.tube.browser.ShieldBlockingLevel
import com.fullscreen.tube.browser.extractRegistrableDomain
import com.fullscreen.tube.ui.theme.LocalBravePalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BraveShieldsSheet(
    currentUrl: String,
    uiState: AdBlockUiState,
    stats: AdBlockStats,
    onToggleShields: (Boolean) -> Unit,
    onSelectBlockingLevel: (ShieldBlockingLevel) -> Unit,
    onToggleRedirectsAndPopups: (Boolean) -> Unit,
    onToggleStripTracking: (Boolean) -> Unit,
    onToggleBackgroundPlay: (Boolean) -> Unit,
    onForceRefreshFilters: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalBravePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var advancedExpanded by remember { mutableStateOf(true) }

    val domain = remember(currentUrl) {
        if (currentUrl.isBlank() || currentUrl == "about:blank") {
            "New Tab"
        } else {
            extractRegistrableDomain(currentUrl) ?: currentUrl
        }
    }

    val lastUpdatedLabel = remember(stats.lastUpdatedTimestamp) {
        if (stats.lastUpdatedTimestamp <= 0L) {
            "Baseline active"
        } else {
            val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
            "Updated ${fmt.format(Date(stats.lastUpdatedTimestamp))}"
        }
    }

    val spinTransition = rememberInfiniteTransition(label = "refreshSpin")
    val spinDegrees by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "refreshAngle"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.sheetSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                BraveLogoIcon(modifier = Modifier.size(38.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (uiState.enabled) "Brave Shields are UP" else "Brave Shields are DOWN",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = domain,
                        color = palette.textSecondary,
                        fontSize = 13.sp
                    )
                    val connectionLabel = when {
                        currentUrl.startsWith("https://", ignoreCase = true) -> "HTTPS • ${uiState.loadedListCount} filter lists"
                        currentUrl.startsWith("http://", ignoreCase = true) -> "HTTP (Unencrypted) • ${uiState.loadedListCount} filter lists"
                        else -> "Local Page • ${uiState.loadedListCount} filter lists"
                    }
                    Text(
                        text = connectionLabel,
                        color = if (currentUrl.startsWith("https://", ignoreCase = true)) {
                            palette.shieldGreen
                        } else {
                            palette.textSecondary
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Switch(
                    checked = uiState.enabled,
                    onCheckedChange = onToggleShields,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = palette.braveOrange,
                        uncheckedThumbColor = palette.textSecondary,
                        uncheckedTrackColor = palette.cardSurface
                    )
                )
            }

            // Hero Stat Counter Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    color = palette.cardSurface,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stats.blockedRequestsCount.toString(),
                            color = palette.braveOrange,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Trackers & Ads Blocked",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    color = palette.cardSurface,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stats.heuristicCatchesCount.toString(),
                            color = palette.shieldGreen,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "YouTube Heuristic Catches",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            // Collapsible Advanced Controls
            Surface(
                color = palette.cardSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { advancedExpanded = !advancedExpanded }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Advanced Controls",
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (advancedExpanded) "▲" else "▼",
                            color = palette.textSecondary,
                            fontSize = 12.sp
                        )
                    }

                    AnimatedVisibility(visible = advancedExpanded) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Trackers & Ads Blocking",
                                color = palette.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.toolbarSurface)
                                    .padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ShieldBlockingLevel.entries.forEach { level ->
                                    val selected = uiState.blockingLevel == level
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(
                                                if (selected) palette.braveOrange else Color.Transparent
                                            )
                                            .clickable { onSelectBlockingLevel(level) }
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = level.label,
                                            color = if (selected) Color.White else palette.textSecondary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = palette.divider, thickness = 0.5.dp)

                            ShieldSwitchRow(
                                title = "Block Cross-Site Redirects & Popups",
                                checked = uiState.blockRedirectsAndPopups,
                                enabled = uiState.enabled,
                                onCheckedChange = onToggleRedirectsAndPopups
                            )

                            ShieldSwitchRow(
                                title = "Strip Tracking Parameters",
                                checked = uiState.stripTrackingParams,
                                enabled = uiState.enabled,
                                onCheckedChange = onToggleStripTracking
                            )

                            ShieldSwitchRow(
                                title = "Background Video & Audio Play",
                                checked = uiState.backgroundPlayEnabled,
                                enabled = true,
                                onCheckedChange = onToggleBackgroundPlay
                            )

                            HorizontalDivider(color = palette.divider, thickness = 0.5.dp)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(onClick = onForceRefreshFilters)
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Force Refresh Filter Lists Now",
                                        color = palette.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "${uiState.loadedListCount} lists · $lastUpdatedLabel",
                                        color = palette.textSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                Text(
                                    text = "↻",
                                    color = palette.braveOrange,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .padding(start = 12.dp)
                                        .rotate(if (uiState.updating) spinDegrees else 0f)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ShieldSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalBravePalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = if (enabled) palette.textPrimary else palette.textSecondary,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        Switch(
            checked = checked && enabled,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.braveOrange,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.toolbarSurface
            )
        )
    }
}
