package com.openfit3.database

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteStatement

/** SQLite implementation of the watch persistence and export reads. */
internal class WatchDataSqliteStore(
    private val helper: SQLiteOpenHelper,
) : WatchDataStore {

    @Synchronized
    override fun applyWatchBatch(batch: WatchWriteBatch) {
        if (batch.isEmpty) return
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            batch.device?.let { row ->
                db.upsertRows(
                    table = "device",
                    keyColumns = listOf("address"),
                    columns = listOf(
                        "address", "name", "paired", "rssi", "software_version",
                        "created_at_ms", "updated_at_ms",
                    ),
                    rows = listOf(
                        listOf(
                            row.address, row.name, row.paired, row.rssi, row.softwareVersion,
                            row.createdAtMs, row.updatedAtMs,
                        ),
                    ),
                    preserveColumns = setOf("created_at_ms"),
                )
            }
            batch.watchSettings?.let { row ->
                db.upsertRows(
                    table = "watch_settings",
                    keyColumns = listOf("device_address"),
                    columns = listOf(
                        "device_address", "brightness", "auto_brightness", "always_on_display",
                        "raise_to_wake", "touch_to_wake", "auto_media_control", "timeout_seconds",
                        "double_press_action", "status_indicator", "vibration_intensity",
                        "sleep_mode", "sync_sleep_mode", "theatre_mode", "right_wrist",
                        "button_on_right", "updated_at_ms",
                    ),
                    rows = listOf(
                        listOf(
                            row.deviceAddress, row.brightness, row.autoBrightness,
                            row.alwaysOnDisplay, row.raiseToWake, row.touchToWake,
                            row.autoMediaControl, row.timeoutSeconds, row.doublePressAction,
                            row.statusIndicator, row.vibrationIntensity, row.sleepMode,
                            row.syncSleepMode, row.theatreMode, row.rightWrist, row.buttonOnRight,
                            row.updatedAtMs,
                        ),
                    ),
                )
            }
            batch.batteryReading?.let { row ->
                db.upsertRows(
                    table = "battery_reading",
                    keyColumns = listOf("device_address", "recorded_at_ms"),
                    columns = listOf("device_address", "recorded_at_ms", "percent", "charging"),
                    rows = listOf(
                        listOf(row.deviceAddress, row.recordedAtMs, row.percent, row.charging),
                    ),
                )
            }
            batch.protocolState?.let { row ->
                db.upsertRows(
                    table = "protocol_state",
                    keyColumns = listOf("device_address"),
                    columns = listOf(
                        "device_address", "sap_ready", "setup_stage", "software_version",
                        "health_capability_ready", "refreshing", "status", "last_sync_ms",
                        "last_refresh_ms", "updated_at_ms", "current_watch_face_id",
                        "current_watch_face_sampler",
                    ),
                    rows = listOf(
                        listOf(
                            row.deviceAddress, row.sapReady, row.setupStage, row.softwareVersion,
                            row.healthCapabilityReady, row.refreshing, row.status, row.lastSyncMs,
                            row.lastRefreshMs, row.updatedAtMs, row.currentWatchFaceId,
                            row.currentWatchFaceSampler,
                        ),
                    ),
                    keepExistingWhenNullColumns = setOf(
                        "current_watch_face_id",
                        "current_watch_face_sampler",
                    ),
                )
            }
            if (batch.protocolFrames.isNotEmpty()) {
                val sql = "INSERT INTO ${quoteIdentifier("protocol_frame")} (" +
                    listOf(
                        "device_address", "recorded_at_ms", "direction", "service_id", "summary",
                        "hex",
                    ).joinToString(", ") { quoteIdentifier(it) } +
                    ") VALUES (?, ?, ?, ?, ?, ?)"
                val statement = db.compileStatement(sql)
                try {
                    batch.protocolFrames.forEach { row ->
                        statement.clearBindings()
                        statement.bindAny(1, row.deviceAddress)
                        statement.bindAny(2, row.recordedAtMs)
                        statement.bindAny(3, row.direction)
                        statement.bindAny(4, row.serviceId)
                        statement.bindAny(5, row.summary)
                        statement.bindAny(6, row.hex)
                        statement.executeInsert()
                    }
                } finally {
                    statement.close()
                }
            }
            batch.healthSnapshot?.let { row ->
                db.upsertRows(
                    table = "health_snapshot",
                    keyColumns = listOf("device_address"),
                    columns = listOf(
                        "device_address", "steps", "walk_steps", "run_steps", "step_goal",
                        "distance_meters", "active_calories", "active_minutes", "floors",
                        "heart_rate", "heart_rate_min", "heart_rate_max", "heart_rate_at",
                        "stress", "stress_min", "stress_max", "stress_at", "spo2", "spo2_at",
                        "sleep_minutes", "sleep_score", "sleep_end_at", "session_ready",
                        "step_source_address", "steps_partial", "step_day",
                        "health_protocol_version", "last_data_types", "last_transport_ms",
                        "last_sync_ms", "last_successful_sync_ms", "updated_at_ms",
                    ),
                    rows = listOf(
                        listOf(
                            row.deviceAddress, row.steps, row.walkSteps, row.runSteps, row.stepGoal,
                            row.distanceMeters, row.activeCalories, row.activeMinutes, row.floors,
                            row.heartRate, row.heartRateMin, row.heartRateMax, row.heartRateAt,
                            row.stress, row.stressMin, row.stressMax, row.stressAt, row.spo2,
                            row.spo2At, row.sleepMinutes, row.sleepScore, row.sleepEndAt,
                            row.sessionReady, row.stepSourceAddress, row.stepsPartial, row.stepDay,
                            row.healthProtocolVersion, row.lastDataTypes, row.lastTransportMs,
                            row.lastSyncMs, row.lastSuccessfulSyncMs, row.updatedAtMs,
                        ),
                    ),
                )
            }
            if (batch.stepRecords.isNotEmpty()) {
                db.upsertRows(
                    table = "step_record",
                    keyColumns = listOf("device_address", "recorded_at_ms"),
                    columns = listOf(
                        "device_address", "recorded_at_ms", "count", "walk", "run",
                        "distance_meters", "calories", "duration_ms", "updated_at_ms",
                    ),
                    rows = batch.stepRecords.map { row ->
                        listOf(
                            row.deviceAddress, row.recordedAtMs, row.count, row.walk, row.run,
                            row.distanceMeters, row.calories, row.durationMs, row.updatedAtMs,
                        )
                    },
                )
            }
            batch.stepHistory?.let { update ->
                db.delete(
                    "step_history",
                    "device_address = ? AND epoch_day = ?",
                    arrayOf(update.deviceAddress, update.epochDay.toString()),
                )
                if (update.steps.isNotEmpty()) {
                    val sql = "INSERT INTO ${quoteIdentifier("step_history")} (" +
                        listOf("device_address", "epoch_day", "position", "steps")
                            .joinToString(", ") { quoteIdentifier(it) } +
                        ") VALUES (?, ?, ?, ?)"
                    val statement = db.compileStatement(sql)
                    try {
                        update.steps.forEachIndexed { position, steps ->
                            statement.clearBindings()
                            statement.bindAny(1, update.deviceAddress)
                            statement.bindAny(2, update.epochDay)
                            statement.bindAny(3, position)
                            statement.bindAny(4, steps)
                            statement.executeInsert()
                        }
                    } finally {
                        statement.close()
                    }
                }
            }
            if (batch.heartRateSamples.isNotEmpty()) {
                db.upsertRows(
                    table = "heart_rate_sample",
                    keyColumns = listOf("device_address", "recorded_at_ms"),
                    columns = listOf(
                        "device_address", "recorded_at_ms", "bpm", "min_bpm", "max_bpm",
                        "updated_at_ms",
                    ),
                    rows = batch.heartRateSamples.map { row ->
                        listOf(
                            row.deviceAddress, row.recordedAtMs, row.bpm, row.minBpm, row.maxBpm,
                            row.updatedAtMs,
                        )
                    },
                )
            }
            if (batch.stressSamples.isNotEmpty()) {
                db.upsertRows(
                    table = "stress_sample",
                    keyColumns = listOf("device_address", "recorded_at_ms"),
                    columns = listOf(
                        "device_address", "recorded_at_ms", "value", "min_value", "max_value",
                        "updated_at_ms",
                    ),
                    rows = batch.stressSamples.map { row ->
                        listOf(
                            row.deviceAddress, row.recordedAtMs, row.value, row.minValue,
                            row.maxValue, row.updatedAtMs,
                        )
                    },
                )
            }
            if (batch.spo2Samples.isNotEmpty()) {
                db.upsertRows(
                    table = "spo2_sample",
                    keyColumns = listOf("device_address", "recorded_at_ms"),
                    columns = listOf("device_address", "recorded_at_ms", "percent", "updated_at_ms"),
                    rows = batch.spo2Samples.map { row ->
                        listOf(row.deviceAddress, row.recordedAtMs, row.percent, row.updatedAtMs)
                    },
                )
            }
            if (batch.sleepEpisodes.isNotEmpty()) {
                db.upsertRows(
                    table = "sleep_episode",
                    keyColumns = listOf("device_address", "id"),
                    columns = listOf(
                        "device_address", "id", "start_ms", "end_ms", "sleep_score",
                        "sleep_efficiency", "updated_at_ms",
                    ),
                    rows = batch.sleepEpisodes.map { row ->
                        listOf(
                            row.deviceAddress, row.id, row.startMs, row.endMs, row.sleepScore,
                            row.sleepEfficiency, row.updatedAtMs,
                        )
                    },
                )
            }
            if (batch.sleepStages.isNotEmpty()) {
                db.upsertRows(
                    table = "sleep_stage",
                    keyColumns = listOf("device_address", "sleep_id", "start_ms", "end_ms"),
                    columns = listOf(
                        "device_address", "sleep_id", "start_ms", "end_ms", "kind",
                        "updated_at_ms",
                    ),
                    rows = batch.sleepStages.map { row ->
                        listOf(
                            row.deviceAddress, row.sleepId, row.startMs, row.endMs, row.kind,
                            row.updatedAtMs,
                        )
                    },
                )
            }
            if (batch.sleepCombined.isNotEmpty()) {
                db.upsertRows(
                    table = "sleep_combined",
                    keyColumns = listOf("device_address", "data_uuid"),
                    columns = listOf(
                        "device_address", "data_uuid", "start_ms", "end_ms", "quality",
                        "efficiency", "has_sleep_data", "original_bed_time",
                        "original_wake_up_time", "original_efficiency", "sleep_score",
                        "sleep_duration_min", "sleep_cycle", "movement_awakening",
                        "physical_recovery", "mental_recovery", "factor_01", "factor_02",
                        "factor_03", "factor_04", "factor_05", "factor_06", "factor_07",
                        "factor_08", "factor_09", "factor_10", "data_version",
                        "total_rem_duration_min", "time_offset_ms", "updated_at_ms",
                    ),
                    rows = batch.sleepCombined.map { row ->
                        listOf(
                            row.deviceAddress, row.dataUuid, row.startMs, row.endMs, row.quality,
                            row.efficiency, row.hasSleepData, row.originalBedTime,
                            row.originalWakeUpTime, row.originalEfficiency, row.sleepScore,
                            row.sleepDurationMin, row.sleepCycle, row.movementAwakening,
                            row.physicalRecovery, row.mentalRecovery,
                            row.factors.getOrNull(0), row.factors.getOrNull(1),
                            row.factors.getOrNull(2), row.factors.getOrNull(3),
                            row.factors.getOrNull(4), row.factors.getOrNull(5),
                            row.factors.getOrNull(6), row.factors.getOrNull(7),
                            row.factors.getOrNull(8), row.factors.getOrNull(9),
                            row.dataVersion, row.totalRemDurationMin, row.timeOffsetMs,
                            row.updatedAtMs,
                        )
                    },
                )
            }
            if (batch.sleepSnoring.isNotEmpty()) {
                db.upsertRows(
                    table = "sleep_snoring",
                    keyColumns = listOf("device_address", "data_uuid", "start_ms", "end_ms"),
                    columns = listOf(
                        "device_address", "data_uuid", "start_ms", "end_ms",
                        "duration_sec", "updated_at_ms",
                    ),
                    rows = batch.sleepSnoring.map { row ->
                        listOf(
                            row.deviceAddress, row.dataUuid, row.startMs, row.endMs,
                            row.durationSec, row.updatedAtMs,
                        )
                    },
                )
            }
            if (batch.sleepGoal.isNotEmpty()) {
                db.upsertRows(
                    table = "sleep_goal",
                    keyColumns = listOf("device_address", "data_uuid"),
                    columns = listOf(
                        "device_address", "data_uuid", "set_time", "bed_time",
                        "wake_up_time", "sleep_time", "updated_at_ms",
                    ),
                    rows = batch.sleepGoal.map { row ->
                        listOf(
                            row.deviceAddress, row.dataUuid, row.setTime, row.bedTime,
                            row.wakeUpTime, row.sleepTime, row.updatedAtMs,
                        )
                    },
                )
            }
            if (batch.waterIntakes.isNotEmpty()) {
                db.upsertRows(
                    table = "water_intake",
                    keyColumns = listOf("device_address", "id"),
                    columns = listOf(
                        "device_address", "id", "start_ms", "update_at_ms",
                        "time_offset_seconds", "amount_ml", "unit_amount_ml", "updated_at_ms",
                    ),
                    rows = batch.waterIntakes.map { row ->
                        listOf(
                            row.deviceAddress, row.id, row.startMs, row.updateAtMs,
                            row.timeOffsetSeconds, row.amountMl, row.unitAmountMl, row.updatedAtMs,
                        )
                    },
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun readWatchOverview(): WatchOverviewRow {
        val db = helper.readableDatabase
        var address: String? = null
        var protocolVersion: String? = null
        var protocolLastSync: Long? = null
        var currentWatchFaceId: Int? = null
        var currentWatchFaceSampler: Int? = null
        db.rawQuery(
            "SELECT device_address, software_version, last_sync_ms, updated_at_ms, " +
                "current_watch_face_id, current_watch_face_sampler " +
                "FROM protocol_state ORDER BY updated_at_ms DESC LIMIT 1",
            null,
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                address = cursor.stringOrNull(0)
                protocolVersion = cursor.stringOrNull(1)
                protocolLastSync = cursor.longOrNull(2)
                currentWatchFaceId = cursor.intOrNull(4)
                currentWatchFaceSampler = cursor.intOrNull(5)
            }
        }

        var deviceAddress: String? = null
        var rssi: Int? = null
        var deviceVersion: String? = null
        db.rawQuery(
            "SELECT address, rssi, software_version, updated_at_ms " +
                "FROM device ORDER BY updated_at_ms DESC LIMIT 1",
            null,
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                deviceAddress = cursor.stringOrNull(0)
                rssi = cursor.intOrNull(1)
                deviceVersion = cursor.stringOrNull(2)
            }
        }
        val resolvedAddress = address ?: deviceAddress

        var batteryPercent: Int? = null
        var batteryCharging: Boolean? = null
        val batteryQuery = if (resolvedAddress != null) {
            "SELECT percent, charging FROM battery_reading WHERE device_address = ? " +
                "ORDER BY recorded_at_ms DESC LIMIT 1"
        } else {
            "SELECT percent, charging FROM battery_reading ORDER BY recorded_at_ms DESC LIMIT 1"
        }
        db.rawQuery(batteryQuery, resolvedAddress?.let { arrayOf(it) }).use { cursor ->
            if (cursor.moveToFirst()) {
                batteryPercent = cursor.intOrNull(0)
                batteryCharging = cursor.boolOrNull(1)
            }
        }

        var healthLastSync: Long? = null
        val healthQuery = if (resolvedAddress != null) {
            "SELECT last_successful_sync_ms, last_sync_ms FROM health_snapshot " +
                "WHERE device_address = ? ORDER BY updated_at_ms DESC LIMIT 1"
        } else {
            "SELECT last_successful_sync_ms, last_sync_ms FROM health_snapshot " +
                "ORDER BY updated_at_ms DESC LIMIT 1"
        }
        db.rawQuery(healthQuery, resolvedAddress?.let { arrayOf(it) }).use { cursor ->
            if (cursor.moveToFirst()) {
                healthLastSync = cursor.longOrNull(0) ?: cursor.longOrNull(1)
            }
        }

        var watchSettings: WatchSettingsRow? = null
        val settingsQuery = if (resolvedAddress != null) {
            "SELECT device_address, brightness, auto_brightness, always_on_display, " +
                "raise_to_wake, touch_to_wake, auto_media_control, timeout_seconds, " +
                "double_press_action, status_indicator, vibration_intensity, sleep_mode, " +
                "sync_sleep_mode, theatre_mode, right_wrist, button_on_right, updated_at_ms " +
                "FROM watch_settings WHERE device_address = ? LIMIT 1"
        } else {
            "SELECT device_address, brightness, auto_brightness, always_on_display, " +
                "raise_to_wake, touch_to_wake, auto_media_control, timeout_seconds, " +
                "double_press_action, status_indicator, vibration_intensity, sleep_mode, " +
                "sync_sleep_mode, theatre_mode, right_wrist, button_on_right, updated_at_ms " +
                "FROM watch_settings ORDER BY updated_at_ms DESC LIMIT 1"
        }
        db.rawQuery(settingsQuery, resolvedAddress?.let { arrayOf(it) }).use { cursor ->
            if (cursor.moveToFirst()) {
                watchSettings = WatchSettingsRow(
                    deviceAddress = cursor.getString(0),
                    brightness = cursor.intOrNull(1),
                    autoBrightness = cursor.boolOrNull(2),
                    alwaysOnDisplay = cursor.boolOrNull(3),
                    raiseToWake = cursor.boolOrNull(4),
                    touchToWake = cursor.boolOrNull(5),
                    autoMediaControl = cursor.boolOrNull(6),
                    timeoutSeconds = cursor.intOrNull(7),
                    doublePressAction = cursor.intOrNull(8),
                    statusIndicator = cursor.intOrNull(9),
                    vibrationIntensity = cursor.intOrNull(10),
                    sleepMode = cursor.boolOrNull(11),
                    syncSleepMode = cursor.boolOrNull(12),
                    theatreMode = cursor.boolOrNull(13),
                    rightWrist = cursor.boolOrNull(14),
                    buttonOnRight = cursor.boolOrNull(15),
                    updatedAtMs = cursor.longOrNull(16),
                )
            }
        }

        return WatchOverviewRow(
            deviceAddress = resolvedAddress,
            rssi = rssi,
            softwareVersion = protocolVersion ?: deviceVersion,
            batteryPercent = batteryPercent,
            batteryCharging = batteryCharging,
            lastSyncMs = protocolLastSync ?: healthLastSync,
            currentWatchFaceId = currentWatchFaceId,
            currentWatchFaceSampler = currentWatchFaceSampler,
            watchSettings = watchSettings,
        )
    }

    @Synchronized
    override fun readWatchHealthData(): WatchHealthData {
        val db = helper.readableDatabase
        val stepRecords = db.rawQuery(
            "SELECT device_address, recorded_at_ms, count, walk, run, distance_meters, " +
                "calories, duration_ms, updated_at_ms FROM step_record",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        StepRecordRow(
                            deviceAddress = cursor.getString(0),
                            recordedAtMs = cursor.getLong(1),
                            count = cursor.intOrNull(2),
                            walk = cursor.intOrNull(3),
                            run = cursor.intOrNull(4),
                            distanceMeters = cursor.doubleOrNull(5),
                            calories = cursor.doubleOrNull(6),
                            durationMs = cursor.intOrNull(7),
                            updatedAtMs = cursor.longOrNull(8),
                        ),
                    )
                }
            }
        }
        val heartRateSamples = db.rawQuery(
            "SELECT device_address, recorded_at_ms, bpm, min_bpm, max_bpm, updated_at_ms " +
                "FROM heart_rate_sample",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        HeartRateSampleRow(
                            deviceAddress = cursor.getString(0),
                            recordedAtMs = cursor.getLong(1),
                            bpm = cursor.intOrNull(2),
                            minBpm = cursor.intOrNull(3),
                            maxBpm = cursor.intOrNull(4),
                            updatedAtMs = cursor.longOrNull(5),
                        ),
                    )
                }
            }
        }
        val stressSamples = db.rawQuery(
            "SELECT device_address, recorded_at_ms, value, min_value, max_value, updated_at_ms " +
                "FROM stress_sample",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        StressSampleRow(
                            deviceAddress = cursor.getString(0),
                            recordedAtMs = cursor.getLong(1),
                            value = cursor.intOrNull(2),
                            minValue = cursor.intOrNull(3),
                            maxValue = cursor.intOrNull(4),
                            updatedAtMs = cursor.longOrNull(5),
                        ),
                    )
                }
            }
        }
        val spo2Samples = db.rawQuery(
            "SELECT device_address, recorded_at_ms, percent, updated_at_ms FROM spo2_sample",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        Spo2SampleRow(
                            deviceAddress = cursor.getString(0),
                            recordedAtMs = cursor.getLong(1),
                            percent = cursor.intOrNull(2),
                            updatedAtMs = cursor.longOrNull(3),
                        ),
                    )
                }
            }
        }
        val sleepEpisodes = db.rawQuery(
            "SELECT device_address, id, start_ms, end_ms, sleep_score, sleep_efficiency, " +
                "updated_at_ms FROM sleep_episode",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        SleepEpisodeRow(
                            deviceAddress = cursor.getString(0),
                            id = cursor.getString(1),
                            startMs = cursor.longOrNull(2),
                            endMs = cursor.longOrNull(3),
                            sleepScore = cursor.intOrNull(4),
                            sleepEfficiency = cursor.doubleOrNull(5),
                            updatedAtMs = cursor.longOrNull(6),
                        ),
                    )
                }
            }
        }
        val sleepStages = db.rawQuery(
            "SELECT device_address, sleep_id, start_ms, end_ms, kind, updated_at_ms " +
                "FROM sleep_stage",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        SleepStageRow(
                            deviceAddress = cursor.getString(0),
                            sleepId = cursor.getString(1),
                            startMs = cursor.getLong(2),
                            endMs = cursor.getLong(3),
                            kind = cursor.intOrNull(4),
                            updatedAtMs = cursor.longOrNull(5),
                        ),
                    )
                }
            }
        }
        val sleepCombined = db.rawQuery(
            "SELECT device_address, data_uuid, start_ms, end_ms, quality, efficiency, " +
                "has_sleep_data, original_bed_time, original_wake_up_time, " +
                "original_efficiency, sleep_score, sleep_duration_min, sleep_cycle, " +
                "movement_awakening, physical_recovery, mental_recovery, factor_01, " +
                "factor_02, factor_03, factor_04, factor_05, factor_06, factor_07, " +
                "factor_08, factor_09, factor_10, data_version, total_rem_duration_min, " +
                "time_offset_ms, updated_at_ms FROM sleep_combined",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        SleepCombinedRow(
                            deviceAddress = cursor.getString(0),
                            dataUuid = cursor.getString(1),
                            startMs = cursor.longOrNull(2),
                            endMs = cursor.longOrNull(3),
                            quality = cursor.intOrNull(4),
                            efficiency = cursor.doubleOrNull(5),
                            hasSleepData = cursor.intOrNull(6),
                            originalBedTime = cursor.longOrNull(7),
                            originalWakeUpTime = cursor.longOrNull(8),
                            originalEfficiency = cursor.doubleOrNull(9),
                            sleepScore = cursor.intOrNull(10),
                            sleepDurationMin = cursor.intOrNull(11),
                            sleepCycle = cursor.intOrNull(12),
                            movementAwakening = cursor.doubleOrNull(13),
                            physicalRecovery = cursor.doubleOrNull(14),
                            mentalRecovery = cursor.doubleOrNull(15),
                            factors = listOf(
                                cursor.intOrNull(16), cursor.intOrNull(17),
                                cursor.intOrNull(18), cursor.intOrNull(19),
                                cursor.intOrNull(20), cursor.intOrNull(21),
                                cursor.intOrNull(22), cursor.intOrNull(23),
                                cursor.intOrNull(24), cursor.intOrNull(25),
                            ),
                            dataVersion = cursor.intOrNull(26),
                            totalRemDurationMin = cursor.intOrNull(27),
                            timeOffsetMs = cursor.longOrNull(28),
                            updatedAtMs = cursor.longOrNull(29),
                        ),
                    )
                }
            }
        }
        val sleepSnoring = db.rawQuery(
            "SELECT device_address, data_uuid, start_ms, end_ms, duration_sec, " +
                "updated_at_ms FROM sleep_snoring",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        SleepSnoringRow(
                            deviceAddress = cursor.getString(0),
                            dataUuid = cursor.getString(1),
                            startMs = cursor.getLong(2),
                            endMs = cursor.getLong(3),
                            durationSec = cursor.longOrNull(4),
                            updatedAtMs = cursor.longOrNull(5),
                        ),
                    )
                }
            }
        }
        val sleepGoal = db.rawQuery(
            "SELECT device_address, data_uuid, set_time, bed_time, wake_up_time, " +
                "sleep_time, updated_at_ms FROM sleep_goal",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        SleepGoalRow(
                            deviceAddress = cursor.getString(0),
                            dataUuid = cursor.getString(1),
                            setTime = cursor.longOrNull(2),
                            bedTime = cursor.longOrNull(3),
                            wakeUpTime = cursor.longOrNull(4),
                            sleepTime = cursor.longOrNull(5),
                            updatedAtMs = cursor.longOrNull(6),
                        ),
                    )
                }
            }
        }
        val waterIntakes = db.rawQuery(
            "SELECT device_address, id, start_ms, update_at_ms, time_offset_seconds, " +
                "amount_ml, unit_amount_ml, updated_at_ms FROM water_intake",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        WaterIntakeRow(
                            deviceAddress = cursor.getString(0),
                            id = cursor.getString(1),
                            startMs = cursor.longOrNull(2),
                            updateAtMs = cursor.longOrNull(3),
                            timeOffsetSeconds = cursor.intOrNull(4),
                            amountMl = cursor.doubleOrNull(5),
                            unitAmountMl = cursor.doubleOrNull(6),
                            updatedAtMs = cursor.longOrNull(7),
                        ),
                    )
                }
            }
        }
        val snapshots = db.rawQuery(
            "SELECT device_address, steps, walk_steps, run_steps, step_goal, distance_meters, " +
                "active_calories, active_minutes, floors, heart_rate, heart_rate_min, " +
                "heart_rate_max, heart_rate_at, stress, stress_min, stress_max, stress_at, " +
                "spo2, spo2_at, sleep_minutes, sleep_score, sleep_end_at, session_ready, " +
                "step_source_address, steps_partial, step_day, health_protocol_version, " +
                "last_data_types, last_transport_ms, last_sync_ms, last_successful_sync_ms, " +
                "updated_at_ms FROM health_snapshot",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        HealthSnapshotRow(
                            deviceAddress = cursor.getString(0),
                            steps = cursor.intOrNull(1),
                            walkSteps = cursor.intOrNull(2),
                            runSteps = cursor.intOrNull(3),
                            stepGoal = cursor.intOrNull(4),
                            distanceMeters = cursor.doubleOrNull(5),
                            activeCalories = cursor.doubleOrNull(6),
                            activeMinutes = cursor.intOrNull(7),
                            floors = cursor.doubleOrNull(8),
                            heartRate = cursor.intOrNull(9),
                            heartRateMin = cursor.intOrNull(10),
                            heartRateMax = cursor.intOrNull(11),
                            heartRateAt = cursor.longOrNull(12),
                            stress = cursor.intOrNull(13),
                            stressMin = cursor.intOrNull(14),
                            stressMax = cursor.intOrNull(15),
                            stressAt = cursor.longOrNull(16),
                            spo2 = cursor.intOrNull(17),
                            spo2At = cursor.longOrNull(18),
                            sleepMinutes = cursor.intOrNull(19),
                            sleepScore = cursor.intOrNull(20),
                            sleepEndAt = cursor.longOrNull(21),
                            sessionReady = cursor.boolOrNull(22),
                            stepSourceAddress = cursor.stringOrNull(23),
                            stepsPartial = cursor.boolOrNull(24),
                            stepDay = cursor.longOrNull(25),
                            healthProtocolVersion = cursor.intOrNull(26),
                            lastDataTypes = cursor.stringOrNull(27),
                            lastTransportMs = cursor.longOrNull(28),
                            lastSyncMs = cursor.longOrNull(29),
                            lastSuccessfulSyncMs = cursor.longOrNull(30),
                            updatedAtMs = cursor.longOrNull(31),
                        ),
                    )
                }
            }
        }
        return WatchHealthData(
            stepRecords = stepRecords,
            heartRateSamples = heartRateSamples,
            stressSamples = stressSamples,
            spo2Samples = spo2Samples,
            sleepEpisodes = sleepEpisodes,
            sleepStages = sleepStages,
            sleepCombined = sleepCombined,
            sleepSnoring = sleepSnoring,
            sleepGoal = sleepGoal,
            waterIntakes = waterIntakes,
            healthSnapshots = snapshots,
        )
    }
}

private fun SQLiteDatabase.upsertRows(
    table: String,
    keyColumns: List<String>,
    columns: List<String>,
    rows: List<List<Any?>>,
    preserveColumns: Set<String> = emptySet(),
    keepExistingWhenNullColumns: Set<String> = emptySet(),
) {
    if (rows.isEmpty()) return
    val quotedTable = quoteIdentifier(table)
    val columnList = columns.joinToString(", ") { quoteIdentifier(it) }
    val placeholders = columns.joinToString(", ") { "?" }
    val key = keyColumns.joinToString(", ") { quoteIdentifier(it) }
    val updates = columns
        .filter { it !in keyColumns }
        .joinToString(", ") { column ->
            val quoted = quoteIdentifier(column)
            if (column in preserveColumns) {
                "$quoted = COALESCE($quotedTable.$quoted, excluded.$quoted)"
            } else if (column in keepExistingWhenNullColumns) {
                "$quoted = COALESCE(excluded.$quoted, $quotedTable.$quoted)"
            } else {
                "$quoted = excluded.$quoted"
            }
        }
    val sql = if (updates.isEmpty()) {
        "INSERT INTO $quotedTable ($columnList) VALUES ($placeholders) " +
            "ON CONFLICT($key) DO NOTHING"
    } else {
        "INSERT INTO $quotedTable ($columnList) VALUES ($placeholders) " +
            "ON CONFLICT($key) DO UPDATE SET $updates"
    }
    val statement = compileStatement(sql)
    try {
        for (row in rows) {
            statement.clearBindings()
            row.forEachIndexed { index, value -> statement.bindAny(index + 1, value) }
            statement.executeInsert()
        }
    } finally {
        statement.close()
    }
}

private fun SQLiteStatement.bindAny(index: Int, value: Any?) {
    when (value) {
        null -> bindNull(index)
        is Boolean -> bindLong(index, if (value) 1L else 0L)
        is Int -> bindLong(index, value.toLong())
        is Long -> bindLong(index, value)
        is Float -> bindDouble(index, value.toDouble())
        is Double -> bindDouble(index, value)
        is String -> bindString(index, value)
        else -> error("Unsupported SQLite value ${value::class.simpleName}")
    }
}

private fun Cursor.stringOrNull(index: Int): String? = if (isNull(index)) null else getString(index)
private fun Cursor.intOrNull(index: Int): Int? = if (isNull(index)) null else getInt(index)
private fun Cursor.longOrNull(index: Int): Long? = if (isNull(index)) null else getLong(index)
private fun Cursor.doubleOrNull(index: Int): Double? = if (isNull(index)) null else getDouble(index)
private fun Cursor.boolOrNull(index: Int): Boolean? = if (isNull(index)) null else getInt(index) != 0
