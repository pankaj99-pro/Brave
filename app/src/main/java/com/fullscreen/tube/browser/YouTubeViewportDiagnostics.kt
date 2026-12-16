package com.fullscreen.tube.browser

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import android.webkit.WebView
import androidx.core.view.ViewCompat
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

internal data class WebViewLayoutSnapshot(
    val width: Int,
    val height: Int,
    val measuredWidth: Int,
    val measuredHeight: Int,
    val x: Float,
    val scaleX: Float,
    val scrollX: Int,
    val scrollY: Int,
    val layerType: Int,
    val cutoutLeft: Int,
    val cutoutRight: Int
)

internal fun collectWebViewLayoutSnapshot(webView: WebView): WebViewLayoutSnapshot {
    val cutout = ViewCompat.getRootWindowInsets(webView)?.displayCutout
    return WebViewLayoutSnapshot(
        width = webView.width,
        height = webView.height,
        measuredWidth = webView.measuredWidth,
        measuredHeight = webView.measuredHeight,
        x = webView.x,
        scaleX = webView.scaleX,
        scrollX = webView.scrollX,
        scrollY = webView.scrollY,
        layerType = webView.layerType,
        cutoutLeft = cutout?.safeInsetLeft ?: 0,
        cutoutRight = cutout?.safeInsetRight ?: 0
    )
}

/**
 * Instruments WebView viewport, safe-area env(), and YouTube Polymer container geometry, applying
 * targeted non-destructive correction ONLY when measurable horizontal displacement or overflow exists.
 */
internal object YouTubeViewportDiagnostics {
    private const val TAG = "BraveOViewport"

    fun buildRestorePendingViewportMetaJs(): String = """
        (function(){'use strict';try{
          if(window.__braveoVpRafId){cancelAnimationFrame(window.__braveoVpRafId);window.__braveoVpRafId=0;}
          if(window.__braveoVpFallbackTimer){clearTimeout(window.__braveoVpFallbackTimer);window.__braveoVpFallbackTimer=0;}
          window.__braveoVpSnapInFlight=false;
          var vp=document.querySelector('meta[name="viewport"]');
          if(vp&&vp.hasAttribute('data-braveo-orig-vp')){
            var orig=vp.getAttribute('data-braveo-orig-vp');
            if(orig!==null)vp.setAttribute('content',orig);
            vp.removeAttribute('data-braveo-orig-vp');
          }
        }catch(_){}})();
    """.trimIndent()

    fun buildDiagnosticAndCorrectJs(
        correctIfNeeded: Boolean,
        desktopMode: Boolean
    ): String {
        val correctFlag = if (correctIfNeeded) "true" else "false"
        val desktopFlag = if (desktopMode) "true" else "false"
        return """
            (function(){'use strict';try{
              var docEl=document.documentElement;
              var body=document.body;
              var vv=window.visualViewport;
              var selectors=['ytm-app','ytm-watch','ytm-page-manager','ytm-watch-flexy','#player-container-id','ytm-player','#movie_player','.html5-video-container','video.html5-main-video'];
              var playerSelectors={'ytm-player':1,'#movie_player':1,'.html5-video-container':1,'video.html5-main-video':1};

              function measureSafeAreaEnv(){
                var res={left:'0px',right:'0px'};
                try{
                  if(!docEl)return res;
                  var probe=document.createElement('div');
                  probe.style.cssText='position:fixed;left:env(safe-area-inset-left,0px);right:env(safe-area-inset-right,0px);visibility:hidden;pointer-events:none;';
                  docEl.appendChild(probe);
                  var pcs=getComputedStyle(probe);
                  res={left:pcs.left,right:pcs.right};
                  docEl.removeChild(probe);
                }catch(_){}
                return res;
              }

              function captureMetrics(){
                var containers=[];
                var overflowing=[];
                var vw=window.innerWidth||0;
                for(var i=0;i<selectors.length;i++){
                  var el=document.querySelector(selectors[i]);
                  if(!el)continue;
                  var cs=getComputedStyle(el);
                  var r=el.getBoundingClientRect();
                  var padL=parseFloat(cs.paddingLeft)||0;
                  var marL=parseFloat(cs.marginLeft)||0;
                  var shiftedRight=(vw>0&&r.left>1)||(padL>1&&r.left>1)||(marL>1&&r.left>1);
                  var isOver=(vw>0&&(r.right>vw+1||r.left<-1||shiftedRight))||(el.scrollWidth>el.clientWidth+1);
                  if(isOver)overflowing.push({el:el,isPlayer:!!playerSelectors[selectors[i]]});
                  containers.push({
                    selector:selectors[i],
                    rect:{left:r.left,top:r.top,right:r.right,bottom:r.bottom,width:r.width,height:r.height},
                    width:cs.width,minWidth:cs.minWidth,position:cs.position,left:cs.left,
                    paddingLeft:cs.paddingLeft,margin:cs.margin,transform:cs.transform,overflowX:cs.overflowX,
                    scrollLeft:el.scrollLeft,offsetWidth:el.offsetWidth,scrollWidth:el.scrollWidth,
                    overflowing:isOver
                  });
                }
                var clientW=docEl?docEl.clientWidth:0;
                var docScrollW=docEl?docEl.scrollWidth:0;
                var docScrollL=docEl?docEl.scrollLeft:0;
                var bodyScrollW=body?body.scrollWidth:0;
                var vvScale=vv?vv.scale:1;
                var vvOffsetLeft=vv?vv.offsetLeft:0;
                return {
                  innerWidth:vw,innerHeight:window.innerHeight,
                  outerWidth:window.outerWidth,outerHeight:window.outerHeight,
                  scrollX:window.scrollX,scrollY:window.scrollY,
                  clientWidth:clientW,docScrollWidth:docScrollW,docScrollLeft:docScrollL,
                  bodyScrollWidth:bodyScrollW,
                  safeAreaEnv:measureSafeAreaEnv(),
                  visualViewport:vv?{width:vv.width,height:vv.height,offsetLeft:vvOffsetLeft,offsetTop:vv.offsetTop,scale:vvScale}:null,
                  containers:containers,
                  _overflowing:overflowing,
                  _needsCorrection:(window.scrollX!==0)||
                    (docScrollL!==0)||
                    (clientW>0&&docScrollW>clientW+1)||
                    (clientW>0&&bodyScrollW>clientW+1)||
                    (Math.abs(vvOffsetLeft)>1)||
                    (vvScale>1.02||vvScale<0.98)||
                    (overflowing.length>0)
                };
              }

              var before=captureMetrics();
              var isHtml5Fs=!!(document.fullscreenElement||document.webkitFullscreenElement);
              var corrected=false;
              if($correctFlag && !$desktopFlag && !isHtml5Fs && before._needsCorrection){
                corrected=true;
                var vvNow=before.visualViewport;
                var vvScaleNow=vvNow?vvNow.scale:1;
                var vvOffNow=vvNow?vvNow.offsetLeft:0;
                var vp=document.querySelector('meta[name="viewport"]');
                if(!vp){
                  vp=document.createElement('meta');
                  vp.name='viewport';
                  vp.content='width=device-width, initial-scale=1.0';
                  (document.head||docEl).appendChild(vp);
                }else if(!window.__braveoVpSnapInFlight){
                  var origContent=vp.hasAttribute('data-braveo-orig-vp')
                    ?(vp.getAttribute('data-braveo-orig-vp')||'width=device-width, initial-scale=1.0')
                    :(vp.getAttribute('content')||'width=device-width, initial-scale=1.0');
                  var restoreContent=origContent.indexOf('width=device-width')===-1
                    ?'width=device-width, initial-scale=1.0'
                    :origContent;
                  if(vvScaleNow>1.02||vvScaleNow<0.98||Math.abs(vvOffNow)>1){
                    window.__braveoVpSnapInFlight=true;
                    if(!vp.hasAttribute('data-braveo-orig-vp')){
                      vp.setAttribute('data-braveo-orig-vp',origContent);
                    }
                    vp.setAttribute('content','width=device-width, initial-scale=1.0, maximum-scale=1.0');
                    var finishRestore=function(){
                      if(!window.__braveoVpSnapInFlight)return;
                      window.__braveoVpSnapInFlight=false;
                      if(window.__braveoVpRafId){cancelAnimationFrame(window.__braveoVpRafId);window.__braveoVpRafId=0;}
                      if(window.__braveoVpFallbackTimer){clearTimeout(window.__braveoVpFallbackTimer);window.__braveoVpFallbackTimer=0;}
                      var curVp=document.querySelector('meta[name="viewport"]');
                      if(curVp){
                        curVp.setAttribute('content',restoreContent);
                        curVp.removeAttribute('data-braveo-orig-vp');
                      }
                    };
                    window.__braveoVpRafId=requestAnimationFrame(finishRestore);
                    window.__braveoVpFallbackTimer=setTimeout(finishRestore,100);
                  }else if(origContent.indexOf('width=device-width')===-1){
                    vp.setAttribute('content','width=device-width, initial-scale=1.0');
                  }
                }
                for(var j=0;j<before._overflowing.length;j++){
                  var item=before._overflowing[j];
                  var ov=item.el;
                  if(ov.scrollLeft)ov.scrollLeft=0;
                  if(item.isPlayer){
                    var ovr=ov.getBoundingClientRect();
                    if(before.innerWidth>0&&ovr.width>before.innerWidth+1){ov.style.width='';}
                    if(ovr.left>1||ovr.left<-1){ov.style.left='';}
                  }else{
                    ov.style.overflowX='clip';
                    var ovRect=ov.getBoundingClientRect();
                    if(ovRect&&ovRect.left>1){
                      ov.style.marginLeft='0px';
                      ov.style.left='0px';
                    }
                  }
                }
                if(docEl&&docEl.scrollLeft)docEl.scrollLeft=0;
                if(body&&body.scrollLeft)body.scrollLeft=0;
                if(window.scrollX!==0)window.scrollTo(0,window.scrollY||0);
                window.dispatchEvent(new Event('resize'));
                window.dispatchEvent(new Event('orientationchange'));
              }
              var after=corrected?captureMetrics():null;
              delete before._overflowing;
              var needsCorr=before._needsCorrection;
              delete before._needsCorrection;
              if(after){
                delete after._overflowing;
                delete after._needsCorrection;
              }
              return JSON.stringify({
                needsCorrection:needsCorr,
                corrected:corrected,
                desktopMode:$desktopFlag,
                isHtml5Fullscreen:isHtml5Fs,
                before:before,
                after:after
              });
            }catch(e){return JSON.stringify({error:String(e)});}})();
        """.trimIndent()
    }

    fun logMetrics(phase: String, snapshot: WebViewLayoutSnapshot, jsPayload: String?) {
        Log.d(TAG, "$phase webView=$snapshot js=$jsPayload")
    }
}

/**
 * Coordinates a bounded, one-shot ViewTreeObserver.OnGlobalLayoutListener so viewport
 * normalization runs only after WebView dimensions settle, without duplicate JS injections.
 */
internal class ViewportSettlementCoordinator {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    private var activeAttachListener: View.OnAttachStateChangeListener? = null
    private var activeTimeoutRunnable: Runnable? = null
    private var activeFollowUpRunnable: Runnable? = null
    private var activeWebViewRef: WeakReference<WebView>? = null
    private var transitionSeq: Long = 0L

    fun scheduleSettledCheck(
        webView: WebView,
        desktopMode: Boolean,
        isDestroyed: () -> Boolean,
        videoSizeController: VideoSizeController,
        alreadyResized: Boolean = false,
        expectedPageUrl: String? = webView.url,
        timeoutMs: Long = 600L
    ) {
        cancelPending()
        if (isDestroyed() || !webView.isAttachedToWindow) return

        val mySeq = ++transitionSeq
        val executed = AtomicBoolean(false)
        activeWebViewRef = WeakReference(webView)

        fun isStillSameContext(): Boolean {
            if (mySeq != transitionSeq) return false
            if (isDestroyed() || !webView.isAttachedToWindow) return false
            val currentUrl = webView.url
            if (expectedPageUrl != null && currentUrl != null && currentUrl != expectedPageUrl) {
                return false
            }
            return true
        }

        fun runOnce() {
            if (!executed.compareAndSet(false, true)) return
            clearActiveObservers(restoreMetaIfInFlight = false)
            if (!isStillSameContext()) return

            if (webView.scrollX != 0) {
                webView.scrollTo(0, webView.scrollY)
            }
            ViewCompat.requestApplyInsets(webView)
            webView.requestLayout()
            videoSizeController.applyTo(webView)

            val snap = collectWebViewLayoutSnapshot(webView)
            webView.evaluateJavascript(
                YouTubeViewportDiagnostics.buildDiagnosticAndCorrectJs(
                    correctIfNeeded = true,
                    desktopMode = desktopMode
                )
            ) { rawJson ->
                YouTubeViewportDiagnostics.logMetrics("post_transition", snap, rawJson)
                if (!desktopMode && rawJson?.contains("\"scale\":") == true) {
                    val scaleMatch = Regex(""""scale":([0-9.]+)""").find(rawJson)
                    val vvScale = scaleMatch?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: 1f
                    if (vvScale > 1.02f && isStillSameContext()) {
                        @Suppress("DEPRECATION")
                        if (webView.canZoomOut()) {
                            webView.zoomOut()
                        }
                    }
                }
            }

            // One bounded follow-up check after YouTube's async fullscreenchange/ResizeObserver settles;
            // short-circuits with zero DOM writes if already aligned or if the page navigated away.
            val followUp = Runnable {
                activeFollowUpRunnable = null
                if (!isStillSameContext()) return@Runnable
                if (webView.scrollX != 0) webView.scrollTo(0, webView.scrollY)
                webView.evaluateJavascript(
                    YouTubeViewportDiagnostics.buildDiagnosticAndCorrectJs(
                        correctIfNeeded = true,
                        desktopMode = desktopMode
                    ),
                    null
                )
            }
            activeFollowUpRunnable = followUp
            mainHandler.postDelayed(followUp, 250L)
        }

        if (alreadyResized) {
            ViewCompat.requestApplyInsets(webView)
            val attachListener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    cancelPending()
                }
            }
            val nextFrameRunnable = Runnable { runOnce() }
            activeAttachListener = attachListener
            activeTimeoutRunnable = nextFrameRunnable
            webView.addOnAttachStateChangeListener(attachListener)
            webView.postOnAnimation(nextFrameRunnable)
            return
        }

        val initialWidth = webView.width
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            if (!isStillSameContext()) {
                cancelPending()
                return@OnGlobalLayoutListener
            }
            if (webView.width > 0 && webView.width != initialWidth) {
                runOnce()
            }
        }
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                cancelPending()
            }
        }
        val timeoutRunnable = Runnable { runOnce() }

        activeListener = layoutListener
        activeAttachListener = attachListener
        activeTimeoutRunnable = timeoutRunnable

        webView.addOnAttachStateChangeListener(attachListener)
        webView.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        mainHandler.postDelayed(timeoutRunnable, timeoutMs)
    }

    fun cancelPending(restoreMetaIfInFlight: Boolean = true) {
        transitionSeq++
        clearActiveObservers(restoreMetaIfInFlight)
    }

    private fun clearActiveObservers(restoreMetaIfInFlight: Boolean) {
        val wv = activeWebViewRef?.get()
        activeTimeoutRunnable?.let {
            mainHandler.removeCallbacks(it)
            wv?.removeCallbacks(it)
        }
        activeTimeoutRunnable = null
        activeFollowUpRunnable?.let {
            mainHandler.removeCallbacks(it)
            wv?.removeCallbacks(it)
        }
        activeFollowUpRunnable = null
        activeListener?.let { listener ->
            if (wv != null && wv.viewTreeObserver.isAlive) {
                wv.viewTreeObserver.removeOnGlobalLayoutListener(listener)
            }
        }
        activeListener = null
        activeAttachListener?.let { attachListener ->
            wv?.removeOnAttachStateChangeListener(attachListener)
        }
        activeAttachListener = null
        if (restoreMetaIfInFlight && wv != null && wv.isAttachedToWindow) {
            wv.evaluateJavascript(YouTubeViewportDiagnostics.buildRestorePendingViewportMetaJs(), null)
        }
        if (restoreMetaIfInFlight) {
            activeWebViewRef = null
        }
    }
}
