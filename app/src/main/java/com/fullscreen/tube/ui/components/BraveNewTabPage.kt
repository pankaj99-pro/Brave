package com.fullscreen.tube.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.browser.AdBlockStats
import com.fullscreen.tube.browser.BookmarkItem
import com.fullscreen.tube.ui.theme.LocalBravePalette
import java.util.Locale

@Composable
internal fun BraveNewTabPage(
    isPrivate: Boolean,
    stats: AdBlockStats,
    pinnedSites: List<BookmarkItem>,
    onOpenUrl: (String) -> Unit,
    onAddSite: (title: String, url: String) -> Unit,
    onOpenCustomize: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalBravePalette.current
    var showAddDialog by remember { mutableStateOf(false) }
    var statsVisible by remember { mutableStateOf(true) }

    val totalBlocked = stats.blockedRequestsCount + stats.heuristicCatchesCount
    val blockedLabel = remember(totalBlocked) {
        if (totalBlocked >= 1000L) String.format(Locale.US, "%.1fK", totalBlocked / 1000f)
        else totalBlocked.toString()
    }
    val bandwidthLabel = remember(stats.estimatedBytesSaved) {
        val bytes = stats.estimatedBytesSaved
        when {
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.0fMB", bytes / (1024f * 1024f))
            bytes >= 1024L -> "${bytes / 1024L}KB"
            else -> "${bytes}B"
        }
    }
    val timeSavedLabel = remember(totalBlocked) {
        val seconds = totalBlocked * 0.05
        when {
            seconds >= 60 -> String.format(Locale.US, "%.0fm", seconds / 60.0)
            else -> String.format(Locale.US, "%.0fs", seconds)
        }
    }

    val frostedCardColor = if (isPrivate) palette.sheetSurface else Color(0xE61E222A)
    val frostedBorder = Color(0xFF343A46)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (isPrivate) {
                    Brush.verticalGradient(listOf(palette.ntpGradientTop, palette.ntpGradientBottom))
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0D1117),
                            Color(0xFF283244),
                            Color(0xFF1E293B),
                            Color(0xFF0B0C0E)
                        )
                    )
                }
            )
    ) {
        if (!isPrivate) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0x44D97757),
                                Color.Transparent
                            ),
                            center = Offset(520f, 540f),
                            radius = 700f
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (isPrivate) {
                Surface(
                    color = frostedCardColor,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, palette.divider, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BravePrivateMaskIcon(
                            tint = palette.accentPrimary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "This is a Private Tab",
                            color = palette.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Private Tabs won't be saved to your history, and cookies/site data are cleared as soon as you close all Private Tabs — while Brave Shields continue blocking ads and trackers.",
                            color = palette.textSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                // Top Frosted Privacy Stats Card
                Surface(
                    color = frostedCardColor,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, frostedBorder, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BraveLogoIcon(modifier = Modifier.size(15.dp))
                                Text(
                                    text = "Privacy Stats",
                                    color = Color(0xFFF3F4F6),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = if (statsVisible) "⊘" else "◎",
                                color = Color(0xFF9AA0A6),
                                fontSize = 14.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { statsVisible = !statsVisible }
                                    .padding(4.dp)
                            )
                        }
                        if (statsVisible) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                PrivacyStatColumn(
                                    value = blockedLabel,
                                    label = "Trackers & Ads\nBlocked",
                                    accent = Color(0xFFFF6B3D),
                                    modifier = Modifier.weight(1f)
                                )
                                PrivacyStatColumn(
                                    value = bandwidthLabel,
                                    label = "Est. Data\nSaved",
                                    accent = Color(0xFF7AA2F7),
                                    modifier = Modifier.weight(1f)
                                )
                                PrivacyStatColumn(
                                    value = timeSavedLabel,
                                    label = "Est. Time\nSaved",
                                    accent = Color(0xFFF3F4F6),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Second Frosted Shortcuts Card (4-column circular 48.dp icons)
            Surface(
                color = frostedCardColor,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, frostedBorder, RoundedCornerShape(16.dp))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val allTiles = pinnedSites.map { item ->
                        val badge = when {
                            item.url.contains("music.youtube.com", ignoreCase = true) -> "◉"
                            item.url.contains("youtube.com", ignoreCase = true) -> "▶"
                            else -> item.title.take(2).uppercase()
                        }
                        val tint = when {
                            item.url.contains("youtube.com", ignoreCase = true) -> Color(0xFFFF0033)
                            item.url.contains("google.com", ignoreCase = true) -> Color(0xFF7AA2F7)
                            else -> Color(0xFFF3F4F6)
                        }
                        Triple(item.title, item.url, badge to tint)
                    } + listOf(Triple("Add new", "", "+" to Color(0xFFF3F4F6)))

                    allTiles.chunked(4).forEach { rowTiles ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowTiles.forEach { (title, siteUrl, badgeAndTint) ->
                                val (badge, tint) = badgeAndTint
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            if (siteUrl.isBlank()) {
                                                showAddDialog = true
                                            } else {
                                                onOpenUrl(siteUrl)
                                            }
                                        }
                                        .padding(vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF2A2E37)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = badge,
                                            color = tint,
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = title,
                                        color = Color(0xFFE5E7EB),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                            repeat(4 - rowTiles.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isPrivate) {
                    Text(
                        text = "Photo by David Becker",
                        color = Color(0xFFD1D5DB),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Spacer(modifier = Modifier.size(1.dp))
                }
                Surface(
                    color = Color(0xCC22252C),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .border(0.5.dp, frostedBorder, RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenCustomize)
                ) {
                    Text(
                        text = "Customize",
                        color = Color(0xFFD1D5DB),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        var title by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = palette.sheetSurface,
            title = { Text("Add Top Site", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("URL (e.g. https://reddit.com)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleanUrl = url.trim()
                        if (cleanUrl.isNotEmpty()) {
                            onAddSite(title.trim().ifEmpty { cleanUrl }, cleanUrl)
                        }
                        showAddDialog = false
                    }
                ) {
                    Text("Add", color = palette.accentPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun PrivacyStatColumn(
    value: String,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = value,
            color = accent,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            color = Color(0xFFD1D5DB),
            fontSize = 11.sp,
            lineHeight = 14.sp,
            textAlign = TextAlign.Center
        )
    }
}
