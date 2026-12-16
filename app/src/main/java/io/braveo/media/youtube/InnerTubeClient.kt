/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Clean-room reimplementation of Flow's InnerTube /player client.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.youtube

import io.braveo.media.model.ClientHttpProfile
import io.braveo.media.model.YouTubeClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class InnerTubeClientSpec(
    val client: YouTubeClient,
    val clientVersion: String,
    val clientId: String,
    val userAgent: String,
    val osName: String? = null,
    val osVersion: String? = null,
    val deviceMake: String? = null,
    val deviceModel: String? = null,
    val androidSdkVersion: Int? = null,
    val apiBaseUrl: String = "https://www.youtube.com/youtubei/v1/",
    val origin: String = "https://www.youtube.com"
) {
    fun toHttpProfile(): ClientHttpProfile = ClientHttpProfile(
        userAgent = userAgent,
        origin = origin,
        referer = "$origin/",
        cookiesAllowed = client.requiresPoToken
    )

    companion object {
        fun forClient(client: YouTubeClient): InnerTubeClientSpec = when (client) {
            YouTubeClient.VISIONOS -> InnerTubeClientSpec(
                client = YouTubeClient.VISIONOS,
                clientVersion = "0.1",
                clientId = "101",
                userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15",
                osName = "visionOS",
                osVersion = "1.0"
            )
            YouTubeClient.ANDROID_VR -> InnerTubeClientSpec(
                client = YouTubeClient.ANDROID_VR,
                clientVersion = "1.61.48",
                clientId = "28",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12; en_US; Oculus Quest 3; Build/SQ3A.220605.009.A1; Cronet/132.0.6808.3)",
                osName = "Android",
                osVersion = "12",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                androidSdkVersion = 32
            )
            YouTubeClient.TVHTML5 -> InnerTubeClientSpec(
                client = YouTubeClient.TVHTML5,
                clientVersion = "5.20260707",
                clientId = "7",
                userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 2.4.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/2.4.0 TV Safari/538.1",
                osName = "Tizen",
                osVersion = "2.4.0",
                deviceMake = "Samsung",
                deviceModel = "SmartTV"
            )
            YouTubeClient.IOS -> InnerTubeClientSpec(
                client = YouTubeClient.IOS,
                clientVersion = "21.03.1",
                clientId = "5",
                userAgent = "com.google.ios.youtube/21.03.1 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)",
                osName = "iPhone",
                osVersion = "18.2.22C152",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2"
            )
            YouTubeClient.WEB_REMIX -> InnerTubeClientSpec(
                client = YouTubeClient.WEB_REMIX,
                clientVersion = "1.20260114.01.00",
                clientId = "67",
                userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0",
                apiBaseUrl = "https://music.youtube.com/youtubei/v1/",
                origin = "https://music.youtube.com"
            )
            YouTubeClient.WEB -> InnerTubeClientSpec(
                client = YouTubeClient.WEB,
                clientVersion = "2.20260114.01.00",
                clientId = "1",
                userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
            )
        }
    }
}

data class RawInnerTubeFormat(
    val itag: Int,
    val url: String?,
    val signatureCipher: String?,
    val mimeType: String?,
    val bitrate: Long?,
    val width: Int?,
    val height: Int?,
    val contentLength: Long?,
    val audioTrackId: String?,
    val hasDrmKeySystem: Boolean
)

data class RawPlayerResponse(
    val playabilityStatus: String?,
    val reason: String?,
    val isLiveContent: Boolean,
    val drmIndicators: List<String>,
    val formats: List<RawInnerTubeFormat>
)

interface InnerTubePlayerTransport {
    suspend fun fetchPlayer(
        videoId: String,
        client: YouTubeClient,
        signatureTimestamp: Int?,
        poToken: String?,
        visitorData: String?
    ): RawPlayerResponse?
}

class OkHttpInnerTubeTransport(
    private val httpClient: OkHttpClient
) : InnerTubePlayerTransport {

    override suspend fun fetchPlayer(
        videoId: String,
        client: YouTubeClient,
        signatureTimestamp: Int?,
        poToken: String?,
        visitorData: String?
    ): RawPlayerResponse? = withContext(Dispatchers.IO) {
        val spec = InnerTubeClientSpec.forClient(client)
        val payload = buildPlayerPayload(spec, videoId, signatureTimestamp, poToken, visitorData)
        val req = Request.Builder()
            .url("${spec.apiBaseUrl}player?prettyPrint=false")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", spec.userAgent)
            .header("Origin", spec.origin)
            .header("Referer", "${spec.origin}/")
            .header("X-YouTube-Client-Name", spec.clientId)
            .header("X-YouTube-Client-Version", spec.clientVersion)
            .apply {
                if (!visitorData.isNullOrBlank()) {
                    header("X-Goog-Visitor-Id", visitorData)
                }
            }
            .build()

        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                android.util.Log.d("OkHttpInnerTube", "client=${client.clientName} http=${resp.code}")
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                parsePlayerResponse(body)
            }
        }.getOrNull()
    }

    internal fun buildPlayerPayload(
        spec: InnerTubeClientSpec,
        videoId: String,
        signatureTimestamp: Int?,
        poToken: String?,
        visitorData: String?
    ): JSONObject {
        val clientObj = JSONObject().apply {
            put("clientName", spec.client.clientName)
            put("clientVersion", spec.clientVersion)
            spec.osName?.let { put("osName", it) }
            spec.osVersion?.let { put("osVersion", it) }
            spec.deviceMake?.let { put("deviceMake", it) }
            spec.deviceModel?.let { put("deviceModel", it) }
            spec.androidSdkVersion?.let { put("androidSdkVersion", it) }
            if (!visitorData.isNullOrBlank()) {
                put("visitorData", visitorData)
            }
        }
        val contextObj = JSONObject().put("client", clientObj)

        return JSONObject().apply {
            put("context", contextObj)
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            if (signatureTimestamp != null) {
                put(
                    "playbackContext",
                    JSONObject().put(
                        "contentPlaybackContext",
                        JSONObject().put("signatureTimestamp", signatureTimestamp)
                    )
                )
            }
            if (!poToken.isNullOrBlank()) {
                put(
                    "serviceIntegrityDimensions",
                    JSONObject().put("poToken", poToken)
                )
            }
        }
    }

    companion object {
        fun parsePlayerResponse(jsonString: String): RawPlayerResponse {
            val root = JSONObject(jsonString)
            val visitorData = root.optJSONObject("responseContext")
                ?.optString("visitorData")
                ?.takeIf { it.isNotBlank() }
            if (visitorData != null) {
                MediaHttpClients.lastVisitorData = visitorData
            }
            val playability = root.optJSONObject("playabilityStatus")
            val status = playability?.optString("status")?.takeIf { it.isNotBlank() }
            val reason = playability?.optString("reason")?.takeIf { it.isNotBlank() }
            val videoDetails = root.optJSONObject("videoDetails")
            val isLive = videoDetails?.optBoolean("isLiveContent", false) == true

            val drmIndicators = mutableListOf<String>()
            val streamingData = root.optJSONObject("streamingData")
            if (streamingData != null) {
                if (streamingData.has("drmParams")) drmIndicators.add("drmParams")
                if (streamingData.has("licenseInfos")) drmIndicators.add("widevine_licenseInfos")
            }

            val formats = mutableListOf<RawInnerTubeFormat>()
            val combinedArrays = listOfNotNull(
                streamingData?.optJSONArray("formats"),
                streamingData?.optJSONArray("adaptiveFormats")
            )
            for (arr in combinedArrays) {
                parseFormatArray(arr, formats, drmIndicators)
            }

            return RawPlayerResponse(
                playabilityStatus = status,
                reason = reason,
                isLiveContent = isLive,
                drmIndicators = drmIndicators.distinct(),
                formats = formats
            )
        }

        private fun parseFormatArray(
            arr: JSONArray,
            out: MutableList<RawInnerTubeFormat>,
            drmIndicators: MutableList<String>
        ) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val drmFamilies = obj.optJSONArray("drmFamilies")
                val hasDrm = drmFamilies != null && drmFamilies.length() > 0
                if (drmFamilies != null && drmFamilies.length() > 0) {
                    for (j in 0 until drmFamilies.length()) {
                        drmIndicators.add(drmFamilies.optString(j, "drm"))
                    }
                }
                val audioTrack = obj.optJSONObject("audioTrack")
                val audioTrackId = audioTrack?.optString("id")?.takeIf { it.isNotBlank() }
                val rawCipher = obj.optString("signatureCipher").takeIf { it.isNotBlank() }
                    ?: obj.optString("cipher").takeIf { it.isNotBlank() }

                out.add(
                    RawInnerTubeFormat(
                        itag = obj.optInt("itag", -1),
                        url = obj.optString("url").takeIf { it.isNotBlank() },
                        signatureCipher = rawCipher,
                        mimeType = obj.optString("mimeType").takeIf { it.isNotBlank() },
                        bitrate = obj.optLong("bitrate", -1L).takeIf { it > 0L },
                        width = obj.optInt("width", -1).takeIf { it > 0 },
                        height = obj.optInt("height", -1).takeIf { it > 0 },
                        contentLength = obj.optString("contentLength").toLongOrNull()
                            ?: obj.optLong("contentLength", -1L).takeIf { it > 0L },
                        audioTrackId = audioTrackId,
                        hasDrmKeySystem = hasDrm
                    )
                )
            }
        }
    }
}
