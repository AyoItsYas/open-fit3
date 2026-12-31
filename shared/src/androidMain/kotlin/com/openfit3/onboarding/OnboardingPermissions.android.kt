package com.openfit3.onboarding

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.health.connect.client.HealthConnectClient
import com.openfit3.calls.CallPermissions
import com.openfit3.health.now.HealthConnectPermissions
import com.openfit3.health.now.HealthConnectPlatform
import com.openfit3.health.now.HealthPlatformAvailability

private var appContext: Context? = null
private var bluetoothRequester: (() -> Unit)? = null
private var healthRequester: ((Set<String>) -> Unit)? = null
private var bluetoothEnableRequester: ((() -> Unit) -> Unit)? = null
private var callPermissionRequester: (() -> Unit)? = null
private var batteryOptimizationRequester: (() -> Unit)? = null

fun initOnboardingPermissions(context: Context) {
    appContext = context.applicationContext
}

fun setOnboardingBluetoothPermissionRequester(requester: () -> Unit) {
    bluetoothRequester = requester
}

fun setOnboardingHealthPermissionRequester(requester: (Set<String>) -> Unit) {
    healthRequester = requester
}

fun setOnboardingBluetoothEnableRequester(requester: (() -> Unit) -> Unit) {
    bluetoothEnableRequester = requester
}

fun setOnboardingCallPermissionRequester(requester: () -> Unit) {
    callPermissionRequester = requester
}

fun setOnboardingBatteryOptimizationRequester(requester: () -> Unit) {
    batteryOptimizationRequester = requester
}

actual fun hasBluetoothOnboardingPermissions(): Boolean {
    val context = appContext ?: return false
    return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
        PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
        PackageManager.PERMISSION_GRANTED
}

actual fun requestBluetoothOnboardingPermissions() {
    bluetoothRequester?.invoke()
}

actual fun healthConnectOnboardingAvailable(): Boolean {
    val context = appContext ?: return false
    return HealthConnectPlatform.availability(context) == HealthPlatformAvailability.AVAILABLE
}

actual suspend fun missingOnboardingHealthConnectPermissions(): Set<String> {
    val context = appContext ?: return emptySet()
    if (!healthConnectOnboardingAvailable()) return emptySet()
    val client = runCatching { HealthConnectClient.getOrCreate(context) }.getOrNull()
        ?: return emptySet()
    val granted = runCatching {
        client.permissionController.getGrantedPermissions()
    }.getOrDefault(emptySet())
    return HealthConnectPermissions.all - granted
}

actual fun requestOnboardingHealthConnectPermissions(permissions: Set<String>) {
    if (permissions.isNotEmpty()) healthRequester?.invoke(permissions)
}

actual fun isBluetoothOnboardingAdapterEnabled(): Boolean {
    val context = appContext ?: return false
    val manager = context.getSystemService(BluetoothManager::class.java) ?: return false
    return manager.adapter?.isEnabled == true
}

actual fun requestOnboardingBluetoothEnable(onEnabled: () -> Unit) {
    if (isBluetoothOnboardingAdapterEnabled()) {
        onEnabled()
        return
    }
    bluetoothEnableRequester?.invoke(onEnabled)
}

actual fun hasCallOnboardingPermissions(): Boolean {
    val context = appContext ?: return false
    return CallPermissions.hasAll(context)
}

actual fun requestCallOnboardingPermissions() {
    callPermissionRequester?.invoke()
}

actual fun hasBatteryOptimizationExemption(): Boolean {
    val context = appContext ?: return false
    val powerManager = context.getSystemService(PowerManager::class.java) ?: return false
    return powerManager.isIgnoringBatteryOptimizations(context.packageName)
}

actual fun requestBatteryOptimizationExemption() {
    batteryOptimizationRequester?.invoke()
}
