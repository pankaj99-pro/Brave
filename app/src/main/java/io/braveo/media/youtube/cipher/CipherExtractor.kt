/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Clean-room reimplementation of Flow's cipher & n-parameter extractor.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.youtube.cipher

data class ExtractedCipherSpec(
    val signatureFunctionName: String?,
    val signatureSnippet: String?,
    val sigConstantArgs: List<Int>? = null,
    val sigPreprocessFunc: String? = null,
    val sigPreprocessArgs: List<Int>? = null,
    val nTransformFunctionName: String?,
    val nTransformSnippet: String?,
    val nAcceptsUrl: Boolean = false,
    val signatureTimestamp: Int? = null,
    val hasComputedArrayIndices: Boolean = false
)

data class KnownPlayerConfig(
    val sigFunctionName: String,
    val nTransformFunctionName: String?,
    val signatureTimestamp: Int
)

class CipherExtractor(
    private val knownConfigs: Map<String, KnownPlayerConfig> = DEFAULT_KNOWN_CONFIGS
) {
    private val stringArrayPattern = Regex(
        """(?:var\s+|[,;]\s*)([A-Za-z0-9_${'$'}]{1,6})\s*=\s*(?:"[^"]{100,}"|'[^']{100,}')\s*\.\s*split\s*\(\s*["']([;{}])["']\s*\)"""
    )

    private val sigTimestampPattern = Regex("""signatureTimestamp\s*[=:]\s*(\d+)""")

    private val sigCallSitePattern = Regex(
        """\.sp\s*,\s*[A-Za-z0-9_${'$'}]+\s*=\s*([A-Za-z0-9_${'$'}]+)\(\s*(\d+)\s*,\s*(\d+)\s*,\s*([A-Za-z0-9_${'$'}]+)\(\s*(\d+)\s*,\s*(\d+)\s*,\s*[A-Za-z0-9_${'$'}]+\.s\s*\)\s*\)"""
    )

    private val sigFunctionPatterns = listOf(
        Regex("""&&\s*\(\s*[a-zA-Z0-9_${'$'}]+\s*=\s*([a-zA-Z0-9_${'$'}]+)\s*\(\s*(\d+)\s*,\s*decodeURIComponent\s*\(\s*[a-zA-Z0-9_${'$'}]+(?:\s*\.\s*[a-z])?\s*\)"""),
        Regex("""(?:var\s+|[\s;,])([a-zA-Z0-9_${'$'}]+)\s*=\s*function\(([a-zA-Z0-9_${'$'}]+)\)\{\s*\2\s*=\s*\2\.split\(["']["']\)[^}]*\.join\(["']["']\)\s*\}"""),
        Regex("""function\s+([a-zA-Z0-9_${'$'}]+)\(([a-zA-Z0-9_${'$'}]+)\)\{\s*\2\s*=\s*\2\.split\(["']["']\)[^}]*\.join\(["']["']\)\s*\}"""),
        Regex("""\bm=([a-zA-Z0-9_${'$'}]{2,})\(decodeURIComponent\(h\.s\)\)"""),
        Regex("""\b[cs]\s*&&\s*[adf]\.set\([^,]+\s*,\s*encodeURIComponent\(([a-zA-Z0-9_${'$'}]+)\(""")
    )

    private val nUrlWrapperPatterns = listOf(
        Regex("""([a-zA-Z0-9_${'$'}]+)\s*=\s*function\(([a-zA-Z0-9_${'$'}]+)\)\s*\{\s*try\s*\{\s*var\s+[a-zA-Z0-9_${'$'}]+\s*=\s*\(new\s+g\.[a-zA-Z0-9_${'$'}]+\(\2\s*,\s*!0\)\)\.get\("n"\)"""),
        Regex("""([a-zA-Z0-9_${'$'}]+)\s*=\s*function\(([a-zA-Z0-9_${'$'}]+)\)\s*\{[^{}]{0,300}\.get\("n"\)[^{}]{0,300}/\\?/n\\?/""")
    )

    private val nFunctionPatterns = listOf(
        Regex("""(?:var\s+|[\s;,])([a-zA-Z0-9_${'$'}]+)\s*=\s*function\(([a-zA-Z0-9_${'$'}]+)\)\{[^}]*?enhanced_except_[^}]*\}"""),
        Regex("""(?:var\s+|[\s;,])([a-zA-Z0-9_${'$'}]+)\s*=\s*function\(([a-zA-Z0-9_${'$'}]+)\)\{[^}]*?\.join\(["']["']\)[^}]*\}"""),
        Regex("""\.get\(["']n["']\)\)\s*&&\s*\([a-zA-Z0-9_${'$'}]+\s*=\s*([a-zA-Z0-9_${'$'}]+)(?:\[\d+\])?\(""")
    )

    fun extract(playerJs: String, playerId: String? = null): ExtractedCipherSpec {
        val callSiteMatch = sigCallSitePattern.find(playerJs)
        var sigName: String? = null
        var sigSnippet: String? = null
        var sigConstArgs: List<Int>? = null
        var sigPreprocessFunc: String? = null
        var sigPreprocessArgs: List<Int>? = null

        if (callSiteMatch != null) {
            val (name, a, b, preprocess, c, d) = callSiteMatch.destructured
            sigName = name
            sigConstArgs = listOf(a.toInt(), b.toInt())
            sigPreprocessFunc = preprocess
            sigPreprocessArgs = listOf(c.toInt(), d.toInt())
        } else {
            val sigMatch = sigFunctionPatterns.firstNotNullOfOrNull { it.find(playerJs) }
            sigName = sigMatch?.groupValues?.getOrNull(1)
            val constArg = sigMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
            if (constArg != null) {
                sigConstArgs = listOf(constArg)
            } else {
                sigSnippet = sigMatch?.value?.takeIf { it.contains("function") }
            }
        }

        val nUrlMatch = nUrlWrapperPatterns.firstNotNullOfOrNull { it.find(playerJs) }
        var nName: String? = nUrlMatch?.groupValues?.getOrNull(1)
        var nSnippet: String? = null
        val nAcceptsUrl = nUrlMatch != null
        if (nName == null) {
            val nMatch = nFunctionPatterns.firstNotNullOfOrNull { pattern ->
                pattern.findAll(playerJs).firstOrNull { match ->
                    match.groupValues.getOrNull(1) != sigName
                }
            }
            nName = nMatch?.groupValues?.getOrNull(1)
            nSnippet = nMatch?.value?.takeIf { it.contains("function") }
        }

        var sigTs = sigTimestampPattern.find(playerJs)?.groupValues?.getOrNull(1)?.toIntOrNull()

        if ((sigName == null || nName == null || sigTs == null) && playerId != null) {
            knownConfigs[playerId]?.let { fallback ->
                if (sigName == null) sigName = fallback.sigFunctionName
                if (nName == null) nName = fallback.nTransformFunctionName
                if (sigTs == null) sigTs = fallback.signatureTimestamp
            }
        }

        return ExtractedCipherSpec(
            signatureFunctionName = sigName,
            signatureSnippet = sigSnippet,
            sigConstantArgs = sigConstArgs,
            sigPreprocessFunc = sigPreprocessFunc,
            sigPreprocessArgs = sigPreprocessArgs,
            nTransformFunctionName = nName,
            nTransformSnippet = nSnippet,
            nAcceptsUrl = nAcceptsUrl,
            signatureTimestamp = sigTs,
            hasComputedArrayIndices = hasComputedArrayIndices(playerJs)
        )
    }

    fun hasComputedArrayIndices(playerJs: String): Boolean {
        val arrayName = stringArrayPattern.find(playerJs)?.groupValues?.getOrNull(1) ?: return false
        return Regex("""\b${Regex.escape(arrayName)}\[[^\]\d]""").containsMatchIn(playerJs)
    }

    companion object {
        val DEFAULT_KNOWN_CONFIGS: Map<String, KnownPlayerConfig> = mapOf(
            "74edf1a3" to KnownPlayerConfig(
                sigFunctionName = "JI",
                nTransformFunctionName = "GU",
                signatureTimestamp = 20522
            ),
            "f4c47414" to KnownPlayerConfig(
                sigFunctionName = "hJ",
                nTransformFunctionName = null,
                signatureTimestamp = 20543
            )
        )
    }
}
