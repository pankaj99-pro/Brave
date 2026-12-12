package com.fullscreen.tube.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun BrowserFeedScreen(
    onHome: () -> Unit,
    onSearch: () -> Unit,
    onOpenApps: () -> Unit,
    onBrowseYouTube: () -> Unit
) {
    var selectedTab by remember { mutableStateOf("For you") }
    var selectedCategory by remember { mutableStateOf("All") }
    val categories = listOf("All", "Food", "Entertainment", "Art", "Productivity")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrowserCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("For you", "News").forEach { tab ->
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectedTab = tab },
                        color = if (selectedTab == tab) BravePurpleLight else Color.White,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            tab,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                            color = if (selectedTab == tab) BravePurple else BrowserMuted,
                            fontSize = 13.sp,
                            fontWeight = if (selectedTab == tab) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                BrowserGlyph(
                    BrowserGlyph.Bookmark,
                    tint = BrowserInk,
                    modifier = Modifier.size(19.dp),
                    description = "Bookmarks are unavailable"
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            categories.forEach { category ->
                Surface(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { selectedCategory = category },
                    color = if (selectedCategory == category) BravePurpleLight else Color.White,
                    shape = CircleShape
                ) {
                    Text(
                        category,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        color = if (selectedCategory == category) BravePurple else BrowserMuted,
                        fontSize = 12.sp
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = Color.White,
                shadowElevation = 2.dp
            ) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        Color(0xFFDCD2FF),
                                        Color(0xFFE8E8F4),
                                        Color(0xFFD2E7E1)
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.78f)),
                            contentAlignment = Alignment.Center
                        ) {
                            BrowserGlyph(
                                BrowserGlyph.Feed,
                                modifier = Modifier.size(28.dp),
                                tint = BravePurple,
                                description = null
                            )
                        }
                    }
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            if (selectedTab == "News") "News feed unavailable" else "Your feed is ready when you are",
                            color = BrowserInk,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "BraveO doesn't have a news provider connected, so it won't invent stories. " +
                                "You can still browse YouTube or search the web.",
                            modifier = Modifier.padding(top = 7.dp),
                            color = BrowserMuted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Text(
                            "Open YouTube",
                            modifier = Modifier
                                .padding(top = 14.dp)
                                .clip(CircleShape)
                                .background(BravePurpleLight)
                                .clickable(onClick = onBrowseYouTube)
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            color = BravePurple,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Showing: $selectedCategory",
                color = BrowserMuted,
                fontSize = 12.sp
            )
        }

        BrowserBottomNavigation(
            selected = HomeNavigationItem.Discover,
            onHome = onHome,
            onSearch = onSearch,
            onDiscover = {},
            onTabs = {},
            onApps = onOpenApps
        )
    }
}
