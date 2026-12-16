package com.fullscreen.tube.browser

import android.content.Context
import android.webkit.WebView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.util.Locale

internal enum class VideoPreset(
    val label: String,
    val badge: String,
    val defaultScale: Float,
    val objectFit: String,
    val theaterHeight: String
) {
    DEFAULT("Default (100%)", "100%", 1.0f, "contain", "auto"),
    COMPACT_MINI("Compact Mini (75%)", "75%", 0.75f, "contain", "32vh"),
    THEATER("Theater (65vh)", "Cinema", 1.0f, "contain", "65vh"),
    CROP_TO_FILL("Crop to Fill", "Fill", 1.0f, "cover", "auto")
}

internal enum class VideoAspectRatio(
    val label: String,
    val cssValue: String?
) {
    AUTO("Auto", null),
    RATIO_16_9("16:9", "16 / 9"),
    RATIO_18_9("18:9", "18 / 9"),
    RATIO_21_9("21:9", "21 / 9"),
    RATIO_4_3("4:3", "4 / 3")
}

internal data class VideoSizeConfig(
    val preset: VideoPreset = VideoPreset.DEFAULT,
    val scale: Float = 1.0f,
    val aspectRatio: VideoAspectRatio = VideoAspectRatio.AUTO,
    val pinchZoomEnabled: Boolean = true
) {
    val isCustomized: Boolean
        get() = preset != VideoPreset.DEFAULT ||
            kotlin.math.abs(scale - 1.0f) > 0.01f ||
            aspectRatio != VideoAspectRatio.AUTO

    val badgeLabel: String
        get() {
            val scaleModified = kotlin.math.abs(scale - preset.defaultScale) > 0.01f
            return when {
                preset != VideoPreset.DEFAULT && scaleModified ->
                    "${preset.badge} ${(scale * 100).toInt()}%"
                preset != VideoPreset.DEFAULT -> preset.badge
                kotlin.math.abs(scale - 1.0f) > 0.01f -> "${(scale * 100).toInt()}%"
                aspectRatio != VideoAspectRatio.AUTO -> aspectRatio.label
                else -> "100%"
            }
        }
}

internal fun buildVideoSizeCss(config: VideoSizeConfig): String {
    val clampedScale = config.scale.coerceIn(0.50f, 2.00f)
    val scaleFormatted = String.format(Locale.US, "%.2f", clampedScale)
    val fit = config.preset.objectFit
    val theaterHeight = config.preset.theaterHeight
    val forceContainerFill = config.preset == VideoPreset.CROP_TO_FILL ||
        config.aspectRatio != VideoAspectRatio.AUTO ||
        theaterHeight != "auto"

    if (!config.isCustomized) {
        return ""
    }
    return buildString {
        append(":root {")
        append("--braveo-video-scale: $scaleFormatted;")
        append("--braveo-video-fit: $fit;")
        append("--braveo-theater-height: $theaterHeight;")
        config.aspectRatio.cssValue?.let { ratio ->
            append("--braveo-video-aspect: $ratio;")
        }
        append("}\n")
        if (forceContainerFill) {
            append(".html5-video-container {")
            append("width: 100% !important; height: 100% !important; overflow: hidden !important;")
            append("}\n")
        }
        if (clampedScale > 1.01f) {
            append(".html5-video-player, #player-container-id, ytm-player {")
            append("overflow: hidden !important;")
            append("}\n")
        }
        append("video.html5-main-video, video {")
        if (forceContainerFill) {
            append("width: 100% !important; height: 100% !important; top: 0 !important; left: 0 !important;")
        }
        append("object-fit: var(--braveo-video-fit) !important;")
        append("transform: scale(var(--braveo-video-scale)) !important;")
        append("transform-origin: center center !important;")
        append("transition: transform 140ms cubic-bezier(0.2, 0, 0, 1) !important;")
        if (config.aspectRatio.cssValue != null) {
            append("aspect-ratio: var(--braveo-video-aspect) !important;")
        }
        append("}\n")
        if (theaterHeight != "auto") {
            append(".html5-video-player, #player-container-id, ytm-player, .player-container {")
            append("height: var(--braveo-theater-height) !important;")
            append("max-height: var(--braveo-theater-height) !important;")
            append("padding-bottom: 0 !important;")
            append("overflow: hidden !important;")
            append("}\n")
        }
    }
}

internal fun buildVideoSizeInjectorJs(config: VideoSizeConfig): String {
    val cssLiteral = JSONObject.quote(buildVideoSizeCss(config))
    val pinchEnabled = if (config.pinchZoomEnabled) "true" else "false"
    return """
        (function(){'use strict';try{
          var id='braveo-video-size-style';
          var css=$cssLiteral;
          if(css && location.hostname==='music.youtube.com'){
            var ytmVideo=document.querySelector('ytmusic-player video');
            if(!ytmVideo||!ytmVideo.videoWidth){css='';}
          }
          var s=document.getElementById(id);
          if(!css){
            if(s&&s.parentNode){s.parentNode.removeChild(s);}
            var rs=document.documentElement&&document.documentElement.style;
            if(rs){
              rs.removeProperty('--braveo-video-scale');
              rs.removeProperty('--braveo-video-fit');
              rs.removeProperty('--braveo-theater-height');
              rs.removeProperty('--braveo-video-aspect');
            }
          }else if(s){
            if(s.textContent!==css)s.textContent=css;
          }else{
            s=document.createElement('style');s.id=id;s.textContent=css;(document.head||document.documentElement).appendChild(s);
          }
          window.__braveoPinchEnabled=$pinchEnabled;
          if($pinchEnabled && !window.__braveoPinchAttached){
            window.__braveoPinchAttached=true;
            var startDist=0, baseScale=${String.format(Locale.US, "%.2f", config.scale.coerceIn(0.5f, 2.0f))};
            document.addEventListener('touchstart',function(e){
              if(!window.__braveoPinchEnabled||e.touches.length!==2)return;
              var t=e.target;if(!t||!t.closest||!t.closest('.html5-video-player,video'))return;
              startDist=Math.hypot(e.touches[0].clientX-e.touches[1].clientX,e.touches[0].clientY-e.touches[1].clientY);
            },{passive:true});
            document.addEventListener('touchmove',function(e){
              if(!window.__braveoPinchEnabled||e.touches.length!==2||!startDist)return;
              var dist=Math.hypot(e.touches[0].clientX-e.touches[1].clientX,e.touches[0].clientY-e.touches[1].clientY);
              var next=Math.max(0.5,Math.min(2.0,baseScale*(dist/startDist)));
              document.documentElement.style.setProperty('--braveo-video-scale',next.toFixed(2));
            },{passive:true});
            document.addEventListener('touchend',function(e){
              if(e.touches.length<2 && startDist){
                var cur=parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--braveo-video-scale'));
                if(Number.isFinite(cur))baseScale=cur;
                startDist=0;
              }
            },{passive:true});
          }
        }catch(e){}})();
    """.trimIndent()
}

internal fun buildViewportResetJs(desktopMode: Boolean): String {
    return """
        (function(){'use strict';try{
          if(document.documentElement){document.documentElement.scrollLeft=0;}
          if(document.body){document.body.scrollLeft=0;}
          window.scrollTo(0,window.scrollY||0);
          window.dispatchEvent(new Event('resize'));
        }catch(e){}})();
    """.trimIndent()
}

internal class VideoSizeController(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _config = MutableStateFlow(loadSavedConfig())
    val config: StateFlow<VideoSizeConfig> = _config.asStateFlow()

    private fun loadSavedConfig(): VideoSizeConfig {
        val presetName = prefs.getString(KEY_PRESET, VideoPreset.DEFAULT.name)
        val preset = VideoPreset.entries.firstOrNull { it.name == presetName } ?: VideoPreset.DEFAULT
        val scale = prefs.getFloat(KEY_SCALE, preset.defaultScale).coerceIn(0.50f, 2.00f)
        val ratioName = prefs.getString(KEY_ASPECT, VideoAspectRatio.AUTO.name)
        val ratio = VideoAspectRatio.entries.firstOrNull { it.name == ratioName } ?: VideoAspectRatio.AUTO
        val pinch = prefs.getBoolean(KEY_PINCH, true)
        return VideoSizeConfig(preset, scale, ratio, pinch)
    }

    fun selectPreset(preset: VideoPreset, webView: WebView?) {
        updateConfig(
            _config.value.copy(
                preset = preset,
                scale = preset.defaultScale
            ),
            webView
        )
    }

    fun setScale(scale: Float, webView: WebView?) {
        val clamped = scale.coerceIn(0.50f, 2.00f)
        updateConfig(_config.value.copy(scale = clamped), webView)
    }

    fun setAspectRatio(ratio: VideoAspectRatio, webView: WebView?) {
        updateConfig(_config.value.copy(aspectRatio = ratio), webView)
    }

    fun setPinchZoomEnabled(enabled: Boolean, webView: WebView?) {
        updateConfig(_config.value.copy(pinchZoomEnabled = enabled), webView)
    }

    fun reset(webView: WebView?) {
        updateConfig(VideoSizeConfig(), webView)
    }

    fun applyTo(webView: WebView?) {
        webView?.evaluateJavascript(buildVideoSizeInjectorJs(_config.value), null)
    }

    fun requestVideoFullscreen(webView: WebView?, onFallbackImmersive: () -> Unit) {
        if (webView == null) {
            onFallbackImmersive()
            return
        }
        val js = """
            (function(){try{
              var el=document.querySelector('.html5-video-player')||document.querySelector('video');
              if(!el)return false;
              var fn=el.requestFullscreen||el.webkitRequestFullscreen;
              if(!fn)return false;
              fn.call(el);
              return true;
            }catch(e){return false;}})();
        """.trimIndent()
        webView.evaluateJavascript(js) { result ->
            if (result != "true") {
                onFallbackImmersive()
            }
        }
    }

    private fun updateConfig(next: VideoSizeConfig, webView: WebView?) {
        _config.value = next
        prefs.edit()
            .putString(KEY_PRESET, next.preset.name)
            .putFloat(KEY_SCALE, next.scale)
            .putString(KEY_ASPECT, next.aspectRatio.name)
            .putBoolean(KEY_PINCH, next.pinchZoomEnabled)
            .apply()
        applyTo(webView)
    }

    private companion object {
        const val PREFS_NAME = "video_size_preferences"
        const val KEY_PRESET = "preset"
        const val KEY_SCALE = "scale"
        const val KEY_ASPECT = "aspect_ratio"
        const val KEY_PINCH = "pinch_zoom"
    }
}
