package com.fullscreen.tube.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val BravePurple = Color(0xFF7651E8)
internal val BravePurpleLight = Color(0xFFE9E1FF)
internal val BrowserInk = Color(0xFF25232C)
internal val BrowserMuted = Color(0xFF777681)
internal val BrowserCanvas = Color(0xFFF6F5F9)

internal enum class BrowserGlyph {
    Search,
    Home,
    Feed,
    Sparkle,
    Tabs,
    Apps,
    Settings,
    Gift,
    Downloads,
    History,
    Bookmark,
    Image,
    Movie,
    Music,
    Sport,
    Back,
    Forward,
    Reload,
    Close,
    Chevron
}

internal enum class HomeNavigationItem {
    Home,
    Search,
    Discover,
    Tabs,
    Apps
}

@Composable
internal fun BrowserGlyph(
    glyph: BrowserGlyph,
    modifier: Modifier = Modifier.size(22.dp),
    tint: Color = BrowserInk,
    description: String? = null
) {
    Canvas(
        modifier = if (description == null) {
            modifier
        } else {
            modifier.semantics { contentDescription = description }
        }
    ) {
        val scale = size.minDimension / 24f
        val strokeWidth = 1.8f * scale

        fun point(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * scale, y * scale)

        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(
                color = tint,
                start = point(x1, y1),
                end = point(x2, y2),
                strokeWidth = strokeWidth
            )
        }

        fun circle(x: Float, y: Float, radius: Float, fill: Boolean = false) {
            drawCircle(
                color = tint,
                radius = radius * scale,
                center = point(x, y),
                style = if (fill) androidx.compose.ui.graphics.drawscope.Fill else Stroke(strokeWidth)
            )
        }

        fun path(vararg coordinates: Float) {
            val iconPath = Path().apply {
                moveTo(coordinates[0] * scale, coordinates[1] * scale)
                var index = 2
                while (index < coordinates.size) {
                    lineTo(coordinates[index] * scale, coordinates[index + 1] * scale)
                    index += 2
                }
            }
            drawPath(iconPath, tint, style = Stroke(strokeWidth))
        }

        when (glyph) {
            BrowserGlyph.Search -> {
                circle(10.5f, 10.5f, 6.5f)
                line(15.5f, 15.5f, 21f, 21f)
            }
            BrowserGlyph.Home -> {
                path(3f, 10.5f, 12f, 3f, 21f, 10.5f)
                path(5.5f, 9.5f, 5.5f, 20f, 18.5f, 20f, 18.5f, 9.5f)
                line(10f, 20f, 10f, 14f)
                line(10f, 14f, 14f, 14f)
                line(14f, 14f, 14f, 20f)
            }
            BrowserGlyph.Feed -> {
                path(4f, 5f, 20f, 5f, 20f, 19f, 4f, 19f, 4f, 5f)
                line(7f, 9f, 17f, 9f)
                line(7f, 12f, 17f, 12f)
                line(7f, 15f, 13f, 15f)
            }
            BrowserGlyph.Sparkle -> {
                path(12f, 2.5f, 14.5f, 9.5f, 21.5f, 12f, 14.5f, 14.5f, 12f, 21.5f, 9.5f, 14.5f, 2.5f, 12f, 9.5f, 9.5f, 12f, 2.5f)
                circle(19f, 5f, 1.2f, fill = true)
            }
            BrowserGlyph.Tabs -> {
                path(6f, 4f, 18f, 4f, 20f, 6f, 20f, 18f, 18f, 20f, 6f, 20f, 4f, 18f, 4f, 6f, 6f, 4f)
                line(8f, 8f, 16f, 8f)
                line(8f, 12f, 16f, 12f)
            }
            BrowserGlyph.Apps -> {
                listOf(7f to 7f, 17f to 7f, 7f to 17f, 17f to 17f).forEach { (x, y) ->
                    drawRoundRect(
                        color = tint,
                        topLeft = point(x - 3f, y - 3f),
                        size = androidx.compose.ui.geometry.Size(6f * scale, 6f * scale),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(scale)
                    )
                }
            }
            BrowserGlyph.Settings -> {
                circle(12f, 12f, 7.5f)
                circle(12f, 12f, 2.5f)
                repeat(8) { index ->
                    val angle = index * 45f * Math.PI / 180f
                    val x1 = 12f + kotlin.math.cos(angle).toFloat() * 8f
                    val y1 = 12f + kotlin.math.sin(angle).toFloat() * 8f
                    val x2 = 12f + kotlin.math.cos(angle).toFloat() * 10f
                    val y2 = 12f + kotlin.math.sin(angle).toFloat() * 10f
                    line(x1, y1, x2, y2)
                }
            }
            BrowserGlyph.Gift -> {
                path(4f, 10f, 20f, 10f, 20f, 20f, 4f, 20f, 4f, 10f)
                line(12f, 10f, 12f, 20f)
                path(3f, 7f, 21f, 7f, 21f, 10f, 3f, 10f, 3f, 7f)
                path(12f, 7f, 8f, 7f, 6f, 5f, 6f, 4f, 7f, 3.5f, 9f, 4f, 12f, 7f)
                path(12f, 7f, 16f, 7f, 18f, 5f, 18f, 4f, 17f, 3.5f, 15f, 4f, 12f, 7f)
            }
            BrowserGlyph.Downloads -> {
                path(5f, 17f, 5f, 20f, 19f, 20f, 19f, 17f)
                line(12f, 3f, 12f, 14f)
                path(8f, 10f, 12f, 14f, 16f, 10f)
            }
            BrowserGlyph.History -> {
                path(4f, 8f, 4f, 4f, 8f, 4f)
                drawArc(
                    color = tint,
                    startAngle = -45f,
                    sweepAngle = 300f,
                    useCenter = false,
                    topLeft = point(4f, 4f),
                    size = androidx.compose.ui.geometry.Size(16f * scale, 16f * scale),
                    style = Stroke(strokeWidth)
                )
                line(12f, 7f, 12f, 12f)
                line(12f, 12f, 15f, 14f)
            }
            BrowserGlyph.Bookmark -> path(6f, 4f, 18f, 4f, 18f, 21f, 12f, 17f, 6f, 21f, 6f, 4f)
            BrowserGlyph.Image -> {
                path(4f, 5f, 20f, 5f, 20f, 19f, 4f, 19f, 4f, 5f)
                circle(9f, 10f, 1.6f)
                path(5f, 17f, 10f, 12f, 13f, 15f, 16f, 12f, 19f, 16f)
            }
            BrowserGlyph.Movie -> {
                path(4f, 6f, 20f, 6f, 20f, 18f, 4f, 18f, 4f, 6f)
                path(10f, 9f, 15f, 12f, 10f, 15f, 10f, 9f)
            }
            BrowserGlyph.Music -> {
                path(14f, 4f, 19f, 3f, 19f, 16f)
                circle(9f, 17f, 3f)
                circle(16f, 16f, 3f)
                line(9f, 17f, 9f, 11f)
                line(9f, 11f, 19f, 9f)
            }
            BrowserGlyph.Sport -> {
                circle(12f, 12f, 8f)
                path(7f, 6f, 10f, 9f, 9f, 13f, 5f, 14f)
                path(10f, 9f, 15f, 8f, 18f, 11f, 16f, 16f, 12f, 18f, 9f, 13f)
                line(15f, 8f, 16f, 4.5f)
            }
            BrowserGlyph.Back -> path(14f, 5f, 7f, 12f, 14f, 19f)
            BrowserGlyph.Forward -> path(10f, 5f, 17f, 12f, 10f, 19f)
            BrowserGlyph.Reload -> {
                drawArc(
                    color = tint,
                    startAngle = 35f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = point(4f, 4f),
                    size = androidx.compose.ui.geometry.Size(16f * scale, 16f * scale),
                    style = Stroke(strokeWidth)
                )
                path(16f, 4f, 20f, 5f, 19f, 9f)
            }
            BrowserGlyph.Close -> {
                line(6f, 6f, 18f, 18f)
                line(18f, 6f, 6f, 18f)
            }
            BrowserGlyph.Chevron -> path(8f, 5f, 15f, 12f, 8f, 19f)
        }
    }
}

@Composable
internal fun BrowserSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search or enter an address",
    compact: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {}
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFFE8E6EF), RoundedCornerShape(if (compact) 18.dp else 22.dp)),
        color = Color.White,
        shape = RoundedCornerShape(if (compact) 18.dp else 22.dp),
        shadowElevation = if (compact) 0.dp else 8.dp
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (compact) 12.dp else 16.dp,
                end = 6.dp,
                top = if (compact) 2.dp else 4.dp,
                bottom = if (compact) 2.dp else 4.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrowserGlyph(
                BrowserGlyph.Search,
                modifier = Modifier.size(if (compact) 20.dp else 21.dp),
                tint = BravePurple,
                description = "Search"
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (focusRequester == null) {
                            Modifier
                        } else {
                            Modifier.focusRequester(focusRequester)
                        }
                    )
                    .onFocusChanged { onFocusChanged(it.isFocused) }
                    .padding(vertical = if (compact) 11.dp else 14.dp),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = BrowserInk,
                    fontSize = if (compact) 14.sp else 15.sp
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(onGo = { onSubmit() }),
                decorationBox = { innerTextField ->
                    Box {
                        if (value.isEmpty()) {
                            Text(
                                placeholder,
                                color = BrowserMuted,
                                fontSize = if (compact) 14.sp else 15.sp
                            )
                        }
                        innerTextField()
                    }
                }
            )
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(BravePurpleLight)
                    .clickable(onClick = onSubmit),
                contentAlignment = Alignment.Center
            ) {
                BrowserGlyph(
                    BrowserGlyph.Chevron,
                    modifier = Modifier.size(18.dp),
                    tint = BravePurple,
                    description = "Go"
                )
            }
        }
    }
}

@Composable
internal fun BrowserShortcutCard(
    title: String,
    subtitle: String,
    glyph: BrowserGlyph,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .width(148.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = accent.copy(alpha = 0.94f),
        shadowElevation = 5.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                BrowserGlyph(glyph, tint = Color.White, modifier = Modifier.size(21.dp))
            }
            androidx.compose.foundation.layout.Column {
                Text(
                    title,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    subtitle,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}
