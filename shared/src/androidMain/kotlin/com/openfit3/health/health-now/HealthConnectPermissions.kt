package com.openfit3.health.now

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord

/** Write permissions required by the watch-to-Android-Health exporter. */
object HealthConnectPermissions {
    val permissions: Map<HealthDataType, String> = mapOf(
        HealthDataType.STEPS to HealthPermission.getWritePermission(StepsRecord::class),
        HealthDataType.HEART_RATE to HealthPermission.getWritePermission(HeartRateRecord::class),
        HealthDataType.OXYGEN_SATURATION to
            HealthPermission.getWritePermission(OxygenSaturationRecord::class),
        HealthDataType.SLEEP to HealthPermission.getWritePermission(SleepSessionRecord::class),
        HealthDataType.ACTIVE_CALORIES to
            HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
        HealthDataType.DISTANCE to HealthPermission.getWritePermission(DistanceRecord::class),
        HealthDataType.FLOORS_CLIMBED to
            HealthPermission.getWritePermission(FloorsClimbedRecord::class),
        HealthDataType.HYDRATION to HealthPermission.getWritePermission(HydrationRecord::class),
    )

    val all: Set<String> get() = permissions.values.toSet()
}
