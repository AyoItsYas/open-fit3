package com.openfit3.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openfit3.band.getBandPhoneModeSync
import com.openfit3.bluetooth.Fit3ControllerState
import com.openfit3.bluetooth.Fit3Device
import com.openfit3.notifications.hasNotificationAccess
import com.openfit3.notifications.hasNotificationPermission
import com.openfit3.notifications.requestNotificationAccess
import com.openfit3.notifications.requestNotificationPermission
import com.openfit3.onboarding.hasBatteryOptimizationExemption
import com.openfit3.onboarding.hasBluetoothOnboardingPermissions
import com.openfit3.onboarding.hasCallOnboardingPermissions
import com.openfit3.onboarding.healthConnectOnboardingAvailable
import com.openfit3.onboarding.isBluetoothOnboardingAdapterEnabled
import com.openfit3.onboarding.missingOnboardingHealthConnectPermissions
import com.openfit3.onboarding.requestBatteryOptimizationExemption
import com.openfit3.onboarding.requestBluetoothOnboardingPermissions
import com.openfit3.onboarding.requestCallOnboardingPermissions
import com.openfit3.onboarding.requestOnboardingBluetoothEnable
import com.openfit3.onboarding.requestOnboardingHealthConnectPermissions
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.protocol.session.SetupStage
import com.openfit3.ui.theme.OpenFitTheme
import com.openfit3.ui.theme.ThemeMode
import com.openfit3.ui.components.Tile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class OnboardingStep {
    PERMISSIONS,
    PAIR,
    WEAR,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingShell(
    state: Fit3ControllerState,
    themeMode: ThemeMode,
    amoledDark: Boolean,
    followSystemPalette: Boolean,
    dynamicColorSupported: Boolean,
    onThemeModeChange: (ThemeMode) -> Unit,
    onAmoledDarkChange: (Boolean) -> Unit,
    onFollowSystemPaletteChange: (Boolean) -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (String) -> Unit,
    onSendSettings: (ByteArray) -> Unit,
    onComplete: (rightWrist: Boolean, buttonOnRight: Boolean) -> Unit,
) {
    var stepOrdinal by rememberSaveable { mutableIntStateOf(OnboardingStep.PERMISSIONS.ordinal) }
    val step = OnboardingStep.entries[stepOrdinal.coerceIn(0, OnboardingStep.entries.lastIndex)]

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                expandedHeight = 56.dp,
                title = {
                    Text(
                        text = "Set up OpenFit3",
                        fontWeight = FontWeight.Bold,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Step ${step.ordinal + 1} of ${OnboardingStep.entries.size}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            when (step) {
                OnboardingStep.PERMISSIONS -> PermissionsStep(
                    themeMode = themeMode,
                    amoledDark = amoledDark,
                    followSystemPalette = followSystemPalette,
                    dynamicColorSupported = dynamicColorSupported,
                    onThemeModeChange = onThemeModeChange,
                    onAmoledDarkChange = onAmoledDarkChange,
                    onFollowSystemPaletteChange = onFollowSystemPaletteChange,
                    onContinue = { stepOrdinal = OnboardingStep.PAIR.ordinal },
                )

                OnboardingStep.PAIR -> PairStep(
                    state = state,
                    onStartScan = onStartScan,
                    onStopScan = onStopScan,
                    onConnect = onConnect,
                    onBack = {
                        onStopScan()
                        stepOrdinal = OnboardingStep.PERMISSIONS.ordinal
                    },
                    onContinue = {
                        onStopScan()
                        stepOrdinal = OnboardingStep.WEAR.ordinal
                    },
                )

                OnboardingStep.WEAR -> WearStep(
                    state = state,
                    onBack = { stepOrdinal = OnboardingStep.PAIR.ordinal },
                    onFinish = { rightWrist, buttonOnRight ->
                        onSendSettings(SettingsCodec.setRightWrist(rightWrist))
                        onSendSettings(SettingsCodec.setButtonOnRight(buttonOnRight))
                        onComplete(rightWrist, buttonOnRight)
                    },
                )
            }
        }
    }
}

@Composable
private fun PermissionsStep(
    themeMode: ThemeMode,
    amoledDark: Boolean,
    followSystemPalette: Boolean,
    dynamicColorSupported: Boolean,
    onThemeModeChange: (ThemeMode) -> Unit,
    onAmoledDarkChange: (Boolean) -> Unit,
    onFollowSystemPaletteChange: (Boolean) -> Unit,
    onContinue: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var bluetoothGranted by remember { mutableStateOf(hasBluetoothOnboardingPermissions()) }
    var notificationGranted by remember { mutableStateOf(hasNotificationPermission()) }
    var healthAvailable by remember { mutableStateOf(healthConnectOnboardingAvailable()) }
    var healthMissing by remember { mutableStateOf<Set<String>>(emptySet()) }
    var notificationAccess by remember { mutableStateOf(hasNotificationAccess()) }
    var dndAccess by remember { mutableStateOf(getBandPhoneModeSync().hasDndAccess()) }
    var callPermissionsGranted by remember { mutableStateOf(hasCallOnboardingPermissions()) }
    var batteryOptimizationExempt by remember {
        mutableStateOf(hasBatteryOptimizationExemption())
    }

    LaunchedEffect(Unit) {
        while (true) {
            bluetoothGranted = hasBluetoothOnboardingPermissions()
            notificationGranted = hasNotificationPermission()
            healthAvailable = healthConnectOnboardingAvailable()
            healthMissing = if (healthAvailable) {
                missingOnboardingHealthConnectPermissions()
            } else {
                emptySet()
            }
            notificationAccess = hasNotificationAccess()
            dndAccess = getBandPhoneModeSync().hasDndAccess()
            callPermissionsGranted = hasCallOnboardingPermissions()
            batteryOptimizationExempt = hasBatteryOptimizationExemption()
            delay(600)
        }
    }

    Text(
        text = "Welcome",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
    Text(
        text = "OpenFit3 connects to your Galaxy Fit3 to sync health data and band controls. " +
            "Grant the permissions you want to use—Bluetooth is required to pair.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    AppearanceSection(
        themeMode = themeMode,
        amoledDark = amoledDark,
        followSystemPalette = followSystemPalette,
        dynamicColorSupported = dynamicColorSupported,
        onThemeModeChange = onThemeModeChange,
        onAmoledDarkChange = onAmoledDarkChange,
        onFollowSystemPaletteChange = onFollowSystemPaletteChange,
    )

    PermissionRow(
        title = "Nearby devices (Bluetooth)",
        description = "Required to find, pair with, and sync your watch.",
        granted = bluetoothGranted,
        required = true,
        actionLabel = "Grant",
        onAction = ::requestBluetoothOnboardingPermissions,
    )
    PermissionRow(
        title = "Notifications",
        description = "Keeps the watch connection running in the background. You can also " +
            "choose to mirror phone notifications later in Band settings.",
        granted = notificationGranted,
        required = false,
        actionLabel = "Grant",
        onAction = { requestNotificationPermission() },
    )
    PermissionRow(
        title = "Background battery access",
        description = "Allows the foreground watch service to use wake locks while reconnecting " +
            "or applying profile triggers when the screen is off. Disable battery optimization " +
            "for OpenFit3 to prevent the system from stopping background work.",
        granted = batteryOptimizationExempt,
        required = false,
        actionLabel = "Allow",
        onAction = ::requestBatteryOptimizationExemption,
    )
    PermissionRow(
        title = "Phone calls",
        description = "Shows incoming calls on your watch and lets you silence, decline, " +
            "or decline with a message from the watch.",
        granted = callPermissionsGranted,
        required = false,
        actionLabel = "Grant",
        onAction = ::requestCallOnboardingPermissions,
    )
    PermissionRow(
        title = "Health Connect",
        description = when {
            !healthAvailable -> "Health Connect is not available on this device."
            else -> "Writes steps, distance, heart rate, sleep, and other watch data to " +
                "Android Health Connect."
        },
        granted = healthAvailable && healthMissing.isEmpty(),
        required = false,
        actionLabel = "Grant",
        actionEnabled = healthAvailable,
        onAction = {
            scope.launch {
                val missing = missingOnboardingHealthConnectPermissions()
                if (missing.isNotEmpty()) requestOnboardingHealthConnectPermissions(missing)
            }
        },
    )
    PermissionRow(
        title = "Notification access",
        description = "Optional. Allows phone notifications to appear on your watch.",
        granted = notificationAccess,
        required = false,
        actionLabel = "Open settings",
        onAction = { requestNotificationAccess() },
    )
    PermissionRow(
        title = "Do Not Disturb access",
        description = "Optional. Keeps your watch Do Not Disturb state in sync with your phone.",
        granted = dndAccess,
        required = false,
        actionLabel = "Open settings",
        onAction = { getBandPhoneModeSync().requestDndAccess() },
    )

    Text(
        text = if (bluetoothGranted) {
            "Bluetooth is ready. The other permissions can also be changed later in Settings."
        } else {
            "Bluetooth permission is required before pairing your watch."
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (bluetoothGranted) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.error
        },
    )
    Button(
        onClick = onContinue,
        enabled = bluetoothGranted,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        Text("Continue")
    }
}

@Composable
private fun AppearanceSection(
    themeMode: ThemeMode,
    amoledDark: Boolean,
    followSystemPalette: Boolean,
    dynamicColorSupported: Boolean,
    onThemeModeChange: (ThemeMode) -> Unit,
    onAmoledDarkChange: (Boolean) -> Unit,
    onFollowSystemPaletteChange: (Boolean) -> Unit,
) {
    Tile(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Theme",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeMode.entries.forEach { mode ->
                    ChoiceTile(
                        label = mode.label,
                        selected = themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        modifier = Modifier.weight(1f),
                        height = 56.dp,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Use system colors",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = if (dynamicColorSupported) {
                            "Use Material You wallpaper-based colors"
                        } else {
                            "Not supported on this device"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = followSystemPalette && dynamicColorSupported,
                    onCheckedChange = onFollowSystemPaletteChange,
                    enabled = dynamicColorSupported,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "AMOLED dark",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "Use pure black backgrounds in dark theme",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = amoledDark,
                    onCheckedChange = onAmoledDarkChange,
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    required: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    actionEnabled: Boolean = true,
) {
    Tile(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = when {
                        granted -> "Granted"
                        required -> "Required"
                        else -> "Optional"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (granted) {
                        MaterialTheme.colorScheme.primary
                    } else if (required) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!granted) {
                OutlinedButton(
                    onClick = onAction,
                    enabled = actionEnabled,
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun PairStep(
    state: Fit3ControllerState,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (String) -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit,
) {
    val setupComplete = state.connected && state.sapReady &&
        state.setupStage == SetupStage.COMPLETE
    val startScan = {
        if (!isBluetoothOnboardingAdapterEnabled()) {
            requestOnboardingBluetoothEnable { onStartScan() }
        } else {
            onStartScan()
        }
    }

    LaunchedEffect(Unit) {
        if (!setupComplete) startScan()
    }

    Text(
        text = "Pair your watch",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
    Text(
        text = "Keep your Galaxy Fit3 nearby and awake. Select it below to pair and configure " +
            "the watch over Bluetooth.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Tile(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (setupComplete) "Watch connected and ready" else "Connection progress",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            SetupProgressRow(
                label = "Connected to watch",
                complete = state.connected,
                inProgress = !state.connected && state.status.startsWith("Connect", ignoreCase = true),
            )
            SetupProgressRow(
                label = "Negotiating protocol",
                complete = state.sapReady,
                inProgress = state.connected && !state.sapReady,
            )
            SetupProgressRow(
                label = "Configuring watch",
                complete = state.setupStage == SetupStage.COMPLETE,
                inProgress = state.sapReady && state.setupStage != SetupStage.COMPLETE,
            )
            Text(
                text = state.status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (!setupComplete) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (state.scanning) "Scanning for watches…" else "Available watches",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (state.scanning) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }

        if (state.devices.isEmpty()) {
            Text(
                text = if (state.scanning) {
                    "Make sure Bluetooth is on and your watch screen is awake."
                } else {
                    "No watches found yet. Bring your watch closer and try scanning again."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.devices.forEach { device ->
                DeviceRow(device = device, onConnect = { onConnect(device.address) })
            }
        }

        OutlinedButton(
            onClick = startScan,
            enabled = !state.scanning,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.scanning) "Scanning…" else "Scan again")
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Button(
            onClick = onContinue,
            enabled = setupComplete,
            modifier = Modifier
                .weight(1f)
                .height(52.dp),
        ) {
            Text(if (setupComplete) "Continue" else "Complete setup to continue")
        }
    }
}

@Composable
private fun SetupProgressRow(
    label: String,
    complete: Boolean,
    inProgress: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            complete -> Text(
                text = "✓",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            inProgress -> CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
            )
            else -> Text(
                text = "○",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (complete) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun DeviceRow(
    device: Fit3Device,
    onConnect: () -> Unit,
) {
    Tile(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onConnect),
        backgroundColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = buildString {
                        append(device.address)
                        if (device.paired) append(" · Paired")
                        device.rssi?.let { append(" · $it dBm") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "Connect",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun WearStep(
    state: Fit3ControllerState,
    onBack: () -> Unit,
    onFinish: (rightWrist: Boolean, buttonOnRight: Boolean) -> Unit,
) {
    var wristChoice by rememberSaveable { mutableIntStateOf(0) }
    var buttonChoice by rememberSaveable { mutableIntStateOf(0) }
    val watchReady = state.connected && state.sapReady
    val canFinish = wristChoice != 0 && buttonChoice != 0 && watchReady

    Text(
        text = "Wear preferences",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
    Text(
        text = "We'll configure your watch screen and button layout for how you wear it.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Text(
        text = "Which wrist do you wear your watch on?",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
    ChoiceRow(
        firstLabel = "Left wrist",
        secondLabel = "Right wrist",
        selected = wristChoice,
        onSelect = { wristChoice = it },
    )

    Text(
        text = "Which side will the watch button be on?",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
    ChoiceRow(
        firstLabel = "Left side",
        secondLabel = "Right side",
        selected = buttonChoice,
        onSelect = { buttonChoice = it },
    )

    if (!watchReady) {
        Text(
            text = "Your watch disconnected. Go back and reconnect it so these settings can " +
                "be applied.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

    Spacer(modifier = Modifier.height(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Button(
            onClick = {
                onFinish(wristChoice == 2, buttonChoice == 2)
            },
            enabled = canFinish,
            modifier = Modifier
                .weight(1f)
                .height(52.dp),
        ) {
            Text("Finish setup")
        }
    }
}

@Composable
private fun ChoiceRow(
    firstLabel: String,
    secondLabel: String,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ChoiceTile(
            label = firstLabel,
            selected = selected == 1,
            onClick = { onSelect(1) },
            modifier = Modifier.weight(1f),
        )
        ChoiceTile(
            label = secondLabel,
            selected = selected == 2,
            onClick = { onSelect(2) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ChoiceTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 72.dp,
) {
    val background = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    }
    Tile(
        modifier = modifier
            .height(height)
            .clickable(onClick = onClick),
        backgroundColor = background,
        contentPadding = PaddingValues(12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

@Preview
@Composable
private fun OnboardingShellPreview() {
    OpenFitTheme(themeMode = ThemeMode.Dark, amoledDark = true) {
        OnboardingShell(
            state = Fit3ControllerState(
                scanning = true,
                devices = listOf(
                    Fit3Device("Galaxy Fit3", "AA:BB:CC:DD:EE:FF", paired = true, rssi = -52),
                ),
                status = "Scanning for Galaxy Fit3…",
            ),
            themeMode = ThemeMode.Auto,
            amoledDark = true,
            followSystemPalette = true,
            dynamicColorSupported = true,
            onThemeModeChange = {},
            onAmoledDarkChange = {},
            onFollowSystemPaletteChange = {},
            onStartScan = {},
            onStopScan = {},
            onConnect = {},
            onSendSettings = {},
            onComplete = { _, _ -> },
        )
    }
}
