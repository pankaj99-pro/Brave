/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Multi-signal TunnelHealthMonitor and exponential-backoff RecoveryCoordinator.
 */
package io.braveo.vpn.health

import io.braveo.vpn.diagnostics.VpnDiagnosticSnapshot
import io.braveo.vpn.diagnostics.VpnFailureCategory
import io.braveo.vpn.engine.FastestServerEngine
import io.braveo.vpn.model.VpnServerNode
import kotlin.math.min

enum class TunnelHealthState {
    HEALTHY,
    SUSPECTED,
    DEGRADED,
    RECOVERING,
    VERIFIED
}

sealed interface RecoveryAction {
    data object None : RecoveryAction
    data object WaitForUnderlyingNetwork : RecoveryAction
    data class RebuildWithMtu(val mtu: Int) : RecoveryAction
    data object ApplyFallbackDns : RecoveryAction
    data object RebuildInterface : RecoveryAction
    data class SwitchServer(val target: VpnServerNode) : RecoveryAction
}

class TunnelHealthMonitor(
    private val suspectedThreshold: Int = 2,
    private val degradedThreshold: Int = 3
) {
    var state: TunnelHealthState = TunnelHealthState.HEALTHY
        private set

    var consecutiveFailures: Int = 0
        private set

    fun reset() {
        state = TunnelHealthState.HEALTHY
        consecutiveFailures = 0
    }

    fun onRecoveryStarted() {
        state = TunnelHealthState.RECOVERING
    }

    fun onDiagnostic(snapshot: VpnDiagnosticSnapshot): TunnelHealthState {
        // False-positive guard: an idle interval with no active failure does not degrade health
        if (snapshot.category == VpnFailureCategory.NONE) {
            consecutiveFailures = 0
            state = when (state) {
                TunnelHealthState.RECOVERING -> TunnelHealthState.VERIFIED
                TunnelHealthState.VERIFIED -> TunnelHealthState.HEALTHY
                else -> TunnelHealthState.HEALTHY
            }
            return state
        }

        consecutiveFailures += 1
        state = when {
            state == TunnelHealthState.RECOVERING -> TunnelHealthState.DEGRADED
            consecutiveFailures >= degradedThreshold -> TunnelHealthState.DEGRADED
            consecutiveFailures >= suspectedThreshold -> TunnelHealthState.SUSPECTED
            else -> state
        }
        return state
    }
}

class RecoveryCoordinator(
    private val fastestEngine: FastestServerEngine,
    private val baseCooldownMs: Long = 5_000L,
    private val maxCooldownMs: Long = 60_000L,
    private val maxRecoveriesBeforePause: Int = 4
) {
    private val serverFailureCounts = mutableMapOf<String, Int>()
    private var recoveryAttempts = 0
    private var lastRecoveryAtMs = 0L

    fun recordServerFailure(serverId: String) {
        serverFailureCounts[serverId] = (serverFailureCounts[serverId] ?: 0) + 1
    }

    fun recordRecoverySuccess() {
        recoveryAttempts = 0
    }

    fun isRecoveryExhausted(): Boolean = recoveryAttempts >= maxRecoveriesBeforePause

    fun failureCountsSnapshot(): Map<String, Int> = serverFailureCounts.toMap()

    fun currentCooldownMs(): Long {
        if (recoveryAttempts <= 0) return 0L
        val shift = (recoveryAttempts - 1).coerceIn(0, 5)
        return min(baseCooldownMs * (1L shl shift), maxCooldownMs)
    }

    fun decideAction(
        healthState: TunnelHealthState,
        category: VpnFailureCategory,
        currentServer: VpnServerNode,
        allServers: List<VpnServerNode>,
        nowMs: Long = System.currentTimeMillis()
    ): RecoveryAction {
        if (healthState != TunnelHealthState.DEGRADED) return RecoveryAction.None
        if (category == VpnFailureCategory.NONE) return RecoveryAction.None
        if (category == VpnFailureCategory.G_UNDERLYING_NETWORK_UNAVAILABLE) {
            return RecoveryAction.WaitForUnderlyingNetwork
        }

        if (recoveryAttempts >= maxRecoveriesBeforePause) {
            return RecoveryAction.None
        }

        val cooldown = currentCooldownMs()
        if (lastRecoveryAtMs > 0L && (nowMs - lastRecoveryAtMs) < cooldown) {
            return RecoveryAction.None
        }

        val action: RecoveryAction = when (category) {
            VpnFailureCategory.D_MTU_OR_FRAGMENTATION_DROP -> RecoveryAction.RebuildWithMtu(1280)
            VpnFailureCategory.C_DNS_FAILURE -> RecoveryAction.ApplyFallbackDns
            VpnFailureCategory.A_NO_TRAFFIC_ENTERING_TUNNEL,
            VpnFailureCategory.E_ROUTING_OR_SPLIT_TUNNEL_MISCONFIG -> RecoveryAction.RebuildInterface
            VpnFailureCategory.B_NO_RETURN_TRAFFIC,
            VpnFailureCategory.F_ENDPOINT_OR_SERVER_ISSUE -> {
                recordServerFailure(currentServer.id)
                val alt = fastestEngine.selectAlternative(
                    servers = allServers,
                    excludedServerId = currentServer.id,
                    failureCounts = serverFailureCounts
                )
                if (alt != null) RecoveryAction.SwitchServer(alt) else RecoveryAction.None
            }
            VpnFailureCategory.H_THROUGHPUT_COUNTER_BUG -> RecoveryAction.None
            VpnFailureCategory.G_UNDERLYING_NETWORK_UNAVAILABLE,
            VpnFailureCategory.NONE -> RecoveryAction.None
        }

        if (action != RecoveryAction.None) {
            recoveryAttempts += 1
            lastRecoveryAtMs = nowMs
        }
        return action
    }

    fun reset() {
        recoveryAttempts = 0
        lastRecoveryAtMs = 0L
        serverFailureCounts.clear()
    }

    companion object {
        const val DEFAULT_HANDSHAKE_TIMEOUT_MS = 12_000L

        fun hasHandshakeTimedOut(
            handshakeVerified: Boolean,
            elapsedSinceConnectMs: Long,
            timeoutMs: Long = DEFAULT_HANDSHAKE_TIMEOUT_MS
        ): Boolean = !handshakeVerified && elapsedSinceConnectMs >= timeoutMs
    }
}
