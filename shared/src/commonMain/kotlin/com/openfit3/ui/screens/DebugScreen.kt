package com.openfit3.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.openfit3.bluetooth.Fit3ControllerState
import com.openfit3.bluetooth.Fit3Device
import com.openfit3.protocol.codec.BatteryCodec
import com.openfit3.protocol.codec.CallCodec
import com.openfit3.protocol.codec.HealthState
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.protocol.codec.WatchFaceCodec
import com.openfit3.ui.chart.formatCompactDecimal
import com.openfit3.ui.chart.formatWaterSummary
import com.openfit3.protocol.codec.SleepCodec
import com.openfit3.ui.theme.OpenFitTheme
import com.openfit3.ui.theme.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugScreen(
    state: Fit3ControllerState,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (String) -> Unit,
    onDisconnect: () -> Unit,
    onRefresh: () -> Unit,
    onSyncTime: () -> Unit,
    onClearLogs: () -> Unit,
    onRequestPermissions: () -> Unit,
    onSimulateIncomingCall: (String, String) -> Unit,
    onSimulateCallState: (CallCodec.CallState) -> Unit,
    onSimulateMissedCall: (String, String) -> Unit,
    onSyncWatchFaces: () -> Unit,
    onSetWatchFace: (Int, Int) -> Unit,
    onDeleteWatchFace: (Int, Int) -> Unit,
    onReorderWatchFaces: (List<WatchFaceCodec.FaceRef>) -> Unit,
    onInstallTestWatchFace: () -> Unit,
    showBackButton: Boolean,
    onBack: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                expandedHeight = 56.dp,
                title = { Text("Debug") },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ConnectionCard(state, onStartScan, onStopScan, onConnect, onDisconnect, onRefresh, onSyncTime, onRequestPermissions) }
            item {
                CallsCard(
                    enabled = state.connected && state.sapReady,
                    onSimulateIncomingCall = onSimulateIncomingCall,
                    onSimulateCallState = onSimulateCallState,
                    onSimulateMissedCall = onSimulateMissedCall,
                )
            }
            item {
                WatchFaceTestCard(
                    enabled = state.connected && state.sapReady &&
                        state.setupStage in setOf(
                            com.openfit3.protocol.session.SetupStage.IDLE,
                            com.openfit3.protocol.session.SetupStage.COMPLETE,
                        ),
                    watchFaces = state.watchFaces,
                    currentFaceId = state.currentWatchFaceId,
                    currentSampler = state.currentWatchFaceSampler,
                    orderType = state.watchFaceOrderType,
                    loading = state.watchFacesLoading,
                    onSyncWatchFaces = onSyncWatchFaces,
                    onSetWatchFace = onSetWatchFace,
                    onDeleteWatchFace = onDeleteWatchFace,
                    onReorderWatchFaces = onReorderWatchFaces,
                    onInstallTestWatchFace = onInstallTestWatchFace,
                )
            }
            item { HealthCard(state.health, state.refreshing) }
            if (state.battery != null || state.settings != SettingsCodec.State()) {
                item { WatchCard(state) }
            }
            if (state.logs.isNotEmpty()) {
                item { ProtocolLogCard(state.logs.takeLast(20).reversed(), onClearLogs) }
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    state: Fit3ControllerState,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (String) -> Unit,
    onDisconnect: () -> Unit,
    onRefresh: () -> Unit,
    onSyncTime: () -> Unit,
    onRequestPermissions: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Galaxy Fit3", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = state.status,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.refreshing || state.scanning) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
            if (state.permissionRequired) {
                Text(
                    "Bluetooth permissions are required to scan and connect.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = onRequestPermissions) { Text("Grant Bluetooth permissions") }
            }
            if (state.connected) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onRefresh, enabled = state.sapReady && !state.refreshing) {
                        Text("Sync now")
                    }
                    OutlinedButton(onClick = onDisconnect) { Text("Disconnect") }
                }
                TextButton(onClick = onSyncTime, enabled = state.sapReady) {
                    Text("Send time and timezone")
                }
            } else {
                Button(onClick = if (state.scanning) onStopScan else onStartScan) {
                    Text(if (state.scanning) "Stop scan" else "Scan for watch")
                }
            }
            if (state.scanning && state.devices.isEmpty()) {
                Text(
                    "Keep the watch near your phone and awake.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.devices.forEach { device ->
                DeviceRow(device, onConnect)
            }
        }
    }
}

@Composable
private fun DeviceRow(device: Fit3Device, onConnect: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onConnect(device.address) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(device.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                buildString {
                    append(device.address)
                    if (device.paired) append(" paired")
                    device.rssi?.let { append(" $it dBm") }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = { onConnect(device.address) }) { Text("Connect") }
    }
}

@Composable
private fun CallsCard(
    enabled: Boolean,
    onSimulateIncomingCall: (String, String) -> Unit,
    onSimulateCallState: (CallCodec.CallState) -> Unit,
    onSimulateMissedCall: (String, String) -> Unit,
) {
    var contactName by remember { mutableStateOf("Alice") }
    var phoneNumber by remember { mutableStateOf("0771234567") }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Fake call", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = "Send call service packets to the watch to test the call UI.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = contactName,
                onValueChange = { contactName = it },
                label = { Text("Contact name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = phoneNumber,
                onValueChange = { phoneNumber = it },
                label = { Text("Phone number") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onSimulateIncomingCall(contactName, phoneNumber) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                ) { Text("Incoming call") }
                OutlinedButton(
                    onClick = { onSimulateCallState(CallCodec.CallState.OFFHOOK) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                ) { Text("Answered") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onSimulateCallState(CallCodec.CallState.IDLE) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                ) { Text("End call") }
                OutlinedButton(
                    onClick = { onSimulateMissedCall(contactName, phoneNumber) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                ) { Text("Missed call") }
            }
        }
    }
}

@Composable
private fun WatchFaceTestCard(
    enabled: Boolean,
    watchFaces: List<WatchFaceCodec.InstalledFace>,
    currentFaceId: Int?,
    currentSampler: Int,
    orderType: Int?,
    loading: Boolean,
    onSyncWatchFaces: () -> Unit,
    onSetWatchFace: (Int, Int) -> Unit,
    onDeleteWatchFace: (Int, Int) -> Unit,
    onReorderWatchFaces: (List<WatchFaceCodec.FaceRef>) -> Unit,
    onInstallTestWatchFace: () -> Unit,
) {
    val order = watchFaces.map { WatchFaceCodec.FaceRef(it.id, it.sampler) }
    var testRunning by remember { mutableStateOf(false) }
    var testReport by remember { mutableStateOf("") }
    val testScope = rememberCoroutineScope()
    fun move(index: Int, delta: Int) {
        val target = index + delta
        if (target !in order.indices) return
        onReorderWatchFaces(order.toMutableList().also {
            val item = it.removeAt(index)
            it.add(target, item)
        })
    }
    fun runHandlerChecks() {
        if (testRunning) return
        val faces = watchFaces
        if (faces.isEmpty()) {
            testReport = "Load faces first with Sync."
            return
        }
        val originalOrder = faces.map { WatchFaceCodec.FaceRef(it.id, it.sampler) }
        val activeId = currentFaceId
        val activeSampler = currentSampler
        val other = faces.firstOrNull { it.id != activeId || it.sampler != activeSampler }
        val testFace = faces.firstOrNull { it.id == 110 }
        testScope.launch {
            testRunning = true
            try {
                testReport = "1/5 Listing faces…"
                onSyncWatchFaces()
                delay(1_000)

                if (originalOrder.size >= 2) {
                    testReport = "2/5 Reordering (swap first two)…"
                    onReorderWatchFaces(listOf(originalOrder[1], originalOrder[0]) + originalOrder.drop(2))
                    delay(1_200)
                    testReport = "Restoring face order…"
                    onReorderWatchFaces(originalOrder)
                    delay(1_200)
                } else {
                    testReport = "2/5 Skipped reorder (need 2+ faces)."
                    delay(300)
                }

                if (other != null && activeId != null) {
                    testReport = "3/5 Swapping active face…"
                    onSetWatchFace(other.id, other.sampler)
                    delay(1_200)
                    if (activeId == 110) {
                        testReport = "Test face 110 is now inactive; keeping it inactive for delete test."
                        delay(500)
                    } else {
                        testReport = "Restoring active face…"
                        onSetWatchFace(activeId, activeSampler)
                        delay(1_200)
                    }
                } else {
                    testReport = "3/5 Skipped active swap (need current + another face)."
                    delay(300)
                }

                val switchedAwayFromTestFace = activeId == 110 && other != null && activeSampler == testFace?.sampler
                if (testFace != null &&
                    (switchedAwayFromTestFace ||
                        !(testFace.id == activeId && testFace.sampler == activeSampler))
                ) {
                    testReport = "4/5 Deleting test face 110…"
                    onDeleteWatchFace(testFace.id, testFace.sampler)
                    delay(1_200)
                } else {
                    testReport = "4/5 Skipped delete (test face 110 absent or still active)."
                    delay(300)
                }

                testReport = "5/5 Triggering push/install test face 110…"
                onInstallTestWatchFace()
                delay(1_000)
                testReport = "Handler checks sent. Watch status/protocol log shows results."
            } finally {
                testRunning = false
            }
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Watch faces",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (loading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                TextButton(onClick = onSyncWatchFaces, enabled = enabled) { Text("Sync") }
            }
            Text(
                text = "Current: ${currentFaceId ?: "—"} / sampler $currentSampler • " +
                    "Order: ${when (orderType) { WatchFaceCodec.ORDER_TYPE_CUSTOM -> "custom"; WatchFaceCodec.ORDER_TYPE_RECENT -> "recent"; else -> "—" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (watchFaces.isEmpty()) {
                Text(
                    "No installed faces loaded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            watchFaces.forEachIndexed { index, face ->
                val isCurrent = face.id == currentFaceId && face.sampler == currentSampler
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${if (isCurrent) "● " else ""}${face.name ?: "Face ${face.id}"} " +
                            "(id=${face.id}, sampler=${face.sampler})",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { onSetWatchFace(face.id, face.sampler) },
                            enabled = enabled && !isCurrent,
                        ) { Text("Use") }
                        TextButton(
                            onClick = { move(index, -1) },
                            enabled = enabled && index > 0,
                        ) { Text("Up") }
                        TextButton(
                            onClick = { move(index, 1) },
                            enabled = enabled && index < watchFaces.lastIndex,
                        ) { Text("Down") }
                        TextButton(
                            onClick = { onDeleteWatchFace(face.id, face.sampler) },
                            enabled = enabled && !isCurrent,
                        ) { Text("Delete") }
                    }
                }
            }
            OutlinedButton(onClick = ::runHandlerChecks, enabled = enabled && !testRunning) {
                Text(if (testRunning) "Running handler checks…" else "Run safe handler checks")
            }
            if (testReport.isNotBlank()) {
                Text(
                    testReport,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = onInstallTestWatchFace, enabled = enabled) {
                Text("Push & install Big hours")
            }
            Text(
                "Test push uses files/watchface/SM-R390_00110_256x402.bin (id 110, sampler 0).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HealthCard(health: HealthState, refreshing: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Health", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Text(
                    text = when {
                        refreshing -> "Syncing…"
                        health.lastSuccessfulSyncMillis != null -> "Synced"
                        else -> "No data yet"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MetricRow(
                first = "Steps" to (health.steps?.toString() ?: "—"),
                second = "Heart rate" to (health.heartRate?.let { "$it bpm" } ?: "—"),
            )
            MetricRow(
                first = "Sleep" to (health.sleepMinutes?.let { "${it / 60}h ${it % 60}m" } ?: "—"),
                second = "Stress" to (health.stress?.toString() ?: "—"),
            )
            MetricRow(
                first = "SpO₂" to (health.spo2?.let { "$it%" } ?: "—"),
                second = "Floors" to (health.floors?.let { formatCompactDecimal(it) } ?: "—"),
            )
            MetricRow(
                first = "Distance" to (health.distanceMeters?.let { meters ->
                    if (meters >= 1000) "${formatCompactDecimal(meters / 1000)} km" else "${formatCompactDecimal(meters)} m"
                } ?: "—"),
                second = "Active kcal" to (health.activeCalories?.let { "${formatCompactDecimal(it)}" } ?: "—"),
            )
            MetricRow(
                first = "Active time" to (health.activeMinutes?.let { "$it min" } ?: "—"),
                second = "Water" to formatWaterSummary(health),
            )
            if (health.sleepEpisodes.isNotEmpty()) {
                Text(
                    "Sleep episodes: ${health.sleepEpisodes.size}" +
                        if (health.sleepStages.isNotEmpty()) " • ${health.sleepStages.size} stage records" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MetricRow(first: Pair<String, String>, second: Pair<String, String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCell(first.first, first.second, Modifier.weight(1f))
        MetricCell(second.first, second.second, Modifier.weight(1f))
    }
}

@Composable
private fun MetricCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun WatchCard(state: Fit3ControllerState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Watch", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            state.softwareVersion?.let { Text("Firmware: $it", style = MaterialTheme.typography.bodyMedium) }
            state.battery?.let { battery ->
                Text(
                    "Battery: ${battery.percent}% • ${if (battery.charging) "Charging" else "Not charging"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val settings = state.settings
            settings.brightness?.let { Text("Brightness: $it/10", style = MaterialTheme.typography.bodyMedium) }
            settings.timeoutSeconds?.let { Text("Screen timeout: ${it}s", style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun ProtocolLogCard(logs: List<com.openfit3.protocol.session.ProtocolLogEntry>, onClearLogs: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Protocol log", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = onClearLogs) { Text("Clear") }
            }
            logs.forEach { entry ->
                val service = entry.serviceId?.let { "S$it" } ?: "GATT"
                Text(
                    text = "${entry.direction} $service ${entry.summary}\n${entry.hex.take(120)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview
@Composable
private fun DebugScreenPreview() {
    OpenFitTheme(themeMode = ThemeMode.Light, amoledDark = false) {
        DebugScreen(
            state = Fit3ControllerState(
                connected = true,
                sapReady = true,
                status = "Connected",
                softwareVersion = "R390XXU1AZA3",
                battery = BatteryCodec.Reading(78, false),
                health = HealthState(
                    steps = 4321,
                    heartRate = 68,
                    sleepMinutes = 412,
                    stress = 34,
                    spo2 = 97,
                    floors = 8.0,
                    distanceMeters = 3120.0,
                    activeCalories = 245.0,
                    activeMinutes = 54,
                    sleepEpisodes = listOf(SleepCodec.Episode("n", 0, 1)),
                ),
                devices = emptyList(),
            ),
            onStartScan = {},
            onStopScan = {},
            onConnect = {},
            onDisconnect = {},
            onRefresh = {},
            onSyncTime = {},
            onClearLogs = {},
            onRequestPermissions = {},
            onSimulateIncomingCall = { _, _ -> },
            onSimulateCallState = {},
            onSimulateMissedCall = { _, _ -> },
            onSyncWatchFaces = {},
            onSetWatchFace = { _, _ -> },
            onDeleteWatchFace = { _, _ -> },
            onReorderWatchFaces = {},
            onInstallTestWatchFace = {},
            showBackButton = true,
            onBack = {},
        )
    }
}
