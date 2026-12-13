package com.fullscreen.tube.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserAppsSheet(
    onDismiss: () -> Unit,
    onSearchService: (String) -> Unit,
    blockingEnabled: Boolean,
    filtersReady: Boolean,
    filtersUpdating: Boolean,
    filterStatus: String,
    loadedListCount: Int,
    blockedRequestCount: Long,
    onBlockingEnabledChange: (Boolean) -> Unit,
    onRefreshFilters: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        contentColor = BrowserInk,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Surface(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .width(38.dp)
                    .height(4.dp),
                color = Color(0xFFE0DFE5),
                shape = CircleShape
            ) {}
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                UnavailableIcon(BrowserGlyph.Settings, "Settings unavailable")
                Text(
                    "Quick access",
                    color = BrowserInk,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                UnavailableIcon(BrowserGlyph.Gift, "Rewards unavailable")
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = BravePurpleLight
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 17.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "BraveO shortcuts",
                            color = BrowserInk,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Search services and useful pages",
                            modifier = Modifier.padding(top = 3.dp),
                            color = BrowserMuted,
                            fontSize = 12.sp
                        )
                    }
                    BrowserGlyph(
                        BrowserGlyph.Chevron,
                        tint = BravePurple,
                        description = null
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFFF4F3F7)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Content filtering",
                                color = BrowserInk,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                filterStatus,
                                modifier = Modifier.padding(top = 3.dp),
                                color = BrowserMuted,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = blockingEnabled,
                            onCheckedChange = onBlockingEnabledChange
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (filtersReady) {
                                "$loadedListCount lists · $blockedRequestCount requests blocked"
                            } else {
                                "Filtering becomes active when lists are available"
                            },
                            modifier = Modifier.weight(1f),
                            color = BrowserMuted,
                            fontSize = 11.sp
                        )
                        TextButton(
                            onClick = onRefreshFilters,
                            enabled = !filtersUpdating
                        ) {
                            Text(if (filtersUpdating) "Updating" else "Refresh")
                        }
                    }
                    Text(
                        "Third-party cookies are also disabled. YouTube ads may still appear; playback endpoints are not blanket-blocked.",
                        modifier = Modifier.padding(top = 2.dp),
                        color = BrowserMuted,
                        fontSize = 10.sp,
                        lineHeight = 14.sp
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 15.dp, bottom = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DisabledQuickFeature(
                    BrowserGlyph.Downloads,
                    "Downloads",
                    Modifier.weight(1f)
                )
                DisabledQuickFeature(
                    BrowserGlyph.History,
                    "History",
                    Modifier.weight(1f)
                )
                DisabledQuickFeature(
                    BrowserGlyph.Bookmark,
                    "Bookmarks",
                    Modifier.weight(1f)
                )
            }

            Text(
                "Services",
                modifier = Modifier.padding(top = 13.dp, bottom = 10.dp),
                color = BrowserInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ServiceShortcut(
                    BrowserGlyph.Image,
                    "Image",
                    Color(0xFFE8F6FB),
                    Modifier.weight(1f)
                ) { onSearchService("image search") }
                ServiceShortcut(
                    BrowserGlyph.Movie,
                    "Movie",
                    Color(0xFFFFF4D6),
                    Modifier.weight(1f)
                ) { onSearchService("movies") }
                ServiceShortcut(
                    BrowserGlyph.Music,
                    "Music",
                    Color(0xFFFFE9E1),
                    Modifier.weight(1f)
                ) { onSearchService("music") }
                ServiceShortcut(
                    BrowserGlyph.Sport,
                    "Sport",
                    Color(0xFFE5F5EA),
                    Modifier.weight(1f)
                ) { onSearchService("sports") }
            }

            Text(
                "Service shortcuts open a web search. Downloads, history, and bookmarks are not available yet.",
                modifier = Modifier.padding(top = 11.dp, bottom = 4.dp),
                color = BrowserMuted,
                style = MaterialTheme.typography.labelSmall,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun UnavailableIcon(glyph: BrowserGlyph, description: String) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color(0xFFF4F3F7)),
        contentAlignment = Alignment.Center
    ) {
        BrowserGlyph(glyph, modifier = Modifier.size(19.dp), tint = Color(0xFFAAA8B1), description = description)
    }
}

@Composable
private fun DisabledQuickFeature(glyph: BrowserGlyph, label: String, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFF8F7FA))
            .padding(vertical = 13.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BrowserGlyph(glyph, modifier = Modifier.size(21.dp), tint = Color(0xFFAAA8B1))
        Text(
            label,
            modifier = Modifier.padding(top = 6.dp),
            color = Color(0xFF93919A),
            fontSize = 11.sp,
            maxLines = 1
        )
        Text("Unavailable", color = Color(0xFFAAA8B1), fontSize = 9.sp)
    }
}

@Composable
private fun ServiceShortcut(
    glyph: BrowserGlyph,
    label: String,
    background: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .clickable(onClick = onClick)
            .background(background)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BrowserGlyph(glyph, modifier = Modifier.size(22.dp), tint = BravePurple)
        Text(
            label,
            modifier = Modifier.padding(top = 6.dp),
            color = BrowserInk,
            fontSize = 10.sp,
            maxLines = 1
        )
    }
}
