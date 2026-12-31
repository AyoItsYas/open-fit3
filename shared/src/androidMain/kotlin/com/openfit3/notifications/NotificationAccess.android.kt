package com.openfit3.notifications

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private var appContext: Context? = null
private var permissionRequester: (() -> Unit)? = null

/** Must be called from the Android entry point before notification sync is used. */
fun initNotificationSync(context: Context) {
    appContext = context.applicationContext
    val settings = runCatching {
        NotificationSyncSettingsStore.current(com.openfit3.platform.getSettingsStorage())
    }.getOrNull()
    if (settings != null) {
        setNotificationSyncActive(settings.enabled)
    }
}

/** Registers the activity callback used to prompt for POST_NOTIFICATIONS. */
fun setNotificationPermissionRequester(requester: () -> Unit) {
    permissionRequester = requester
}

actual fun hasNotificationPermission(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    val context = appContext ?: return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED
}

actual fun requestNotificationPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    permissionRequester?.invoke()
}

actual fun isPhoneInUse(): Boolean {
    val context = appContext ?: return false
    val powerManager = context.getSystemService(PowerManager::class.java) ?: return false
    return powerManager.isInteractive
}

actual fun setNotificationSyncActive(active: Boolean) {
    val context = appContext ?: return
    val component = ComponentName(context, OpenFitNotificationListenerService::class.java)
    val packageManager = context.packageManager
    val desiredState = if (active) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    } else {
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }
    val currentState = runCatching {
        packageManager.getComponentEnabledSetting(component)
    }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
    if (currentState != desiredState) {
        packageManager.setComponentEnabledSetting(
            component,
            desiredState,
            PackageManager.DONT_KILL_APP,
        )
        Log.i("OpenFitNotify", "notification listener component active=$active")
    }
    if (active && hasNotificationAccess()) {
        runCatching { NotificationListenerService.requestRebind(component) }
    }
}

actual fun hasNotificationAccess(): Boolean {
    val context = appContext ?: return true
    return context.packageName in
        NotificationManagerCompat.getEnabledListenerPackages(context)
}

actual fun requestNotificationAccess() {
    val context = appContext ?: return
    // The detailed listener settings screen finishes immediately if the listener component
    // is disabled, which happens while notification mirroring is toggled off. Enable it for
    // the settings screen; the master sync toggle still gates forwarding in the service.
    setNotificationSyncActive(true)
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
            putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(
                    context,
                    OpenFitNotificationListenerService::class.java,
                ).flattenToString(),
            )
        }
    } else {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching {
        context.startActivity(intent)
    }.recoverCatching {
        context.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

actual suspend fun loadNotificationApps(): List<NotificationAppOption> =
    withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext emptyList()
        val packageManager = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            packageManager.queryIntentActivities(launcherIntent, 0)
        }.getOrDefault(emptyList())

        resolved
            .asSequence()
            .filter { it.activityInfo.packageName != context.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { resolveInfo ->
                val packageName = resolveInfo.activityInfo.packageName
                val label = runCatching {
                    resolveInfo.loadLabel(packageManager).toString()
                }.getOrNull().orEmpty().ifBlank { packageName }
                val icon = runCatching {
                    resolveInfo.loadIcon(packageManager)
                        .toBitmap(96, 96, Bitmap.Config.ARGB_8888)
                        .asImageBitmap()
                }.getOrNull()
                NotificationAppOption(
                    packageName = packageName,
                    label = label,
                    icon = icon,
                    channels = loadNotificationChannels(context, packageName),
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

private fun loadNotificationChannels(
    context: Context,
    packageName: String,
): List<NotificationChannelOption> {
    if (packageName == context.packageName) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channels = manager?.notificationChannels.orEmpty()
            .filter { it.importance != NotificationManager.IMPORTANCE_NONE }
            .map { NotificationChannelOption(it.id, it.name.toString().ifBlank { it.id }) }
        if (channels.isNotEmpty()) return channels
    }
    // Android does not expose other apps' notification channels through the public API.
    // Fall back to a single general channel until a notification listener reports channel ids.
    return listOf(NotificationChannelOption(DEFAULT_CHANNEL_ID, "General"))
}

private const val DEFAULT_CHANNEL_ID = "default"
