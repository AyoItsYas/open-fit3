package com.openfit3

import android.Manifest
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.net.toUri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import com.openfit3.bluetooth.Fit3ConnectionService
import com.openfit3.bluetooth.initFit3Controller
import com.openfit3.bluetooth.setFit3PermissionRequester
import com.openfit3.calls.CallPermissions
import com.openfit3.health.now.HealthSyncCoordinator
import com.openfit3.health.HealthWidgetRefresh
import com.openfit3.health.now.initOpenFit
import com.openfit3.health.now.healthConnectPermissionRequestContract
import com.openfit3.health.now.missingHealthConnectPermissions
import com.openfit3.band.ShizukuBedtime
import com.openfit3.band.watchface.initWatchFacePhoneStore
import com.openfit3.notifications.initNotificationSync
import com.openfit3.band.initBandPhoneModeSync
import com.openfit3.notifications.setNotificationPermissionRequester
import com.openfit3.onboarding.initOnboardingPermissions
import com.openfit3.onboarding.isBluetoothOnboardingAdapterEnabled
import com.openfit3.onboarding.isOnboardingComplete
import com.openfit3.onboarding.setOnboardingBluetoothEnableRequester
import com.openfit3.onboarding.setOnboardingBluetoothPermissionRequester
import com.openfit3.onboarding.setOnboardingBatteryOptimizationRequester
import com.openfit3.onboarding.setOnboardingCallPermissionRequester
import com.openfit3.onboarding.setOnboardingHealthPermissionRequester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.openfit3.platform.getSettingsStorage
import com.openfit3.platform.initSettingsStorage

class MainActivity : ComponentActivity() {
    private val bluetoothPermissions = arrayOf(
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_CONNECT,
    )
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasBluetoothPermissions()) {
            Fit3ConnectionService.connectSavedWatch(this)
        }
        HealthSyncCoordinator.requestSync()
        requestHealthConnectPermissionsIfNeeded()
    }
    private val healthPermissionLauncher = registerForActivityResult(
        healthConnectPermissionRequestContract()
    ) { granted ->
        if (granted.isNotEmpty()) HealthSyncCoordinator.requestSync()
    }
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    private val onboardingBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasBluetoothPermissions()) {
            Fit3ConnectionService.connectSavedWatch(this)
        }
    }
    private val onboardingCallLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        Fit3ConnectionService.connectSavedWatch(this)
    }
    private val onboardingHealthLauncher = registerForActivityResult(
        healthConnectPermissionRequestContract()
    ) { granted ->
        if (granted.isNotEmpty()) HealthSyncCoordinator.requestSync()
    }
    private val batteryOptimizationLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { }
    private var pendingBluetoothEnable: (() -> Unit)? = null
    private val bluetoothEnableLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val callback = pendingBluetoothEnable
        pendingBluetoothEnable = null
        if (isBluetoothOnboardingAdapterEnabled()) callback?.invoke()
    }
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var healthPermissionRequested = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        initSettingsStorage(applicationContext)
        initWatchFacePhoneStore(applicationContext)
        initNotificationSync(applicationContext)
        initBandPhoneModeSync(applicationContext)
        initOnboardingPermissions(applicationContext)
        ShizukuBedtime.init(applicationContext)
        setNotificationPermissionRequester {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setOnboardingBluetoothPermissionRequester {
            onboardingBluetoothLauncher.launch(bluetoothPermissions)
        }
        setOnboardingCallPermissionRequester {
            onboardingCallLauncher.launch(CallPermissions.all.toTypedArray())
        }
        setOnboardingHealthPermissionRequester { permissions ->
            onboardingHealthLauncher.launch(permissions)
        }
        setOnboardingBatteryOptimizationRequester {
            runCatching {
                batteryOptimizationLauncher.launch(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        "package:$packageName".toUri(),
                    ),
                )
            }.onFailure {
                runCatching {
                    batteryOptimizationLauncher.launch(
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    )
                }
            }
        }
        setOnboardingBluetoothEnableRequester { onEnabled ->
            pendingBluetoothEnable = onEnabled
            runCatching {
                bluetoothEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }.onFailure {
                pendingBluetoothEnable = null
            }
        }
        initOpenFit(applicationContext)
        initFit3Controller(applicationContext)
        setFit3PermissionRequester { requestMissingPermissions(force = true) }
        val onboardingComplete = isOnboardingComplete(getSettingsStorage())
        val bluetoothRequestLaunched = if (onboardingComplete) {
            requestMissingPermissions()
        } else {
            false
        }
        HealthSyncCoordinator.requestSync()
        if (onboardingComplete && !bluetoothRequestLaunched) {
            requestHealthConnectPermissionsIfNeeded()
        }

        setContent {
            App()
        }
    }

    override fun onStart() {
        super.onStart()
        if (hasBluetoothPermissions()) {
            Fit3ConnectionService.connectSavedWatch(this)
        }
    }

    private fun hasBluetoothPermissions(): Boolean = bluetoothPermissions.all { permission ->
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    override fun onResume() {
        super.onResume()
        HealthWidgetRefresh.request(this)
        ShizukuBedtime.setPromptPresenter {
            if (!isFinishing && !isDestroyed) showShizukuPermissionDialog()
        }
    }

    override fun onPause() {
        ShizukuBedtime.setPromptPresenter(null)
        super.onPause()
    }

    override fun onDestroy() {
        ShizukuBedtime.setPromptPresenter(null)
        uiScope.cancel()
        super.onDestroy()
    }

    private fun showShizukuPermissionDialog() {
        AlertDialog.Builder(this)
            .setTitle("Use Shizuku for Bedtime mode?")
            .setMessage(
                "OpenFit3 uses Shizuku only to turn Digital Wellbeing's Bedtime mode on or off " +
                    "when you toggle Sleep mode. If you don't use Digital Wellbeing, you can " +
                    "deny and OpenFit3 will create its own Bedtime mode instead.",
            )
            .setPositiveButton("Allow") { _, _ ->
                ShizukuBedtime.confirmPermissionRequest(this)
            }
            .setNegativeButton("Deny") { _, _ ->
                ShizukuBedtime.denyPermission(this)
            }
            .setOnCancelListener {
                ShizukuBedtime.denyPermission(this)
            }
            .show()
    }

    private fun requestHealthConnectPermissionsIfNeeded() {
        if (healthPermissionRequested) return
        uiScope.launch {
            val missing = missingHealthConnectPermissions(applicationContext)
            if (missing.isNotEmpty() && !healthPermissionRequested) {
                healthPermissionRequested = true
                healthPermissionLauncher.launch(missing)
            }
        }
    }

    private fun requestMissingPermissions(force: Boolean = false): Boolean {
        val required = bluetoothPermissions +
            CallPermissions.all +
            Manifest.permission.POST_NOTIFICATIONS
        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty() || force) {
            val toRequest = if (missing.isNotEmpty()) missing.toList() else required.toList()
            permissionLauncher.launch(toRequest.toTypedArray())
            return true
        }
        return false
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}
