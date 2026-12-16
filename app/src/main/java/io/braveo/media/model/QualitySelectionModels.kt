package io.braveo.media.model

/**
 * Provider-independent representation of a selectable download quality option.
 * All fields must originate from verified source metadata; missing sizes or
 * resolutions remain null rather than being fabricated.
 */
data class MediaQualityOption(
    val id: String,
    val label: String,
    val kind: MediaKind,
    val videoFormat: MediaFormat? = null,
    val audioFormat: MediaFormat? = null,
    val requiresMuxing: Boolean = false,
    val estimatedBytes: Long? = null,
    val container: String? = null,
    val codecSummary: String? = null
) {
    val isAudioOnly: Boolean
        get() = kind == MediaKind.AUDIO || (videoFormat == null && audioFormat != null)
}

/**
 * Dynamic catalog of selectable video and audio-only options for a detected source.
 */
data class MediaQualityCatalog(
    val sourceId: String,
    val providerName: String,
    val videoOptions: List<MediaQualityOption> = emptyList(),
    val audioOptions: List<MediaQualityOption> = emptyList()
) {
    val hasOptions: Boolean
        get() = videoOptions.isNotEmpty() || audioOptions.isNotEmpty()
}

/**
 * Common interface allowing any permitted media provider (progressive, HLS, DASH,
 * or authorized platform providers) to supply dynamic quality options without
 * coupling the UI to provider internals.
 */
fun interface MediaFormatProvider {
    suspend fun resolveFormats(result: MediaDetectionResult): MediaQualityCatalog
}

/**
 * Builds a [MediaQualityCatalog] strictly from discovered [MediaFormat] entries.
 * Never fabricates missing resolutions, bitrates, or file sizes, and returns an
 * empty catalog whenever [MediaDetectionResult.isDownloadEligible] is false.
 */
class DefaultMediaQualityCatalogBuilder(
    private val allowTrackCombination: Boolean = false
) : MediaFormatProvider {

    override suspend fun resolveFormats(result: MediaDetectionResult): MediaQualityCatalog =
        build(result, providerName = result.source::class.java.simpleName)

    fun build(
        result: MediaDetectionResult,
        providerName: String = result.source::class.java.simpleName
    ): MediaQualityCatalog {
        if (!result.isDownloadEligible || result.formats.isEmpty()) {
            return MediaQualityCatalog(
                sourceId = result.id,
                providerName = providerName
            )
        }

        val audioOnlyFormats = result.formats
            .filter { it.hasAudio && !it.hasVideo }
            .sortedByDescending { it.bitrateBps ?: 0L }

        val bestAudio = audioOnlyFormats.firstOrNull()

        val videoOptions = result.formats
            .filter { it.hasVideo }
            .sortedWith(
                compareByDescending<MediaFormat> { it.height ?: 0 }
                    .thenByDescending { it.bitrateBps ?: 0L }
            )
            .map { format ->
                if (format.hasAudio) {
                    MediaQualityOption(
                        id = format.id,
                        label = buildVideoLabel(format),
                        kind = MediaKind.VIDEO,
                        videoFormat = format,
                        audioFormat = format,
                        requiresMuxing = false,
                        estimatedBytes = format.contentLengthBytes?.takeIf { it > 0L },
                        container = format.container,
                        codecSummary = format.mimeType
                    )
                } else {
                    val pairedAudio = if (allowTrackCombination) bestAudio else null
                    val combinedBytes = if (pairedAudio != null) {
                        val vBytes = format.contentLengthBytes?.takeIf { it > 0L }
                        val aBytes = pairedAudio.contentLengthBytes?.takeIf { it > 0L }
                        if (vBytes != null && aBytes != null) vBytes + aBytes else null
                    } else {
                        format.contentLengthBytes?.takeIf { it > 0L }
                    }
                    MediaQualityOption(
                        id = if (pairedAudio != null) "${format.id}+${pairedAudio.id}" else format.id,
                        label = buildVideoLabel(format),
                        kind = MediaKind.VIDEO,
                        videoFormat = format,
                        audioFormat = pairedAudio,
                        requiresMuxing = pairedAudio != null,
                        estimatedBytes = combinedBytes,
                        container = format.container,
                        codecSummary = format.mimeType
                    )
                }
            }

        val audioOptions = audioOnlyFormats.map { format ->
            MediaQualityOption(
                id = format.id,
                label = buildAudioLabel(format),
                kind = MediaKind.AUDIO,
                videoFormat = null,
                audioFormat = format,
                requiresMuxing = false,
                estimatedBytes = format.contentLengthBytes?.takeIf { it > 0L },
                container = format.container,
                codecSummary = format.mimeType
            )
        }

        return MediaQualityCatalog(
            sourceId = result.id,
            providerName = providerName,
            videoOptions = videoOptions,
            audioOptions = audioOptions
        )
    }

    private fun buildVideoLabel(format: MediaFormat): String {
        val h = format.height
        val w = format.width
        return when {
            h != null && h > 0 -> "${h}p"
            w != null && w > 0 -> "${w}w"
            !format.container.isNullOrBlank() -> format.container.uppercase()
            else -> "Video"
        }
    }

    private fun buildAudioLabel(format: MediaFormat): String {
        val kbps = format.bitrateBps?.takeIf { it > 0L }?.div(1000L)
        return when {
            kbps != null && kbps > 0L -> "$kbps kbps"
            !format.container.isNullOrBlank() -> format.container.uppercase()
            else -> "Audio"
        }
    }
}
