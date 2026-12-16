/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Async WireGuard GoBackend tunnel manager with split-tunneling, DNS leak protection, and stats polling.
 */
package io.braveo.vpn

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import com.wireguard.config.InetNetwork
import com.wireguard.config.Interface
import com.wireguard.config.Peer
import io.braveo.vpn.config.ImportedWireGuardProfile
import io.braveo.vpn.config.WireGuardConfigImporter
import io.braveo.vpn.diagnostics.DefaultTunnelProbeRunner
import io.braveo.vpn.diagnostics.DiagnosticSignals
import io.braveo.vpn.diagnostics.SpeedTestResult
import io.braveo.vpn.diagnostics.SpeedTestRunner
import io.braveo.vpn.diagnostics.TunnelProbeRunner
import io.braveo.vpn.diagnostics.VpnDiagnosticClassifier
import io.braveo.vpn.diagnostics.VpnDiagnosticSnapshot
import io.braveo.vpn.diagnostics.VpnFailureCategory
import io.braveo.vpn.engine.FastestServerEngine
import io.braveo.vpn.engine.SocketLatencyProber
import io.braveo.vpn.health.RecoveryAction
import io.braveo.vpn.health.RecoveryCoordinator
import io.braveo.vpn.health.TunnelHealthMonitor
import io.braveo.vpn.health.TunnelHealthState
import io.braveo.vpn.model.VpnConnectionState
import io.braveo.vpn.model.VpnPeerConfig
import io.braveo.vpn.model.VpnRoutingConfig
import io.braveo.vpn.model.VpnRoutingMode
import io.braveo.vpn.model.VpnServerNode
import io.braveo.vpn.network.NetworkChangeObserver
import io.braveo.vpn.network.NetworkTransportKind
import io.braveo.vpn.repo.SeededWireGuardCatalogRepository
import io.braveo.vpn.repo.VpnControlPlaneRepository
import io.braveo.vpn.service.BraveOVpnService
import io.braveo.vpn.storage.KeystoreBackedVpnKeyStore
import io.braveo.vpn.storage.VpnKeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetAddress

class BraveOWireGuardTunnel(
    private val onStateChanged: (Tunnel.State) -> Unit = {}
) : Tunnel {
    override fun getName(): String = "braveo_shield_wg0"
    override fun onStateChange(newState: Tunnel.State) {
        onStateChanged(newState)
    }
}

class WireGuardTunnelManager private constructor(
    private val appContext: Context,
    private val keyStore: VpnKeyStore,
    private val repository: VpnControlPlaneRepository,
    private val fastestEngine: FastestServerEngine,
    private val probeRunner: TunnelProbeRunner = DefaultTunnelProbeRunner(BraveOVpnService::protectSocket),
    private val speedTestRunner: SpeedTestRunner = SpeedTestRunner()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val backend by lazy { GoBackend(appContext) }
    private val tunnel = BraveOWireGuardTunnel()
    private val healthMonitor = TunnelHealthMonitor()
    private val recoveryCoordinator = RecoveryCoordinator(fastestEngine)

    val isMockDirectory: Boolean
        get() = false

    private val importedProfiles = mutableMapOf<String, ImportedWireGuardProfile>()
    private val importedRawEntries = mutableListOf<Pair<String, String>>()

    private val _importedProfile = MutableStateFlow<ImportedWireGuardProfile?>(null)
    val importedProfile: StateFlow<ImportedWireGuardProfile?> = _importedProfile.asStateFlow()

    init {
        loadImportedProfilesFromKeystore()
    }

    private val _connectionState = MutableStateFlow<VpnConnectionState>(VpnConnectionState.Disconnected)
    val connectionState: StateFlow<VpnConnectionState> = _connectionState.asStateFlow()

    private val _servers = MutableStateFlow<List<VpnServerNode>>(emptyList())
    val servers: StateFlow<List<VpnServerNode>> = _servers.asStateFlow()

    private val _selectedServer = MutableStateFlow<VpnServerNode?>(null)
    val selectedServer: StateFlow<VpnServerNode?> = _selectedServer.asStateFlow()

    private val _routingConfig = MutableStateFlow(VpnRoutingConfig())
    val routingConfig: StateFlow<VpnRoutingConfig> = _routingConfig.asStateFlow()

    private val _diagnosticSnapshot = MutableStateFlow(VpnDiagnosticSnapshot())
    val diagnosticSnapshot: StateFlow<VpnDiagnosticSnapshot> = _diagnosticSnapshot.asStateFlow()

    private val _healthState = MutableStateFlow(TunnelHealthState.HEALTHY)
    val healthState: StateFlow<TunnelHealthState> = _healthState.asStateFlow()

    private val _speedTestResult = MutableStateFlow(SpeedTestResult())
    val speedTestResult: StateFlow<SpeedTestResult> = _speedTestResult.asStateFlow()

    private var statsJob: Job? = null
    private var speedTestJob: Job? = null
    private val networkObserver = NetworkChangeObserver(appContext) { kind, hasInternet ->
        if (kind == NetworkTransportKind.NONE || !hasInternet) {
            _healthState.value = TunnelHealthState.SUSPECTED
        } else if (isVpnActiveForApp()) {
            // Re-probe server latencies on Wi-Fi <-> cellular handover
            refreshServersAndMeasureLatency()
        }
    }

    fun prepareVpnIntent(context: Context): Intent? = VpnService.prepare(context)

    fun isVpnActiveForApp(): Boolean = when (_connectionState.value) {
        is VpnConnectionState.Connecting,
        is VpnConnectionState.Verifying,
        is VpnConnectionState.Connected,
        is VpnConnectionState.Reconnecting -> true
        else -> false
    }

    fun refreshServersAndMeasureLatency() {
        scope.launch {
            val baseServers = repository.fetchServers().getOrNull().orEmpty()
            val combined = importedProfiles.values.map { it.peerConfig.server } + baseServers
            _servers.value = combined
            if (_selectedServer.value == null) {
                _selectedServer.value = combined.firstOrNull()
            }
            val measured = fastestEngine.probeAll(combined, recoveryCoordinator.failureCountsSnapshot())
            _servers.value = measured
        }
    }

    fun selectServer(server: VpnServerNode) {
        _selectedServer.value = server
    }

    fun setRoutingMode(mode: VpnRoutingMode) {
        _routingConfig.value = _routingConfig.value.copy(mode = mode)
    }

    fun setUseIpv6Endpoint(enabled: Boolean) {
        _routingConfig.value = _routingConfig.value.copy(useIpv6Endpoint = enabled)
    }

    fun runSpeedTest() {
        speedTestJob?.cancel()
        speedTestJob = scope.launch {
            speedTestRunner.run { snapshot ->
                _speedTestResult.value = snapshot
            }
        }
    }

    fun cancelSpeedTest() {
        speedTestJob?.cancel()
        speedTestJob = null
        _speedTestResult.value = _speedTestResult.value.copy(isRunning = false)
    }

    fun rotateDeviceKeys(): String {
        val rotated = keyStore.rotateDeviceKeys()
        return rotated.publicKey.toBase64()
    }

    fun currentPublicKeyPreview(): String =
        keyStore.getOrCreateKeyPair().publicKey.toBase64().take(12) + "…"

    private fun loadImportedProfilesFromKeystore() {
        val rawJson = keyStore.readEncryptedBlob(KEY_IMPORTED_CONFS_JSON)
        if (!rawJson.isNullOrBlank()) {
            runCatching {
                val arr = org.json.JSONArray(rawJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val name = obj.optString("name", "Imported WireGuard")
                    val conf = obj.optString("conf", "")
                    val parsed = WireGuardConfigImporter.parse(conf, name).getOrNull() ?: continue
                    importedProfiles[parsed.peerConfig.server.id] = parsed
                    importedRawEntries.add(name to conf)
                    _importedProfile.value = parsed
                }
            }
            return
        }
        // Migrate legacy single-conf entry if present
        keyStore.readEncryptedBlob(KEY_IMPORTED_CONF)?.let { raw ->
            WireGuardConfigImporter.parse(raw).getOrNull()?.let { parsed ->
                importedProfiles[parsed.peerConfig.server.id] = parsed
                importedRawEntries.add(parsed.name to raw)
                _importedProfile.value = parsed
            }
        }
    }

    private fun persistImportedProfilesToKeystore() {
        val arr = org.json.JSONArray()
        importedRawEntries.forEach { (name, conf) ->
            arr.put(org.json.JSONObject().apply {
                put("name", name)
                put("conf", conf)
            })
        }
        keyStore.saveEncryptedBlob(KEY_IMPORTED_CONFS_JSON, arr.toString())
    }

    fun importWireGuardConfig(rawConf: String, name: String = "Imported WireGuard"): Result<ImportedWireGuardProfile> {
        val parsed = WireGuardConfigImporter.parse(rawConf, name)
        parsed.onSuccess { profile ->
            val trimmed = rawConf.trim()
            val cleanName = profile.name
            importedProfiles[profile.peerConfig.server.id] = profile
            importedRawEntries.removeAll { it.first == cleanName && it.second == trimmed }
            importedRawEntries.add(cleanName to trimmed)
            persistImportedProfilesToKeystore()
            _importedProfile.value = profile
            _selectedServer.value = profile.peerConfig.server
            _servers.value = listOf(profile.peerConfig.server) +
                _servers.value.filterNot { it.id == profile.peerConfig.server.id }
        }
        return parsed
    }

    fun clearImportedConfig() {
        val importedIds = importedProfiles.keys.toSet()
        keyStore.deleteEncryptedBlob(KEY_IMPORTED_CONF)
        keyStore.deleteEncryptedBlob(KEY_IMPORTED_CONFS_JSON)
        importedProfiles.clear()
        importedRawEntries.clear()
        _importedProfile.value = null
        _servers.value = _servers.value.filterNot { it.id in importedIds }
        if (_selectedServer.value?.id in importedIds) {
            _selectedServer.value = _servers.value.firstOrNull()
        }
    }

    fun connectFastestOrServer(selectedServer: VpnServerNode? = null) {
        scope.launch {
            val serverList = _servers.value.ifEmpty {
                val base = repository.fetchServers().getOrNull().orEmpty()
                (importedProfiles.values.map { it.peerConfig.server } + base).also { _servers.value = it }
            }
            val target = selectedServer
                ?: _selectedServer.value
                ?: _importedProfile.value?.peerConfig?.server
                ?: fastestEngine.selectFastest(serverList, recoveryCoordinator.failureCountsSnapshot())
                ?: serverList.firstOrNull()
            if (target == null) {
                _connectionState.value = VpnConnectionState.Error("No VPN regions available")
                return@launch
            }
            _selectedServer.value = target
            connectInternal(target)
        }
    }

    private suspend fun connectInternal(server: VpnServerNode) {
        _connectionState.value = VpnConnectionState.Connecting(server)
        runCatching {
            val imported = importedProfiles[server.id]
            if (imported != null) {
                connectWithPeerConfig(
                    privateKeyBase64 = imported.privateKeyBase64,
                    peerConfig = imported.peerConfig,
                    mtuOverride = imported.mtu
                )
                return@runCatching
            }
            val keyPair = keyStore.getOrCreateKeyPair()
            val peerConfig = repository.requestPeerConfig(server, keyPair.publicKey.toBase64()).getOrThrow()
            connectWithPeerConfig(
                privateKeyBase64 = peerConfig.clientPrivateKeyBase64 ?: keyPair.privateKey.toBase64(),
                peerConfig = peerConfig,
                mtuOverride = null
            )
        }.onFailure { err ->
            stopStatsPolling()
            _connectionState.value = VpnConnectionState.Error(err.message ?: "Failed to start WireGuard tunnel")
        }
    }

    private suspend fun connectWithPeerConfig(
        privateKeyBase64: String,
        peerConfig: VpnPeerConfig,
        mtuOverride: Int?
    ) {
        val server = peerConfig.server
        _connectionState.value = VpnConnectionState.Connecting(server)
        runCatching {
            val effectiveRouting = if (mtuOverride != null) {
                _routingConfig.value.copy(mtu = mtuOverride)
            } else {
                _routingConfig.value
            }
            val wgConfig = buildWireGuardConfig(
                privateKeyBase64 = privateKeyBase64,
                peerConfig = peerConfig,
                routing = effectiveRouting,
                appPackageName = appContext.packageName
            )
            withContext(Dispatchers.Main) {
                val intent = Intent(appContext, BraveOVpnService::class.java).apply {
                    putExtra(BraveOVpnService.EXTRA_REGION_LABEL, "${server.flagEmoji} ${server.city}")
                }
                appContext.startForegroundService(intent)
            }
            backend.setState(tunnel, Tunnel.State.UP, wgConfig)
            val connectedAt = System.currentTimeMillis()
            healthMonitor.reset()
            _healthState.value = TunnelHealthState.HEALTHY
            _connectionState.value = VpnConnectionState.Verifying(server = server)
            networkObserver.start()
            startStatsPolling(server, connectedAt)
        }.onFailure { err ->
            networkObserver.stop()
            stopStatsPolling()
            _connectionState.value = VpnConnectionState.Error(err.message ?: "Failed to start WireGuard tunnel")
        }
    }

    fun disconnectAsync() {
        scope.launch {
            networkObserver.stop()
            stopStatsPolling()
            runCatching { backend.setState(tunnel, Tunnel.State.DOWN, null) }
            withContext(Dispatchers.Main) {
                appContext.stopService(Intent(appContext, BraveOVpnService::class.java))
            }
            healthMonitor.reset()
            _healthState.value = TunnelHealthState.HEALTHY
            _diagnosticSnapshot.value = VpnDiagnosticSnapshot()
            _connectionState.value = VpnConnectionState.Disconnected
        }
    }

    fun onServiceDestroyed() {
        networkObserver.stop()
        stopStatsPolling()
        healthMonitor.reset()
        _healthState.value = TunnelHealthState.HEALTHY
        _connectionState.value = VpnConnectionState.Disconnected
    }

    private fun startStatsPolling(server: VpnServerNode, connectedAt: Long) {
        statsJob?.cancel()
        statsJob = scope.launch {
            var prevRx = 0L
            var prevTx = 0L
            var prevTimeMs = System.currentTimeMillis()
            var tick = 0
            var handshakeVerified = false
            while (isActive) {
                delay(1500L)
                tick += 1
                val nowMs = System.currentTimeMillis()
                val windowMs = (nowMs - prevTimeMs).coerceAtLeast(1L)
                prevTimeMs = nowMs

                val stats = runCatching { backend.getStatistics(tunnel) }.getOrNull() ?: continue
                val rx = stats.totalRx()
                val tx = stats.totalTx()
                val latestHandshake = runCatching {
                    stats.peers().maxOfOrNull { key -> stats.peer(key)?.latestHandshakeEpochMillis ?: 0L } ?: 0L
                }.getOrDefault(0L)
                if (rx > 0L || latestHandshake > 0L) {
                    handshakeVerified = true
                }
                val rxDelta = (rx - prevRx).coerceAtLeast(0L)
                val txDelta = (tx - prevTx).coerceAtLeast(0L)
                prevRx = rx
                prevTx = tx

                _connectionState.value = if (handshakeVerified) {
                    VpnConnectionState.Connected(
                        server = server,
                        connectedSinceMs = connectedAt,
                        rxBytes = rx,
                        txBytes = tx,
                        handshakeVerified = true
                    )
                } else {
                    if (RecoveryCoordinator.hasHandshakeTimedOut(handshakeVerified, nowMs - connectedAt)) {
                        failAndTeardown("WireGuard handshake timed out (no response from peer)")
                        return@launch
                    }
                    VpnConnectionState.Verifying(server = server)
                }

                // Preserve established, idle VPN sessions: zero RX alone during an idle window is healthy.
                val isEstablishedIdle = handshakeVerified && txDelta == 0L && rxDelta == 0L
                val shouldProbe = !isEstablishedIdle && ((txDelta > 0L && rxDelta == 0L) || tick % 4 == 1)
                val snapshot = if (shouldProbe) {
                    val underlyingUp = hasValidatedUnderlyingNetwork()
                    val dnsOk = probeRunner.checkDnsOverTunnel()
                    val httpsBytes = if (dnsOk) probeRunner.checkHttpsTransferOverTunnel() else 0L
                    val endpointOk = probeRunner.checkEndpointReachable(server.endpointHost, server.endpointPort)
                    val evaluated = VpnDiagnosticClassifier.evaluate(
                        DiagnosticSignals(
                            underlyingNetworkAvailable = underlyingUp,
                            tunnelInterfaceUp = true,
                            txDeltaBytes = txDelta,
                            rxDeltaBytes = rxDelta,
                            windowMs = windowMs,
                            dnsResolved = dnsOk,
                            httpsReachable = httpsBytes > 0L,
                            httpsTransferBytes = httpsBytes,
                            endpointReachable = endpointOk
                        )
                    )
                    val nextHealth = healthMonitor.onDiagnostic(evaluated)
                    _healthState.value = nextHealth
                    if (evaluated.category == VpnFailureCategory.NONE) {
                        recoveryCoordinator.recordRecoverySuccess()
                    } else if (nextHealth == TunnelHealthState.DEGRADED) {
                        if (recoveryCoordinator.isRecoveryExhausted()) {
                            failAndTeardown("VPN connection lost after recovery attempts")
                            return@launch
                        }
                        handleRecovery(
                            recoveryCoordinator.decideAction(
                                healthState = nextHealth,
                                category = evaluated.category,
                                currentServer = server,
                                allServers = _servers.value,
                                nowMs = nowMs
                            ),
                            currentServer = server
                        )
                    }
                    evaluated
                } else {
                    val currentSnap = _diagnosticSnapshot.value
                    val rxMbps = io.braveo.vpn.diagnostics.ThroughputCalculator.bytesToMbps(rxDelta, windowMs)
                    val txMbps = io.braveo.vpn.diagnostics.ThroughputCalculator.bytesToMbps(txDelta, windowMs)
                    currentSnap.copy(
                        rxMbps = rxMbps,
                        txMbps = txMbps,
                        isIdleWindow = txDelta == 0L && rxDelta == 0L,
                        summary = if (currentSnap.category == VpnFailureCategory.NONE) {
                            if (txDelta == 0L && rxDelta == 0L) "Tunnel idle (healthy)"
                            else String.format("↓ %.2f Mbps • ↑ %.2f Mbps", rxMbps, txMbps)
                        } else {
                            currentSnap.summary
                        }
                    )
                }
                _diagnosticSnapshot.value = snapshot

                BraveOVpnService.activeServiceRef?.get()?.updateNotification(
                    regionLabel = "${server.flagEmoji} ${server.city}",
                    throughputText = if (snapshot.category == VpnFailureCategory.NONE) {
                        String.format("↓ %.2f Mbps • ↑ %.2f Mbps (%s)", snapshot.rxMbps, snapshot.txMbps, formatCompactBytes(rx))
                    } else {
                        snapshot.summary
                    }
                )
            }
        }
    }

    private suspend fun failAndTeardown(reason: String) {
        networkObserver.stop()
        runCatching { backend.setState(tunnel, Tunnel.State.DOWN, null) }
        withContext(Dispatchers.Main) {
            appContext.stopService(Intent(appContext, BraveOVpnService::class.java))
        }
        healthMonitor.reset()
        _healthState.value = TunnelHealthState.DEGRADED
        _connectionState.value = VpnConnectionState.Error(reason)
        statsJob = null
    }

    private suspend fun handleRecovery(action: RecoveryAction, currentServer: VpnServerNode) {
        when (action) {
            RecoveryAction.None,
            RecoveryAction.WaitForUnderlyingNetwork -> Unit
            is RecoveryAction.RebuildWithMtu -> {
                healthMonitor.onRecoveryStarted()
                _healthState.value = TunnelHealthState.RECOVERING
                _routingConfig.value = _routingConfig.value.copy(mtu = action.mtu)
                _connectionState.value = VpnConnectionState.Reconnecting(currentServer)
                connectInternal(currentServer)
            }
            RecoveryAction.ApplyFallbackDns -> {
                healthMonitor.onRecoveryStarted()
                _healthState.value = TunnelHealthState.RECOVERING
                _routingConfig.value = _routingConfig.value.copy(dnsServers = listOf("1.1.1.1", "9.9.9.9"))
                _connectionState.value = VpnConnectionState.Reconnecting(currentServer)
                connectInternal(currentServer)
            }
            RecoveryAction.RebuildInterface -> {
                healthMonitor.onRecoveryStarted()
                _healthState.value = TunnelHealthState.RECOVERING
                _connectionState.value = VpnConnectionState.Reconnecting(currentServer)
                connectInternal(currentServer)
            }
            is RecoveryAction.SwitchServer -> {
                healthMonitor.onRecoveryStarted()
                _healthState.value = TunnelHealthState.RECOVERING
                _connectionState.value = VpnConnectionState.Reconnecting(action.target)
                connectInternal(action.target)
            }
        }
    }

    private fun hasValidatedUnderlyingNetwork(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun stopStatsPolling() {
        statsJob?.cancel()
        statsJob = null
    }

    internal fun buildWireGuardConfig(
        privateKeyBase64: String,
        peerConfig: VpnPeerConfig,
        routing: VpnRoutingConfig,
        appPackageName: String
    ): Config {
        val ifaceBuilder = Interface.Builder()
            .parsePrivateKey(privateKeyBase64)

        val addresses = peerConfig.assignedAddresses.ifEmpty { listOf(peerConfig.assignedAddressCidr) }
        addresses.forEach { cidr ->
            ifaceBuilder.addAddress(InetNetwork.parse(cidr))
        }

        routing.mtu?.let { ifaceBuilder.setMtu(it) }

        val effectiveDns = peerConfig.dnsServers.ifEmpty { routing.dnsServers }
        effectiveDns.forEach { dns ->
            ifaceBuilder.addDnsServer(InetAddress.getByName(dns))
        }

        when (routing.mode) {
            VpnRoutingMode.BRAVE_ONLY -> ifaceBuilder.includeApplication(appPackageName)
            VpnRoutingMode.FULL_DEVICE -> {
                routing.bypassedPackages.forEach { pkg -> ifaceBuilder.excludeApplication(pkg) }
            }
        }

        val endpointHost = if (routing.useIpv6Endpoint && !peerConfig.server.ipv6EndpointHost.isNullOrBlank()) {
            "[${peerConfig.server.ipv6EndpointHost}]"
        } else {
            peerConfig.server.endpointHost
        }

        val peerBuilder = Peer.Builder()
            .parsePublicKey(peerConfig.server.publicKey)
            .parseEndpoint("$endpointHost:${peerConfig.server.endpointPort}")
            .setPersistentKeepalive(peerConfig.persistentKeepaliveSec)

        peerConfig.presharedKey?.takeIf { it.isNotBlank() }?.let {
            peerBuilder.parsePreSharedKey(it)
        }

        val hasIpv6Address = addresses.any { it.contains(':') }
        val allowedIps = if (routing.blockIpv6Leaks && !hasIpv6Address) {
            peerConfig.allowedIps.filterNot { it.contains(':') }.ifEmpty { listOf("0.0.0.0/0") }
        } else {
            peerConfig.allowedIps.ifEmpty { listOf("0.0.0.0/0") }
        }
        allowedIps.forEach { cidr ->
            peerBuilder.addAllowedIp(InetNetwork.parse(cidr))
        }

        return Config.Builder()
            .setInterface(ifaceBuilder.build())
            .addPeer(peerBuilder.build())
            .build()
    }

    private fun formatCompactBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.1f MB", bytes / (1024f * 1024f))
    }

    companion object {
        private const val KEY_IMPORTED_CONF = "imported_wg_conf"
        private const val KEY_IMPORTED_CONFS_JSON = "imported_wg_confs_json"

        @Volatile
        private var instance: WireGuardTunnelManager? = null

        fun getInstance(context: Context): WireGuardTunnelManager =
            instance ?: synchronized(this) {
                instance ?: WireGuardTunnelManager(
                    appContext = context.applicationContext,
                    keyStore = KeystoreBackedVpnKeyStore(context.applicationContext),
                    repository = SeededWireGuardCatalogRepository(),
                    fastestEngine = FastestServerEngine(
                        SocketLatencyProber(protectSocket = BraveOVpnService::protectSocket)
                    )
                ).also { instance = it }
            }
    }
}
