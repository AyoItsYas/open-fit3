package com.openfit3.health.metrics

import com.openfit3.health.HealthCalendar
import com.openfit3.database.WatchHealthData
import kotlin.math.roundToInt

/** Today's water-intake total and glass count. */
internal object WaterMetrics {
    data class Today(
        val ml: Int,
        val glasses: Int,
    )

    fun today(
        data: WatchHealthData,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
    ): Today {
        val ml = data.waterIntakes
            .filter { row ->
                HealthMetrics.matchesDevice(deviceAddress, row.deviceAddress) &&
                    row.startMs?.let {
                        HealthCalendar.localDay(it, zoneOffsetMillis) == today
                    } == true
            }
            .sumOf { row ->
                row.amountMl?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            }
            .roundToInt()
        return Today(
            ml = ml,
            glasses = (ml + HealthMetrics.GLASS_ML / 2) / HealthMetrics.GLASS_ML,
        )
    }
}
