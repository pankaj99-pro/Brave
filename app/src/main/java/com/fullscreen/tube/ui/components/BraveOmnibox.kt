package com.fullscreen.tube.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import io.braveo.ui.components.BraveActionIcon
import io.braveo.ui.icons.BraveIcons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.ui.theme.BrowserTheme
import com.fullscreen.tube.ui.theme.LocalBravePalette

internal fun initialOmniboxEditText(url: String, isHomePage: Boolean): String =
    if (isHomePage || url.isBlank() || url == "about:blank") "" else url

internal fun formatOmniboxDisplayUrl(url: String, isHomePage: Boolean): String {
    if (isHomePage || url.isBlank() || url == "about:blank") {
        return "Search Brave or type URL"
    }
    return url.removePrefix("https://").removePrefix("http://")
}

@Composable
internal fun BraveOmniboxBar(
    url: String,
    isHomePage: Boolean,
    isPrivate: Boolean,
    isLoading: Boolean,
    progress: Int,
    shieldsEnabled: Boolean,
    totalBlockedCount: Long,
    requestOmniboxFocus: Boolean,
    requestEmptySearchFocus: Boolean = false,
    hasDetectedMedia: Boolean = false,
    activeDownloadCount: Int = 0,
    activeDownloadProgress: Float? = null,
    onOmniboxFocusHandled: () -> Unit,
    onNavigate: (String) -> Unit,
    onReloadOrStopClick: () -> Unit = {},
    onMediaDownloadClick: () -> Unit = {},
    onPipClick: () -> Unit,
    onShieldsClick: () -> Unit,
    onEditingChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalBravePalette.current
    val clipboard = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var isEditing by remember { mutableStateOf(false) }
    var draftField by remember { mutableStateOf(TextFieldValue("")) }

    fun enterEditing(forceEmpty: Boolean = false) {
        val text = if (forceEmpty) "" else initialOmniboxEditText(url, isHomePage)
        draftField = TextFieldValue(text = text, selection = TextRange(0, text.length))
        isEditing = true
        onEditingChanged(true)
    }

    fun exitEditing() {
        isEditing = false
        onEditingChanged(false)
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    fun submitDraft(input: String) {
        exitEditing()
        onNavigate(input)
    }

    BackHandler(enabled = isEditing) {
        exitEditing()
    }

    LaunchedEffect(requestOmniboxFocus, requestEmptySearchFocus) {
        if (requestOmniboxFocus || requestEmptySearchFocus) {
            enterEditing(forceEmpty = requestEmptySearchFocus)
            onOmniboxFocusHandled()
        }
    }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = if (isLoading) (progress.coerceIn(5, 100) / 100f) else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "omniboxProgress"
    )

    val displayUrl = remember(url, isHomePage) { formatOmniboxDisplayUrl(url, isHomePage) }
    val isHttps = url.startsWith("https://", ignoreCase = true)
    val isHttp = url.startsWith("http://", ignoreCase = true)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.toolbarSurface)
            .statusBarsPadding()
    ) {
        // Ultra-compact 44.dp Brave Header with ONLY 3 items: Address Pill, PiP, Lion Shield
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // 1. Full-width Pill Address Bar (36.dp height, RoundedCornerShape(18.dp))
            val pillBg = if (isEditing) palette.omniboxFocused else palette.omniboxPill
            val pillBorder = if (isEditing) {
                palette.accentPrimary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .testTag("omnibox_pill")
                    .clip(RoundedCornerShape(18.dp))
                    .background(pillBg)
                    .border(
                        width = 1.dp,
                        color = pillBorder,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .then(
                        if (!isEditing) {
                            Modifier.clickable { enterEditing(forceEmpty = false) }
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (isPrivate) {
                    BravePrivateMaskIcon(
                        tint = palette.accentPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
                if (!isHomePage && (isHttps || isHttp)) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onShieldsClick)
                            .padding(2.dp)
                    ) {
                        BraveSecurityIcon(
                            isSecure = isHttps,
                            tint = if (isHttps) palette.shieldGreen else palette.warningAmber,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (isEditing) {
                        BasicTextField(
                            value = draftField,
                            onValueChange = { draftField = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = palette.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Normal
                            ),
                            cursorBrush = SolidColor(palette.accentPrimary),
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Go,
                                keyboardType = KeyboardType.Uri
                            ),
                            keyboardActions = KeyboardActions(
                                onGo = { submitDraft(draftField.text) },
                                onSearch = { submitDraft(draftField.text) }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("omnibox_input")
                                .focusRequester(focusRequester)
                        )
                    } else {
                        Text(
                            text = displayUrl,
                            color = if (isHomePage) palette.textSecondary else palette.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isEditing) {
                    if (draftField.text.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable { draftField = TextFieldValue("") },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = BraveIcons.Close,
                                contentDescription = "Clear URL",
                                tint = palette.textSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    } else {
                        val clipText = clipboard.getText()?.text
                        if (!clipText.isNullOrBlank()) {
                            Surface(
                                color = palette.cardSurface,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.clickable { submitDraft(clipText) }
                            ) {
                                Text(
                                    text = "Paste",
                                    color = palette.accentPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                } else if (!isHomePage) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onReloadOrStopClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isLoading) BraveIcons.Close else BraveIcons.Refresh,
                            contentDescription = if (isLoading) "Stop loading" else "Reload page",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            // Contextual Media Download Icon (only when media is detected on the page)
            AnimatedVisibility(
                visible = hasDetectedMedia && !isEditing,
                enter = scaleIn(tween(180)) + fadeIn(tween(180)),
                exit = scaleOut(tween(150)) + fadeOut(tween(150))
            ) {
                BraveActionIcon(
                    icon = BraveIcons.Download,
                    contentDescription = "Download detected media",
                    onClick = onMediaDownloadClick,
                    active = true,
                    size = 34.dp,
                    iconSize = 16.dp,
                    shape = CircleShape,
                    containerColor = palette.accentPrimary.copy(alpha = 0.16f),
                    activeContainerColor = palette.accentPrimary.copy(alpha = 0.22f),
                    contentColor = palette.accentPrimary,
                    activeContentColor = palette.accentPrimary,
                    progress = activeDownloadProgress,
                    indeterminateProgress = activeDownloadCount > 0 && activeDownloadProgress == null,
                    badgeCount = if (activeDownloadCount > 0) activeDownloadCount else null
                )
            }

            // 2. Picture-in-Picture (PiP) Trigger Button
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onPipClick),
                contentAlignment = Alignment.Center
            ) {
                BravePipIcon(
                    tint = palette.textPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }

            // 3. Brave Lion Shield Button + Compact Blocked Badge
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onShieldsClick),
                contentAlignment = Alignment.Center
            ) {
                BraveLogoIcon(modifier = Modifier.size(20.dp))
                if (shieldsEnabled && totalBlockedCount > 0) {
                    val badgeText = if (totalBlockedCount > 99) "99+" else totalBlockedCount.toString()
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 2.dp, y = 0.dp)
                            .height(13.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(palette.braveOrange)
                            .border(1.dp, palette.toolbarSurface, RoundedCornerShape(7.dp))
                            .padding(horizontal = 3.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = badgeText,
                            color = Color.White,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 9.sp
                        )
                    }
                }
            }
        }

        // Flush 2.dp Brave gradient progress bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
        ) {
            this@Column.AnimatedVisibility(
                visible = isLoading,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(260))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress)
                        .height(2.dp)
                        .background(BrowserTheme.gradients.progressIndicator)
                )
            }
        }
    }
}

@Composable
private fun BravePipIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.08f, h * 0.16f),
            size = Size(w * 0.84f, h * 0.68f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = stroke
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.48f, h * 0.48f),
            size = Size(w * 0.34f, h * 0.24f),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
            style = Fill
        )
    }
}

@Composable
internal fun BraveLogoIcon(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(com.fullscreen.tube.R.drawable.braveo_logo),
        contentDescription = "BraveO logo",
        contentScale = ContentScale.Fit,
        modifier = modifier
    )
}

@Composable
private fun BraveSecurityIcon(isSecure: Boolean, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (isSecure) {
            val shackle = Path().apply {
                moveTo(w * 0.32f, h * 0.44f)
                lineTo(w * 0.32f, h * 0.30f)
                cubicTo(w * 0.32f, h * 0.14f, w * 0.68f, h * 0.14f, w * 0.68f, h * 0.30f)
                lineTo(w * 0.68f, h * 0.44f)
            }
            drawPath(shackle, color = tint, style = stroke)
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.20f, h * 0.44f),
                size = Size(w * 0.60f, h * 0.44f),
                cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                style = Fill
            )
        } else {
            val tri = Path().apply {
                moveTo(w * 0.50f, h * 0.14f)
                lineTo(w * 0.88f, h * 0.84f)
                lineTo(w * 0.12f, h * 0.84f)
                close()
            }
            drawPath(tri, color = tint, style = stroke)
            drawLine(tint, Offset(w * 0.50f, h * 0.40f), Offset(w * 0.50f, h * 0.62f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
            drawCircle(tint, radius = w * 0.055f, center = Offset(w * 0.50f, h * 0.74f))
        }
    }
}
