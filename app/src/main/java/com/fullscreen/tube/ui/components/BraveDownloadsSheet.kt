package com.fullscreen.tube.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import io.braveo.ui.components.BraveActionIcon
import io.braveo.ui.icons.BraveIcons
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
import com.fullscreen.tube.browser.download.DownloadCategory
import com.fullscreen.tube.browser.download.DownloadItem
import com.fullscreen.tube.browser.download.DownloadStatus
import com.fullscreen.tube.browser.download.LongPressTarget
import com.fullscreen.tube.ui.theme.LocalBravePalette
import java.util.Locale

internal enum class DownloadFilterTab(val label: String) {
    DOWNLOADING("Downloading"),
    COMPLETED("Completed"),
    PAUSED("Paused"),
    FAILED("Failed")
}

internal fun formatDownloadBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BraveDownloadsSheet(
    downloads: List<DownloadItem>,
    onOpenItem: (DownloadItem) -> Unit,
    onCancelItem: (String) -> Unit,
    onRetryItem: (String) -> Unit,
    onDeleteItem: (String) -> Unit,
    onResumeItem: (String) -> Unit = {},
    onPauseItem: (String) -> Unit = {},
    onShareItem: (DownloadItem) -> Unit = {},
    onDismiss: () -> Unit
) {
    val palette = LocalBravePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableStateOf(DownloadFilterTab.DOWNLOADING) }

    val filtered = remember(downloads, selectedTab) {
        when (selectedTab) {
            DownloadFilterTab.DOWNLOADING -> downloads.filter { it.status.isActive }
            DownloadFilterTab.COMPLETED -> downloads.filter { it.status == DownloadStatus.COMPLETED }
            DownloadFilterTab.PAUSED -> downloads.filter { it.status == DownloadStatus.PAUSED }
            DownloadFilterTab.FAILED -> downloads.filter {
                it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELED
            }
        }
    }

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
                Text(
                    text = "Downloads (${downloads.size})",
                    color = palette.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                BraveActionIcon(
                    icon = BraveIcons.Close,
                    contentDescription = "Close downloads",
                    onClick = onDismiss,
                    size = 34.dp,
                    iconSize = 16.dp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DownloadFilterTab.entries.forEach { tab ->
                    val active = tab == selectedTab
                    val count = when (tab) {
                        DownloadFilterTab.DOWNLOADING -> downloads.count { it.status.isActive }
                        DownloadFilterTab.COMPLETED -> downloads.count { it.status == DownloadStatus.COMPLETED }
                        DownloadFilterTab.PAUSED -> downloads.count { it.status == DownloadStatus.PAUSED }
                        DownloadFilterTab.FAILED -> downloads.count {
                            it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELED
                        }
                    }
                    val tabLabel = if (count > 0) "${tab.label} ($count)" else tab.label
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
                                text = tabLabel,
                                color = if (active) Color.White else palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.divider)

            if (filtered.isEmpty()) {
                Text(
                    text = "No downloads in ${selectedTab.label.lowercase()}",
                    color = palette.textSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        DownloadRowCard(
                            item = item,
                            onOpen = { onOpenItem(item) },
                            onShare = { onShareItem(item) },
                            onPause = { onPauseItem(item.id) },
                            onResume = { onResumeItem(item.id) },
                            onCancel = { onCancelItem(item.id) },
                            onRetry = {
                                onRetryItem(item.id)
                                selectedTab = DownloadFilterTab.DOWNLOADING
                            },
                            onDelete = { onDeleteItem(item.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadRowCard(
    item: DownloadItem,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalBravePalette.current
    val sizeText = if (item.totalBytes != null && item.totalBytes > 0L) {
        "${formatDownloadBytes(item.downloadedBytes)} / ${formatDownloadBytes(item.totalBytes)}"
    } else {
        formatDownloadBytes(item.downloadedBytes)
    }
    val percent = if (item.totalBytes != null && item.totalBytes > 0L) {
        ((item.downloadedBytes * 100L) / item.totalBytes).toInt().coerceIn(0, 100)
    } else {
        null
    }
    val statusText = when (item.status) {
        DownloadStatus.QUEUED -> "Queued • $sizeText"
        DownloadStatus.DOWNLOADING -> if (percent != null) {
            "Downloading $percent% • $sizeText"
        } else {
            "Downloading • $sizeText"
        }
        DownloadStatus.MUXING -> "Muxing video & audio… • $sizeText"
        DownloadStatus.SAVING -> "Saving to device… • $sizeText"
        DownloadStatus.PAUSED -> "Paused • $sizeText"
        DownloadStatus.COMPLETED -> "Completed • $sizeText"
        DownloadStatus.FAILED -> "${item.errorMessage ?: "Failed"} • $sizeText"
        DownloadStatus.CANCELED -> "Canceled • $sizeText"
    }

    Surface(
        color = palette.cardSurface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.fileName,
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!item.qualityLabel.isNullOrBlank()) {
                    Surface(
                        color = palette.accentPrimary.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            text = item.qualityLabel,
                            color = palette.accentPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (item.status.isActive) {
                val total = item.totalBytes
                if (item.status != DownloadStatus.MUXING &&
                    item.status != DownloadStatus.SAVING &&
                    total != null &&
                    total > 0L
                ) {
                    LinearProgressIndicator(
                        progress = { (item.downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                        color = palette.accentPrimary,
                        trackColor = palette.divider,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(
                        color = palette.accentPrimary,
                        trackColor = palette.divider,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Text(
                text = statusText,
                color = if (item.status == DownloadStatus.FAILED) Color(0xFFFF6B6B) else palette.textSecondary,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.status == DownloadStatus.COMPLETED && !item.localUri.isNullOrBlank()) {
                    BraveActionIcon(
                        icon = BraveIcons.OpenInNew,
                        contentDescription = "Open file",
                        onClick = onOpen,
                        active = true,
                        size = 34.dp,
                        iconSize = 16.dp
                    )
                    BraveActionIcon(
                        icon = BraveIcons.Share,
                        contentDescription = "Share file",
                        onClick = onShare,
                        size = 34.dp,
                        iconSize = 16.dp
                    )
                }
                if (item.status == DownloadStatus.PAUSED) {
                    BraveActionIcon(
                        icon = BraveIcons.PlayArrow,
                        contentDescription = "Resume download",
                        onClick = onResume,
                        active = true,
                        size = 34.dp,
                        iconSize = 16.dp
                    )
                }
                if (item.status.isActive) {
                    BraveActionIcon(
                        icon = BraveIcons.Pause,
                        contentDescription = "Pause download",
                        onClick = onPause,
                        size = 34.dp,
                        iconSize = 16.dp
                    )
                    BraveActionIcon(
                        icon = BraveIcons.Close,
                        contentDescription = "Cancel download",
                        onClick = onCancel,
                        contentColor = Color(0xFFFF9500),
                        size = 34.dp,
                        iconSize = 16.dp
                    )
                }
                if (item.status == DownloadStatus.FAILED || item.status == DownloadStatus.CANCELED) {
                    BraveActionIcon(
                        icon = BraveIcons.Refresh,
                        contentDescription = "Retry download",
                        onClick = onRetry,
                        active = true,
                        size = 34.dp,
                        iconSize = 16.dp
                    )
                }
                BraveActionIcon(
                    icon = BraveIcons.Delete,
                    contentDescription = "Delete download",
                    onClick = onDelete,
                    contentColor = palette.textSecondary,
                    size = 34.dp,
                    iconSize = 16.dp
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BraveLongPressActionSheet(
    target: LongPressTarget,
    onDownloadImage: (String) -> Unit,
    onDownloadLink: (String) -> Unit,
    onOpenInNewTab: (String) -> Unit,
    onCopyLink: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalBravePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val primaryUrl = target.linkUrl ?: target.imageUrl ?: return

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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = primaryUrl,
                color = palette.textSecondary,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 4.dp)
            )
            HorizontalDivider(color = palette.divider)

            if (!target.imageUrl.isNullOrBlank()) {
                LongPressSheetAction("Download image") {
                    onDownloadImage(target.imageUrl)
                    onDismiss()
                }
            }
            if (!target.linkUrl.isNullOrBlank()) {
                LongPressSheetAction("Download link") {
                    onDownloadLink(target.linkUrl)
                    onDismiss()
                }
                LongPressSheetAction("Open in new tab") {
                    onOpenInNewTab(target.linkUrl)
                    onDismiss()
                }
            }
            LongPressSheetAction("Copy link") {
                onCopyLink(primaryUrl)
                onDismiss()
            }
        }
    }
}

@Composable
private fun LongPressSheetAction(
    label: String,
    onClick: () -> Unit
) {
    val palette = LocalBravePalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.cardSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = label,
            color = palette.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
