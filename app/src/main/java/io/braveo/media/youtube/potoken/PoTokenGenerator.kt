/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Clean-room reimplementation of Flow's Mutex-serialized PoTokenGenerator.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.youtube.potoken

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PoTokenBundle(
    val playerPoToken: String,
    val streamingPoToken: String
)

/**
 * Lazy, Mutex-serialized BotGuard PoToken orchestrator.
 * Instantiates [PoTokenMinter] only when a `requiresPoToken = true` client is reached,
 * mints a single-flight streaming PoToken bound to the visitor/session ID before player PoTokens,
 * and supports `forceRecreate = true` recovery on stale or rejected tokens.
 */
class PoTokenGenerator(
    private val minterFactory: () -> PoTokenMinter
) {
    private val lock = Mutex()
    private var activeMinter: PoTokenMinter? = null
    private var activeSessionId: String? = null
    private var cachedStreamingPoToken: String? = null

    val isInitialized: Boolean
        get() = activeMinter != null

    suspend fun getPoTokens(
        videoId: String,
        sessionId: String,
        forceRecreate: Boolean = false
    ): PoTokenBundle? = lock.withLock {
        if (videoId.isBlank() || sessionId.isBlank()) return@withLock null

        val minter = ensureMinterLocked(sessionId, forceRecreate) ?: return@withLock null
        val streamingPot = cachedStreamingPoToken ?: return@withLock null

        val playerPot = minter.mintPoToken(videoId)
        if (!playerPot.isNullOrBlank()) {
            return@withLock PoTokenBundle(
                playerPoToken = playerPot,
                streamingPoToken = streamingPot
            )
        }

        if (forceRecreate) return@withLock null

        // Retry once with a freshly recreated BotGuard session
        val recreated = ensureMinterLocked(sessionId, forceRecreate = true) ?: return@withLock null
        val freshStreamingPot = cachedStreamingPoToken ?: return@withLock null
        val freshPlayerPot = recreated.mintPoToken(videoId) ?: return@withLock null
        PoTokenBundle(
            playerPoToken = freshPlayerPot,
            streamingPoToken = freshStreamingPot
        )
    }

    suspend fun resetSession() = lock.withLock {
        activeMinter?.close()
        activeMinter = null
        activeSessionId = null
        cachedStreamingPoToken = null
    }

    private suspend fun ensureMinterLocked(
        sessionId: String,
        forceRecreate: Boolean
    ): PoTokenMinter? {
        val current = activeMinter
        val needsRecreate = forceRecreate ||
            current == null ||
            current.isDestroyed ||
            current.isExpired ||
            activeSessionId != sessionId ||
            cachedStreamingPoToken.isNullOrBlank()

        if (!needsRecreate) return current

        current?.close()
        activeMinter = null
        cachedStreamingPoToken = null
        activeSessionId = null

        val created = runCatching { minterFactory() }.getOrNull() ?: return null
        created.attest()
        val streamingPot = created.mintPoToken(sessionId)
        if (streamingPot.isNullOrBlank()) {
            created.close()
            return null
        }

        activeMinter = created
        activeSessionId = sessionId
        cachedStreamingPoToken = streamingPot
        return created
    }
}
