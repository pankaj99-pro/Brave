package io.braveo.vpn

import com.wireguard.crypto.KeyPair
import io.braveo.vpn.config.WireGuardConfigImporter
import io.braveo.vpn.diagnostics.DiagnosticSignals
import io.braveo.vpn.diagnostics.ThroughputCalculator
import io.braveo.vpn.diagnostics.VpnDiagnosticClassifier
import io.braveo.vpn.diagnostics.VpnFailureCategory
import io.braveo.vpn.engine.FastestServerEngine
import io.braveo.vpn.engine.LatencyProber
import io.braveo.vpn.health.RecoveryAction
import io.braveo.vpn.health.RecoveryCoordinator
import io.braveo.vpn.health.TunnelHealthMonitor
import io.braveo.vpn.health.TunnelHealthState
import io.braveo.vpn.model.VpnServerNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnDiagnosticsAndHealthTest {

    private fun server(id: String, rtt: Int?, load: Int = 20) = VpnServerNode(
        id = id,
        countryCode = "SG",
        countryName = "Singapore",
        city = id,
        flagEmoji = "🇸🇬",
        endpointHost = "10.0.0.1",
        endpointPort = 51820,
        publicKey = KeyPair().publicKey.toBase64(),
        loadPercent = load,
        latencyMs = rtt
    )

    @Test
    fun `diagnostic classifier distinguishes failure categories A through H`() {
        assertEquals(
            VpnFailureCategory.G_UNDERLYING_NETWORK_UNAVAILABLE,
            VpnDiagnosticClassifier.classify(
                DiagnosticSignals(false, true, 0, 0, 1500, false, false, 0, false)
            )
        )
        assertEquals(
            VpnFailureCategory.E_ROUTING_OR_SPLIT_TUNNEL_MISCONFIG,
            VpnDiagnosticClassifier.classify(
                DiagnosticSignals(true, false, 0, 0, 1500, false, false, 0, false)
            )
        )
        assertEquals(
            VpnFailureCategory.H_THROUGHPUT_COUNTER_BUG,
            VpnDiagnosticClassifier.classify(
                DiagnosticSignals(true, true, 0, 0, 1500, true, true, 512, true)
            )
        )
        assertEquals(
            VpnFailureCategory.A_NO_TRAFFIC_ENTERING_TUNNEL,
            VpnDiagnosticClassifier.classify(
                DiagnosticSignals(true, true, 0, 0, 1500, false, false, 0, true)
            )
        )
        assertEquals(
            VpnFailureCategory.F_ENDPOINT_OR_SERVER_ISSUE,
            VpnDiagnosticClassifier.classify(
                DiagnosticSignals(true, true, 1200, 0, 1500, false, false, 0, false)
            )
        )
        assertEquals(
            VpnFailureCategory.B_NO_RETURN_TRAFFIC,
            VpnDiagnosticClassifier.classify(
                DiagnosticSignals(true, true, 1200, 0, 1500, false, false, 0, true)
            )
        )
        assertEquals(
            VpnFailureCategory.C_DNS_FAILURE,
            VpnDiagnosticClassifier.classify(
                DiagnosticSignals(true, true, 1200, 800, 1500, false, false, 0, true)
            )
        )
        assertEquals(
            VpnFailureCategory.D_MTU_OR_FRAGMENTATION_DROP,
            VpnDiagnosticClassifier.classify(
                DiagnosticSignals(true, true, 1200, 800, 1500, true, false, 0, true)
            )
        )
        assertEquals(
            VpnFailureCategory.NONE,
            VpnDiagnosticClassifier.classify(
                DiagnosticSignals(true, true, 1500, 6000, 1500, true, true, 256, true)
            )
        )
    }

    @Test
    fun `idle window with healthy DNS and HTTPS does not trigger false zero-RX failure`() {
        val snap = VpnDiagnosticClassifier.evaluate(
            DiagnosticSignals(
                underlyingNetworkAvailable = true,
                tunnelInterfaceUp = true,
                txDeltaBytes = 0L,
                rxDeltaBytes = 0L,
                windowMs = 1500L,
                dnsResolved = true,
                httpsReachable = true,
                httpsTransferBytes = 0L,
                endpointReachable = true
            )
        )
        assertTrue(snap.isIdleWindow)
        assertEquals(VpnFailureCategory.NONE, snap.category)
        assertEquals(0.0, ThroughputCalculator.bytesToMbps(0L, 1500L), 0.0001)
    }

    @Test
    fun `health monitor transitions HEALTHY to SUSPECTED to DEGRADED to RECOVERING to VERIFIED`() {
        val monitor = TunnelHealthMonitor(suspectedThreshold = 2, degradedThreshold = 3)
        val failSnap = VpnDiagnosticClassifier.evaluate(
            DiagnosticSignals(true, true, 500, 0, 1500, false, false, 0, false)
        )
        val okSnap = VpnDiagnosticClassifier.evaluate(
            DiagnosticSignals(true, true, 1000, 10_000, 1500, true, true, 256, true)
        )

        assertEquals(TunnelHealthState.HEALTHY, monitor.onDiagnostic(failSnap))
        assertEquals(TunnelHealthState.SUSPECTED, monitor.onDiagnostic(failSnap))
        assertEquals(TunnelHealthState.DEGRADED, monitor.onDiagnostic(failSnap))

        monitor.onRecoveryStarted()
        assertEquals(TunnelHealthState.RECOVERING, monitor.state)
        assertEquals(TunnelHealthState.VERIFIED, monitor.onDiagnostic(okSnap))
        assertEquals(TunnelHealthState.HEALTHY, monitor.onDiagnostic(okSnap))
    }

    @Test
    fun `recovery coordinator enforces cooldowns, backoff, and selects viable alternative server`() {
        val engine = FastestServerEngine(LatencyProber { _, _ -> 30 })
        val coordinator = RecoveryCoordinator(
            fastestEngine = engine,
            baseCooldownMs = 5_000L,
            maxCooldownMs = 20_000L,
            maxRecoveriesBeforePause = 3
        )
        val s1 = server("s1", rtt = 20)
        val s2 = server("s2", rtt = 45)
        val s3 = server("s3", rtt = null) // unreachable must not be picked
        val all = listOf(s1, s2, s3)

        // G: wait for underlying network (no reconnect thrash)
        assertEquals(
            RecoveryAction.WaitForUnderlyingNetwork,
            coordinator.decideAction(
                TunnelHealthState.DEGRADED,
                VpnFailureCategory.G_UNDERLYING_NETWORK_UNAVAILABLE,
                s1,
                all,
                nowMs = 10_000L
            )
        )

        // F: switches from s1 to s2
        val switchAction = coordinator.decideAction(
            TunnelHealthState.DEGRADED,
            VpnFailureCategory.F_ENDPOINT_OR_SERVER_ISSUE,
            s1,
            all,
            nowMs = 10_000L
        )
        assertEquals(RecoveryAction.SwitchServer(s2), switchAction)

        // Cooldown active (only 1s later) -> None
        assertEquals(
            RecoveryAction.None,
            coordinator.decideAction(
                TunnelHealthState.DEGRADED,
                VpnFailureCategory.D_MTU_OR_FRAGMENTATION_DROP,
                s2,
                all,
                nowMs = 11_000L
            )
        )

        // After 5s cooldown -> D triggers MTU 1280
        assertEquals(
            RecoveryAction.RebuildWithMtu(1280),
            coordinator.decideAction(
                TunnelHealthState.DEGRADED,
                VpnFailureCategory.D_MTU_OR_FRAGMENTATION_DROP,
                s2,
                all,
                nowMs = 16_000L
            )
        )
        assertEquals(10_000L, coordinator.currentCooldownMs())
    }

    @Test
    fun `handshake timeout triggers only before verification and preserves established idle sessions`() {
        // Pre-handshake: does not time out at 5s, times out at 12s
        org.junit.Assert.assertFalse(
            RecoveryCoordinator.hasHandshakeTimedOut(handshakeVerified = false, elapsedSinceConnectMs = 5_000L)
        )
        org.junit.Assert.assertTrue(
            RecoveryCoordinator.hasHandshakeTimedOut(handshakeVerified = false, elapsedSinceConnectMs = 12_000L)
        )
        // Established idle session: never times out even after 10 minutes of zero RX
        org.junit.Assert.assertFalse(
            RecoveryCoordinator.hasHandshakeTimedOut(handshakeVerified = true, elapsedSinceConnectMs = 600_000L)
        )
    }

    @Test
    fun `recovery coordinator reports exhaustion after max attempts`() {
        val engine = FastestServerEngine(LatencyProber { _, _ -> 25 })
        val coordinator = RecoveryCoordinator(
            fastestEngine = engine,
            baseCooldownMs = 0L,
            maxCooldownMs = 0L,
            maxRecoveriesBeforePause = 2
        )
        val s1 = server("s1", rtt = 20)
        val s2 = server("s2", rtt = 30)
        val all = listOf(s1, s2)

        org.junit.Assert.assertFalse(coordinator.isRecoveryExhausted())
        coordinator.decideAction(TunnelHealthState.DEGRADED, VpnFailureCategory.C_DNS_FAILURE, s1, all, nowMs = 1_000L)
        org.junit.Assert.assertFalse(coordinator.isRecoveryExhausted())
        coordinator.decideAction(TunnelHealthState.DEGRADED, VpnFailureCategory.D_MTU_OR_FRAGMENTATION_DROP, s1, all, nowMs = 2_000L)
        assertTrue(coordinator.isRecoveryExhausted())
        assertEquals(
            RecoveryAction.None,
            coordinator.decideAction(TunnelHealthState.DEGRADED, VpnFailureCategory.C_DNS_FAILURE, s1, all, nowMs = 3_000L)
        )
    }

    @Test
    fun `wireguard config importer parses valid conf and rejects invalid conf`() {
        val clientPair = KeyPair()
        val serverPair = KeyPair()
        val validConf = """
            [Interface]
            PrivateKey = ${clientPair.privateKey.toBase64()}
            Address = 10.66.66.2/32
            DNS = 1.1.1.1, 9.9.9.9
            MTU = 1420

            [Peer]
            PublicKey = ${serverPair.publicKey.toBase64()}
            Endpoint = 198.51.100.10:51820
            AllowedIPs = 0.0.0.0/0
            PersistentKeepalive = 25
        """.trimIndent()

        val parsed = WireGuardConfigImporter.parse(validConf).getOrThrow()
        assertEquals(clientPair.privateKey.toBase64(), parsed.privateKeyBase64)
        assertEquals("10.66.66.2/32", parsed.peerConfig.assignedAddressCidr)
        assertEquals("198.51.100.10", parsed.peerConfig.server.endpointHost)
        assertEquals(51820, parsed.peerConfig.server.endpointPort)
        assertEquals(1420, parsed.mtu)

        assertTrue(WireGuardConfigImporter.parse("").isFailure)
        assertTrue(WireGuardConfigImporter.parse("[Interface]\nAddress = 10.0.0.2/32").isFailure)

        assertEquals("Canada", WireGuardConfigImporter.inferCountryFromName("CA-FREE#4").countryName)
        assertEquals("🇨🇦", WireGuardConfigImporter.inferCountryFromName("CA-FREE#4").flagEmoji)
        assertEquals("🇯🇵", WireGuardConfigImporter.inferCountryFromName("JP-FREE#9").flagEmoji)
        assertEquals("🇳🇱", WireGuardConfigImporter.inferCountryFromName("NL-FREE#15").flagEmoji)
        assertEquals("🇳🇴", WireGuardConfigImporter.inferCountryFromName("NO-FREE#3").flagEmoji)
        assertEquals("🇨🇭", WireGuardConfigImporter.inferCountryFromName("CH-FREE#2").flagEmoji)
        assertEquals("🇺🇸", WireGuardConfigImporter.inferCountryFromName("US-FREE#22").flagEmoji)
    }
}
