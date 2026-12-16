/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Immutable WireGuard VPN models for multi-region selection, routing, and state.
 */
package io.braveo.vpn.model

import androidx.compose.runtime.Immutable

@Immutable
data class VpnServerNode(
    val id: String,
    val countryCode: String,
    val countryName: String,
    val city: String,
    val flagEmoji: String,
    val endpointHost: String,
    val endpointPort: Int,
    val publicKey: String,
    val loadPercent: Int,
    val latencyMs: Int? = null,
    val ipv6EndpointHost: String? = null,
    val isImported: Boolean = false
)

enum class VpnRoutingMode {
    BRAVE_ONLY,
    FULL_DEVICE
}

@Immutable
data class VpnRoutingConfig(
    val mode: VpnRoutingMode = VpnRoutingMode.BRAVE_ONLY,
    val bypassedPackages: Set<String> = emptySet(),
    val dnsServers: List<String> = listOf("1.1.1.1", "9.9.9.9"),
    val blockIpv6Leaks: Boolean = true,
    val mtu: Int? = null,
    val useIpv6Endpoint: Boolean = false
)

data class VpnPeerConfig(
    val server: VpnServerNode,
    val assignedAddressCidr: String,
    val assignedAddresses: List<String> = listOf(assignedAddressCidr),
    val allowedIps: List<String>,
    val dnsServers: List<String>,
    val presharedKey: String? = null,
    val persistentKeepaliveSec: Int = 25,
    val clientPrivateKeyBase64: String? = null
)

sealed interface VpnConnectionState {
    data object Disconnected : VpnConnectionState
    data class Connecting(val server: VpnServerNode) : VpnConnectionState
    data class Verifying(val server: VpnServerNode) : VpnConnectionState
    data class Connected(
        val server: VpnServerNode,
        val connectedSinceMs: Long,
        val rxBytes: Long = 0L,
        val txBytes: Long = 0L,
        val handshakeVerified: Boolean = false
    ) : VpnConnectionState
    data class Reconnecting(val server: VpnServerNode) : VpnConnectionState
    data class Error(val reason: String) : VpnConnectionState
}
