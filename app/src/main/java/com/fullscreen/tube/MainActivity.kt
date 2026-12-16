package com.fullscreen.tube

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.webkit.CookieManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.fullscreen.tube.browser.BackgroundMediaBridge
import com.fullscreen.tube.browser.BackgroundMediaService
import com.fullscreen.tube.ui.YouTubeBrowserScreen
import java.net.InetAddress
import java.util.concurrent.Executors

internal fun shouldAutoEnterPip(
    supportsPip: Boolean,
    backgroundPlayEnabled: Boolean,
    isMediaPlaying: Boolean
): Boolean = supportsPip && backgroundPlayEnabled && isMediaPlaying

internal fun clampPipAspectRatio(width: Int, height: Int): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return 16 to 9
    val ratio = width.toFloat() / height.toFloat()
    return when {
        ratio < 0.42f -> 42 to 100
        ratio > 2.39f -> 239 to 100
        else -> {
            val scaledW = (ratio * 100f).toInt().coerceIn(42, 239)
            scaledW to 100
        }
    }
}

internal fun pipAspectRatio(): Pair<Int, Int> = 16 to 9

class MainActivity : ComponentActivity() {
    private var isInPipMode by mutableStateOf(false)
    private var canAutoEnterPip by mutableStateOf(false)
    private var lastPipUiPlayingState: Boolean? = null

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.getStringExtra(EXTRA_MEDIA_ACTION) ?: return
            BackgroundMediaBridge.dispatchMediaAction(action) { playingNow ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode) {
                    lastPipUiPlayingState = playingNow
                    setPictureInPictureParams(buildPipParams(canAutoEnterPip))
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val darkEnabled = getSharedPreferences("braveo_ui_preferences", Context.MODE_PRIVATE)
            .getBoolean("dark_premium_mode", true)
        setTheme(
            if (darkEnabled) android.R.style.Theme_Material_NoActionBar
            else android.R.style.Theme_Material_Light_NoActionBar
        )
        applyAppNightMode(darkEnabled)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (application !is BraveOApplication) {
            preWarmBrowserEngine()
        }

        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter(ACTION_PIP_MEDIA_CONTROL),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        BackgroundMediaBridge.setPlayingStateObserver { playingNow ->
            runOnUiThread {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    !isFinishing &&
                    !isDestroyed &&
                    isInPictureInPictureMode &&
                    lastPipUiPlayingState != playingNow
                ) {
                    lastPipUiPlayingState = playingNow
                    runCatching { setPictureInPictureParams(buildPipParams(canAutoEnterPip)) }
                }
            }
        }

        setContent {
            YouTubeBrowserScreen(
                isInPipMode = isInPipMode,
                onPipEligibilityChanged = { eligible ->
                    val prevEligible = canAutoEnterPip
                    canAutoEnterPip = eligible
                    if (eligible && !isInPictureInPictureMode) {
                        BackgroundMediaBridge.markPrePipPlaybackState(BackgroundMediaBridge.isPlaying)
                    }
                    val playingChangedInPip = isInPictureInPictureMode &&
                        lastPipUiPlayingState != BackgroundMediaBridge.isPlaying
                    if (supportsPipFeature() &&
                        ((Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && prevEligible != eligible) || playingChangedInPip)
                    ) {
                        lastPipUiPlayingState = BackgroundMediaBridge.isPlaying
                        setPictureInPictureParams(buildPipParams(eligible))
                    }
                },
                onRequestPip = { enterBrowserPipMode() }
            )
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && canAutoEnterPip && !isInPictureInPictureMode) {
            enterBrowserPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
        BackgroundMediaBridge.setInPipMode(isInPictureInPictureMode)
        BackgroundMediaBridge.setPipIsolation(isInPictureInPictureMode)
        if (isInPictureInPictureMode) {
            if (BackgroundMediaBridge.wasPlayingBeforePip) {
                BackgroundMediaBridge.schedulePipAutoResumeCheck(120L)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                lastPipUiPlayingState = BackgroundMediaBridge.isPlaying
                setPictureInPictureParams(buildPipParams(canAutoEnterPip))
            }
        } else {
            lastPipUiPlayingState = null
        }
    }

    override fun onPause() {
        super.onPause()
        flushCookiesQuietly()
    }

    override fun onStop() {
        super.onStop()
        flushCookiesQuietly()
    }

    override fun onDestroy() {
        BackgroundMediaBridge.setPlayingStateObserver(null)
        try {
            unregisterReceiver(pipActionReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered
        }
        super.onDestroy()
    }

    private fun supportsPipFeature(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    fun enterBrowserPipMode(): Boolean {
        if (!supportsPipFeature()) return false
        return try {
            BackgroundMediaBridge.markPrePipPlaybackState(BackgroundMediaBridge.isPlaying)
            BackgroundMediaBridge.setInPipMode(true)
            BackgroundMediaBridge.setPipIsolation(true)
            lastPipUiPlayingState = BackgroundMediaBridge.isPlaying
            enterPictureInPictureMode(buildPipParams(canAutoEnterPip))
        } catch (_: IllegalStateException) {
            BackgroundMediaBridge.setInPipMode(false)
            BackgroundMediaBridge.setPipIsolation(false)
            false
        }
    }

    private fun applyAppNightMode(darkEnabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val umm = getSystemService(UiModeManager::class.java)
                umm?.setApplicationNightMode(
                    if (darkEnabled) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
                )
            } catch (_: Throwable) {
                // Ignore if unsupported
            }
        }
    }

    private fun buildPipParams(autoEnter: Boolean): PictureInPictureParams {
        val (w, h) = clampPipAspectRatio(
            BackgroundMediaBridge.currentVideoWidth,
            BackgroundMediaBridge.currentVideoHeight
        )
        val playingNow = BackgroundMediaBridge.isPlaying
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(w, h))
            .setActions(
                listOf(
                    createPipAction(
                        iconRes = android.R.drawable.ic_media_previous,
                        title = "Previous",
                        mediaAction = BackgroundMediaService.ACTION_PREVIOUS,
                        requestCode = 11
                    ),
                    createPipAction(
                        iconRes = if (playingNow) {
                            android.R.drawable.ic_media_pause
                        } else {
                            android.R.drawable.ic_media_play
                        },
                        title = if (playingNow) "Pause" else "Play",
                        mediaAction = if (playingNow) {
                            BackgroundMediaService.ACTION_PIP_PAUSE
                        } else {
                            BackgroundMediaService.ACTION_PIP_PLAY
                        },
                        requestCode = 12
                    ),
                    createPipAction(
                        iconRes = android.R.drawable.ic_media_next,
                        title = "Next",
                        mediaAction = BackgroundMediaService.ACTION_NEXT,
                        requestCode = 13
                    )
                )
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun createPipAction(
        iconRes: Int,
        title: String,
        mediaAction: String,
        requestCode: Int
    ): RemoteAction {
        val intent = Intent(ACTION_PIP_MEDIA_CONTROL).apply {
            setPackage(packageName)
            putExtra(EXTRA_MEDIA_ACTION, mediaAction)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return RemoteAction(
            Icon.createWithResource(this, iconRes),
            title,
            title,
            pendingIntent
        )
    }

    private fun preWarmBrowserEngine() {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.START_SAFE_BROWSING)) {
                WebViewCompat.startSafeBrowsing(applicationContext) { }
            }
        } catch (_: Throwable) {
            // Safe browsing pre-warm is best-effort
        }
        Executors.newSingleThreadExecutor().execute {
            try {
                InetAddress.getByName("m.youtube.com")
                InetAddress.getByName("www.youtube.com")
            } catch (_: Throwable) {
                // DNS pre-warm is best-effort
            }
        }
    }

    private fun flushCookiesQuietly() {
        try {
            CookieManager.getInstance().flush()
        } catch (_: Throwable) {
            // Ignore if WebView provider is unavailable
        }
    }

    private companion object {
        const val ACTION_PIP_MEDIA_CONTROL = "com.fullscreen.tube.action.PIP_MEDIA_CONTROL"
        const val EXTRA_MEDIA_ACTION = "extra_media_action"
    }
}
