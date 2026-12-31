package com.openfit3.onboarding

/** Whether the runtime Bluetooth scan/connect permissions are currently granted. */
expect fun hasBluetoothOnboardingPermissions(): Boolean

/** Launches the system runtime permission dialog for Bluetooth scan/connect. */
expect fun requestBluetoothOnboardingPermissions()

/** Whether Android Health Connect is available on this device. */
expect fun healthConnectOnboardingAvailable(): Boolean

/** Write permissions still missing from Android Health Connect. */
expect suspend fun missingOnboardingHealthConnectPermissions(): Set<String>

/** Launches the Health Connect permission request screen for [permissions]. */
expect fun requestOnboardingHealthConnectPermissions(permissions: Set<String>)

/** Whether Bluetooth is currently enabled on the device. */
expect fun isBluetoothOnboardingAdapterEnabled(): Boolean

/**
 * Ensures Bluetooth is enabled before scanning. If it is off, asks the system to enable it
 * and invokes [onEnabled] once the adapter is on.
 */
expect fun requestOnboardingBluetoothEnable(onEnabled: () -> Unit)

/** Whether phone/call runtime permissions needed for call forwarding are granted. */
expect fun hasCallOnboardingPermissions(): Boolean

/** Launches the runtime permission dialogs for phone/call permissions. */
expect fun requestCallOnboardingPermissions()

/** Whether OpenFit3 is exempt from Android battery optimization. */
expect fun hasBatteryOptimizationExemption(): Boolean

/** Opens the system request to exempt OpenFit3 from battery optimization. */
expect fun requestBatteryOptimizationExemption()
