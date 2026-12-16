package com.fullscreen.tube.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.ui.theme.LocalBravePalette
import io.braveo.ui.icons.BraveIcons

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BraveBottomBar(
    isBookmarked: Boolean,
    tabCount: Int,
    canGoBack: Boolean = false,
    canGoForward: Boolean = false,
    activeDownloadCount: Int = 0,
    onBackClick: () -> Unit = {},
    onForwardClick: () -> Unit = {},
    onHomeClick: () -> Unit,
    onBookmarkClick: () -> Unit,
    onBookmarkLongClick: () -> Unit,
    onSearchClick: () -> Unit,
    onTabsClick: () -> Unit,
    onDownloadsClick: () -> Unit = {},
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalBravePalette.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.toolbarSurface)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            // 1. Back
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(enabled = canGoBack, onClick = onBackClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = BraveIcons.Back,
                    contentDescription = "Back",
                    tint = if (canGoBack) palette.textPrimary else palette.textSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp)
                )
            }

            // 2. Forward
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(enabled = canGoForward, onClick = onForwardClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = BraveIcons.Forward,
                    contentDescription = "Forward",
                    tint = if (canGoForward) palette.textPrimary else palette.textSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp)
                )
            }

            // 3. Home / New Tab
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = onHomeClick,
                        onLongClick = onBookmarkLongClick
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = BraveIcons.Home,
                    contentDescription = "Home",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }

            // 4. Bookmark / Search (tap toggles bookmark, long-press opens search)
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = onBookmarkClick,
                        onLongClick = onSearchClick
                    ),
                contentAlignment = Alignment.Center
            ) {
                BraveBookmarkRibbonIcon(
                    filled = isBookmarked,
                    tint = if (isBookmarked) palette.braveOrange else palette.textPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }

            // 5. Tabs [ N ] with animated count
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onTabsClick),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .border(1.6.dp, palette.textPrimary, RoundedCornerShape(4.5.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = tabCount.coerceAtLeast(1),
                        transitionSpec = {
                            (scaleIn(tween(150)) + fadeIn(tween(150))) togetherWith fadeOut(tween(100))
                        },
                        label = "tabCountAnim"
                    ) { count ->
                        Text(
                            text = if (count > 99) "99" else count.toString(),
                            color = palette.textPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 10.sp
                        )
                    }
                }
            }

            // 6. Downloads (with active badge)
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDownloadsClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = BraveIcons.Download,
                    contentDescription = "Downloads",
                    tint = if (activeDownloadCount > 0) palette.accentPrimary else palette.textPrimary,
                    modifier = Modifier.size(19.dp)
                )
                if (activeDownloadCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .background(palette.accentPrimary, CircleShape)
                            .padding(horizontal = 3.5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = activeDownloadCount.toString(),
                            color = Color.White,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // 7. 3 Dots Menu
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onMenuClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = BraveIcons.Menu,
                    contentDescription = "Browser Menu",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun BraveBookmarkRibbonIcon(filled: Boolean, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.24f, h * 0.16f)
            lineTo(w * 0.76f, h * 0.16f)
            lineTo(w * 0.76f, h * 0.86f)
            lineTo(w * 0.50f, h * 0.66f)
            lineTo(w * 0.24f, h * 0.86f)
            close()
        }
        drawPath(
            path = path,
            color = tint,
            style = if (filled) Fill else Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
