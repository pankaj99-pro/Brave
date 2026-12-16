/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Smart "Fastest Server" engine probing live RTT across regions with VpnService.protect support.
 */
package io.braveo.vpn.engine

import io.braveo.vpn.model.VpnServerNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

fun interface LatencyProber {
    suspend fun measureRttMs(host: String, port: Int): Int?
}

class SocketLatencyProber(
    private val timeoutMs: Int = 1200,
    private val protectSocket: (Socket) -> Boolean = { true }
) : LatencyProber {

    override suspend fun measureRttMs(host: String, port: Int): Int? = withContext(Dispatchers.IO) {
        runCatching {
            val socket = Socket()
            protectSocket(socket)
            val start = System.nanoTime()
            socket.use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
            }
            ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
        }.getOrNull()
    }
}

class FastestServerEngine(
    private val prober: LatencyProber
) {
    suspend fun probeAll(
        servers: List<VpnServerNode>,
        failureCounts: Map<String, Int> = emptyMap()
    ): List<VpnServerNode> = coroutineScope {
        servers.map { node ->
            async {
                val rtt = prober.measureRttMs(node.endpointHost, node.endpointPort)
                node.copy(latencyMs = rtt)
            }
        }.awaitAll().sortedWith(
            compareBy<VpnServerNode> { scoreNode(it, failureCounts[it.id] ?: 0) }
                .thenBy { it.loadPercent }
        )
    }

    fun selectFastest(
        servers: List<VpnServerNode>,
        failureCounts: Map<String, Int> = emptyMap()
    ): VpnServerNode? =
        servers.minByOrNull { scoreNode(it, failureCounts[it.id] ?: 0) }

    fun selectAlternative(
        servers: List<VpnServerNode>,
        excludedServerId: String,
        failureCounts: Map<String, Int> = emptyMap()
    ): VpnServerNode? =
        servers
            .filter { it.id != excludedServerId && it.latencyMs != null }
            .minByOrNull { scoreNode(it, failureCounts[it.id] ?: 0) }

    internal fun scoreNode(node: VpnServerNode, recentFailures: Int = 0): Int {
        val rtt = node.latencyMs ?: UNREACHABLE_PENALTY_MS
        val failurePenalty = recentFailures.coerceAtLeast(0) * FAILURE_PENALTY_MS
        // Combine live RTT (ms) + weighted server load (0..100 -> 0..50ms equivalent) + failure history
        return rtt + (node.loadPercent / 2) + failurePenalty
    }

    companion object {
        private const val UNREACHABLE_PENALTY_MS = 9999
        private const val FAILURE_PENALTY_MS = 250
    }
}
