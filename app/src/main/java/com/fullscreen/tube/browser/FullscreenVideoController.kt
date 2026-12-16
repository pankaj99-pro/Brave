package com.fullscreen.tube.browser

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

internal fun buildFullscreenVideoOnlyCssJs(scale: Float, objectFit: String): String {
    val clamped = scale.coerceIn(0.50f, 3.50f)
    val scaleStr = String.format(Locale.US, "%.3f", clamped)
    val fit = if (objectFit == "cover") "cover" else "contain"
    if (abs(clamped - 1.0f) < 0.005f && fit == "contain") {
        return buildClearFullscreenVideoOnlyCssJs()
    }
    val css = """
        :fullscreen video,
        :-webkit-full-screen video,
        video:fullscreen,
        video:-webkit-full-screen,
        video.html5-main-video,
        .html5-video-player video,
        ytmusic-player video {
          transform: scale(var(--braveo-fs-scale, $scaleStr)) !important;
          transform-origin: center center !important;
          object-fit: var(--braveo-fs-fit, $fit) !important;
        }
        :fullscreen,
        :-webkit-full-screen,
        .html5-video-player {
          overflow: hidden !important;
        }
    """.trimIndent()
    val cssLit = JSONObject.quote(css)
    return "(function(){'use strict';try{" +
        "var r=document.documentElement;if(r){r.style.setProperty('--braveo-fs-scale','$scaleStr');r.style.setProperty('--braveo-fs-fit','$fit');}" +
        "var id='braveo-fs-video-style';var s=document.getElementById(id);" +
        "if(!s){s=document.createElement('style');s.id=id;s.textContent=$cssLit;(document.head||r).appendChild(s);}" +
        "}catch(_){}})();"
}

internal fun buildClearFullscreenVideoOnlyCssJs(): String =
    "(function(){'use strict';try{" +
        "var s=document.getElementById('braveo-fs-video-style');if(s&&s.parentNode)s.parentNode.removeChild(s);" +
        "var r=document.documentElement&&document.documentElement.style;" +
        "if(r){r.removeProperty('--braveo-fs-scale');r.removeProperty('--braveo-fs-fit');}" +
        "}catch(_){}})();"

enum class VideoDisplayMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ORIGINAL("Original")
}

internal fun computeFullscreenVideoScale(
    displayMode: VideoDisplayMode,
    zoomLevel: Float,
    videoAspectRatio: Float?,
    containerWidth: Int,
    containerHeight: Int
): Float {
    val clampedZoom = zoomLevel.coerceIn(0.50f, 2.00f)
    val baseScale = if (displayMode == VideoDisplayMode.FILL) {
        if (videoAspectRatio != null && videoAspectRatio > 0f && containerWidth > 0 && containerHeight > 0) {
            val screenRatio = containerWidth.toFloat() / containerHeight.toFloat()
            maxOf(screenRatio / videoAspectRatio, videoAspectRatio / screenRatio)
        } else {
            1.25f
        }
    } else {
        1f
    }
    return baseScale * clampedZoom
}

class FullscreenVideoController(private val activity: Activity) {
    var displayMode by mutableStateOf(VideoDisplayMode.FIT)
        private set
    var zoomLevel by mutableFloatStateOf(1.0f)
        private set
    var isFullscreen by mutableStateOf(false)
        private set
    var isSettingsVisible by mutableStateOf(false)
        private set
    var canFill by mutableStateOf(true)
        private set

    private var videoAspectRatio: Float? = null
    private var container: FrameLayout? = null
    private var videoView: View? = null
    private var activeWebViewRef: java.lang.ref.WeakReference<WebView>? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var previousSystemBarsVisible = true
    private var previousSystemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
    private var previousRequestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var lastAppliedCssScale: Float = 1f
    private var lastAppliedCssFit: String = "contain"
    var onFullscreenExited: ((WebView?) -> Unit)? = null

    internal fun syncFromConfig(config: VideoSizeConfig) {
        displayMode = if (config.preset == VideoPreset.CROP_TO_FILL) {
            VideoDisplayMode.FILL
        } else {
            VideoDisplayMode.FIT
        }
        zoomLevel = config.scale.coerceIn(0.50f, 2.00f)
        applyVideoScale()
    }

    fun showCustomView(view: View, callback: WebChromeClient.CustomViewCallback, webView: WebView) {
        hideCustomView()

        val decorView = activity.window?.decorView as? ViewGroup
        if (decorView == null) {
            callback.onCustomViewHidden()
            return
        }

        val windowInsets = ViewCompat.getRootWindowInsets(decorView)
        previousSystemBarsVisible =
            windowInsets?.isVisible(WindowInsetsCompat.Type.systemBars()) ?: true
        val insetsController = WindowInsetsControllerCompat(activity.window, decorView)
        previousSystemBarsBehavior = insetsController.systemBarsBehavior
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())

        previousRequestedOrientation = activity.requestedOrientation
        activeWebViewRef = java.lang.ref.WeakReference(webView)
        customViewCallback = callback
        videoView = view
        isFullscreen = true
        isSettingsVisible = false

        val scaleDetector = ScaleGestureDetector(
            activity,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    chooseZoomLevel(zoomLevel * detector.scaleFactor)
                    return true
                }
            }
        )

        val fullscreenContainer = object : FrameLayout(activity) {
            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                if (ev.pointerCount >= 2) {
                    scaleDetector.onTouchEvent(ev)
                    return true
                }
                return super.onInterceptTouchEvent(ev)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                scaleDetector.onTouchEvent(event)
                return super.onTouchEvent(event) || event.pointerCount >= 2
            }
        }.apply {
            setBackgroundColor(Color.BLACK)
            elevation = 24f
            clipChildren = true
            clipToPadding = true
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyVideoScale() }
        }
        container = fullscreenContainer
        fullscreenContainer.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val controls = ComposeView(activity).apply {
            elevation = 16f
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                FullscreenVideoControls(
                    controller = this@FullscreenVideoController,
                    onExit = ::hideCustomView
                )
            }
        }
        fullscreenContainer.addView(
            controls,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        decorView.addView(
            fullscreenContainer,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        detectVideoAspectRatio(webView)
        applyVideoScale()
    }

    fun detectVideoAspectRatio(webView: WebView) {
        readVideoAspectRatio(webView, attemptsRemaining = 4)
    }

    fun hideCustomView() {
        val fullscreenContainer = container ?: return
        val decorView = fullscreenContainer.parent as? ViewGroup
        container = null
        videoView?.apply {
            scaleX = 1f
            scaleY = 1f
        }
        videoView = null
        videoAspectRatio = null
        canFill = true
        isFullscreen = false
        isSettingsVisible = false

        activity.requestedOrientation = previousRequestedOrientation
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            systemBarsBehavior = previousSystemBarsBehavior
            if (previousSystemBarsVisible) {
                show(WindowInsetsCompat.Type.systemBars())
            } else {
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }

        val callback = customViewCallback
        customViewCallback = null
        callback?.onCustomViewHidden()
        val wv = activeWebViewRef?.get()
        activeWebViewRef = null
        lastAppliedCssScale = 1f
        lastAppliedCssFit = "contain"
        wv?.apply {
            evaluateJavascript(buildClearFullscreenVideoOnlyCssJs(), null)
            scrollTo(0, scrollY)
            ViewCompat.requestApplyInsets(this)
            requestLayout()
            invalidate()
        }
        onFullscreenExited?.invoke(wv)

        if (decorView != null && fullscreenContainer.isAttachedToWindow) {
            fullscreenContainer.animate().cancel()
            fullscreenContainer.animate()
                .alpha(0f)
                .setDuration(120L)
                .withEndAction {
                    decorView.removeView(fullscreenContainer)
                }
                .start()
        } else {
            decorView?.removeView(fullscreenContainer)
        }
    }

    fun openVideoSettings() {
        isSettingsVisible = true
    }

    fun closeVideoSettings() {
        isSettingsVisible = false
    }

    fun chooseDisplayMode(mode: VideoDisplayMode) {
        displayMode = mode
        applyVideoScale()
    }

    fun chooseZoomLevel(level: Float) {
        zoomLevel = level.coerceIn(0.50f, 2.00f)
        applyVideoScale()
    }

    fun resetToDefault() {
        displayMode = VideoDisplayMode.FIT
        zoomLevel = 1.0f
        applyVideoScale()
    }

    private fun readVideoAspectRatio(webView: WebView, attemptsRemaining: Int) {
        webView.evaluateJavascript(
            "(function(){var v=document.querySelector('video.html5-main-video')||document.querySelector('video');" +
                "return v&&v.videoWidth>0&&v.videoHeight>0?v.videoWidth+','+v.videoHeight:''})()"
        ) { result ->
            val dimensions = result
                ?.removeSurrounding("\"")
                ?.split(',')
                ?.mapNotNull(String::toFloatOrNull)

            val width = dimensions?.getOrNull(0)
            val height = dimensions?.getOrNull(1)
            if (width != null && height != null && width > 0f && height > 0f) {
                videoAspectRatio = width / height
                canFill = true
                applyVideoScale()
            } else if (attemptsRemaining > 0) {
                webView.postDelayed({ readVideoAspectRatio(webView, attemptsRemaining - 1) }, 350L)
            }
        }
    }

    private fun applyVideoScale() {
        val video = videoView ?: return
        val fullscreenContainer = container ?: return
        if (fullscreenContainer.width == 0 || fullscreenContainer.height == 0) return

        val scale = computeFullscreenVideoScale(
            displayMode = displayMode,
            zoomLevel = zoomLevel,
            videoAspectRatio = videoAspectRatio,
            containerWidth = fullscreenContainer.width,
            containerHeight = fullscreenContainer.height
        )
        // Keep Android's CustomView at 1.0x so HTML5 player controls never scale off-screen
        video.scaleX = 1f
        video.scaleY = 1f

        val objectFit = if (displayMode == VideoDisplayMode.FILL) "cover" else "contain"
        if (abs(scale - lastAppliedCssScale) < 0.005f && objectFit == lastAppliedCssFit) {
            return
        }
        lastAppliedCssScale = scale
        lastAppliedCssFit = objectFit
        val js = buildFullscreenVideoOnlyCssJs(scale, objectFit)
        activeWebViewRef?.get()?.post {
            activeWebViewRef?.get()?.evaluateJavascript(js, null)
        }
    }
}

private val BraveFsSurface = ComposeColor(0xEB1E2025)
private val BraveFsCard = ComposeColor(0xFF2A2D34)
private val BraveFsBorder = ComposeColor(0xFF3A3E48)
private val BraveFsOrange = ComposeColor(0xFFFF5500)
private val BraveFsTextPrimary = ComposeColor(0xFFF1F3F5)
private val BraveFsTextSecondary = ComposeColor(0xFF9AA0A6)

@Composable
private fun FullscreenVideoControls(
    controller: FullscreenVideoController,
    onExit: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .displayCutoutPadding()
            .padding(14.dp),
        contentAlignment = Alignment.BottomEnd
    ) {
        if (controller.isSettingsVisible) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .border(1.dp, BraveFsBorder, RoundedCornerShape(22.dp)),
                color = BraveFsSurface,
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Video Size & Zoom",
                                color = BraveFsTextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${controller.displayMode.label} · ${(controller.zoomLevel * 100).toInt()}%",
                                color = BraveFsOrange,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row {
                            TextButton(onClick = controller::resetToDefault) {
                                Text("Reset", color = BraveFsTextSecondary, fontSize = 13.sp)
                            }
                            TextButton(onClick = onExit) {
                                Text("Exit", color = BraveFsTextPrimary, fontSize = 13.sp)
                            }
                            TextButton(onClick = controller::closeVideoSettings) {
                                Text("Done", color = BraveFsOrange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }

                    // Segmented Fit / Fill / Original
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(BraveFsCard)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        VideoDisplayMode.entries.forEach { mode ->
                            val selected = controller.displayMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) BraveFsOrange else ComposeColor.Transparent)
                                    .clickable { controller.chooseDisplayMode(mode) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.label,
                                    color = if (selected) ComposeColor.White else BraveFsTextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Smooth 50% - 200% Zoom Slider
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Zoom", color = BraveFsTextSecondary, fontSize = 12.sp)
                            Text(
                                text = "${(controller.zoomLevel * 100).toInt()}%",
                                color = BraveFsOrange,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Slider(
                            value = controller.zoomLevel.coerceIn(0.50f, 2.00f),
                            onValueChange = controller::chooseZoomLevel,
                            valueRange = 0.50f..2.00f,
                            colors = SliderDefaults.colors(
                                thumbColor = BraveFsOrange,
                                activeTrackColor = BraveFsOrange,
                                inactiveTrackColor = BraveFsCard
                            )
                        )
                    }
                }
            }
        } else {
            Surface(
                color = BraveFsSurface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .border(1.dp, BraveFsBorder, RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = controller::openVideoSettings)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${controller.displayMode.label} · ${(controller.zoomLevel * 100).toInt()}%",
                        color = BraveFsTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "⛶",
                        color = BraveFsOrange,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
