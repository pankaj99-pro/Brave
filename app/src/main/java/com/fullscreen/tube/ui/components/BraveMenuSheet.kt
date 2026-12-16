package com.fullscreen.tube.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.browser.HistoryEntry
import com.fullscreen.tube.browser.SearchEngine
import com.fullscreen.tube.browser.extractRegistrableDomain
import com.fullscreen.tube.ui.theme.LocalBravePalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BraveMenuSheet(
    isHomePage: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    darkPremiumMode: Boolean,
    backgroundPlayEnabled: Boolean,
    desktopMode: Boolean,
    videoBadgeLabel: String,
    activeDownloadCount: Int = 0,
    vpnConnected: Boolean = false,
    selectedSearchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    onSelectSearchEngine: (SearchEngine) -> Unit = {},
    onOpenVpn: () -> Unit = {},
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onNewTab: () -> Unit,
    onNewPrivateTab: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenVideoSize: () -> Unit,
    onEnterPip: () -> Unit,
    onToggleDarkPremium: (Boolean) -> Unit,
    onToggleBackgroundPlay: (Boolean) -> Unit,
    onToggleDesktopMode: (Boolean) -> Unit,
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
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!isHomePage) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MenuQuickAction(
                        label = "← Back",
                        enabled = canGoBack,
                        onClick = {
                            onBack()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    MenuQuickAction(
                        label = "Forward →",
                        enabled = canGoForward,
                        onClick = {
                            onForward()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    MenuQuickAction(
                        label = "↻ Reload",
                        enabled = true,
                        onClick = {
                            onReload()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Surface(
                color = palette.cardSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    MenuRowItem("New Tab", onClick = { onNewTab(); onDismiss() })
                    HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
                    MenuRowItem(
                        "New Private Tab",
                        accentColor = Color(0xFFB388FF),
                        onClick = { onNewPrivateTab(); onDismiss() }
                    )
                    HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
                    MenuRowItem("Bookmarks", onClick = { onOpenBookmarks(); onDismiss() })
                    HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
                    MenuRowItem("History", onClick = { onOpenHistory(); onDismiss() })
                    HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
                    MenuRowItem(
                        title = if (activeDownloadCount > 0) "Downloads ($activeDownloadCount active)" else "Downloads",
                        accentColor = if (activeDownloadCount > 0) palette.accentPrimary else palette.textPrimary,
                        onClick = { onOpenDownloads(); onDismiss() }
                    )
                    HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
                    MenuRowItem(
                        title = if (vpnConnected) "BraveO Shield VPN (Connected)" else "BraveO Shield VPN",
                        accentColor = if (vpnConnected) Color(0xFF4CAF50) else palette.accentPrimary,
                        onClick = { onOpenVpn(); onDismiss() }
                    )
                    HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
                    MenuRowItem(
                        "Video Size & Aspect ($videoBadgeLabel)",
                        accentColor = palette.accentPrimary,
                        onClick = { onOpenVideoSize(); onDismiss() }
                    )
                    if (!isHomePage) {
                        HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
                        MenuRowItem("Picture-in-Picture (PiP)", onClick = { onEnterPip(); onDismiss() })
                    }
                }
            }

            Surface(
                color = palette.cardSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    MenuSwitchRow(
                        title = "Dark Premium Mode",
                        checked = darkPremiumMode,
                        onCheckedChange = onToggleDarkPremium
                    )
                    HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
                    MenuSwitchRow(
                        title = "Background Play & Auto-PiP",
                        checked = backgroundPlayEnabled,
                        onCheckedChange = onToggleBackgroundPlay
                    )
                    HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
                    MenuSwitchRow(
                        title = "Desktop Site",
                        checked = desktopMode,
                        onCheckedChange = onToggleDesktopMode
                    )
                    HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Search Engine",
                                color = palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = selectedSearchEngine.displayName,
                                color = palette.accentPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SearchEngine.entries.forEach { engine ->
                                val selected = engine == selectedSearchEngine
                                Surface(
                                    color = if (selected) palette.accentPrimary else palette.sheetSurface,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onSelectSearchEngine(engine) }
                                ) {
                                    Text(
                                        text = engine.displayName,
                                        color = if (selected) Color.White else palette.textSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuQuickAction(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalBravePalette.current
    Surface(
        color = palette.cardSurface,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun MenuRowItem(
    title: String,
    accentColor: Color? = null,
    onClick: () -> Unit
) {
    val palette = LocalBravePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = accentColor ?: palette.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun MenuSwitchRow(
    title: String,
    checked: Boolean,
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
            color = palette.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.accentPrimary,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.toolbarSurface
            )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BraveHistorySheet(
    history: List<HistoryEntry>,
    onOpenUrl: (String) -> Unit,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalBravePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }

    val filtered = remember(history, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) history
        else history.filter { it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }
    }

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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "History (${history.size})",
                    color = palette.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                if (history.isNotEmpty()) {
                    TextButton(onClick = onClearHistory) {
                        Text("Clear", color = palette.braveOrange, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search history", color = palette.textSecondary, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (filtered.isEmpty()) {
                Text(
                    text = if (query.isBlank()) "No browsing history yet." else "No matching history.",
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { "${it.url}_${it.visitedAt}" }) { entry ->
                        val domain = extractRegistrableDomain(entry.url) ?: entry.url
                        Surface(
                            color = palette.cardSurface,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onOpenUrl(entry.url)
                                    onDismiss()
                                }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(
                                    text = entry.title,
                                    color = palette.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = domain,
                                    color = palette.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
