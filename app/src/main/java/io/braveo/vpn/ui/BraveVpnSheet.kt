/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Three-Pane BraveO Shield VPN UI (Hub, Location Picker, Speed Test) using BraveO's app theme.
 */
package io.braveo.vpn.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.ui.theme.LocalBravePalette
import io.braveo.vpn.config.ImportedWireGuardProfile
import io.braveo.vpn.diagnostics.SpeedTestResult
import io.braveo.vpn.diagnostics.VpnDiagnosticSnapshot
import io.braveo.vpn.diagnostics.VpnFailureCategory
import io.braveo.vpn.health.TunnelHealthState
import io.braveo.vpn.model.VpnConnectionState
import io.braveo.vpn.model.VpnRoutingConfig
import io.braveo.vpn.model.VpnRoutingMode
import io.braveo.vpn.model.VpnServerNode
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

private enum class VpnPane {
    HUB,
    LOCATIONS,
    SPEED_TEST
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BraveVpnSheet(
    connectionState: VpnConnectionState,
    servers: List<VpnServerNode>,
    selectedServer: VpnServerNode?,
    routingConfig: VpnRoutingConfig,
    publicKeyPreview: String,
    diagnosticSnapshot: VpnDiagnosticSnapshot = VpnDiagnosticSnapshot(),
    healthState: TunnelHealthState = TunnelHealthState.HEALTHY,
    importedProfile: ImportedWireGuardProfile? = null,
    speedTestResult: SpeedTestResult = SpeedTestResult(),
    onImportConf: (String, String) -> Result<ImportedWireGuardProfile> = { _, _ ->
        Result.failure(UnsupportedOperationException())
    },
    onClearImportedConf: () -> Unit = {},
    onConnectFastest: () -> Unit,
    onSelectServer: (VpnServerNode) -> Unit,
    onDisconnect: () -> Unit,
    onRoutingModeChange: (VpnRoutingMode) -> Unit,
    onToggleIpv6Endpoint: (Boolean) -> Unit = {},
    onRotateKeys: () -> Unit,
    onRefreshLatency: () -> Unit,
    onRunSpeedTest: () -> Unit = {},
    onCancelSpeedTest: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val palette = LocalBravePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activePane by remember { mutableStateOf(VpnPane.HUB) }
    var showToolsDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var draftConf by remember { mutableStateOf("") }
    var draftName by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var keyStatusMsg by remember { mutableStateOf("Device key: $publicKeyPreview") }

    val effectiveServer = when (connectionState) {
        is VpnConnectionState.Connected -> connectionState.server
        is VpnConnectionState.Connecting -> connectionState.server
        is VpnConnectionState.Verifying -> connectionState.server
        is VpnConnectionState.Reconnecting -> connectionState.server
        else -> selectedServer ?: importedProfile?.peerConfig?.server ?: servers.firstOrNull()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.sheetSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            // Subtle drag handle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(palette.divider)
            )
            Spacer(modifier = Modifier.height(12.dp))

            Crossfade(targetState = activePane, label = "vpnPaneCrossfade") { pane ->
                when (pane) {
                    VpnPane.HUB -> VpnConnectionHubView(
                        connectionState = connectionState,
                        activeServer = effectiveServer,
                        diagnosticSnapshot = diagnosticSnapshot,
                        healthState = healthState,
                        onOpenTools = { showToolsDialog = true },
                        onOpenProNodes = {
                            importError = null
                            showImportDialog = true
                        },
                        onOpenLocations = { activePane = VpnPane.LOCATIONS },
                        onOpenSpeedTest = { activePane = VpnPane.SPEED_TEST },
                        onTogglePower = {
                            val active = connectionState is VpnConnectionState.Connected ||
                                connectionState is VpnConnectionState.Connecting ||
                                connectionState is VpnConnectionState.Verifying ||
                                connectionState is VpnConnectionState.Reconnecting
                            if (active) onDisconnect() else onConnectFastest()
                        }
                    )

                    VpnPane.LOCATIONS -> VpnLocationPickerView(
                        connectionState = connectionState,
                        servers = servers,
                        selectedServer = effectiveServer,
                        onBack = { activePane = VpnPane.HUB },
                        onRefreshLatency = onRefreshLatency,
                        onOpenImport = {
                            importError = null
                            showImportDialog = true
                        },
                        onConnectServer = { node ->
                            onSelectServer(node)
                            activePane = VpnPane.HUB
                        }
                    )

                    VpnPane.SPEED_TEST -> VpnSpeedTestView(
                        connectionState = connectionState,
                        activeServer = effectiveServer,
                        routingConfig = routingConfig,
                        speedTestResult = speedTestResult,
                        onBack = { activePane = VpnPane.HUB },
                        onOpenLocations = { activePane = VpnPane.LOCATIONS },
                        onRunSpeedTest = onRunSpeedTest,
                        onCancelSpeedTest = onCancelSpeedTest
                    )
                }
            }
        }
    }

    if (showToolsDialog) {
        AlertDialog(
            onDismissRequest = { showToolsDialog = false },
            containerColor = palette.sheetSurface,
            title = {
                Text("VPN Settings & Tools", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VpnRoutingMode.entries.forEach { mode ->
                            val selected = routingConfig.mode == mode
                            Surface(
                                color = if (selected) palette.accentPrimary else palette.cardSurface,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onRoutingModeChange(mode) }
                            ) {
                                Text(
                                    text = if (mode == VpnRoutingMode.BRAVE_ONLY) "BraveO Only" else "Full Device",
                                    color = if (selected) Color.White else palette.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Prefer IPv6 Endpoint", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("Use IPv6 WireGuard endpoint when available", color = palette.textSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = routingConfig.useIpv6Endpoint,
                            onCheckedChange = onToggleIpv6Endpoint
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(keyStatusMsg, color = palette.textSecondary, fontSize = 11.sp)
                        TextButton(onClick = {
                            onRotateKeys()
                            keyStatusMsg = "Keys rotated"
                        }) {
                            Text("Rotate Keys", color = palette.accentPrimary, fontSize = 12.sp)
                        }
                    }

                    if (importedProfile != null) {
                        TextButton(
                            onClick = {
                                onClearImportedConf()
                                showToolsDialog = false
                            }
                        ) {
                            Text("Remove Imported .conf (${importedProfile.name})", color = Color(0xFFFF8A80), fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showToolsDialog = false
                    activePane = VpnPane.SPEED_TEST
                }) {
                    Text("Speed Test", color = palette.accentPrimary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showToolsDialog = false }) {
                    Text("Done", color = palette.textSecondary)
                }
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = palette.sheetSurface,
            title = {
                Text("Add Extra Server (.conf)", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste [Interface] and [Peer] configuration. Keys are encrypted via AndroidKeyStore and never logged.",
                        color = palette.textSecondary,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        label = { Text("Node Name (e.g. CA-CUSTOM#1)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftConf,
                        onValueChange = { draftConf = it },
                        placeholder = { Text("[Interface]\nPrivateKey = ...\nAddress = ...\n\n[Peer]\nPublicKey = ...\nEndpoint = host:51820") },
                        minLines = 5,
                        maxLines = 9,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!importError.isNullOrBlank()) {
                        Text(text = importError.orEmpty(), color = Color(0xFFFF8A80), fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val res = onImportConf(draftConf, draftName.ifBlank { "Imported WireGuard" })
                        if (res.isSuccess) {
                            draftConf = ""
                            draftName = ""
                            importError = null
                            showImportDialog = false
                        } else {
                            importError = res.exceptionOrNull()?.message ?: "Invalid WireGuard configuration"
                        }
                    }
                ) {
                    Text("Import", color = palette.accentPrimary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VpnConnectionHubView(
    connectionState: VpnConnectionState,
    activeServer: VpnServerNode?,
    diagnosticSnapshot: VpnDiagnosticSnapshot,
    healthState: TunnelHealthState,
    onOpenTools: () -> Unit,
    onOpenProNodes: () -> Unit,
    onOpenLocations: () -> Unit,
    onOpenSpeedTest: () -> Unit,
    onTogglePower: () -> Unit
) {
    val palette = LocalBravePalette.current
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer

    val connectedSinceMs = (connectionState as? VpnConnectionState.Connected)?.connectedSinceMs
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(connectedSinceMs) {
        if (connectedSinceMs != null) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val elapsedText = remember(connectedSinceMs, nowMs) {
        if (connectedSinceMs == null) "00:00:00"
        else formatElapsedHms((nowMs - connectedSinceMs).coerceAtLeast(0L))
    }

    val statusCaption = when (connectionState) {
        is VpnConnectionState.Connected -> "Connection Time"
        is VpnConnectionState.Connecting -> "Connecting…"
        is VpnConnectionState.Verifying -> "Verifying Handshake…"
        is VpnConnectionState.Reconnecting -> "Reconnecting…"
        is VpnConnectionState.Error -> connectionState.reason
        is VpnConnectionState.Disconnected -> "Ready to Connect"
    }

    val isActive = connectionState is VpnConnectionState.Connected ||
        connectionState is VpnConnectionState.Connecting ||
        connectionState is VpnConnectionState.Verifying ||
        connectionState is VpnConnectionState.Reconnecting

    val dlText = if (connectionState is VpnConnectionState.Connected) {
        String.format("%.2f Mbps", diagnosticSnapshot.rxMbps)
    } else {
        "0.00 Mbps"
    }
    val ulText = if (connectionState is VpnConnectionState.Connected) {
        String.format("%.2f Mbps", diagnosticSnapshot.txMbps)
    } else {
        "0.00 Mbps"
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Utility Bar: 2x2 grid button (left) + Turbo/Pro Nodes pill (right)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = palette.cardSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenTools)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Grid2x2Icon(color = palette.textPrimary, modifier = Modifier.size(18.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = palette.cardSurface,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onOpenSpeedTest)
                ) {
                    Text(
                        text = "Speed Test",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                Surface(
                    color = primary.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onOpenProNodes)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "✦", color = primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Turbo",
                            color = palette.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = statusCaption,
            color = if (connectionState is VpnConnectionState.Error) Color(0xFFFF8A80) else palette.textSecondary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = elapsedText,
            color = palette.textPrimary,
            fontSize = 36.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Download | Upload readout row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("↓", color = primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Download", color = palette.textSecondary, fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = dlText,
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(28.dp)
                    .background(palette.divider)
            )

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("↑", color = primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Upload", color = palette.textSecondary, fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = ulText,
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Selected Server Card
        ServerSelectorCard(
            server = activeServer,
            onClick = onOpenLocations
        )

        if (isActive && diagnosticSnapshot.category != VpnFailureCategory.NONE) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${healthState.name} • ${diagnosticSnapshot.summary}",
                color = Color(0xFFFFB74D),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Bottom Concentric Power Button over subtle World Map silhouette
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(214.dp),
            contentAlignment = Alignment.Center
        ) {
            WorldMapSilhouetteBackdrop(
                tint = palette.textPrimary.copy(alpha = 0.08f),
                modifier = Modifier.fillMaxSize()
            )

            // Outer halo
            Box(
                modifier = Modifier
                    .size(196.dp)
                    .clip(CircleShape)
                    .background(
                        if (isActive) Color(0xFF4CAF50).copy(alpha = 0.14f)
                        else primaryContainer.copy(alpha = 0.25f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                // Middle halo
                Box(
                    modifier = Modifier
                        .size(152.dp)
                        .clip(CircleShape)
                        .background(
                            if (isActive) Color(0xFF4CAF50).copy(alpha = 0.24f)
                            else primary.copy(alpha = 0.24f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    // Core Power Button
                    Surface(
                        color = if (isActive) Color(0xFF2E7D32) else primary,
                        shape = CircleShape,
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .size(112.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = onTogglePower,
                                onLongClick = onOpenSpeedTest
                            )
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            PowerSymbolIcon(color = Color.White, modifier = Modifier.size(40.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VpnLocationPickerView(
    connectionState: VpnConnectionState,
    servers: List<VpnServerNode>,
    selectedServer: VpnServerNode?,
    onBack: () -> Unit,
    onRefreshLatency: () -> Unit,
    onOpenImport: () -> Unit,
    onConnectServer: (VpnServerNode) -> Unit
) {
    val palette = LocalBravePalette.current
    val primary = MaterialTheme.colorScheme.primary
    val connectedId = (connectionState as? VpnConnectionState.Connected)?.server?.id

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) {
                Text("‹ Back", color = palette.accentPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                text = "Select Location",
                color = palette.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            TextButton(onClick = onRefreshLatency) {
                Text("Ping", color = palette.accentPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Featured Banner Card
        Surface(
            color = palette.cardSurface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .clickable(onClick = onOpenImport)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val strokeColor = primary.copy(alpha = 0.14f)
                    for (i in 0..8) {
                        val x = size.width * (0.65f + i * 0.05f)
                        drawLine(
                            color = strokeColor,
                            start = Offset(x, 0f),
                            end = Offset(x - 48f, size.height),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = primary.copy(alpha = 0.2f),
                        shape = CircleShape,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("✦", color = primary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Import .conf or Pick Fastest Node",
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${servers.size} verified WireGuard nodes available • Tap to import .conf",
                            color = palette.textSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 390.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(servers, key = { it.id }) { server ->
                val isConnected = connectedId == server.id
                val isSelected = selectedServer?.id == server.id
                Surface(
                    color = if (isConnected || isSelected) primary.copy(alpha = 0.12f) else palette.cardSurface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onConnectServer(server) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            FlagCircleBadge(flagEmoji = server.flagEmoji, bgColor = palette.sheetSurface)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = server.countryName,
                                    color = palette.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${server.city} • ${server.endpointHost}",
                                        color = palette.textSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    SignalBarsIcon(
                                        latencyMs = server.latencyMs,
                                        activeColor = if ((server.latencyMs ?: 999) < 140) Color(0xFF4CAF50) else primary,
                                        inactiveColor = palette.divider
                                    )
                                    Text(
                                        text = server.latencyMs?.let { "${it}ms" } ?: "--",
                                        color = palette.textSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { onConnectServer(server) },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(
                                1.dp,
                                if (isConnected) Color(0xFF4CAF50) else palette.divider
                            )
                        ) {
                            Text(
                                text = when {
                                    isConnected -> "Connected"
                                    isSelected -> "Switch"
                                    else -> "Connect"
                                },
                                color = if (isConnected) Color(0xFF4CAF50) else palette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VpnSpeedTestView(
    connectionState: VpnConnectionState,
    activeServer: VpnServerNode?,
    routingConfig: VpnRoutingConfig,
    speedTestResult: SpeedTestResult,
    onBack: () -> Unit,
    onOpenLocations: () -> Unit,
    onRunSpeedTest: () -> Unit,
    onCancelSpeedTest: () -> Unit
) {
    val palette = LocalBravePalette.current
    val primary = MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = palette.cardSurface,
                shape = CircleShape,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("‹", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                text = "Speed Test",
                color = palette.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            TextButton(
                onClick = { if (speedTestResult.isRunning) onCancelSpeedTest() else onRunSpeedTest() }
            ) {
                Text(
                    text = if (speedTestResult.isRunning) "Stop" else "Run Test",
                    color = palette.accentPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Top Download | Upload Summary Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("↓", color = primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Download", color = palette.textSecondary, fontSize = 12.sp)
                }
                Text(
                    text = String.format("%.2f Mbps", speedTestResult.downloadMbps),
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
            Box(modifier = Modifier.width(1.dp).height(28.dp).background(palette.divider))
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("↑", color = primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Upload", color = palette.textSecondary, fontSize = 12.sp)
                }
                Text(
                    text = String.format("%.2f Mbps", speedTestResult.uploadMbps),
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }

        // Central Arc Speed Gauge
        SpeedometerArcGauge(
            speedMbps = speedTestResult.currentGaugeMbps,
            primaryColor = primary,
            trackColor = palette.cardSurface,
            textColor = palette.textPrimary,
            subTextColor = palette.textSecondary
        )

        // 3-item telemetry strip: Ping | Jitter | IP
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val pingLabel = speedTestResult.pingMs?.let { "${it}ms" } ?: "--"
            val jitterLabel = speedTestResult.jitterMs?.let { "${it}ms" } ?: "--"
            val ipLabel = if (connectionState is VpnConnectionState.Connected) "Protected" else "Direct"

            Text("Ping • $pingLabel", color = palette.textSecondary, fontSize = 11.sp)
            Box(modifier = Modifier.width(1.dp).height(12.dp).background(palette.divider))
            Text("Jitter • $jitterLabel", color = palette.textSecondary, fontSize = 11.sp)
            Box(modifier = Modifier.width(1.dp).height(12.dp).background(palette.divider))
            Text("IP • $ipLabel", color = palette.textSecondary, fontSize = 11.sp)
        }

        if (!speedTestResult.errorMessage.isNullOrBlank()) {
            Text(
                text = speedTestResult.errorMessage,
                color = Color(0xFFFF8A80),
                fontSize = 11.sp
            )
        }

        // Two side-by-side endpoint/node cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = palette.cardSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (routingConfig.mode == VpnRoutingMode.BRAVE_ONLY) "BraveO Only" else "Full Device",
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (routingConfig.useIpv6Endpoint) "IPv6 Endpoint" else "IPv4 Endpoint",
                        color = palette.textSecondary,
                        fontSize = 11.sp
                    )
                }
            }
            Surface(
                color = palette.cardSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = activeServer?.city ?: "No Node",
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "WireGuard • UDP",
                        color = palette.textSecondary,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Bottom Active Server Bar
        ServerSelectorCard(
            server = activeServer,
            onClick = onOpenLocations
        )
    }
}

@Composable
private fun ServerSelectorCard(
    server: VpnServerNode?,
    onClick: () -> Unit
) {
    val palette = LocalBravePalette.current
    Surface(
        color = palette.cardSurface,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                FlagCircleBadge(
                    flagEmoji = server?.flagEmoji ?: "🌐",
                    bgColor = palette.sheetSurface
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = server?.countryName ?: "Select Location",
                        color = palette.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = server?.let { "${it.city} • ${it.endpointHost}" } ?: "Tap to choose WireGuard peer",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Surface(
                color = palette.sheetSurface,
                shape = CircleShape,
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("›", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun FlagCircleBadge(
    flagEmoji: String,
    bgColor: Color
) {
    Surface(
        color = bgColor,
        shape = CircleShape,
        modifier = Modifier.size(36.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(text = flagEmoji, fontSize = 18.sp)
        }
    }
}

@Composable
private fun SpeedometerArcGauge(
    speedMbps: Double,
    primaryColor: Color,
    trackColor: Color,
    textColor: Color,
    subTextColor: Color
) {
    val clampedRatio = (speedMbps.toFloat() / 100f).coerceIn(0f, 1f)
    val animatedRatio by animateFloatAsState(
        targetValue = clampedRatio,
        animationSpec = tween(durationMillis = 320),
        label = "gaugeNeedle"
    )

    Box(
        modifier = Modifier.size(180.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeW = 14.dp.toPx()
            val pad = strokeW / 2f + 8.dp.toPx()
            val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
            val topLeft = Offset(pad, pad)
            val startAngle = 140f
            val totalSweep = 260f

            // Background track
            drawArc(
                color = trackColor,
                startAngle = startAngle,
                sweepAngle = totalSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )

            // Active sweep
            drawArc(
                brush = Brush.sweepGradient(listOf(primaryColor.copy(alpha = 0.5f), primaryColor)),
                startAngle = startAngle,
                sweepAngle = totalSweep * animatedRatio,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )

            // Needle
            val needleAngleDeg = startAngle + totalSweep * animatedRatio
            rotate(degrees = needleAngleDeg + 90f, pivot = center) {
                drawLine(
                    color = primaryColor,
                    start = center,
                    end = Offset(center.x, pad + 18.dp.toPx()),
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            drawCircle(color = primaryColor, radius = 6.dp.toPx(), center = center)
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 68.dp)
        ) {
            Text(
                text = String.format("%.2f", speedMbps),
                color = textColor,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Text(text = "Mbps", color = subTextColor, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SignalBarsIcon(
    latencyMs: Int?,
    activeColor: Color,
    inactiveColor: Color
) {
    val activeBars = when {
        latencyMs == null -> 0
        latencyMs < 70 -> 4
        latencyMs < 140 -> 3
        latencyMs < 240 -> 2
        else -> 1
    }
    Canvas(modifier = Modifier.size(width = 14.dp, height = 11.dp)) {
        val barWidth = size.width / 7f
        for (i in 0 until 4) {
            val h = size.height * ((i + 1) / 4f)
            val x = i * barWidth * 1.8f
            drawLine(
                color = if (i < activeBars) activeColor else inactiveColor,
                start = Offset(x + barWidth / 2f, size.height),
                end = Offset(x + barWidth / 2f, size.height - h),
                strokeWidth = barWidth,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun Grid2x2Icon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val r = size.minDimension * 0.17f
        val d = size.minDimension * 0.28f
        drawCircle(color, r, Offset(d, d))
        drawCircle(color, r, Offset(size.width - d, d))
        drawCircle(color, r, Offset(d, size.height - d))
        drawCircle(color, r, Offset(size.width - d, size.height - d))
    }
}

@Composable
private fun PowerSymbolIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
        val pad = 4.dp.toPx()
        drawArc(
            color = color,
            startAngle = -55f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(pad, pad),
            size = Size(size.width - pad * 2f, size.height - pad * 2f),
            style = stroke
        )
        drawLine(
            color = color,
            start = Offset(center.x, pad - 2.dp.toPx()),
            end = Offset(center.x, center.y),
            strokeWidth = 3.2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun WorldMapSilhouetteBackdrop(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        // Lightweight stylized world dot-cluster silhouette
        val rows = 10
        val cols = 22
        val stepX = size.width / cols
        val stepY = size.height / rows
        for (r in 1 until rows) {
            for (c in 1 until cols) {
                val nx = c.toFloat() / cols
                val ny = r.toFloat() / rows
                val inContinent =
                    (nx in 0.10f..0.32f && ny in 0.18f..0.52f) || // Americas N
                        (nx in 0.22f..0.36f && ny in 0.52f..0.85f) || // Americas S
                        (nx in 0.44f..0.62f && ny in 0.15f..0.72f) || // Europe/Africa
                        (nx in 0.62f..0.88f && ny in 0.18f..0.58f) || // Asia
                        (nx in 0.76f..0.90f && ny in 0.64f..0.84f)    // Oceania
                if (inContinent && (r + c) % 2 == 0) {
                    drawCircle(
                        color = tint,
                        radius = 2.dp.toPx(),
                        center = Offset(c * stepX, r * stepY)
                    )
                }
            }
        }
    }
}

private fun formatElapsedHms(elapsedMs: Long): String {
    val totalSec = (elapsedMs / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return String.format("%02d:%02d:%02d", h, m, s)
}
