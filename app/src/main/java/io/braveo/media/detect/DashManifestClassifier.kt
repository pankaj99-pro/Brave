package io.braveo.media.detect

import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaFormat
import io.braveo.media.model.stableMediaId
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Bounded, XXE-hardened DASH MPD classifier.
 * Rejects manifests with ContentProtection declarations, malformed XML, or oversized payloads.
 */
internal object DashManifestClassifier {
    const val MAX_MANIFEST_BYTES = 512 * 1024

    fun classify(mpdUrl: String, rawMpd: String): ManifestClassification {
        if (rawMpd.isBlank()) {
            return ManifestClassification(
                status = MediaDownloadStatus.UNKNOWN,
                reason = "Empty DASH manifest"
            )
        }
        if (rawMpd.toByteArray(Charsets.UTF_8).size > MAX_MANIFEST_BYTES) {
            return ManifestClassification(
                status = MediaDownloadStatus.UNKNOWN,
                reason = "DASH manifest exceeds max size limit"
            )
        }

        val doc = try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isXIncludeAware = false
                isExpandEntityReferences = false
                setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            factory.newDocumentBuilder().parse(InputSource(StringReader(rawMpd)))
        } catch (_: Throwable) {
            return ManifestClassification(
                status = MediaDownloadStatus.UNKNOWN,
                reason = "Malformed DASH XML"
            )
        }

        val root = doc.documentElement ?: return ManifestClassification(
            status = MediaDownloadStatus.UNKNOWN,
            reason = "Missing MPD root element"
        )
        val rootName = (root.localName ?: root.tagName).lowercase()
        if (rootName != "mpd") {
            return ManifestClassification(
                status = MediaDownloadStatus.UNKNOWN,
                reason = "Root element is not MPD"
            )
        }

        val allElements = doc.getElementsByTagName("*")
        val formats = mutableListOf<MediaFormat>()
        var repIndex = 0

        for (i in 0 until allElements.length) {
            val element = allElements.item(i) as? Element ?: continue
            val name = (element.localName ?: element.tagName).lowercase()
            if (name == "contentprotection") {
                return ManifestClassification(
                    status = MediaDownloadStatus.PROTECTED,
                    reason = "DASH manifest declares ContentProtection"
                )
            }
            if (name == "representation") {
                val parent = element.parentNode as? Element
                val parentMime = parent?.getAttribute("mimeType")?.takeIf { it.isNotBlank() }
                val mime = element.getAttribute("mimeType").takeIf { it.isNotBlank() } ?: parentMime
                val width = element.getAttribute("width").toIntOrNull()
                val height = element.getAttribute("height").toIntOrNull()
                val bandwidth = element.getAttribute("bandwidth").toLongOrNull()
                val repId = element.getAttribute("id").takeIf { it.isNotBlank() } ?: repIndex.toString()
                val lowerMime = mime.orEmpty().lowercase()
                formats.add(
                    MediaFormat(
                        id = stableMediaId("$mpdUrl#dash-$repId"),
                        mimeType = mime ?: "application/dash+xml",
                        container = "dash",
                        width = width,
                        height = height,
                        bitrateBps = bandwidth,
                        hasAudio = lowerMime.startsWith("audio/"),
                        hasVideo = lowerMime.startsWith("video/") || width != null || height != null,
                        contentLengthBytes = null
                    )
                )
                repIndex++
            }
        }

        return ManifestClassification(
            status = MediaDownloadStatus.SUPPORTED,
            formats = formats
        )
    }
}
