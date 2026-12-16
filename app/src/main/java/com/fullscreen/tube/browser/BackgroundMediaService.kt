package com.fullscreen.tube.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.LruCache
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.fullscreen.tube.MainActivity
import com.fullscreen.tube.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL

internal object BackgroundMediaBridge {
    private var activeWebViewRef: WeakReference<WebView>? = null
    @Volatile
    var isPlaying: Boolean = true
        private set
    @Volatile
    var currentTitle: String? = null
        private set
    @Volatile
    var currentHost: String? = null
        private set
    @Volatile
    var currentThumbnailUrl: String? = null
        private set
    @Volatile
    var currentDurationMs: Long = -1L
        private set
    @Volatile
    var currentPositionMs: Long = 0L
        private set
    @Volatile
    var currentVideoWidth: Int = 16
        private set
    @Volatile
    var currentVideoHeight: Int = 9
        private set
    @Volatile
    var isInPip: Boolean = false
        private set
    @Volatile
    var wasPlayingBeforePip: Boolean = false
        private set
    @Volatile
    private var playingStateObserver: ((Boolean) -> Unit)? = null

    fun setPlayingStateObserver(observer: ((Boolean) -> Unit)?) {
        playingStateObserver = observer
    }

    fun attachWebView(webView: WebView?) {
        activeWebViewRef = webView?.let { WeakReference(it) }
    }

    fun setInPipMode(inPip: Boolean) {
        isInPip = inPip
        if (!inPip) {
            wasPlayingBeforePip = false
        }
    }

    fun markPrePipPlaybackState(playing: Boolean = isPlaying) {
        wasPlayingBeforePip = playing
    }

    fun updateVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            currentVideoWidth = width
            currentVideoHeight = height
        }
    }

    fun setPlayingState(playing: Boolean) {
        val changed = isPlaying != playing
        isPlaying = playing
        if (changed) {
            playingStateObserver?.invoke(playing)
        }
    }

    fun updateMetadata(title: String?, host: String?) {
        currentTitle = title?.takeIf { it.isNotBlank() }
        currentHost = host?.takeIf { it.isNotBlank() }
    }

    fun updateRichMetadata(
        title: String?,
        artist: String?,
        thumbnailUrl: String?,
        durationMs: Long,
        positionMs: Long
    ) {
        if (!title.isNullOrBlank()) currentTitle = title
        if (!artist.isNullOrBlank()) currentHost = artist
        if (!thumbnailUrl.isNullOrBlank()) currentThumbnailUrl = thumbnailUrl
        if (durationMs > 0L) currentDurationMs = durationMs
        if (positionMs >= 0L) currentPositionMs = positionMs
    }

    fun setPipIsolation(enabled: Boolean) {
        val webView = activeWebViewRef?.get() ?: return
        val js = PipVideoController.buildPipToggleJs(enabled)
        webView.post {
            webView.evaluateJavascript(js, null)
        }
    }

    fun schedulePipAutoResumeCheck(delayMs: Long = 120L) {
        val webView = activeWebViewRef?.get() ?: return
        val js = PipVideoController.buildPipAutoResumeCheckJs()
        webView.postDelayed({
            webView.evaluateJavascript(js, null)
        }, delayMs)
    }

    fun dispatchMediaAction(action: String, onPlayStateResult: ((Boolean) -> Unit)? = null) {
        val webView = activeWebViewRef?.get() ?: return
        val js = when (action) {
            BackgroundMediaService.ACTION_PIP_PLAY -> """
                (function(){
                  window.__braveoAllowPause=false;
                  var mp=document.getElementById('movie_player');
                  if(mp&&typeof mp.playVideo==='function'){
                    try{mp.playVideo();}catch(_){}
                    return 'play';
                  }
                  var list=document.querySelectorAll('video, audio');
                  if(!list||list.length===0)return '';
                  for(var j=0;j<list.length;j++){
                    if((list[j].paused||list[j].ended)&&(list[j].src||list[j].currentSrc||list[j].readyState>0)){
                      var p=list[j].play();
                      if(p&&typeof p.catch==='function')p.catch(function(){});
                    }
                  }
                  return 'play';
                })();
            """.trimIndent()
            BackgroundMediaService.ACTION_PIP_PAUSE -> """
                (function(){
                  window.__braveoAllowPause=true;
                  setTimeout(function(){window.__braveoAllowPause=false;},600);
                  var mp=document.getElementById('movie_player');
                  if(mp&&typeof mp.pauseVideo==='function'){
                    try{mp.pauseVideo();}catch(_){}
                    return 'pause';
                  }
                  var list=document.querySelectorAll('video, audio');
                  if(!list||list.length===0)return '';
                  for(var j=0;j<list.length;j++){list[j].pause();}
                  return 'pause';
                })();
            """.trimIndent()
            BackgroundMediaService.ACTION_PLAY_PAUSE -> """
                (function(){
                  var list=document.querySelectorAll('video, audio');
                  if(!list||list.length===0)return '';
                  var anyPlaying=false;
                  for(var i=0;i<list.length;i++){if(!list[i].paused&&!list[i].ended){anyPlaying=true;break;}}
                  if(anyPlaying){
                    window.__braveoAllowPause=true;
                    setTimeout(function(){window.__braveoAllowPause=false;},600);
                  }else{
                    window.__braveoAllowPause=false;
                  }
                  for(var j=0;j<list.length;j++){
                    if(anyPlaying){list[j].pause();}
                    else if(list[j].src||list[j].currentSrc||list[j].readyState>0){list[j].play();}
                  }
                  return anyPlaying?'pause':'play';
                })();
            """.trimIndent()
            BackgroundMediaService.ACTION_NEXT -> """
                (function(){
                  var next=document.querySelector('.ytp-next-button, .next-button, .skipControl__next, [aria-label*="Next" i]');
                  if(next){next.click();return;}
                  var list=document.querySelectorAll('video, audio');
                  for(var i=0;i<list.length;i++){
                    var v=list[i];
                    if(Number.isFinite(v.duration))v.currentTime=Math.min(v.duration,v.currentTime+15);
                  }
                })();
            """.trimIndent()
            BackgroundMediaService.ACTION_PREVIOUS -> """
                (function(){
                  var prev=document.querySelector('.ytp-prev-button, .previous-button, .skipControl__previous, [aria-label*="Previous" i]');
                  if(prev){prev.click();return;}
                  var list=document.querySelectorAll('video, audio');
                  for(var i=0;i<list.length;i++){
                    var v=list[i];
                    v.currentTime=Math.max(0,v.currentTime-15);
                  }
                })();
            """.trimIndent()
            BackgroundMediaService.ACTION_STOP -> """
                (function(){
                  window.__braveoAllowPause=true;
                  setTimeout(function(){window.__braveoAllowPause=false;},600);
                  var list=document.querySelectorAll('video, audio');
                  for(var i=0;i<list.length;i++){list[i].pause();}
                })();
            """.trimIndent()
            else -> return
        }
        webView.post {
            if (
                action == BackgroundMediaService.ACTION_PLAY_PAUSE ||
                action == BackgroundMediaService.ACTION_PIP_PLAY ||
                action == BackgroundMediaService.ACTION_PIP_PAUSE
            ) {
                webView.evaluateJavascript(js) { res ->
                    val playingNow = res?.contains("play") == true
                    setPlayingState(playingNow)
                    onPlayStateResult?.invoke(playingNow)
                }
                if (action == BackgroundMediaService.ACTION_PIP_PLAY) {
                    webView.postDelayed({
                        webView.evaluateJavascript(
                            "(function(){var l=document.querySelectorAll('video,audio');for(var i=0;i<l.length;i++){if(!l[i].paused&&!l[i].ended)return 'play';}return 'pause';})()"
                        ) { res ->
                            val actual = res?.contains("play") == true
                            setPlayingState(actual)
                            onPlayStateResult?.invoke(actual)
                        }
                    }, 150L)
                }
            } else {
                webView.evaluateJavascript(js, null)
            }
        }
    }
}

/**
 * Keeps CPU awake via PARTIAL_WAKE_LOCK and provides a MediaStyle foreground notification
 * without requesting competing AudioFocus (Chromium WebView manages AudioFocus natively).
 */
class BackgroundMediaService : Service() {
    private var mediaSession: MediaSessionCompat? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var fallbackArtworkBitmap: Bitmap? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val thumbnailCache = LruCache<String, Bitmap>(12)

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        fallbackArtworkBitmap = runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.braveo_logo)
        }.getOrNull()
        mediaSession = MediaSessionCompat(this, "BraveOBgMedia").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    BackgroundMediaBridge.setPlayingState(true)
                    acquireWakeLock()
                    BackgroundMediaBridge.dispatchMediaAction(ACTION_PLAY_PAUSE)
                }

                override fun onPause() {
                    BackgroundMediaBridge.setPlayingState(false)
                    releaseWakeLock()
                    BackgroundMediaBridge.dispatchMediaAction(ACTION_PLAY_PAUSE)
                }

                override fun onSkipToNext() {
                    BackgroundMediaBridge.dispatchMediaAction(ACTION_NEXT)
                }

                override fun onSkipToPrevious() {
                    BackgroundMediaBridge.dispatchMediaAction(ACTION_PREVIOUS)
                }

                override fun onStop() {
                    releaseWakeLock()
                    BackgroundMediaBridge.dispatchMediaAction(ACTION_STOP)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> {
                val willPlay = !BackgroundMediaBridge.isPlaying
                BackgroundMediaBridge.setPlayingState(willPlay)
                if (willPlay) acquireWakeLock() else releaseWakeLock()
                BackgroundMediaBridge.dispatchMediaAction(ACTION_PLAY_PAUSE)
                updateNotification(
                    title = intent.getStringExtra(EXTRA_TITLE) ?: lastTitle,
                    subtitle = intent.getStringExtra(EXTRA_SUBTITLE) ?: lastSubtitle
                )
            }
            ACTION_NEXT, ACTION_PREVIOUS -> {
                acquireWakeLock()
                BackgroundMediaBridge.dispatchMediaAction(intent.action!!)
                updateNotification(
                    title = BackgroundMediaBridge.currentTitle ?: lastTitle,
                    subtitle = BackgroundMediaBridge.currentHost ?: lastSubtitle
                )
            }
            ACTION_STOP -> {
                releaseWakeLock()
                BackgroundMediaBridge.setPlayingState(false)
                BackgroundMediaBridge.dispatchMediaAction(ACTION_STOP)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                lastTitle = intent?.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "Playing media"
                lastSubtitle = intent?.getStringExtra(EXTRA_SUBTITLE)?.takeIf { it.isNotBlank() } ?: "BraveO Background Play"
                BackgroundMediaBridge.setPlayingState(true)
                acquireWakeLock()
                val notification = buildNotification(lastTitle, lastSubtitle)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                val thumbUrl = BackgroundMediaBridge.currentThumbnailUrl
                if (!thumbUrl.isNullOrBlank() && thumbnailCache.get(thumbUrl) == null) {
                    updateNotification(lastTitle, lastSubtitle)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "BraveO::BackgroundMediaWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L)
            }
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(WifiManager::class.java)
                @Suppress("DEPRECATION")
                wifiLock = wm?.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "BraveO::BackgroundMediaWifiLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (_: Throwable) {
            // Best-effort wake lock acquisition
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (_: Throwable) {
            // Ignore release errors
        }
    }

    private fun updateNotification(title: String, subtitle: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val thumbUrl = BackgroundMediaBridge.currentThumbnailUrl
        val cachedThumb = thumbUrl?.let { thumbnailCache.get(it) }
        nm.notify(NOTIFICATION_ID, buildNotification(title, subtitle, cachedThumb))
        if (!thumbUrl.isNullOrBlank() && cachedThumb == null) {
            serviceScope.launch {
                val downloaded = fetchThumbnailBitmap(thumbUrl) ?: return@launch
                thumbnailCache.put(thumbUrl, downloaded)
                nm.notify(NOTIFICATION_ID, buildNotification(title, subtitle, downloaded))
            }
        }
    }

    private suspend fun fetchThumbnailBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                instanceFollowRedirects = true
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun buildNotification(
        title: String,
        subtitle: String,
        artwork: Bitmap? = BackgroundMediaBridge.currentThumbnailUrl?.let { thumbnailCache.get(it) }
    ): Notification {
        val playing = BackgroundMediaBridge.isPlaying
        val displayArt = artwork ?: fallbackArtworkBitmap
        val metadataBuilder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, subtitle)
        if (BackgroundMediaBridge.currentDurationMs > 0L) {
            metadataBuilder.putLong(
                MediaMetadataCompat.METADATA_KEY_DURATION,
                BackgroundMediaBridge.currentDurationMs
            )
        }
        displayArt?.let { bmp ->
            metadataBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bmp)
            metadataBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, bmp)
        }
        mediaSession?.setMetadata(metadataBuilder.build())
        mediaSession?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    BackgroundMediaBridge.currentPositionMs,
                    1.0f
                )
                .build()
        )

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevIntent = serviceActionIntent(ACTION_PREVIOUS, 1)
        val playPauseIntent = serviceActionIntent(ACTION_PLAY_PAUSE, 2)
        val nextIntent = serviceActionIntent(ACTION_NEXT, 3)
        val stopIntent = serviceActionIntent(ACTION_STOP, 4)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.braveo_logo)
            .setLargeIcon(displayArt)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            .setOngoing(playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Previous", prevIntent)
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play",
                playPauseIntent
            )
            .addAction(android.R.drawable.ic_media_next, "Next", nextIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun serviceActionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, BackgroundMediaService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Background Media Playback",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Controls for background video and audio playback"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        releaseWakeLock()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "braveo_media_playback"
        private const val NOTIFICATION_ID = 4091
        const val ACTION_START = "com.fullscreen.tube.action.BG_MEDIA_START"
        const val ACTION_PLAY_PAUSE = "com.fullscreen.tube.action.BG_MEDIA_PLAY_PAUSE"
        const val ACTION_PIP_PLAY = "com.fullscreen.tube.action.PIP_MEDIA_PLAY"
        const val ACTION_PIP_PAUSE = "com.fullscreen.tube.action.PIP_MEDIA_PAUSE"
        const val ACTION_NEXT = "com.fullscreen.tube.action.BG_MEDIA_NEXT"
        const val ACTION_PREVIOUS = "com.fullscreen.tube.action.BG_MEDIA_PREVIOUS"
        const val ACTION_STOP = "com.fullscreen.tube.action.BG_MEDIA_STOP"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"

        private var lastTitle: String = "Playing media"
        private var lastSubtitle: String = "BraveO Background Play"

        fun start(context: Context, title: String, subtitle: String) {
            val intent = Intent(context, BackgroundMediaService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SUBTITLE, subtitle)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BackgroundMediaService::class.java))
        }
    }
}
