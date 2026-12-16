package io.braveo.vpn

import io.braveo.vpn.engine.FastestServerEngine
import io.braveo.vpn.engine.LatencyProber
import io.braveo.vpn.repo.SeededWireGuardCatalogRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastestServerEngineTest {

    @Test
    fun `fastest server engine ranks reachable low-latency low-load node first`(): Unit = runBlocking {
        val repo = SeededWireGuardCatalogRepository()
        val servers = repo.fetchServers().getOrThrow()
        assertEquals(10, servers.size)

        val fakeRtts = mapOf(
            "149.88.97.97" to 120,
            "149.22.81.28" to 140,
            "138.199.21.216" to 65,
            "138.199.22.97" to 72,
            "89.39.107.113" to 90,
            "212.8.252.66" to 95,
            "95.173.205.162" to 110,
            "95.173.205.164" to null,
            "138.199.6.177" to 42,
            "149.40.62.36" to 150
        )
        val engine = FastestServerEngine(
            LatencyProber { host, _ -> fakeRtts[host] }
        )

        val probed = engine.probeAll(servers)
        assertEquals("CH-FREE#2", probed.first().id)
        assertEquals(42, probed.first().latencyMs)
        assertNotNull(engine.selectFastest(probed))
        assertEquals("CH-FREE#2", engine.selectFastest(probed)?.id)
    }

    @Test
    fun `seeded catalog contains all 10 verified WireGuard servers with valid keys`(): Unit = runBlocking {
        val repo = SeededWireGuardCatalogRepository()
        val servers = repo.fetchServers().getOrThrow()
        val expectedIds = setOf(
            "CA-FREE#4", "CA-FREE#11",
            "JP-FREE#9", "JP-FREE#10",
            "NL-FREE#15", "NL-FREE#77",
            "NO-FREE#3", "NO-FREE#4",
            "CH-FREE#2", "US-FREE#22"
        )
        assertEquals(expectedIds, servers.map { it.id }.toSet())
        for (server in servers) {
            val parsedPub = com.wireguard.crypto.Key.fromBase64(server.publicKey)
            assertEquals(server.publicKey, parsedPub.toBase64())
            val peer = repo.requestPeerConfig(server, parsedPub.toBase64()).getOrThrow()
            assertTrue(!peer.clientPrivateKeyBase64.isNullOrBlank())
            com.wireguard.crypto.Key.fromBase64(peer.clientPrivateKeyBase64)
            assertEquals(25, peer.persistentKeepaliveSec)
        }
    }
}
