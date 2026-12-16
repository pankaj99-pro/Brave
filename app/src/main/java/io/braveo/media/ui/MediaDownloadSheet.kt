/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Material 3 format & quality selection bottom sheet.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.ui.components.formatDownloadBytes
import com.fullscreen.tube.ui.theme.LocalBravePalette
import io.braveo.media.download.MediaMuxerPipeline
import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaQualityCatalog
import io.braveo.media.model.MediaQualityOption
import io.braveo.media.model.MediaSource

private enum class MediaSheetTab(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio")
}

internal fun filterValidatedOptions(
    options: List<MediaQualityOption>,
    muxerPipeline: MediaMuxerPipeline
): List<MediaQualityOption> = options.filter { option ->
    if (!option.requiresMuxing) {
        true
    } else {
        muxerPipeline.isFormatSupported(
            videoMime = option.videoFormat?.mimeType,
            audioMime = option.audioFormat?.mimeType,
            requestedContainer = option.container
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaDownloadSheet(
    detectionResult: MediaDetectionResult,
    catalog: MediaQualityCatalog,
    muxerPipeline: MediaMuxerPipeline = remember { MediaMuxerPipeline() },
    onSelectOption: (MediaQualityOption) -> Unit,
    onDismiss: () -> Unit
) {
    if (detectionResult.status != MediaDownloadStatus.SUPPORTED) {
        return
    }

    val palette = LocalBravePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember {
        mutableStateOf(
            if (catalog.videoOptions.isNotEmpty()) MediaSheetTab.VIDEO else MediaSheetTab.AUDIO
        )
    }

    val validatedVideo = remember(catalog.videoOptions) {
        filterValidatedOptions(catalog.videoOptions, muxerPipeline)
    }
    val validatedAudio = remember(catalog.audioOptions) {
        filterValidatedOptions(catalog.audioOptions, muxerPipeline)
    }
    val visibleOptions = if (selectedTab == MediaSheetTab.VIDEO) validatedVideo else validatedAudio
    val isYouTube = detectionResult.source is MediaSource.YouTube

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF14161A),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = detectionResult.metadata.title?.takeIf { it.isNotBlank() } ?: "Download media",
                        color = palette.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isYouTube) {
                        Surface(
                            color = Color(0xFFFF0033).copy(alpha = 0.2f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "YouTube",
                                color = Color(0xFFFF4D6D),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Close", color = palette.accentPrimary)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MediaSheetTab.entries.forEach { tab ->
                    val active = tab == selectedTab
                    Surface(
                        color = if (active) palette.accentPrimary else palette.cardSurface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedTab = tab }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.label,
                                color = if (active) Color.White else palette.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.divider)

            if (visibleOptions.isEmpty()) {
                Text(
                    text = "No validated ${selectedTab.label.lowercase()} formats available",
                    color = palette.textSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 18.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = visibleOptions,
                        key = { index, option -> "${selectedTab.name}_${index}_${option.id}" }
                    ) { _, option ->
                        MediaQualityOptionRow(
                            option = option,
                            onClick = { onSelectOption(option) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaQualityOptionRow(
    option: MediaQualityOption,
    onClick: () -> Unit
) {
    val palette = LocalBravePalette.current
    val sizeLabel = option.estimatedBytes?.takeIf { it > 0L }?.let { formatDownloadBytes(it) } ?: "Size unknown"
    val codecLabel = option.codecSummary?.takeIf { it.isNotBlank() } ?: option.container?.uppercase() ?: ""
    val subtitle = listOfNotNull(
        codecLabel.takeIf { it.isNotBlank() },
        sizeLabel
    ).joinToString(" • ")

    Surface(
        color = palette.cardSurface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = option.label,
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    color = palette.textSecondary,
                    fontSize = 12.sp
                )
            }
            Text(
                text = "Download",
                color = palette.accentPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
