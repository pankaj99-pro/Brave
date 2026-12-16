package io.braveo.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.braveo.ui.icons.BraveIcons

/**
 * Theme-aware tonal icon button with spring press feedback, optional live
 * circular progress ring / badge dot, and accessible long-press tooltip.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BraveActionIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 38.dp,
    iconSize: Dp = 18.dp,
    shape: Shape = RoundedCornerShape(12.dp),
    containerColor: Color? = null,
    activeContainerColor: Color? = null,
    contentColor: Color? = null,
    activeContentColor: Color? = null,
    progress: Float? = null,
    indeterminateProgress: Boolean = false,
    completed: Boolean = false,
    badgeCount: Int? = null,
    showBadgeDot: Boolean = false,
    tooltipText: String = contentDescription
) {
    val colorScheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.90f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "actionIconScale"
    )

    val resolvedContainer by animateColorAsState(
        targetValue = when {
            !enabled -> (containerColor ?: colorScheme.surfaceContainerHigh).copy(alpha = 0.45f)
            active -> activeContainerColor ?: colorScheme.primaryContainer
            else -> containerColor ?: colorScheme.surfaceContainerHigh
        },
        label = "actionIconContainer"
    )
    val resolvedContent by animateColorAsState(
        targetValue = when {
            !enabled -> (contentColor ?: colorScheme.onSurfaceVariant).copy(alpha = 0.45f)
            active -> activeContentColor ?: colorScheme.onPrimaryContainer
            else -> contentColor ?: colorScheme.onSurface
        },
        label = "actionIconContent"
    )

    val tooltipState = rememberTooltipState()

    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip {
                Text(tooltipText, fontSize = 12.sp)
            }
        },
        state = tooltipState,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .scale(scale)
                .clip(shape)
                .background(resolvedContainer)
                .border(
                    width = 0.75.dp,
                    color = colorScheme.outlineVariant.copy(alpha = if (active) 0.55f else 0.28f),
                    shape = shape
                )
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                )
                .semantics { this.contentDescription = contentDescription },
            contentAlignment = Alignment.Center
        ) {
            if (indeterminateProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(size - 6.dp),
                    strokeWidth = 2.dp,
                    color = colorScheme.primary
                )
            } else if (progress != null) {
                CircularProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.size(size - 6.dp),
                    strokeWidth = 2.dp,
                    color = colorScheme.primary,
                    trackColor = colorScheme.outlineVariant.copy(alpha = 0.25f)
                )
            }

            AnimatedContent(
                targetState = completed,
                label = "actionIconGlyph"
            ) { isDone ->
                Icon(
                    imageVector = if (isDone) BraveIcons.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (isDone) colorScheme.primary else resolvedContent,
                    modifier = Modifier.size(iconSize)
                )
            }

            if (badgeCount != null && badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .background(colorScheme.primary, CircleShape)
                        .padding(horizontal = 4.dp, vertical = 0.5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        color = colorScheme.onPrimary,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else if (showBadgeDot) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(7.dp)
                        .background(colorScheme.primary, CircleShape)
                )
            }
        }
    }
}
