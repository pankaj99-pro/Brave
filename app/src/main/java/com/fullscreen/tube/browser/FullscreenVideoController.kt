package com.fullscreen.tube.browser

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp

enum class VideoDisplayMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ORIGINAL("Original")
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
    var canFill by mutableStateOf(false)
        private set

    private var videoAspectRatio: Float? = null
    private var container: FrameLayout? = null
    private var videoView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var previousSystemBarsVisible = true
    private var previousSystemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
    private var previousRequestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    fun showCustomView(view: View, callback: WebChromeClient.CustomViewCallback, webView: WebView) {
        hideCustomView()

        val decorView = activity.window.decorView as? ViewGroup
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
        customViewCallback = callback
        videoView = view
        isFullscreen = true
        isSettingsVisible = true

        val fullscreenContainer = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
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
    }

    fun detectVideoAspectRatio(webView: WebView) {
        canFill = false
        readVideoAspectRatio(webView)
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
        canFill = false
        isFullscreen = false
        isSettingsVisible = false

        decorView?.removeView(fullscreenContainer)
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
        zoomLevel = level.coerceIn(1.0f, 1.5f)
        applyVideoScale()
    }

    private fun readVideoAspectRatio(webView: WebView) {
        webView.evaluateJavascript(
            "(function(){var v=document.querySelector('video');" +
                "return v&&v.videoWidth>0&&v.videoHeight>0?v.videoWidth+','+v.videoHeight:''})()"
        ) { result ->
            val dimensions = result
                ?.removeSurrounding("\"")
                ?.split(',')
                ?.mapNotNull(String::toFloatOrNull)

            val width = dimensions?.getOrNull(0) ?: return@evaluateJavascript
            val height = dimensions.getOrNull(1) ?: return@evaluateJavascript
            if (width > 0f && height > 0f) {
                videoAspectRatio = width / height
                canFill = true
                applyVideoScale()
            }
        }
    }

    private fun applyVideoScale() {
        val video = videoView ?: return
        val fullscreenContainer = container ?: return
        if (fullscreenContainer.width == 0 || fullscreenContainer.height == 0) return

        val baseScale = if (displayMode == VideoDisplayMode.FILL) {
            val ratio = videoAspectRatio ?: return
            val screenRatio = fullscreenContainer.width.toFloat() / fullscreenContainer.height
            maxOf(screenRatio / ratio, ratio / screenRatio)
        } else {
            1f
        }
        val scale = baseScale * zoomLevel
        video.scaleX = scale
        video.scaleY = scale
    }
}

@Composable
private fun FullscreenVideoControls(
    controller: FullscreenVideoController,
    onExit: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        contentAlignment = Alignment.BottomEnd
    ) {
        if (controller.isSettingsVisible) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter),
                color = ComposeColor.Black.copy(alpha = 0.78f),
                contentColor = ComposeColor.White,
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Video view",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                        Row {
                            TextButton(onClick = onExit) {
                                Text("Exit", color = ComposeColor.White)
                            }
                            TextButton(onClick = controller::closeVideoSettings) {
                                Text("Done", color = ComposeColor.White)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        VideoDisplayMode.entries.forEach { mode ->
                            TextButton(
                                onClick = { controller.chooseDisplayMode(mode) },
                                enabled = mode != VideoDisplayMode.FILL || controller.canFill
                            ) {
                                Text(
                                    text = if (controller.displayMode == mode) {
                                        "✓ ${mode.label}"
                                    } else {
                                        mode.label
                                    },
                                    color = ComposeColor.White
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        listOf(1.0f, 1.1f, 1.2f, 1.3f, 1.4f, 1.5f).forEach { level ->
                            TextButton(onClick = { controller.chooseZoomLevel(level) }) {
                                Text(
                                    text = if (controller.zoomLevel == level) {
                                        "✓ ${level}x"
                                    } else {
                                        "${level}x"
                                    },
                                    color = ComposeColor.White
                                )
                            }
                        }
                    }

                    if (!controller.canFill) {
                        Text(
                            text = "Video dimensions unavailable; Fill is disabled.",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        } else {
            Surface(
                color = ComposeColor.Black.copy(alpha = 0.78f),
                contentColor = ComposeColor.White,
                shape = RoundedCornerShape(20.dp)
            ) {
                TextButton(onClick = controller::openVideoSettings) {
                    Text(
                        text = "Video size · ${controller.displayMode.label} · ${controller.zoomLevel}x",
                        color = ComposeColor.White
                    )
                }
            }
        }
    }
}
