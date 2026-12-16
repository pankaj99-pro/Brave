package io.braveo.media.model

import java.security.MessageDigest

enum class YouTubeClient(
    val clientName: String,
    val useWebPoTokens: Boolean,
    val requiresPoToken: Boolean = useWebPoTokens,
    val requiresCipherDeobfuscation: Boolean = useWebPoTokens,
    val supportsNParamTransform: Boolean = useWebPoTokens
) {
    VISIONOS("VISIONOS", useWebPoTokens = false, requiresPoToken = false, requiresCipherDeobfuscation = false, supportsNParamTransform = false),
    ANDROID_VR("ANDROID_VR", useWebPoTokens = false, requiresPoToken = false, requiresCipherDeobfuscation = false, supportsNParamTransform = false),
    TVHTML5("TVHTML5", useWebPoTokens = false, requiresPoToken = false, requiresCipherDeobfuscation = true, supportsNParamTransform = true),
    IOS("IOS", useWebPoTokens = false, requiresPoToken = false, requiresCipherDeobfuscation = false, supportsNParamTransform = false),
    WEB_REMIX("WEB_REMIX", useWebPoTokens = true, requiresPoToken = true, requiresCipherDeobfuscation = true, supportsNParamTransform = true),
    WEB("WEB", useWebPoTokens = true, requiresPoToken = true, requiresCipherDeobfuscation = true, supportsNParamTransform = true)
}

enum class MediaDownloadStatus {
    SUPPORTED,
    UNSUPPORTED,
    PROTECTED,
    INACCESSIBLE,
    UNKNOWN
}

enum class MediaKind {
    VIDEO,
    AUDIO,
    MANIFEST,
    UNKNOWN
}

sealed class MediaSource {
    data class Progressive(val url: String, val mime: String?) : MediaSource()
    data class Hls(val manifestUrl: String) : MediaSource()
    data class Dash(val mpdUrl: String) : MediaSource()
    data class YouTube(val videoId: String, val client: YouTubeClient) : MediaSource()
    data class Blob(val blobUrl: String, val exportable: Boolean) : MediaSource()
}

data class MediaFormat(
    val id: String,
    val mimeType: String? = null,
    val container: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val bitrateBps: Long? = null,
    val hasAudio: Boolean = false,
    val hasVideo: Boolean = false,
    val contentLengthBytes: Long? = null,
    val url: String? = null,
    val itag: Int? = null
)

data class MediaMetadata(
    val title: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val contentLengthBytes: Long? = null,
    val acceptsByteRanges: Boolean = false
)

data class MediaDetectionResult(
    val id: String,
    val source: MediaSource,
    val kind: MediaKind,
    val status: MediaDownloadStatus,
    val formats: List<MediaFormat> = emptyList(),
    val metadata: MediaMetadata = MediaMetadata(),
    val reason: String? = null
) {
    val isDownloadEligible: Boolean
        get() = status == MediaDownloadStatus.SUPPORTED
}

enum class YouTubeDownloadStatus {
    SUPPORTED,
    PROTECTED,
    INACCESSIBLE,
    UNKNOWN;

    fun toMediaDownloadStatus(): MediaDownloadStatus = when (this) {
        SUPPORTED -> MediaDownloadStatus.SUPPORTED
        PROTECTED -> MediaDownloadStatus.PROTECTED
        INACCESSIBLE -> MediaDownloadStatus.INACCESSIBLE
        UNKNOWN -> MediaDownloadStatus.UNKNOWN
    }
}

data class YouTubeStreamFormat(
    val itag: Int,
    val url: String?,
    val mimeType: String? = null,
    val codec: String? = null,
    val bitrate: Long? = null,
    val isDrmProtected: Boolean = false,
    val hasAudio: Boolean = false,
    val hasVideo: Boolean = false,
    val width: Int? = null,
    val height: Int? = null,
    val contentLength: Long? = null,
    val audioTrackId: String? = null
) {
    val isPlayableHttpStream: Boolean
        get() = !isDrmProtected &&
            !url.isNullOrBlank() &&
            (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true))
}

data class YouTubeStreamProbeResult(
    val videoId: String,
    val client: YouTubeClient,
    val playabilityStatus: String? = null,
    val isDrmProtected: Boolean = false,
    val drmIndicators: List<String> = emptyList(),
    val isLiveStream: Boolean = false,
    val formats: List<YouTubeStreamFormat> = emptyList(),
    val errorReason: String? = null
) {
    fun hasDrmSignals(): Boolean {
        if (isDrmProtected) return true
        if (drmIndicators.any { indicator ->
                indicator.contains("drm", ignoreCase = true) ||
                    indicator.contains("widevine", ignoreCase = true) ||
                    indicator.contains("playready", ignoreCase = true)
            }
        ) {
            return true
        }
        val reason = errorReason.orEmpty()
        return reason.contains("widevine", ignoreCase = true) ||
            reason.contains("playready", ignoreCase = true) ||
            reason.contains("drmParams", ignoreCase = true)
    }
}

data class ClientHttpProfile(
    val userAgent: String,
    val origin: String? = null,
    val referer: String? = null,
    val cookiesAllowed: Boolean = false
)

data class YouTubeStreamResult(
    val status: YouTubeDownloadStatus,
    val videoUrl: String? = null,
    val audioUrl: String? = null,
    val mimeType: String? = null,
    val codec: String? = null,
    val bitrate: Long? = null,
    val contentLength: Long? = null,
    val hasAudioTrackSelection: Boolean = false,
    val reason: String? = null,
    val client: YouTubeClient? = null,
    val httpProfile: ClientHttpProfile? = null
) {
    val isDownloadable: Boolean
        get() = status == YouTubeDownloadStatus.SUPPORTED
}

data class YouTubeClassificationResult(
    val videoId: String,
    val status: YouTubeDownloadStatus,
    val client: YouTubeClient? = null,
    val playableStreams: List<YouTubeStreamFormat> = emptyList(),
    val reason: String? = null
) {
    val canShowDownloadButton: Boolean
        get() = status == YouTubeDownloadStatus.SUPPORTED

    fun toStreamResult(): YouTubeStreamResult {
        if (status != YouTubeDownloadStatus.SUPPORTED || playableStreams.isEmpty()) {
            return YouTubeStreamResult(
                status = status,
                reason = reason
            )
        }
        val muxed = playableStreams
            .filter { it.hasVideo && it.hasAudio }
            .maxWithOrNull(compareBy<YouTubeStreamFormat> { it.height ?: 0 }.thenBy { it.bitrate ?: 0L })
        val bestVideo = playableStreams
            .filter { it.hasVideo }
            .maxWithOrNull(compareBy<YouTubeStreamFormat> { it.height ?: 0 }.thenBy { it.bitrate ?: 0L })
        val bestAudio = playableStreams
            .filter { it.hasAudio && !it.hasVideo }
            .maxByOrNull { it.bitrate ?: 0L }
            ?: muxed

        val primary = bestVideo ?: bestAudio ?: playableStreams.first()
        val distinctAudioTracks = playableStreams
            .mapNotNull { it.audioTrackId?.takeIf(String::isNotBlank) }
            .distinct()
            .size > 1

        val combinedLength = if (bestVideo != null && !bestVideo.hasAudio && bestAudio != null) {
            val vLen = bestVideo.contentLength?.takeIf { it > 0L }
            val aLen = bestAudio.contentLength?.takeIf { it > 0L }
            if (vLen != null && aLen != null) vLen + aLen else vLen ?: aLen
        } else {
            primary.contentLength?.takeIf { it > 0L }
        }

        return YouTubeStreamResult(
            status = status,
            videoUrl = bestVideo?.url,
            audioUrl = bestAudio?.url,
            mimeType = primary.mimeType,
            codec = primary.codec,
            bitrate = primary.bitrate,
            contentLength = combinedLength,
            hasAudioTrackSelection = distinctAudioTracks,
            reason = reason,
            client = client,
            httpProfile = client?.let { defaultHttpProfileFor(it) }
        )
    }

    private fun defaultHttpProfileFor(ytClient: YouTubeClient): ClientHttpProfile = when (ytClient) {
        YouTubeClient.IOS -> ClientHttpProfile(
            userAgent = "com.google.ios.youtube/21.03.1 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)",
            origin = "https://www.youtube.com",
            referer = "https://www.youtube.com/",
            cookiesAllowed = false
        )
        YouTubeClient.ANDROID_VR -> ClientHttpProfile(
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12; en_US; Oculus Quest 3; Build/SQ3A.220605.009.A1; Cronet/132.0.6808.3)",
            origin = "https://www.youtube.com",
            referer = "https://www.youtube.com/",
            cookiesAllowed = false
        )
        YouTubeClient.VISIONOS -> ClientHttpProfile(
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15",
            origin = "https://www.youtube.com",
            referer = "https://www.youtube.com/",
            cookiesAllowed = false
        )
        YouTubeClient.TVHTML5 -> ClientHttpProfile(
            userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 2.4.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/2.4.0 TV Safari/538.1",
            origin = "https://www.youtube.com",
            referer = "https://www.youtube.com/",
            cookiesAllowed = false
        )
        YouTubeClient.WEB_REMIX -> ClientHttpProfile(
            userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0",
            origin = "https://music.youtube.com",
            referer = "https://music.youtube.com/",
            cookiesAllowed = true
        )
        YouTubeClient.WEB -> ClientHttpProfile(
            userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0",
            origin = "https://www.youtube.com",
            referer = "https://www.youtube.com/",
            cookiesAllowed = true
        )
    }
}

internal fun stableMediaId(key: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
    return digest.take(12).joinToString("") { "%02x".format(it) }
}
