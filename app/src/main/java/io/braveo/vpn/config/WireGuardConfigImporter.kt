/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Secure parser and validator for standard WireGuard .conf profiles.
 * Never logs PrivateKey or PresharedKey values.
 */
package io.braveo.vpn.config

import com.wireguard.config.Config
import io.braveo.vpn.model.VpnPeerConfig
import io.braveo.vpn.model.VpnServerNode
import java.io.BufferedReader
import java.io.StringReader

data class ImportedWireGuardProfile(
    val name: String,
    val privateKeyBase64: String,
    val peerConfig: VpnPeerConfig,
    val mtu: Int? = null
)

object WireGuardConfigImporter {

    data class CountryMeta(
        val countryCode: String,
        val countryName: String,
        val flagEmoji: String
    )

    fun inferCountryFromName(nameOrHost: String): CountryMeta {
        val upper = nameOrHost.trim().uppercase()
        return when {
            upper.startsWith("CA-") || upper.startsWith("CA_") || upper.contains("CANADA") ->
                CountryMeta("CA", "Canada", "🇨🇦")
            upper.startsWith("JP-") || upper.startsWith("JP_") || upper.contains("JAPAN") ->
                CountryMeta("JP", "Japan", "🇯🇵")
            upper.startsWith("NL-") || upper.startsWith("NL_") || upper.contains("NETHERLANDS") ->
                CountryMeta("NL", "Netherlands", "🇳🇱")
            upper.startsWith("NO-") || upper.startsWith("NO_") || upper.contains("NORWAY") ->
                CountryMeta("NO", "Norway", "🇳🇴")
            upper.startsWith("CH-") || upper.startsWith("CH_") || upper.contains("SWITZERLAND") ->
                CountryMeta("CH", "Switzerland", "🇨🇭")
            upper.startsWith("US-") || upper.startsWith("US_") || upper.contains("UNITED STATES") ->
                CountryMeta("US", "United States", "🇺🇸")
            else -> CountryMeta("CUSTOM", "Custom Peer", "🌐")
        }
    }

    fun parse(
        rawConf: String,
        profileName: String = "Imported WireGuard",
        countryOverride: CountryMeta? = null
    ): Result<ImportedWireGuardProfile> =
        runCatching {
            val trimmed = rawConf.trim()
            require(trimmed.isNotBlank()) { "WireGuard configuration is empty" }
            val parsed = Config.parse(BufferedReader(StringReader(trimmed)))

            val iface = parsed.`interface`
            val privateKeyB64 = iface.keyPair.privateKey.toBase64()
            val addresses = iface.addresses.map { it.toString() }
            val primaryAddress = addresses.firstOrNull()
                ?: error("WireGuard [Interface] Address is required")
            val dnsList = iface.dnsServers.map { it.hostAddress ?: it.toString() }
                .filter { it.isNotBlank() }
            val mtu = iface.mtu.orElse(0).takeIf { it > 0 }

            val peer = parsed.peers.firstOrNull()
                ?: error("WireGuard [Peer] section is required")
            val endpoint = peer.endpoint.orElse(null)
                ?: error("WireGuard [Peer] Endpoint (host:port) is required")
            val endpointHost = endpoint.host
            val endpointPort = endpoint.port
            val publicKeyB64 = peer.publicKey.toBase64()
            val presharedKeyB64 = peer.preSharedKey.orElse(null)?.toBase64()
            val allowedIps = peer.allowedIps.map { it.toString() }.ifEmpty { listOf("0.0.0.0/0") }
            val keepalive = peer.persistentKeepalive.orElse(25).coerceIn(1, 120)

            val meta = countryOverride ?: inferCountryFromName(profileName.ifBlank { endpointHost })
            val displayCity = profileName.takeIf { it.isNotBlank() && it != "Imported WireGuard" } ?: endpointHost
            val server = VpnServerNode(
                id = "imported-${displayCity}-${endpointHost.hashCode()}",
                countryCode = meta.countryCode,
                countryName = meta.countryName,
                city = displayCity,
                flagEmoji = meta.flagEmoji,
                endpointHost = endpointHost,
                endpointPort = endpointPort,
                publicKey = publicKeyB64,
                loadPercent = 15,
                isImported = true
            )
            val peerConfig = VpnPeerConfig(
                server = server,
                assignedAddressCidr = primaryAddress,
                assignedAddresses = addresses,
                allowedIps = allowedIps,
                dnsServers = dnsList,
                presharedKey = presharedKeyB64,
                persistentKeepaliveSec = keepalive,
                clientPrivateKeyBase64 = privateKeyB64
            )
            ImportedWireGuardProfile(
                name = displayCity,
                privateKeyBase64 = privateKeyB64,
                peerConfig = peerConfig,
                mtu = mtu
            )
        }
}
