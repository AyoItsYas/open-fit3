package com.openfit3.health.metrics

import com.openfit3.health.HealthCalendar
import com.openfit3.database.HealthSnapshotRow
import com.openfit3.database.Spo2SampleRow
import com.openfit3.health.metrics.HealthMetrics.VALID_SPO2_RANGE

/** Today's latest blood-oxygen percentage, falling back to the snapshot value. */
internal object BloodOxygenMetrics {
    fun today(
        samples: List<Spo2SampleRow>,
        snapshot: HealthSnapshotRow?,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
    ): Int? {
        val latestSample = samples
            .filter { row ->
                HealthMetrics.matchesDevice(deviceAddress, row.deviceAddress) &&
                    HealthCalendar.localDay(row.recordedAtMs, zoneOffsetMillis) == today &&
                    row.percent?.let { it in VALID_SPO2_RANGE } == true
            }
            .maxByOrNull { it.recordedAtMs }
        if (latestSample != null) return latestSample.percent
        val snapshotSpo2 = snapshot?.spo2?.takeIf { it in VALID_SPO2_RANGE } ?: return null
        val measuredAt = snapshot.spo2At
        if (measuredAt != null && HealthCalendar.localDay(measuredAt, zoneOffsetMillis) != today) {
            return null
        }
        return snapshotSpo2
    }
}
