/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * VPN network diagnostics: throughput calculation, tunnel probes, and failure classification (A-H).
 */
package io.braveo.vpn.diagnostics

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

enum class VpnFailureCategory(val code: String, val label: String) {
    NONE("OK", "Healthy"),
    A_NO_TRAFFIC_ENTERING_TUNNEL("A", "No traffic entering tunnel"),
    B_NO_RETURN_TRAFFIC("B", "Traffic sent, no return traffic"),
    C_DNS_FAILURE("C", "DNS resolution failed"),
    D_MTU_OR_FRAGMENTATION_DROP("D", "MTU / fragmentation path drop"),
    E_ROUTING_OR_SPLIT_TUNNEL_MISCONFIG("E", "Routing / split-tunnel misconfiguration"),
    F_ENDPOINT_OR_SERVER_ISSUE("F", "VPN endpoint / server unreachable or rejecting"),
    G_UNDERLYING_NETWORK_UNAVAILABLE("G", "Underlying network unavailable"),
    H_THROUGHPUT_COUNTER_BUG("H", "Throughput counter mismatch")
}

data class DiagnosticSignals(
    val underlyingNetworkAvailable: Boolean,
    val tunnelInterfaceUp: Boolean,
    val txDeltaBytes: Long,
    val rxDeltaBytes: Long,
    val windowMs: Long,
    val dnsResolved: Boolean,
    val httpsReachable: Boolean,
    val httpsTransferBytes: Long,
    val endpointReachable: Boolean
)

@Immutable
data class NetworkProbeMetrics(
    val dnsLatencyMs: Long? = null,
    val tcpConnectMs: Long? = null,
    val tlsHandshakeMs: Long? = null,
    val ttfbMs: Long? = null
)

@Immutable
data class VpnDiagnosticSnapshot(
    val category: VpnFailureCategory = VpnFailureCategory.NONE,
    val rxMbps: Double = 0.0,
    val txMbps: Double = 0.0,
    val isIdleWindow: Boolean = true,
    val dnsResolved: Boolean = false,
    val httpsReachable: Boolean = false,
    val endpointReachable: Boolean = false,
    val probeMetrics: NetworkProbeMetrics = NetworkProbeMetrics(),
    val summary: String = "Awaiting tunnel diagnostics"
)

object ThroughputCalculator {
    fun bytesToMbps(deltaBytes: Long, windowMs: Long): Double {
        if (deltaBytes <= 0L || windowMs <= 0L) return 0.0
        val bits = deltaBytes.toDouble() * 8.0
        val seconds = windowMs.toDouble() / 1000.0
        return (bits / seconds) / 1_000_000.0
    }
}

object VpnDiagnosticClassifier {
    fun classify(signals: DiagnosticSignals): VpnFailureCategory = when {
        !signals.underlyingNetworkAvailable -> VpnFailureCategory.G_UNDERLYING_NETWORK_UNAVAILABLE
        !signals.tunnelInterfaceUp -> VpnFailureCategory.E_ROUTING_OR_SPLIT_TUNNEL_MISCONFIG
        signals.httpsTransferBytes > 0L && signals.rxDeltaBytes == 0L && signals.txDeltaBytes == 0L ->
            VpnFailureCategory.H_THROUGHPUT_COUNTER_BUG
        signals.txDeltaBytes == 0L && !signals.dnsResolved && !signals.httpsReachable ->
            VpnFailureCategory.A_NO_TRAFFIC_ENTERING_TUNNEL
        signals.txDeltaBytes > 0L && signals.rxDeltaBytes == 0L && !signals.endpointReachable ->
            VpnFailureCategory.F_ENDPOINT_OR_SERVER_ISSUE
        signals.txDeltaBytes > 0L && signals.rxDeltaBytes == 0L && signals.endpointReachable ->
            VpnFailureCategory.B_NO_RETURN_TRAFFIC
        signals.rxDeltaBytes > 0L && !signals.dnsResolved ->
            VpnFailureCategory.C_DNS_FAILURE
        signals.dnsResolved && !signals.httpsReachable && signals.rxDeltaBytes > 0L ->
            VpnFailureCategory.D_MTU_OR_FRAGMENTATION_DROP
        !signals.httpsReachable ->
            VpnFailureCategory.F_ENDPOINT_OR_SERVER_ISSUE
        else -> VpnFailureCategory.NONE
    }

    fun evaluate(signals: DiagnosticSignals): VpnDiagnosticSnapshot {
        val rxMbps = ThroughputCalculator.bytesToMbps(signals.rxDeltaBytes, signals.windowMs)
        val txMbps = ThroughputCalculator.bytesToMbps(signals.txDeltaBytes, signals.windowMs)
        val isIdle = signals.txDeltaBytes == 0L && signals.rxDeltaBytes == 0L
        val category = if (isIdle && signals.dnsResolved && signals.httpsReachable) {
            VpnFailureCategory.NONE
        } else {
            classify(signals)
        }
        val summary = when (category) {
            VpnFailureCategory.NONE ->
                if (isIdle) "Tunnel idle (healthy)"
                else String.format("↓ %.2f Mbps • ↑ %.2f Mbps", rxMbps, txMbps)
            else -> "${category.code}: ${category.label}"
        }
        return VpnDiagnosticSnapshot(
            category = category,
            rxMbps = rxMbps,
            txMbps = txMbps,
            isIdleWindow = isIdle,
            dnsResolved = signals.dnsResolved,
            httpsReachable = signals.httpsReachable,
            endpointReachable = signals.endpointReachable,
            summary = summary
        )
    }
}

interface TunnelProbeRunner {
    suspend fun checkDnsOverTunnel(host: String = "one.one.one.one"): Boolean
    suspend fun checkHttpsTransferOverTunnel(url: String = "https://1.1.1.1/cdn-cgi/trace"): Long
    suspend fun checkEndpointReachable(host: String, port: Int): Boolean
    suspend fun measureIndependentMetrics(url: String = "https://1.1.1.1/cdn-cgi/trace"): NetworkProbeMetrics =
        NetworkProbeMetrics()
}

class DefaultTunnelProbeRunner(
    private val protectSocket: (Socket) -> Boolean,
    private val tunnelHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()
) : TunnelProbeRunner {

    override suspend fun checkDnsOverTunnel(host: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            InetAddress.getAllByName(host).isNotEmpty()
        }.getOrDefault(false)
    }

    override suspend fun checkHttpsTransferOverTunnel(url: String): Long = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).get().build()
            tunnelHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching 0L
                resp.body?.bytes()?.size?.toLong() ?: 0L
            }
        }.getOrDefault(0L)
    }

    override suspend fun checkEndpointReachable(host: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val socket = Socket()
            protectSocket(socket)
            socket.use { s ->
                s.connect(InetSocketAddress(host, port), 1500)
            }
            true
        }.getOrDefault(false)
    }

    override suspend fun measureIndependentMetrics(url: String): NetworkProbeMetrics = withContext(Dispatchers.IO) {
        val dnsStart = AtomicLong(0L)
        val dnsMs = AtomicLong(-1L)
        val tcpStart = AtomicLong(0L)
        val tcpMs = AtomicLong(-1L)
        val tlsStart = AtomicLong(0L)
        val tlsMs = AtomicLong(-1L)
        val reqStart = AtomicLong(0L)
        val ttfbMs = AtomicLong(-1L)

        val listener = object : EventListener() {
            override fun callStart(call: Call) {
                reqStart.set(System.nanoTime())
            }
            override fun dnsStart(call: Call, domainName: String) {
                dnsStart.set(System.nanoTime())
            }
            override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
                val s = dnsStart.get()
                if (s > 0L) dnsMs.set(((System.nanoTime() - s) / 1_000_000L).coerceAtLeast(1L))
            }
            override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: java.net.Proxy) {
                tcpStart.set(System.nanoTime())
            }
            override fun secureConnectStart(call: Call) {
                val ts = tcpStart.get()
                if (ts > 0L && tcpMs.get() < 0L) {
                    tcpMs.set(((System.nanoTime() - ts) / 1_000_000L).coerceAtLeast(1L))
                }
                tlsStart.set(System.nanoTime())
            }
            override fun secureConnectEnd(call: Call, handshake: okhttp3.Handshake?) {
                val s = tlsStart.get()
                if (s > 0L) tlsMs.set(((System.nanoTime() - s) / 1_000_000L).coerceAtLeast(1L))
            }
            override fun responseHeadersStart(call: Call) {
                val s = reqStart.get()
                if (s > 0L) ttfbMs.set(((System.nanoTime() - s) / 1_000_000L).coerceAtLeast(1L))
            }
        }

        val timedClient = tunnelHttpClient.newBuilder()
            .eventListener(listener)
            .build()

        runCatching {
            val req = Request.Builder().url(url).get().build()
            timedClient.newCall(req).execute().use { resp ->
                resp.body?.close()
            }
        }

        NetworkProbeMetrics(
            dnsLatencyMs = dnsMs.get().takeIf { it >= 0L },
            tcpConnectMs = tcpMs.get().takeIf { it >= 0L },
            tlsHandshakeMs = tlsMs.get().takeIf { it >= 0L },
            ttfbMs = ttfbMs.get().takeIf { it >= 0L }
        )
    }
}
