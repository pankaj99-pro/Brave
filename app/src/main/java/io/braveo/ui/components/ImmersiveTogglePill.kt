package io.braveo.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.braveo.ui.icons.BraveIcons
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val PREFS_NAME = "braveo_ui_preferences"
private const val KEY_PILL_SNAP_END = "immersive_pill_snap_end"
private const val KEY_PILL_Y_FRACTION = "immersive_pill_y_fraction"

/**
 * Single movable, edge-snapping floating toggle pill for YouTube & YouTube Music.
 * Hides/restores both browser header and footer simultaneously while letting all
 * touches outside the 40.dp pill pass directly through to the underlying WebView.
 */
@Composable
fun ImmersiveTogglePill(
    isImmersiveHidden: Boolean,
    onToggleImmersive: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    var snapToEnd by remember {
        mutableStateOf(prefs.getBoolean(KEY_PILL_SNAP_END, true))
    }
    var yFraction by remember {
        mutableFloatStateOf(prefs.getFloat(KEY_PILL_Y_FRACTION, 0.82f).coerceIn(0f, 1f))
    }

    val colorScheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var isDragging by remember { mutableStateOf(false) }

    val pillAlpha by animateFloatAsState(
        targetValue = when {
            isDragging || isPressed -> 1.0f
            isImmersiveHidden -> 0.55f
            else -> 0.90f
        },
        animationSpec = tween(180),
        label = "immersivePillAlpha"
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val pillSize = 40.dp
        val pillPx = with(density) { pillSize.toPx() }
        val horizontalMarginPx = with(density) { 12.dp.toPx() }
        val verticalPaddingPx = with(density) { 16.dp.toPx() }

        val maxX = (with(density) { maxWidth.toPx() } - pillPx - horizontalMarginPx)
            .coerceAtLeast(horizontalMarginPx)
        val minY = verticalPaddingPx
        val maxY = (with(density) { maxHeight.toPx() } - pillPx - verticalPaddingPx)
            .coerceAtLeast(minY)

        val targetX = if (snapToEnd) maxX else horizontalMarginPx
        val targetY = minY + (maxY - minY) * yFraction

        val animX = remember { Animatable(targetX) }
        var currentY by remember(minY, maxY) { mutableFloatStateOf(targetY) }

        LaunchedEffect(targetX, minY, maxY) {
            if (!isDragging) {
                animX.snapTo(targetX)
                currentY = (minY + (maxY - minY) * yFraction).coerceIn(minY, maxY)
            }
        }

        val actionLabel = if (isImmersiveHidden) {
            "Restore navigation bars"
        } else {
            "Hide navigation bars"
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(animX.value.roundToInt(), currentY.roundToInt()) }
                .size(pillSize)
                .alpha(pillAlpha)
                .clip(CircleShape)
                .background(colorScheme.surfaceContainerHighest.copy(alpha = 0.72f))
                .border(
                    width = 1.dp,
                    color = colorScheme.outlineVariant.copy(alpha = 0.5f),
                    shape = CircleShape
                )
                .pointerInput(horizontalMarginPx, maxX, minY, maxY) {
                    detectDragGestures(
                        onDragStart = { isDragging = true },
                        onDragCancel = { isDragging = false },
                        onDragEnd = {
                            isDragging = false
                            val midX = (horizontalMarginPx + maxX) / 2f
                            val endSnap = animX.value >= midX
                            snapToEnd = endSnap
                            val spanY = (maxY - minY).coerceAtLeast(1f)
                            yFraction = ((currentY - minY) / spanY).coerceIn(0f, 1f)
                            prefs.edit()
                                .putBoolean(KEY_PILL_SNAP_END, endSnap)
                                .putFloat(KEY_PILL_Y_FRACTION, yFraction)
                                .apply()
                            scope.launch {
                                animX.animateTo(
                                    targetValue = if (endSnap) maxX else horizontalMarginPx,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        scope.launch {
                            animX.snapTo((animX.value + dragAmount.x).coerceIn(horizontalMarginPx, maxX))
                        }
                        currentY = (currentY + dragAmount.y).coerceIn(minY, maxY)
                    }
                }
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onToggleImmersive
                )
                .semantics { contentDescription = actionLabel },
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = isImmersiveHidden,
                transitionSpec = {
                    (scaleIn(tween(150)) + fadeIn(tween(150))) togetherWith fadeOut(tween(100))
                },
                label = "immersivePillIcon"
            ) { hidden ->
                Icon(
                    imageVector = if (hidden) BraveIcons.FullscreenExit else BraveIcons.Fullscreen,
                    contentDescription = null,
                    tint = colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
