package com.fullscreen.tube.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalFocusManager

@Composable
internal fun BrowserHomeScreen(
    searchValue: String,
    onSearchValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenFeed: () -> Unit,
    onOpenApps: () -> Unit,
    onUnavailable: (String) -> Unit,
    requestSearchFocus: Boolean,
    onSearchFocusHandled: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(requestSearchFocus) {
        if (requestSearchFocus) {
            focusRequester.requestFocus()
            onSearchFocusHandled()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        HomeWallpaper(Modifier.fillMaxSize())

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(com.fullscreen.tube.R.drawable.braveo_logo),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            "BraveO",
                            modifier = Modifier.padding(start = 6.dp),
                            color = Color.White.copy(alpha = 0.84f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        "Your space to explore",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .clickable {
                            onUnavailable("Personalization settings are not available yet.")
                        },
                    contentAlignment = Alignment.Center
                ) {
                    BrowserGlyph(
                        BrowserGlyph.Settings,
                        tint = Color.White,
                        description = "Personalization unavailable"
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Find something interesting.",
                    color = Color.White,
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Search the web or enter an address",
                    modifier = Modifier.padding(top = 5.dp),
                    color = Color.White.copy(alpha = 0.76f),
                    fontSize = 14.sp
                )
            }

            Spacer(Modifier.height(20.dp))

            BrowserSearchField(
                value = searchValue,
                onValueChange = onSearchValueChange,
                onSubmit = {
                    focusManager.clearFocus()
                    onSearch()
                },
                focusRequester = focusRequester,
                placeholder = "Search or enter an address"
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Shortcuts",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "Discover",
                    color = Color.White.copy(alpha = 0.84f),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onOpenFeed)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BrowserShortcutCard(
                    title = "YouTube",
                    subtitle = "Watch videos",
                    glyph = BrowserGlyph.Movie,
                    accent = Color(0xFFB63F67),
                    onClick = { onOpenUrl("https://m.youtube.com/") }
                )
                BrowserShortcutCard(
                    title = "Music",
                    subtitle = "Listen online",
                    glyph = BrowserGlyph.Music,
                    accent = Color(0xFF436D62),
                    onClick = { onOpenUrl("https://music.youtube.com/") }
                )
                BrowserShortcutCard(
                    title = "News",
                    subtitle = "Open Discover",
                    glyph = BrowserGlyph.Feed,
                    accent = Color(0xFF52658C),
                    onClick = onOpenFeed
                )
            }

            Spacer(Modifier.weight(1f))

            BrowserBottomNavigation(
                selected = HomeNavigationItem.Home,
                onHome = {},
                onSearch = { focusRequester.requestFocus() },
                onDiscover = onOpenFeed,
                onTabs = { onUnavailable("Tab management is not available yet.") },
                onApps = onOpenApps
            )
        }
    }
}

@Composable
internal fun BrowserBottomNavigation(
    selected: HomeNavigationItem,
    onHome: () -> Unit,
    onSearch: () -> Unit,
    onDiscover: () -> Unit,
    onTabs: () -> Unit,
    onApps: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 5.dp),
        color = Color.White.copy(alpha = 0.96f),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 7.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            NavigationAction(
                glyph = BrowserGlyph.Home,
                label = "Home",
                selected = selected == HomeNavigationItem.Home,
                enabled = selected != HomeNavigationItem.Home,
                onClick = onHome
            )
            NavigationAction(
                glyph = BrowserGlyph.Search,
                label = "Search",
                selected = selected == HomeNavigationItem.Search,
                onClick = onSearch
            )
            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(BravePurple)
                    .then(
                        if (selected == HomeNavigationItem.Discover) {
                            Modifier
                        } else {
                            Modifier.clickable(onClick = onDiscover)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                BrowserGlyph(
                    BrowserGlyph.Sparkle,
                    modifier = Modifier.size(24.dp),
                    tint = Color.White,
                    description = "Discover feed"
                )
            }
            NavigationAction(
                glyph = BrowserGlyph.Tabs,
                label = "Tabs",
                selected = false,
                enabled = false,
                onClick = onTabs
            )
            NavigationAction(
                glyph = BrowserGlyph.Apps,
                label = "Apps",
                selected = selected == HomeNavigationItem.Apps,
                onClick = onApps
            )
        }
    }
}

@Composable
private fun NavigationAction(
    glyph: BrowserGlyph,
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tint = when {
        !enabled -> Color(0xFFB7B5BF)
        selected -> BravePurple
        else -> Color(0xFF96939E)
    }
    Column(
        modifier = Modifier
            .width(54.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        BrowserGlyph(glyph, modifier = Modifier.size(21.dp), tint = tint)
        Text(label, color = tint, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun HomeWallpaper(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRect(
            Brush.verticalGradient(
                listOf(
                    Color(0xFFB4C6D4),
                    Color(0xFF777E9B),
                    Color(0xFF32344E),
                    Color(0xFF171827)
                )
            )
        )

        val horizon = size.height * 0.49f
        drawRect(
            Brush.verticalGradient(
                colors = listOf(Color(0xFFEEB6A1).copy(alpha = 0.34f), Color.Transparent),
                startY = horizon - size.height * 0.2f,
                endY = horizon + size.height * 0.14f
            ),
            topLeft = Offset(0f, horizon - size.height * 0.2f),
            size = Size(size.width, size.height * 0.34f)
        )

        val buildings = listOf(
            Triple(0.02f, 0.25f, 0.55f),
            Triple(0.12f, 0.17f, 0.37f),
            Triple(0.25f, 0.20f, 0.49f),
            Triple(0.40f, 0.18f, 0.32f),
            Triple(0.53f, 0.22f, 0.59f),
            Triple(0.69f, 0.18f, 0.40f),
            Triple(0.82f, 0.25f, 0.52f)
        )
        buildings.forEachIndexed { index, (left, width, heightFraction) ->
            val top = horizon - size.height * heightFraction * 0.45f
            val buildingWidth = size.width * width
            val buildingHeight = horizon - top + size.height * 0.32f
            val x = size.width * left
            drawRoundRect(
                color = Color(0xFF34384E).copy(alpha = 0.72f),
                topLeft = Offset(x, top),
                size = Size(buildingWidth, buildingHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f)
            )
            val columns = 3
            val rows = 8
            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    val windowX = x + buildingWidth * (0.18f + column * 0.27f)
                    val windowY = top + size.height * (0.035f + row * 0.022f)
                    if ((row + column + index) % 4 != 0) {
                        drawRect(
                            color = Color(0xFFFFD6A0).copy(alpha = 0.28f),
                            topLeft = Offset(windowX, windowY),
                            size = Size(size.width * 0.012f, size.height * 0.009f)
                        )
                    }
                }
            }
        }

        drawRect(
            Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color(0xFF10121D).copy(alpha = 0.72f)),
                startY = size.height * 0.4f,
                endY = size.height
            )
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.06f),
            radius = size.width * 0.48f,
            center = Offset(size.width * 0.86f, size.height * 0.24f),
            style = Stroke(size.width * 0.001f)
        )
    }
}
