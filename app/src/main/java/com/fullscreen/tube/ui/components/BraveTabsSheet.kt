package com.fullscreen.tube.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.browser.BrowserTab

private val TabSwitcherBg = Color(0xFF14161A)
private val TabSwitcherPill = Color(0xFF252830)
private val TabSwitcherPillActive = Color(0xFF353945)
private val TabActiveHeader = Color(0xFFB4C6FC)
private val TabInactiveHeader = Color(0xFF2A2E37)

@Composable
internal fun BraveTabsSheet(
    tabs: List<BrowserTab>,
    activeTabId: String,
    initialPrivateFilter: Boolean,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: (isPrivate: Boolean) -> Unit,
    onCloseAll: (isPrivate: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var showingPrivate by remember(initialPrivateFilter) { mutableStateOf(initialPrivateFilter) }
    var tabSearchQuery by remember { mutableStateOf("") }
    var overflowOpen by remember { mutableStateOf(false) }

    val normalTabs = remember(tabs) { tabs.filter { !it.isPrivate } }
    val privateTabs = remember(tabs) { tabs.filter { it.isPrivate } }
    val baseTabs = if (showingPrivate) privateTabs else normalTabs
    val displayedTabs = remember(baseTabs, tabSearchQuery) {
        val q = tabSearchQuery.trim().lowercase()
        if (q.isEmpty()) baseTabs
        else baseTabs.filter { it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TabSwitcherBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp)
                .padding(top = 10.dp, bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top centered segmented switcher pill
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(TabSwitcherPill)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (!showingPrivate) TabSwitcherPillActive else Color.Transparent)
                            .clickable { showingPrivate = false }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .border(1.6.dp, Color(0xFFE5E7EB), RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = normalTabs.size.coerceAtLeast(1).toString(),
                                color = Color(0xFFE5E7EB),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 10.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (showingPrivate) Color(0xFF4C3575) else Color.Transparent)
                            .clickable { showingPrivate = true }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        BravePrivateMaskIcon(
                            tint = Color(0xFFE5E7EB),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Full-width pill search bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(TabSwitcherPill)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (tabSearchQuery.isEmpty()) {
                        Text(
                            text = "Search your tabs",
                            color = Color(0xFF9AA0A6),
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = tabSearchQuery,
                        onValueChange = { tabSearchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color(0xFFF3F4F6), fontSize = 14.sp),
                        cursorBrush = SolidColor(TabActiveHeader),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (tabSearchQuery.isNotEmpty()) {
                    Text(
                        text = "×",
                        color = Color(0xFF9AA0A6),
                        fontSize = 18.sp,
                        modifier = Modifier
                            .clickable { tabSearchQuery = "" }
                            .padding(start = 8.dp)
                    )
                }
            }

            if (displayedTabs.isEmpty()) {
                Surface(
                    color = TabSwitcherPill,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNewTab(showingPrivate) }
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BravePrivateMaskIcon(
                            tint = if (showingPrivate) Color(0xFFB388FF) else TabActiveHeader,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = if (showingPrivate) "No Private Tabs Open" else "No Matching Tabs",
                            color = Color(0xFFF3F4F6),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Tap + below to open a tab",
                            color = Color(0xFF9AA0A6),
                            fontSize = 12.sp
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(displayedTabs, key = { it.id }) { tab ->
                        val isActive = tab.id == activeTabId
                        val headerBg = if (isActive) TabActiveHeader else TabInactiveHeader
                        val headerFg = if (isActive) TabSwitcherBg else Color(0xFFE5E7EB)
                        val monogram = tab.title.take(1).uppercase()

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.78f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(TabSwitcherPill)
                                .then(
                                    if (isActive) {
                                        Modifier.border(1.5.dp, TabActiveHeader, RoundedCornerShape(16.dp))
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { onSelectTab(tab.id) }
                        ) {
                            // 34.dp card header
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp)
                                    .background(headerBg)
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (tab.url.contains("youtube.com", ignoreCase = true)) {
                                                Color(0xFFFF0033)
                                            } else {
                                                Color(0xFFFF5500)
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (tab.url.contains("youtube.com", ignoreCase = true)) "▶" else monogram,
                                        color = Color.White,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = tab.title,
                                    color = headerFg,
                                    fontSize = 12.sp,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "×",
                                    color = headerFg,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onCloseTab(tab.id) }
                                        .padding(horizontal = 2.dp)
                                )
                            }

                            // Card body: live WebView thumbnail or Brave skeleton placeholder
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xFF1D2027))
                            ) {
                                val bmp = tab.thumbnail
                                val tabStatus = when {
                                    tab.isLoading -> "Loading"
                                    tab.isPlaying -> "Playing"
                                    tab.isNewTab -> "New tab"
                                    else -> "Ready"
                                }
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = tab.title,
                                        contentScale = ContentScale.Crop,
                                        alignment = Alignment.TopCenter,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(14.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFF2B2F3A))
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(14.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFF2B2F3A))
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.62f)
                                                .height(14.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFF2B2F3A))
                                        )
                                    }
                                }
                                Text(
                                    text = tabStatus,
                                    color = if (tab.isPlaying) Color(0xFF9FE2B0) else Color(0xFFE5E7EB),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xCC14161A))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom floating action bar: + New Tab squircle & overflow menu
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TabActiveHeader)
                    .clickable { onNewTab(showingPrivate) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+",
                    color = TabSwitcherBg,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Normal
                )
            }

            Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable { overflowOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "⋮",
                        color = Color(0xFFE5E7EB),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                DropdownMenu(
                    expanded = overflowOpen,
                    onDismissRequest = { overflowOpen = false },
                    modifier = Modifier
                        .background(TabSwitcherPill)
                        .width(190.dp)
                ) {
                    DropdownMenuItem(
                        text = { Text("New Private tab", color = Color(0xFFF3F4F6)) },
                        onClick = {
                            overflowOpen = false
                            onNewTab(true)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Close all tabs", color = Color(0xFFFF6B3D)) },
                        onClick = {
                            overflowOpen = false
                            onCloseAll(showingPrivate)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Back to browser", color = Color(0xFF9AA0A6)) },
                        onClick = {
                            overflowOpen = false
                            onDismiss()
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun BravePrivateMaskIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val mask = Path().apply {
            moveTo(w * 0.12f, h * 0.28f)
            lineTo(w * 0.88f, h * 0.28f)
            lineTo(w * 0.94f, h * 0.54f)
            cubicTo(w * 0.92f, h * 0.76f, w * 0.70f, h * 0.80f, w * 0.56f, h * 0.66f)
            lineTo(w * 0.50f, h * 0.58f)
            lineTo(w * 0.44f, h * 0.66f)
            cubicTo(w * 0.30f, h * 0.80f, w * 0.08f, h * 0.76f, w * 0.06f, h * 0.54f)
            close()
        }
        drawPath(mask, color = tint, style = Fill)
        drawCircle(
            color = Color(0xFF1E192B),
            radius = w * 0.11f,
            center = Offset(w * 0.32f, h * 0.52f)
        )
        drawCircle(
            color = Color(0xFF1E192B),
            radius = w * 0.11f,
            center = Offset(w * 0.68f, h * 0.52f)
        )
    }
}
