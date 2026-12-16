package com.fullscreen.tube.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.browser.VideoAspectRatio
import com.fullscreen.tube.browser.VideoPreset
import com.fullscreen.tube.browser.VideoSizeConfig
import com.fullscreen.tube.ui.theme.LocalBravePalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoSizeCustomizerSheet(
    config: VideoSizeConfig,
    isFullscreenAvailable: Boolean,
    onSelectPreset: (VideoPreset) -> Unit,
    onScaleChange: (Float) -> Unit,
    onSelectAspectRatio: (VideoAspectRatio) -> Unit,
    onPinchZoomToggle: (Boolean) -> Unit,
    onEnterTrueFullscreen: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalBravePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Video Size & Cinema Mode",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "GPU-accelerated CSS transform · Zero reflow",
                        color = palette.textSecondary,
                        fontSize = 12.sp
                    )
                }
                TextButton(onClick = onReset) {
                    Text("Reset", color = palette.braveOrange, fontWeight = FontWeight.SemiBold)
                }
            }

            // Quick Preset Chips
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Quick Presets",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoPreset.entries.forEach { preset ->
                        val selected = config.preset == preset
                        PresetChip(
                            label = preset.label,
                            selected = selected,
                            onClick = { onSelectPreset(preset) }
                        )
                    }
                    if (isFullscreenAvailable) {
                        PresetChip(
                            label = "True Fullscreen",
                            selected = false,
                            onClick = {
                                onEnterTrueFullscreen()
                                onDismiss()
                            }
                        )
                    }
                }
            }

            // Fine-Tune Scale Slider (50% - 200%)
            Surface(
                color = palette.cardSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Video Scale",
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${(config.scale * 100).toInt()}%",
                            color = palette.braveOrange,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = config.scale.coerceIn(0.50f, 2.00f),
                        onValueChange = onScaleChange,
                        valueRange = 0.50f..2.00f,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.braveOrange,
                            activeTrackColor = palette.braveOrange,
                            inactiveTrackColor = palette.toolbarSurface
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("50%", color = palette.textSecondary, fontSize = 11.sp)
                        Text("100%", color = palette.textSecondary, fontSize = 11.sp)
                        Text("200%", color = palette.textSecondary, fontSize = 11.sp)
                    }
                }
            }

            // Aspect Ratio Override Chips
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Aspect Ratio Override",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoAspectRatio.entries.forEach { ratio ->
                        PresetChip(
                            label = ratio.label,
                            selected = config.aspectRatio == ratio,
                            onClick = { onSelectAspectRatio(ratio) }
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.divider, thickness = 0.5.dp)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Pinch-to-Zoom on Video",
                        color = palette.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Two-finger zoom directly on the HTML5 player",
                        color = palette.textSecondary,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = config.pinchZoomEnabled,
                    onCheckedChange = onPinchZoomToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = palette.braveOrange,
                        uncheckedThumbColor = palette.textSecondary,
                        uncheckedTrackColor = palette.cardSurface
                    )
                )
            }
        }
    }
}

@Composable
private fun PresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalBravePalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) palette.braveOrange.copy(alpha = 0.16f) else palette.cardSurface)
            .border(
                width = 1.dp,
                color = if (selected) palette.braveOrange else palette.divider,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) palette.braveOrange else palette.textPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}
