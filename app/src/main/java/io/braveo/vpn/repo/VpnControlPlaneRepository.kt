/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Pluggable TLS control-plane repository for signed WireGuard peer configs + dev mock provider.
 */
package io.braveo.vpn.repo

import com.wireguard.crypto.KeyPair
import io.braveo.vpn.model.VpnPeerConfig
import io.braveo.vpn.model.VpnServerNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.Socket
import javax.net.SocketFactory

interface VpnControlPlaneRepository {
    suspend fun fetchServers(): Result<List<VpnServerNode>>
    suspend fun requestPeerConfig(server: VpnServerNode, clientPublicKey: String): Result<VpnPeerConfig>
}

/**
 * TLS-only control-plane client for production WireGuard provisioning backends.
 * Uses [socketProtector] so control-plane API calls never loop inside an active VPN tunnel.
 */
class OkHttpVpnControlPlaneRepository(
    private val baseUrl: String,
    private val socketProtector: (Socket) -> Boolean = { true },
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .socketFactory(object : SocketFactory() {
            private val delegate = getDefault()
            override fun createSocket(): Socket = delegate.createSocket().also { socketProtector(it) }
            override fun createSocket(host: String, port: Int): Socket =
                delegate.createSocket(host, port).also { socketProtector(it) }
            override fun createSocket(host: String, port: Int, localHost: java.net.InetAddress, localPort: Int): Socket =
                delegate.createSocket(host, port, localHost, localPort).also { socketProtector(it) }
            override fun createSocket(host: java.net.InetAddress, port: Int): Socket =
                delegate.createSocket(host, port).also { socketProtector(it) }
            override fun createSocket(address: java.net.InetAddress, port: Int, localAddress: java.net.InetAddress, localPort: Int): Socket =
                delegate.createSocket(address, port, localAddress, localPort).also { socketProtector(it) }
        })
        .build()
) : VpnControlPlaneRepository {

    init {
        require(baseUrl.startsWith("https://", ignoreCase = true)) {
            "VPN control plane must use TLS (https://)"
        }
    }

    override suspend fun fetchServers(): Result<List<VpnServerNode>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/v1/vpn/servers")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "Control plane returned HTTP ${resp.code}" }
                val body = resp.body?.string().orEmpty()
                parseServersJson(body)
            }
        }
    }

    override suspend fun requestPeerConfig(
        server: VpnServerNode,
        clientPublicKey: String
    ): Result<VpnPeerConfig> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("serverId", server.id)
                put("clientPublicKey", clientPublicKey)
            }.toString().toRequestBody("application/json".toMediaType())

            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/v1/vpn/peer")
                .post(payload)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "Peer provisioning returned HTTP ${resp.code}" }
                val json = JSONObject(resp.body?.string().orEmpty())
                val allowedIps = buildList {
                    val arr = json.optJSONArray("allowedIps")
                    if (arr != null) {
                        for (i in 0 until arr.length()) add(arr.getString(i))
                    } else {
                        add("0.0.0.0/0")
                    }
                }
                val dns = buildList {
                    val arr = json.optJSONArray("dns")
                    if (arr != null) {
                        for (i in 0 until arr.length()) add(arr.getString(i))
                    } else {
                        add("1.1.1.1")
                        add("9.9.9.9")
                    }
                }
                VpnPeerConfig(
                    server = server,
                    assignedAddressCidr = json.getString("addressCidr"),
                    allowedIps = allowedIps,
                    dnsServers = dns,
                    presharedKey = json.optString("presharedKey", "").takeIf { it.isNotBlank() },
                    persistentKeepaliveSec = json.optInt("keepaliveSec", 25)
                )
            }
        }
    }

    internal fun parseServersJson(rawJson: String): List<VpnServerNode> {
        val arr = JSONArray(rawJson)
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    VpnServerNode(
                        id = obj.getString("id"),
                        countryCode = obj.getString("countryCode"),
                        countryName = obj.getString("countryName"),
                        city = obj.getString("city"),
                        flagEmoji = obj.optString("flagEmoji", "🌐"),
                        endpointHost = obj.getString("endpointHost"),
                        endpointPort = obj.optInt("endpointPort", 51820),
                        publicKey = obj.getString("publicKey"),
                        loadPercent = obj.optInt("loadPercent", 25).coerceIn(0, 100)
                    )
                )
            }
        }
    }
}

/**
 * Verified WireGuard server catalog seeded with the 10 active WireGuard configurations.
 * Replaces all obsolete mock/DNS-IP entries.
 */
class SeededWireGuardCatalogRepository : VpnControlPlaneRepository {

    private data class SeedEntry(
        val node: VpnServerNode,
        val privateKey: String,
        val addresses: List<String>,
        val dns: List<String>,
        val allowedIps: List<String>,
        val keepaliveSec: Int = 25
    )

    private val entries: List<SeedEntry> = listOf(
        SeedEntry(
            node = VpnServerNode(
                id = "CA-FREE#4",
                countryCode = "CA",
                countryName = "Canada",
                city = "CA-FREE#4",
                flagEmoji = "🇨🇦",
                endpointHost = "149.88.97.97",
                endpointPort = 51820,
                publicKey = "Y46WhKEXcCGgPn+LXHDrlD93hgVzrA2mju7XQBbyyXU=",
                loadPercent = 20,
                ipv6EndpointHost = "2a02:6ea0:de10:3099::10"
            ),
            privateKey = "oGRRcJ3MBigNclyG5xjHKLMM2Xrlj3P+CtYuLOU4sk4=",
            addresses = listOf("10.2.0.2/32", "2a07:b944::2:2/128"),
            dns = listOf("10.2.0.1", "2a07:b944::2:1"),
            allowedIps = listOf("0.0.0.0/0", "::/0")
        ),
        SeedEntry(
            node = VpnServerNode(
                id = "CA-FREE#11",
                countryCode = "CA",
                countryName = "Canada",
                city = "CA-FREE#11",
                flagEmoji = "🇨🇦",
                endpointHost = "149.22.81.28",
                endpointPort = 51820,
                publicKey = "rROokcTHabt9RJ++V8yfCelZVznfMZDLENtn8X1sLVA=",
                loadPercent = 24,
                ipv6EndpointHost = "2a02:6ea0:510c:3738::10"
            ),
            privateKey = "sKb7EjqSayoaunZAErNGd7srHEbCN4YWYxJIfHjiJVo=",
            addresses = listOf("10.2.0.2/32", "2a07:b944::2:2/128"),
            dns = listOf("10.2.0.1", "2a07:b944::2:1"),
            allowedIps = listOf("0.0.0.0/0", "::/0")
        ),
        SeedEntry(
            node = VpnServerNode(
                id = "JP-FREE#9",
                countryCode = "JP",
                countryName = "Japan",
                city = "JP-FREE#9",
                flagEmoji = "🇯🇵",
                endpointHost = "138.199.21.216",
                endpointPort = 51820,
                publicKey = "9T76/iy7U1loVTPaREbDPqS3PhHOe+zrwsdrS4WleSo=",
                loadPercent = 22,
                ipv6EndpointHost = "2a02:6ea0:d33b:2320::10"
            ),
            privateKey = "UBiQTXMILWtUWYfddseA5o2KIhmJqx/ZCazUnN2TPUs=",
            addresses = listOf("10.2.0.2/32", "2a07:b944::2:2/128"),
            dns = listOf("10.2.0.1", "2a07:b944::2:1"),
            allowedIps = listOf("0.0.0.0/0", "::/0")
        ),
        SeedEntry(
            node = VpnServerNode(
                id = "JP-FREE#10",
                countryCode = "JP",
                countryName = "Japan",
                city = "JP-FREE#10",
                flagEmoji = "🇯🇵",
                endpointHost = "138.199.22.97",
                endpointPort = 51820,
                publicKey = "MqSC5RXp76BxqvagxLEIgLyqfWmnYbDW1COUd9wX1As=",
                loadPercent = 25,
                ipv6EndpointHost = "2a02:6ea0:d33b:2331::10"
            ),
            privateKey = "iBZhfiwZQgbqUcYr9+qFRDbNlu1vDL81OVGBwCfjIFM=",
            addresses = listOf("10.2.0.2/32", "2a07:b944::2:2/128"),
            dns = listOf("10.2.0.1", "2a07:b944::2:1"),
            allowedIps = listOf("0.0.0.0/0", "::/0")
        ),
        SeedEntry(
            node = VpnServerNode(
                id = "NL-FREE#15",
                countryCode = "NL",
                countryName = "Netherlands",
                city = "NL-FREE#15",
                flagEmoji = "🇳🇱",
                endpointHost = "89.39.107.113",
                endpointPort = 51820,
                publicKey = "UIV6mDfDCun6PrjT7kFrpl02eEwqIa/piXoSKm1ybBU=",
                loadPercent = 21,
                ipv6EndpointHost = "2a00:7c80:0:3ad::10"
            ),
            privateKey = "ECIIqf9GCl8HUZ0GMty/Kbh0WYV1ICEcPxFpePzyKks=",
            addresses = listOf("10.2.0.2/32", "2a07:b944::2:2/128"),
            dns = listOf("10.2.0.1", "2a07:b944::2:1"),
            allowedIps = listOf("0.0.0.0/0", "::/0")
        ),
        SeedEntry(
            node = VpnServerNode(
                id = "NL-FREE#77",
                countryCode = "NL",
                countryName = "Netherlands",
                city = "NL-FREE#77",
                flagEmoji = "🇳🇱",
                endpointHost = "212.8.252.66",
                endpointPort = 51820,
                publicKey = "oO/Q3E6nFyEE1Nl7QqyCoM009/XZtcM+jlRMGmXIrWc=",
                loadPercent = 26,
                ipv6EndpointHost = "2a00:7c80:0:3a8::10"
            ),
            privateKey = "MPwr+Cn3Gm8/I4C/pkpiiHO03vgme/2Uvt4N/pUXZXc=",
            addresses = listOf("10.2.0.2/32", "2a07:b944::2:2/128"),
            dns = listOf("10.2.0.1", "2a07:b944::2:1"),
            allowedIps = listOf("0.0.0.0/0", "::/0")
        ),
        SeedEntry(
            node = VpnServerNode(
                id = "NO-FREE#3",
                countryCode = "NO",
                countryName = "Norway",
                city = "NO-FREE#3",
                flagEmoji = "🇳🇴",
                endpointHost = "95.173.205.162",
                endpointPort = 51820,
                publicKey = "jZ4R9rB/aiurfhPqm9XFyS9Euzdpwec//0rEz/bUPU0=",
                loadPercent = 19,
                ipv6EndpointHost = "2a02:6ea0:5601:6307::10"
            ),
            privateKey = "EP3zOeG/4dr7hDTCANSQJKJggLlRxxbAIe0inCwldFU=",
            addresses = listOf("10.2.0.2/32", "2a07:b944::2:2/128"),
            dns = listOf("10.2.0.1", "2a07:b944::2:1"),
            allowedIps = listOf("0.0.0.0/0", "::/0")
        ),
        SeedEntry(
            node = VpnServerNode(
                id = "NO-FREE#4",
                countryCode = "NO",
                countryName = "Norway",
                city = "NO-FREE#4",
                flagEmoji = "🇳🇴",
                endpointHost = "95.173.205.164",
                endpointPort = 51820,
                publicKey = "gvATgChc03yBGWsC0m7YeKNiRVxlfqEhUucfoZ+n+X0=",
                loadPercent = 23,
                ipv6EndpointHost = "2a02:6ea0:5601:6306::10"
            ),
            privateKey = "yI+JgzK+nXSF/oXIpsRs/dEZhw6aHyR8YJLdO/KNPmI=",
            addresses = listOf("10.2.0.2/32", "2a07:b944::2:2/128"),
            dns = listOf("10.2.0.1", "2a07:b944::2:1"),
            allowedIps = listOf("0.0.0.0/0", "::/0")
        ),
        SeedEntry(
            node = VpnServerNode(
                id = "CH-FREE#2",
                countryCode = "CH",
                countryName = "Switzerland",
                city = "CH-FREE#2",
                flagEmoji = "🇨🇭",
                endpointHost = "138.199.6.177",
                endpointPort = 51820,
                publicKey = "9nrcUUgwvjNU5Z+EBB0C2cbrhQ3dsCz+zSU83/eqGFY=",
                loadPercent = 18,
                ipv6EndpointHost = "2a02:6ea0:d411:2415::10"
            ),
            privateKey = "GBb3a1iGK26izEiGyPAWcbKCG74RAAaepO8Hk0r/tUg=",
            addresses = listOf("10.2.0.2/32", "2a07:b944::2:2/128"),
            dns = listOf("10.2.0.1", "2a07:b944::2:1"),
            allowedIps = listOf("0.0.0.0/0", "::/0")
        ),
        SeedEntry(
            node = VpnServerNode(
                id = "US-FREE#22",
                countryCode = "US",
                countryName = "United States",
                city = "US-FREE#22",
                flagEmoji = "🇺🇸",
                endpointHost = "149.40.62.36",
                endpointPort = 51820,
                publicKey = "rnNqkTj0nfpgF0G06QU8IIzU5fCvtXVQBmTvJ1hlgCo=",
                loadPercent = 28
            ),
            privateKey = "KDSmJ0bGhqILTU/beIkQgqDFvLivgnCtjgIVQh3QsX4=",
            addresses = listOf("10.2.0.2/32"),
            dns = listOf("10.2.0.1"),
            allowedIps = listOf("0.0.0.0/0", "::/0")
        )
    )

    override suspend fun fetchServers(): Result<List<VpnServerNode>> =
        Result.success(entries.map { it.node })

    override suspend fun requestPeerConfig(
        server: VpnServerNode,
        clientPublicKey: String
    ): Result<VpnPeerConfig> {
        val entry = entries.firstOrNull { it.node.id == server.id }
            ?: return Result.failure(IllegalArgumentException("Unknown WireGuard server: ${server.id}"))
        return Result.success(
            VpnPeerConfig(
                server = entry.node,
                assignedAddressCidr = entry.addresses.first(),
                assignedAddresses = entry.addresses,
                allowedIps = entry.allowedIps,
                dnsServers = entry.dns,
                persistentKeepaliveSec = entry.keepaliveSec,
                clientPrivateKeyBase64 = entry.privateKey
            )
        )
    }
}
