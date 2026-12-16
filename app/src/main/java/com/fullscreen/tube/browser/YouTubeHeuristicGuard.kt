package com.fullscreen.tube.browser

import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URI

internal data class JsonPruneResult(
    val json: String,
    val strippedKeys: List<String>
)

internal class YouTubeSignalBridge(
    private val onSignal: (reason: String, suspectUrl: String?) -> Unit,
    private val onMediaStateChanged: (
        playing: Boolean,
        title: String?,
        artist: String?,
        thumbnailUrl: String?,
        durationMs: Long,
        positionMs: Long
    ) -> Unit = { _, _, _, _, _, _ -> },
    private val onVideoDimensionsChanged: (width: Int, height: Int) -> Unit = { _, _ -> }
) {
    @JavascriptInterface
    fun notify(reason: String?, suspectUrl: String?) {
        val cleanReason = reason?.trim().orEmpty()
        if (cleanReason.isEmpty()) return
        onSignal(cleanReason, suspectUrl?.trim()?.takeIf { it.isNotEmpty() })
    }

    @JavascriptInterface
    fun notifyMediaState(playing: Boolean) {
        onMediaStateChanged(playing, null, null, null, -1L, 0L)
    }

    @JavascriptInterface
    fun notifyMediaState(playing: Boolean, title: String?, host: String?) {
        onMediaStateChanged(
            playing,
            title?.trim()?.takeIf { it.isNotEmpty() },
            host?.trim()?.takeIf { it.isNotEmpty() },
            null,
            -1L,
            0L
        )
    }

    @JavascriptInterface
    fun notifyMediaMetadata(
        playing: Boolean,
        title: String?,
        artist: String?,
        thumbnailUrl: String?,
        durationMs: Long,
        positionMs: Long
    ) {
        onMediaStateChanged(
            playing,
            title?.trim()?.takeIf { it.isNotEmpty() },
            artist?.trim()?.takeIf { it.isNotEmpty() },
            thumbnailUrl?.trim()?.takeIf { it.isNotEmpty() },
            durationMs,
            positionMs
        )
    }

    @JavascriptInterface
    fun notifyVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            onVideoDimensionsChanged(width, height)
        }
    }
}

internal object YouTubeHeuristicGuard {
    private val AD_KEYS = setOf(
        "adPlacements",
        "playerAds",
        "adSlots",
        "adBreakParams",
        "adBreakHeartbeatParams",
        "enforcementMessageViewModel",
        "masthead",
        "promotedSparklesWebRenderer",
        "adSlotRenderer"
    )

    fun isYouTubeUrl(url: String): Boolean {
        val host = try {
            URI(url).host?.lowercase()?.trimEnd('.')
        } catch (_: Exception) {
            null
        } ?: return false
        return host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtu.be" ||
            host.endsWith(".youtu.be")
    }

    /**
     * Pure Kotlin structural pruner for player JSON payloads (mirrors the JS document_start hook
     * so pruning behavior can be deterministically unit-tested on the JVM).
     */
    fun prunePlayerJson(rawJson: String): JsonPruneResult {
        val stripped = mutableListOf<String>()
        return try {
            val trimmed = rawJson.trimStart()
            if (trimmed.startsWith("{")) {
                val obj = JSONObject(rawJson)
                pruneObject(obj, stripped, depth = 0)
                JsonPruneResult(obj.toString(), stripped)
            } else if (trimmed.startsWith("[")) {
                val arr = JSONArray(rawJson)
                pruneArray(arr, stripped, depth = 0)
                JsonPruneResult(arr.toString(), stripped)
            } else {
                JsonPruneResult(rawJson, emptyList())
            }
        } catch (_: JSONException) {
            JsonPruneResult(rawJson, emptyList())
        }
    }

    private fun pruneObject(obj: JSONObject, stripped: MutableList<String>, depth: Int) {
        if (depth > 12) return
        val keys = obj.keys().asSequence().toList()
        for (key in keys) {
            if (key in AD_KEYS) {
                val value = obj.opt(key)
                if (value is JSONArray) {
                    if (value.length() > 0) {
                        obj.put(key, JSONArray())
                        stripped.add(key)
                    }
                } else if (value != null && value != JSONObject.NULL) {
                    obj.remove(key)
                    stripped.add(key)
                }
                continue
            }
            when (val child = obj.opt(key)) {
                is JSONObject -> pruneObject(child, stripped, depth + 1)
                is JSONArray -> pruneArray(child, stripped, depth + 1)
            }
        }
    }

    private fun pruneArray(arr: JSONArray, stripped: MutableList<String>, depth: Int) {
        if (depth > 12) return
        for (i in 0 until arr.length()) {
            when (val child = arr.opt(i)) {
                is JSONObject -> pruneObject(child, stripped, depth + 1)
                is JSONArray -> pruneArray(child, stripped, depth + 1)
            }
        }
    }

    fun extractYouTubeThumbnailUrl(pageUrl: String): String? {
        val parsed = try {
            URI(pageUrl)
        } catch (_: Exception) {
            return null
        }
        val host = parsed.host?.lowercase()?.trimEnd('.') ?: return null
        if (host == "youtu.be") {
            val id = parsed.rawPath?.trim('/')?.substringBefore('/')?.takeIf { it.isNotBlank() } ?: return null
            return "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        }
        if (host == "youtube.com" || host.endsWith(".youtube.com")) {
            val query = parsed.rawQuery ?: return null
            val vParam = query.split('&')
                .firstOrNull { it.startsWith("v=") }
                ?.substringAfter("v=")
                ?.takeIf { it.isNotBlank() }
                ?: return null
            return "https://i.ytimg.com/vi/$vParam/hqdefault.jpg"
        }
        return null
    }

    fun buildPipToggleJs(enabled: Boolean): String = PipVideoController.buildPipToggleJs(enabled)

    fun buildPipAutoResumeCheckJs(): String = PipVideoController.buildPipAutoResumeCheckJs()

    fun buildBackgroundPlayScript(): String = """
(function() {
  'use strict';
  if (window.__braveoBgPlayInstalled) return;
  try {
    Object.defineProperty(window, '__braveoBgPlayInstalled', {
      value: true,
      writable: false,
      configurable: false,
      enumerable: false
    });
  } catch (_) {}

  try {
    Object.defineProperty(Document.prototype, 'hidden', {
      get: function() { return false; },
      configurable: true
    });
  } catch (_) {}
  try {
    Object.defineProperty(Document.prototype, 'visibilityState', {
      get: function() { return 'visible'; },
      configurable: true
    });
  } catch (_) {}
  try {
    Object.defineProperty(document, 'hidden', {
      get: function() { return false; },
      configurable: true
    });
    Object.defineProperty(document, 'visibilityState', {
      get: function() { return 'visible'; },
      configurable: true
    });
  } catch (_) {}

  var blockedEvents = {
    visibilitychange: 1,
    webkitvisibilitychange: 1,
    pagehide: 1,
    freeze: 1
  };
  var origDocAdd = Document.prototype.addEventListener;
  Document.prototype.addEventListener = function(type, listener, options) {
    if (blockedEvents[type]) return;
    return origDocAdd.call(this, type, listener, options);
  };
  var origWinAdd = Window.prototype.addEventListener;
  Window.prototype.addEventListener = function(type, listener, options) {
    if (blockedEvents[type]) return;
    return origWinAdd.call(this, type, listener, options);
  };

  function stopVisibilityPropagation(e) {
    if (e && typeof e.stopImmediatePropagation === 'function') {
      e.stopImmediatePropagation();
    }
  }
  ['visibilitychange', 'webkitvisibilitychange', 'pagehide'].forEach(function(evt) {
    origDocAdd.call(document, evt, stopVisibilityPropagation, true);
    origWinAdd.call(window, evt, stopVisibilityPropagation, true);
  });

  window.__braveoAppInBackground = !!window.__braveoAppInBackground;
  var resetBgOnTouch = function() {
    window.__braveoAppInBackground = false;
  };
  origDocAdd.call(document, 'pointerdown', resetBgOnTouch, { capture: true, passive: true });
  origDocAdd.call(document, 'touchstart', resetBgOnTouch, { capture: true, passive: true });

  if (!window.__braveoBgPauseGuarded && typeof HTMLMediaElement === 'function') {
    window.__braveoBgPauseGuarded = true;
    var origBgPause = HTMLMediaElement.prototype.pause;
    HTMLMediaElement.prototype.pause = function() {
      if (
        window.__braveoAppInBackground &&
        !window.__braveoAllowPause &&
        this &&
        !this.ended &&
        this.readyState >= 2
      ) {
        return;
      }
      return origBgPause.apply(this, arguments);
    };
  }

  function hasAnyPlayingMedia() {
    var list = document.querySelectorAll('video, audio');
    for (var i = 0; i < list.length; i++) {
      if (!list[i].paused && !list[i].ended) return true;
    }
    return false;
  }

  function extractMediaMetadata() {
    var titleEl = document.querySelector('h2.slim-video-information-title, ytd-watch-metadata h1, ytmusic-player-bar .title');
    var title = (titleEl && titleEl.textContent ? titleEl.textContent.trim() : '') || document.title || '';
    var artistEl = document.querySelector('.slim-owner-icon-and-title .yt-core-attributed-string, #owner #channel-name, ytmusic-player-bar .byline');
    var artist = (artistEl && artistEl.textContent ? artistEl.textContent.trim() : '') || location.hostname || '';
    var thumb = '';
    try {
      var u = new URL(location.href);
      var vid = u.searchParams.get('v');
      if (vid) thumb = 'https://i.ytimg.com/vi/' + vid + '/hqdefault.jpg';
    } catch (_) {}
    var activeMedia = null;
    var list = document.querySelectorAll('video, audio');
    for (var i = 0; i < list.length; i++) {
      if (!list[i].paused && !list[i].ended) { activeMedia = list[i]; break; }
    }
    if (!activeMedia && list.length > 0) activeMedia = list[0];
    if (!thumb && activeMedia && activeMedia.poster) thumb = activeMedia.poster;
    if (!thumb) {
      var og = document.querySelector('meta[property="og:image"]');
      if (og && og.content) thumb = og.content;
    }
    var dur = (activeMedia && Number.isFinite(activeMedia.duration) && activeMedia.duration > 0)
      ? Math.round(activeMedia.duration * 1000) : -1;
    var pos = (activeMedia && Number.isFinite(activeMedia.currentTime))
      ? Math.round(activeMedia.currentTime * 1000) : 0;
    var vw = (activeMedia && activeMedia.videoWidth > 0) ? Math.round(activeMedia.videoWidth) : 0;
    var vh = (activeMedia && activeMedia.videoHeight > 0) ? Math.round(activeMedia.videoHeight) : 0;
    return { title: title, artist: artist, thumb: thumb, dur: dur, pos: pos, vw: vw, vh: vh };
  }

  function reportMedia(playing) {
    try {
      var meta = extractMediaMetadata();
      if (window.__braveoSignal) {
        if (meta.vw > 0 && meta.vh > 0 && typeof window.__braveoSignal.notifyVideoDimensions === 'function') {
          window.__braveoSignal.notifyVideoDimensions(meta.vw, meta.vh);
        }
        if (typeof window.__braveoSignal.notifyMediaMetadata === 'function') {
          window.__braveoSignal.notifyMediaMetadata(!!playing, meta.title, meta.artist, meta.thumb, meta.dur, meta.pos);
        } else if (typeof window.__braveoSignal.notifyMediaState === 'function') {
          window.__braveoSignal.notifyMediaState(!!playing, meta.title, meta.artist);
        }
      }
    } catch (_) {}
  }

  var lastUserGestureAt = 0;
  function markUserGesture() {
    lastUserGestureAt = Date.now();
  }
  ['pointerdown', 'touchstart', 'keydown', 'mousedown'].forEach(function(evt) {
    origDocAdd.call(document, evt, markUserGesture, { capture: true, passive: true });
  });

  function onMediaPlay(e) {
    if (e && e.target && (e.target.tagName === 'VIDEO' || e.target.tagName === 'AUDIO')) {
      reportMedia(true);
    }
  }
  function onMediaStop(e) {
    if (e && e.target && (e.target.tagName === 'VIDEO' || e.target.tagName === 'AUDIO')) {
      reportMedia(hasAnyPlayingMedia());
    }
  }

  ['play', 'playing', 'loadedmetadata'].forEach(function(evt) {
    origDocAdd.call(document, evt, onMediaPlay, true);
  });
  ['pause', 'ended', 'emptied'].forEach(function(evt) {
    origDocAdd.call(document, evt, onMediaStop, true);
  });
  origDocAdd.call(document, 'yt-navigate-finish', function() {
    if (hasAnyPlayingMedia()) reportMedia(true);
  }, true);

  window.__braveoInPip = false;
  window.__braveoAllowPause = false;
})();
""".trimIndent()

    fun buildHeuristicScript(): String = """
(function() {
  'use strict';
  if (window.__braveoYtGuardInstalled) return;
  try {
    Object.defineProperty(window, '__braveoYtGuardInstalled', {
      value: true,
      writable: false,
      configurable: false,
      enumerable: false
    });
  } catch (_) {}

  var cfg = Object.freeze({
    adArrayKeys: Object.freeze(['adPlacements', 'playerAds', 'adSlots']),
    adDeleteKeys: Object.freeze([
      'adBreakParams',
      'adBreakHeartbeatParams',
      'enforcementMessageViewModel',
      'masthead',
      'promotedSparklesWebRenderer',
      'adSlotRenderer'
    ]),
    adKeySnippets: Object.freeze([
      '"adPlacements"',
      '"playerAds"',
      '"adSlots"',
      '"adBreakParams"',
      '"masthead"',
      '"promotedSparkles"',
      '"enforcementMessageViewModel"'
    ]),
    cosmeticCss: 'ytd-ad-slot-renderer, ytd-banner-promo-renderer, ytd-statement-banner-renderer, ytd-in-feed-ad-layout-renderer, ytm-promoted-sparkles-web-renderer, ytmusic-mealbar-promo-renderer, .ytp-ad-overlay-container, #player-ads, ytd-enforcement-message-view-model, tp-yt-paper-dialog:has(ytd-enforcement-message-view-model) { display: none !important; }',
    maxDepth: 5,
    maxVisitedNodes: 250
  });

  function injectInstantCosmetics() {
    var root = document.head || document.documentElement;
    if (!root || document.getElementById('braveo-yt-instant-css')) return;
    var st = document.createElement('style');
    st.id = 'braveo-yt-instant-css';
    st.textContent = cfg.cosmeticCss;
    root.appendChild(st);
  }
  injectInstantCosmetics();

  var lastSignalAt = 0;
  function signal(reason, suspectUrl) {
    var now = Date.now();
    if (now - lastSignalAt < 2000) return;
    lastSignalAt = now;
    try {
      if (window.__braveoSignal && typeof window.__braveoSignal.notify === 'function') {
        window.__braveoSignal.notify(reason, suspectUrl || location.href);
      }
    } catch (_) {}
  }

  function hasTargetAdKey(text) {
    if (typeof text !== 'string' || text.length <= 40) return false;
    for (var i = 0; i < cfg.adKeySnippets.length; i++) {
      if (text.indexOf(cfg.adKeySnippets[i]) !== -1) return true;
    }
    return false;
  }

  function pruneNode(node, depth, seen, budget) {
    if (!node || typeof node !== 'object' || depth > cfg.maxDepth || budget.remaining <= 0) return false;
    if (seen.has(node)) return false;
    seen.add(node);
    budget.remaining--;

    var pruned = false;
    if (Array.isArray(node)) {
      for (var i = 0; i < node.length && budget.remaining > 0; i++) {
        if (pruneNode(node[i], depth + 1, seen, budget)) pruned = true;
      }
      return pruned;
    }

    for (var k = 0; k < cfg.adArrayKeys.length; k++) {
      var ak = cfg.adArrayKeys[k];
      if (Object.prototype.hasOwnProperty.call(node, ak) && Array.isArray(node[ak]) && node[ak].length > 0) {
        node[ak] = [];
        pruned = true;
      }
    }
    for (var d = 0; d < cfg.adDeleteKeys.length; d++) {
      var dk = cfg.adDeleteKeys[d];
      if (Object.prototype.hasOwnProperty.call(node, dk) && node[dk] != null) {
        try { delete node[dk]; } catch (_) { node[dk] = undefined; }
        pruned = true;
      }
    }
    var aux = node.auxiliaryUi;
    if (aux && typeof aux === 'object' && aux.messageRenderers && aux.messageRenderers.enforcementMessageViewModel) {
      try { delete aux.messageRenderers.enforcementMessageViewModel; } catch (_) {
        aux.messageRenderers.enforcementMessageViewModel = undefined;
      }
      pruned = true;
    }

    var keys = Object.keys(node);
    for (var j = 0; j < keys.length && budget.remaining > 0; j++) {
      var prop = keys[j];
      if (prop === 'streamingData' || prop === 'videoDetails') continue;
      var val = node[prop];
      if (val && typeof val === 'object') {
        if (pruneNode(val, depth + 1, seen, budget)) pruned = true;
      }
    }
    return pruned;
  }

  function pruneParsed(value) {
    try {
      if (value && typeof value === 'object' && pruneNode(value, 0, new WeakSet(), { remaining: cfg.maxVisitedNodes })) {
        signal('json_prune:player_response', location.href);
      }
    } catch (_) {}
    return value;
  }

  function installGlobalTrap(propName) {
    try {
      var currentVal = window[propName];
      if (currentVal && typeof currentVal === 'object') {
        pruneParsed(currentVal);
      }
      var stored = currentVal;
      Object.defineProperty(window, propName, {
        configurable: true,
        enumerable: true,
        get: function() { return stored; },
        set: function(nextVal) {
          stored = pruneParsed(nextVal);
        }
      });
    } catch (_) {}
  }
  installGlobalTrap('ytInitialPlayerResponse');
  installGlobalTrap('ytInitialData');

  var origJsonParse = JSON.parse;
  JSON.parse = function(text, reviver) {
    var parsed = origJsonParse.call(this, text, reviver);
    return hasTargetAdKey(text) ? pruneParsed(parsed) : parsed;
  };

  if (typeof Response !== 'undefined' && Response.prototype && typeof Response.prototype.json === 'function') {
    var origRespJson = Response.prototype.json;
    Response.prototype.json = function() {
      return origRespJson.call(this).then(pruneParsed);
    };
  }

  function dismissEnforcementModals() {
    try {
      injectInstantCosmetics();
      var enforcementNodes = document.querySelectorAll('ytd-enforcement-message-view-model');
      if (enforcementNodes.length > 0) {
        for (var i = 0; i < enforcementNodes.length; i++) {
          var node = enforcementNodes[i];
          var dialog = node.closest ? node.closest('tp-yt-paper-dialog, ytd-popup-container') : null;
          if (dialog && dialog.parentNode) {
            dialog.parentNode.removeChild(dialog);
          } else if (node.parentNode) {
            node.parentNode.removeChild(node);
          }
        }
        var backdrops = document.querySelectorAll('tp-yt-iron-overlay-backdrop');
        for (var b = 0; b < backdrops.length; b++) {
          if (backdrops[b].parentNode) backdrops[b].parentNode.removeChild(backdrops[b]);
        }
        if (document.body) {
          document.body.style.overflow = '';
          document.body.style.pointerEvents = '';
        }
        if (document.documentElement) {
          document.documentElement.style.overflow = '';
        }
        signal('enforcement_modal', location.href);
      }
    } catch (_) {}
  }

  var modalCheckScheduled = false;
  function scheduleModalCheck() {
    if (modalCheckScheduled) return;
    modalCheckScheduled = true;
    setTimeout(function() {
      modalCheckScheduled = false;
      dismissEnforcementModals();
    }, 16);
  }

  function isSuspectModalNode(node) {
    if (!node || node.nodeType !== 1) return false;
    var tag = node.tagName;
    return tag === 'YTD-ENFORCEMENT-MESSAGE-VIEW-MODEL' || tag === 'TP-YT-PAPER-DIALOG';
  }

  function onDomMutations(mutations) {
    for (var i = 0; i < mutations.length; i++) {
      var added = mutations[i].addedNodes;
      if (!added || added.length === 0) continue;
      for (var j = 0; j < added.length; j++) {
        if (isSuspectModalNode(added[j])) {
          scheduleModalCheck();
          return;
        }
      }
    }
  }

  function startObserver() {
    var attachToBody = function() {
      var bodyTarget = document.body;
      if (!bodyTarget) return false;
      if (typeof MutationObserver !== 'undefined') {
        var observer = new MutationObserver(onDomMutations);
        observer.observe(bodyTarget, { childList: true, subtree: false });
      }
      dismissEnforcementModals();
      return true;
    };
    if (!attachToBody()) {
      document.addEventListener('DOMContentLoaded', attachToBody, { once: true });
    }
  }

  if (document.body) {
    startObserver();
  } else {
    document.addEventListener('DOMContentLoaded', startObserver, { once: true });
  }
})();
""".trimIndent()
}
