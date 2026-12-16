package io.braveo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.ui.theme.BrowserTheme
import io.braveo.ui.icons.BraveIcons

enum class BrowserDestination(val label: String) {
    HOME("Home"),
    TABS("Tabs"),
    BOOKMARKS("Bookmarks"),
    DOWNLOADS("Downloads"),
    SETTINGS("Settings")
}

@Composable
fun BrowserBottomNavigation(
    selectedDestination: BrowserDestination,
    tabCount: Int,
    showTabCount: Boolean,
    activeDownloadCount: Int = 0,
    onSelectDestination: (BrowserDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = BrowserTheme.colors
    val dimens = BrowserTheme.dimensions

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.navigationBarBackground)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(color = colors.divider, thickness = 0.75.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(dimens.bottomNavHeight)
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrowserDestination.entries.forEach { dest ->
                val isSelected = dest == selectedDestination
                val icon = when (dest) {
                    BrowserDestination.HOME -> BraveIcons.Home
                    BrowserDestination.TABS -> BraveIcons.Tabs
                    BrowserDestination.BOOKMARKS -> BraveIcons.Bookmark
                    BrowserDestination.DOWNLOADS -> BraveIcons.Download
                    BrowserDestination.SETTINGS -> BraveIcons.Settings
                }
                val badgeText = when {
                    dest == BrowserDestination.TABS && showTabCount -> tabCount.coerceAtLeast(1).toString()
                    dest == BrowserDestination.DOWNLOADS && activeDownloadCount > 0 -> activeDownloadCount.toString()
                    else -> null
                }

                NavDestinationItem(
                    label = dest.label,
                    icon = icon,
                    selected = isSelected,
                    badgeText = badgeText,
                    onClick = { onSelectDestination(dest) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun NavDestinationItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badgeText: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = BrowserTheme.colors
    val tint = if (selected) colors.navigationSelected else colors.navigationUnselected

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (selected) Modifier.background(BrowserTheme.gradients.navigationSelection)
                else Modifier
            )
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(BrowserTheme.dimensions.navIconSize)
            )
            if (badgeText != null) {
                Box(
                    modifier = Modifier
                        .offset(x = 7.dp, y = (-4).dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(if (selected) colors.primary else colors.surfaceContainerHigh)
                        .border(1.dp, colors.navigationBarBackground, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = badgeText,
                        color = if (selected) colors.onPrimary else colors.onSurface,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
        Text(
            text = label,
            color = tint,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
