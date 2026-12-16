package com.fullscreen.tube.browser

/**
 * Universal, website-agnostic HTML5 <video> Picture-in-Picture isolation controller.
 *
 * Limitations due to browser security & rendering boundaries:
 * - Closed ShadowRoots and cross-origin <iframe> elements cannot be traversed from the parent
 *   document; only main-document, open ShadowRoot, and same-origin iframe videos are isolated.
 * - Does not apply fullscreen PiP CSS when no active/ready visible <video> is present (e.g., idle
 *   players on audio browse pages).
 */
internal object PipVideoController {
    const val STYLE_ELEMENT_ID = "__braveo-pip-style"

    private const val PIP_CORE_JS = """
  if (!window.__braveoPipControllerInstalled) {
    window.__braveoPipControllerInstalled = true;
    window.__braveoInPip = !!window.__braveoInPip;
    window.__braveoAllowPause = !!window.__braveoAllowPause;
    window.__braveoPipApplied = !!window.__braveoPipApplied;

    if (!window.__braveoPipTouchReset) {
      window.__braveoPipTouchReset = true;
      var clearPipFlagOnTouch = function() {
        if (window.__braveoInPip && document.documentElement && !document.documentElement.classList.contains('__braveo-pip-active')) {
          window.__braveoInPip = false;
        }
      };
      document.addEventListener('pointerdown', clearPipFlagOnTouch, true);
      document.addEventListener('touchstart', clearPipFlagOnTouch, true);
    }

    if (!window.__braveoPipPauseGuarded && typeof HTMLMediaElement === 'function') {
      window.__braveoPipPauseGuarded = true;
      var origPause = HTMLMediaElement.prototype.pause;
      HTMLMediaElement.prototype.pause = function() {
        if (
          window.__braveoInPip &&
          !window.__braveoAllowPause &&
          this &&
          this.tagName === 'VIDEO' &&
          !this.ended &&
          this.readyState >= 2
        ) {
          return;
        }
        return origPause.apply(this, arguments);
      };
    }

    function collectVideos(root, out, depth) {
      if (!root || depth > 3) return;
      try {
        var direct = root.querySelectorAll('video');
        for (var i = 0; i < direct.length; i++) {
          out.push(direct[i]);
        }
        var hosts = root.querySelectorAll('ytmusic-app, ytmusic-player, ytd-app, ytm-app, iframe');
        for (var j = 0; j < hosts.length; j++) {
          var el = hosts[j];
          if (el.shadowRoot) {
            collectVideos(el.shadowRoot, out, depth + 1);
          }
          if (el.tagName === 'IFRAME') {
            try {
              var doc = el.contentDocument;
              if (doc) collectVideos(doc, out, depth + 1);
            } catch (_) {
              // Cross-origin iframe isolated by SOP
            }
          }
        }
      } catch (_) {}
    }

    function selectBestVideo() {
      try {
        var fast = document.querySelector('video.html5-main-video, ytmusic-player video, video');
        if (fast && fast.isConnected && (!fast.paused && !fast.ended && fast.readyState >= 2)) {
          return fast;
        }
      } catch (_) {}
      var list = [];
      collectVideos(document, list, 0);
      var bestPlaying = null;
      var bestPlayingArea = -1;
      var bestReady = null;
      var bestReadyArea = -1;

      for (var i = 0; i < list.length; i++) {
        var v = list[i];
        if (!v || !v.isConnected) continue;
        var rect = v.getBoundingClientRect ? v.getBoundingClientRect() : { width: 0, height: 0 };
        var area = Math.max(0, rect.width) * Math.max(0, rect.height);
        var hasMedia = v.readyState >= 1 || !!(v.currentSrc || v.src);
        if (!v.paused && !v.ended && v.readyState >= 2) {
          if (area > bestPlayingArea) {
            bestPlaying = v;
            bestPlayingArea = area;
          }
        } else if (hasMedia && area > 0) {
          if (area > bestReadyArea) {
            bestReady = v;
            bestReadyArea = area;
          }
        }
      }
      return bestPlaying || bestReady;
    }

    function saveAndClearInlineStyles(el) {
      if (!el) return;
      if (!el.hasAttribute('data-braveo-pip-saved')) {
        el.setAttribute('data-braveo-pip-saved', '1');
        if (el.hasAttribute('style')) {
          el.setAttribute('data-braveo-prev-style', el.getAttribute('style') || '');
        }
      }
      if (el.hasAttribute('style')) {
        el.removeAttribute('style');
      }
    }

    function restoreSavedInlineStyles(el) {
      if (!el || !el.hasAttribute('data-braveo-pip-saved')) return;
      if (el.hasAttribute('data-braveo-prev-style')) {
        el.setAttribute('style', el.getAttribute('data-braveo-prev-style') || '');
        el.removeAttribute('data-braveo-prev-style');
      } else {
        el.removeAttribute('style');
      }
      el.removeAttribute('data-braveo-pip-saved');
    }

    window.__braveoCleanupPipDom = function() {
      try {
        window.__braveoInPip = false;
        window.__braveoAllowPause = false;
        window.__braveoPipApplied = false;
        if (window.__braveoPipObserver) {
          try { window.__braveoPipObserver.disconnect(); } catch (_) {}
          window.__braveoPipObserver = null;
        }
        var root = document.documentElement;
        if (root) {
          root.classList.remove('__braveo-pip-active');
        }
        var modified = document.querySelectorAll('[data-braveo-pip-saved]');
        for (var m = 0; m < modified.length; m++) {
          restoreSavedInlineStyles(modified[m]);
        }
        var vids = document.querySelectorAll('.__braveo-pip-video');
        for (var j = 0; j < vids.length; j++) {
          var vid = vids[j];
          vid.classList.remove('__braveo-pip-video');
          if (vid.hasAttribute('data-braveo-prev-controls')) {
            var prevCtrl = vid.getAttribute('data-braveo-prev-controls');
            if (prevCtrl === '1') vid.setAttribute('controls', '');
            else vid.removeAttribute('controls');
            vid.removeAttribute('data-braveo-prev-controls');
          }
        }
        var containers = document.querySelectorAll('.__braveo-pip-container');
        for (var c = 0; c < containers.length; c++) {
          containers[c].classList.remove('__braveo-pip-container');
        }
        var kept = document.querySelectorAll('.__braveo-pip-keep');
        for (var k = 0; k < kept.length; k++) {
          kept[k].classList.remove('__braveo-pip-keep');
        }
        var hidden = document.querySelectorAll('.__braveo-pip-hide');
        for (var h = 0; h < hidden.length; h++) {
          hidden[h].classList.remove('__braveo-pip-hide');
        }
        var styleEl = document.getElementById('__braveo-pip-style');
        if (styleEl && styleEl.parentNode) {
          styleEl.parentNode.removeChild(styleEl);
        }
        var legacyStyle = document.getElementById('braveo-pip-style');
        if (legacyStyle && legacyStyle.parentNode) {
          legacyStyle.parentNode.removeChild(legacyStyle);
        }
      } catch (_) {}
    };

    function syncPipInlineOverrides() {
      if (!window.__braveoInPip) return;
      var saved = document.querySelectorAll('[data-braveo-pip-saved]');
      for (var i = 0; i < saved.length; i++) {
        if (saved[i].hasAttribute('style')) saved[i].removeAttribute('style');
      }
      if (window.scrollY !== 0 || window.scrollX !== 0) {
        window.scrollTo(0, 0);
      }
    }

    if (!window.__braveoPipResizeAttached) {
      window.__braveoPipResizeAttached = true;
      var onPipViewportChange = function() {
        if (!window.__braveoInPip) return;
        syncPipInlineOverrides();
        requestAnimationFrame(syncPipInlineOverrides);
      };
      window.addEventListener('resize', onPipViewportChange);
      window.addEventListener('scroll', onPipViewportChange, { passive: true });
    }

    window.__braveoSetPipMode = function(enabled) {
      try {
        if (!enabled) {
          var wasActive = !!window.__braveoInPip ||
            !!document.getElementById('__braveo-pip-style') ||
            (document.documentElement && document.documentElement.classList.contains('__braveo-pip-active'));
          window.__braveoCleanupPipDom();
          if (wasActive) {
            window.dispatchEvent(new Event('resize'));
          }
          try {
            var vidsNow = document.querySelectorAll('video, audio');
            var playingNow = false;
            for (var p = 0; p < vidsNow.length; p++) {
              if (!vidsNow[p].paused && !vidsNow[p].ended) { playingNow = true; break; }
            }
            if (window.__braveoSignal && typeof window.__braveoSignal.notifyMediaState === 'function') {
              window.__braveoSignal.notifyMediaState(playingNow, document.title || '', location.hostname || '');
            }
          } catch (_) {}
          return;
        }

        // Idempotent single-pass check: avoid duplicate DOM scan/restyle when Android invokes PiP callback
        if (window.__braveoPipApplied && document.documentElement && document.documentElement.classList.contains('__braveo-pip-active')) {
          return;
        }
        window.__braveoCleanupPipDom();
        var v = selectBestVideo();
        if (!v) return;
        var root = document.documentElement;
        if (!root) return;

        window.__braveoInPip = true;
        window.__braveoPipApplied = true;

        var st = document.getElementById('__braveo-pip-style');
        if (!st) {
          st = document.createElement('style');
          st.id = '__braveo-pip-style';
          st.textContent =
            'html.__braveo-pip-active, html.__braveo-pip-active body {' +
            '  margin: 0 !important; padding: 0 !important; width: 100vw !important; height: 100vh !important; overflow: hidden !important; background: #000 !important;' +
            '}' +
            'html.__braveo-pip-active .__braveo-pip-hide {' +
            '  display: none !important;' +
            '}' +
            'html.__braveo-pip-active .__braveo-pip-keep {' +
            '  background: transparent !important; box-shadow: none !important;' +
            '  transform: none !important; filter: none !important; perspective: none !important;' +
            '  backdrop-filter: none !important; contain: none !important; will-change: auto !important;' +
            '  margin: 0 !important; padding: 0 !important; top: 0 !important; left: 0 !important;' +
            '}' +
            'html.__braveo-pip-active .__braveo-pip-container, html.__braveo-pip-active video.__braveo-pip-video {' +
            '  visibility: visible !important; opacity: 1 !important; position: fixed !important; inset: 0 !important;' +
            '  top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important;' +
            '  width: 100% !important; height: 100% !important; max-width: 100vw !important; max-height: 100vh !important;' +
            '  min-width: 0 !important; min-height: 0 !important; box-sizing: border-box !important;' +
            '  transform: none !important; margin: 0 !important; padding: 0 !important;' +
            '  object-fit: contain !important; object-position: center center !important;' +
            '  background: #000 !important; z-index: 2147483647 !important;' +
            '}';
          (document.head || root).appendChild(st);
        }

        root.classList.add('__braveo-pip-active');
        if (!v.hasAttribute('data-braveo-prev-controls')) {
          v.setAttribute('data-braveo-prev-controls', v.hasAttribute('controls') ? '1' : '0');
        }
        saveAndClearInlineStyles(v);
        v.classList.add('__braveo-pip-video');

        var host = v.parentElement;
        if (host && host !== document.body && host !== root) {
          saveAndClearInlineStyles(host);
          host.classList.add('__braveo-pip-container');
        }

        if (typeof MutationObserver === 'function') {
          var obs = new MutationObserver(function() {
            if (!window.__braveoInPip) return;
            syncPipInlineOverrides();
          });
          obs.observe(v, { attributes: true, attributeFilter: ['style'] });
          if (host && host !== document.body && host !== root) {
            obs.observe(host, { attributes: true, attributeFilter: ['style'] });
          }
          window.__braveoPipObserver = obs;
        }

        var child = v;
        while (child && child !== root) {
          child.classList.add('__braveo-pip-keep');
          var parent = child.parentElement;
          if (parent) {
            for (var sibling = parent.firstElementChild; sibling; sibling = sibling.nextElementSibling) {
              if (sibling !== child) {
                sibling.classList.add('__braveo-pip-hide');
              }
            }
          }
          child = parent;
        }
      } catch (_) {}
    };
  }
"""

    fun buildPipToggleJs(enabled: Boolean): String = buildString {
        append("(function(){'use strict';")
        append(PIP_CORE_JS)
        append("window.__braveoSetPipMode(")
        append(if (enabled) "true" else "false")
        append(");})();")
    }

    fun buildPipCleanupJs(): String =
        "(function(){'use strict';if(typeof window.__braveoCleanupPipDom==='function'){window.__braveoCleanupPipDom();}})();"

    fun buildPipAutoResumeCheckJs(): String = """
        (function(){'use strict';try{
          if(!window.__braveoInPip||window.__braveoAllowPause)return;
          var list=document.querySelectorAll('video');
          var target=null;
          for(var i=0;i<list.length;i++){
            if(list[i].classList&&list[i].classList.contains('__braveo-pip-video')){target=list[i];break;}
          }
          if(!target&&list.length>0)target=list[0];
          if(target&&target.paused&&!target.ended&&target.readyState>=2){
            var p=target.play();
            if(p&&typeof p.catch==='function')p.catch(function(){});
          }
        }catch(_){}})();
    """.trimIndent()
}
