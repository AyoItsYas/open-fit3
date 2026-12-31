package com.openfit3.health.now

import android.content.Context
import androidx.health.connect.client.HealthConnectClient

/** Android Health Connect adapter. All Health Connect specific imports live here. */
class HealthConnectPlatform(context: Context) : HealthPlatform {
    private val appContext = context.applicationContext ?: context
    private val client by lazy { HealthConnectClient.getOrCreate(appContext) }

    override fun availability(): HealthPlatformAvailability = availability(appContext)

    override fun writePermissions(): Map<HealthDataType, String> = HealthConnectPermissions.permissions

    override suspend fun grantedPermissions(): Set<String> {
        if (availability() != HealthPlatformAvailability.AVAILABLE) return emptySet()
        return client.permissionController.getGrantedPermissions()
    }

    override suspend fun insert(records: List<HealthRecordWrite>) {
        if (records.isEmpty()) return
        val device = HealthConnectRecordReshaper.device()
        client.insertRecords(records.map { HealthConnectRecordReshaper.reshape(it, device) })
    }

    companion object {
        fun availability(context: Context): HealthPlatformAvailability =
            when (runCatching {
                HealthConnectClient.getSdkStatus(context.applicationContext ?: context)
            }.getOrDefault(0)) {
                HealthConnectClient.SDK_AVAILABLE -> HealthPlatformAvailability.AVAILABLE
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                    HealthPlatformAvailability.UPDATE_REQUIRED
                else -> HealthPlatformAvailability.UNAVAILABLE
            }
    }
}
