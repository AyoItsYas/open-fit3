package com.openfit3.health.now

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Volume
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** Reshapes portable health records into Android Health Connect records. */
internal object HealthConnectRecordReshaper {
    fun device(): Device = Device(
        type = Device.TYPE_FITNESS_BAND,
        manufacturer = "Samsung",
        model = "Galaxy Fit3",
    )

    fun reshape(write: HealthRecordWrite, device: Device): Record {
        val metadata = Metadata.autoRecorded(device, write.clientRecordId, write.version)
        return when (val data = write.record) {
            is HealthRecord.Steps -> StepsRecord(
                startTime = instant(data.start),
                startZoneOffset = offset(data.start),
                endTime = instant(data.end),
                endZoneOffset = offset(data.end),
                count = data.count,
                metadata = metadata,
            )

            is HealthRecord.HeartRate -> HeartRateRecord(
                startTime = instant(data.time),
                startZoneOffset = offset(data.time),
                endTime = instant(data.time),
                endZoneOffset = offset(data.time),
                samples = listOf(
                    HeartRateRecord.Sample(
                        time = instant(data.time),
                        beatsPerMinute = data.beatsPerMinute.toLong(),
                    ),
                ),
                metadata = metadata,
            )

            is HealthRecord.OxygenSaturation -> OxygenSaturationRecord(
                time = instant(data.time),
                zoneOffset = offset(data.time),
                percentage = Percentage(data.percent),
                metadata = metadata,
            )

            is HealthRecord.Sleep -> SleepSessionRecord(
                startTime = instant(data.start),
                startZoneOffset = offset(data.start),
                endTime = instant(data.end),
                endZoneOffset = offset(data.end),
                metadata = metadata,
                stages = data.stages.map { stage ->
                    SleepSessionRecord.Stage(
                        startTime = instant(stage.start),
                        endTime = instant(stage.end),
                        stage = when (stage.kind) {
                            SleepStageKind.AWAKE -> SleepSessionRecord.STAGE_TYPE_AWAKE
                            SleepStageKind.LIGHT -> SleepSessionRecord.STAGE_TYPE_LIGHT
                            SleepStageKind.DEEP -> SleepSessionRecord.STAGE_TYPE_DEEP
                            SleepStageKind.REM -> SleepSessionRecord.STAGE_TYPE_REM
                            SleepStageKind.UNKNOWN -> SleepSessionRecord.STAGE_TYPE_UNKNOWN
                        },
                    )
                },
            )

            is HealthRecord.ActiveCalories -> ActiveCaloriesBurnedRecord(
                startTime = instant(data.start),
                startZoneOffset = offset(data.start),
                endTime = instant(data.end),
                endZoneOffset = offset(data.end),
                energy = Energy.kilocalories(data.kilocalories),
                metadata = metadata,
            )

            is HealthRecord.Distance -> DistanceRecord(
                startTime = instant(data.start),
                startZoneOffset = offset(data.start),
                endTime = instant(data.end),
                endZoneOffset = offset(data.end),
                distance = Length.meters(data.meters),
                metadata = metadata,
            )

            is HealthRecord.FloorsClimbed -> FloorsClimbedRecord(
                startTime = instant(data.start),
                startZoneOffset = offset(data.start),
                endTime = instant(data.end),
                endZoneOffset = offset(data.end),
                floors = data.floors,
                metadata = metadata,
            )

            is HealthRecord.Hydration -> HydrationRecord(
                startTime = instant(data.start),
                startZoneOffset = offset(data.start, data.zoneOffsetSeconds),
                endTime = instant(data.end),
                endZoneOffset = offset(data.end, data.zoneOffsetSeconds),
                volume = Volume.milliliters(data.milliliters),
                metadata = metadata,
            )
        }
    }

    private fun instant(millis: Long): Instant = Instant.ofEpochMilli(millis)

    private fun offset(millis: Long, explicitSeconds: Int? = null): ZoneOffset =
        if (explicitSeconds != null && explicitSeconds in -18 * 3600..18 * 3600) {
            ZoneOffset.ofTotalSeconds(explicitSeconds)
        } else {
            ZoneId.systemDefault().rules.getOffset(Instant.ofEpochMilli(millis))
        }
}
