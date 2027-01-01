package com.openfit3.protocol.codec

import com.openfit3.protocol.codec.HealthConstants.CMD_CHECK_STATUS
import com.openfit3.protocol.codec.HealthConstants.CMD_CYCLE_PREDICTION_WMSG
import com.openfit3.protocol.codec.HealthConstants.CMD_GM_CAPABILITY_NOTI
import com.openfit3.protocol.codec.HealthConstants.CMD_GM_REQUEST_CAPABILITY
import com.openfit3.protocol.codec.HealthConstants.CMD_MOBILE_REQUEST_CAPABILITY
import com.openfit3.protocol.codec.HealthConstants.CMD_NETWORK_IMAGE_DOWNLOAD
import com.openfit3.protocol.codec.HealthConstants.CMD_PEDOMETER_BACK_SYNC
import com.openfit3.protocol.codec.HealthConstants.CMD_PLUGIN_HEALTH_CAPABILITY_REQUEST
import com.openfit3.protocol.codec.HealthConstants.CMD_REQUEST_DATA
import com.openfit3.protocol.codec.HealthConstants.CMD_SOUND_RELAY_WMSG
import com.openfit3.protocol.codec.HealthConstants.CMD_SYNC_DATA
import com.openfit3.protocol.codec.HealthConstants.CMD_WEARABLE_MSG
import com.openfit3.protocol.codec.HealthConstants.CMD_WEARABLE_REQUEST_CAPABILITY
import com.openfit3.protocol.codec.HealthConstants.DATA_ACTIVITY_DAY_SUMMARY
import com.openfit3.protocol.codec.HealthConstants.DATA_CALORIES_BURNED
import com.openfit3.protocol.codec.HealthConstants.DATA_DEVICE_INFO
import com.openfit3.protocol.codec.HealthConstants.DATA_FLOORS_CLIMBED
import com.openfit3.protocol.codec.HealthConstants.DATA_FOOD_GOAL
import com.openfit3.protocol.codec.HealthConstants.DATA_HEALTH_PREFERENCES
import com.openfit3.protocol.codec.HealthConstants.DATA_HEART_RATE
import com.openfit3.protocol.codec.HealthConstants.DATA_OXYGEN_SATURATION
import com.openfit3.protocol.codec.HealthConstants.DATA_PEDOMETER_DAY_SUMMARY
import com.openfit3.protocol.codec.HealthConstants.DATA_PEDO_STEP_COUNT
import com.openfit3.protocol.codec.HealthConstants.DATA_SLEEP
import com.openfit3.protocol.codec.HealthConstants.DATA_SLEEP_COMBINED
import com.openfit3.protocol.codec.HealthConstants.DATA_SLEEP_DATA
import com.openfit3.protocol.codec.HealthConstants.DATA_SLEEP_GOAL
import com.openfit3.protocol.codec.HealthConstants.DATA_SLEEP_RAW_DATA
import com.openfit3.protocol.codec.HealthConstants.DATA_SLEEP_SNORING
import com.openfit3.protocol.codec.HealthConstants.DATA_SLEEP_STAGE
import com.openfit3.protocol.codec.HealthConstants.DATA_STRESS
import com.openfit3.protocol.codec.HealthConstants.DATA_STRESS_HISTOGRAM
import com.openfit3.protocol.codec.HealthConstants.DATA_WATER_INTAKE
import com.openfit3.protocol.core.ByteWriter
import com.openfit3.protocol.core.SaMessageCodec
import com.openfit3.protocol.core.localEpochDay
import com.openfit3.protocol.core.readLe16
import com.openfit3.protocol.core.readLe32

/**
 * Fit3 Health transport (SAP service 10).
 *
 * Tracker feature ids (sleep=12, HR=26, floor=27, pedometer=28, stress=29) are NOT SAP
 * message ids. The wire protocol uses the Moden command ids below. Unknown record layouts
 * are deliberately ignored; a metric is published only when both the enclosing data type
 * and a plausible known field exist.
 */
object HealthCodec {
    private const val GM_STATUS = 0xd0
    private const val GM_RESULT = 0xd1
    private const val GM_HOST_SHEALTH_VERSION = 0xd2
    private const val GM_HOST_SHEALTH_TARGET_VERSION = 0xd3
    private const val GM_SEQUENCE_NUMBER = 0xe0
    private const val GM_HEALTH_PROTOCOL_VERSION = 0xe1
    private const val GM_SHEALTH_INSTALLED = 2
    private const val GM_RESULT_SUCCESS = 0

    private const val CAPA_DATA_SYNC_SUPPORT = 0xa0
    private const val CAPA_PROTOCOL_VERSION = 0xa1
    private const val CAPA_SHEALTH_VERSION = 0xa2
    private const val CAPA_CONFIG = 0xac
    private const val CAPA_DEVICE_FEATURE = 0xa9
    private const val CAPA_2WAY_DATA = 0xb0
    private const val CAPA_REQUEST_DATA_MANIFEST = 0xb2
    private const val CAPA_LAUNCH_SUPPORT = 0xad
    private const val CAPA_BINNING = 0xae
    private const val CAPA_PROTOCOL_FEATURE = 0xaf
    private const val CAPA_SYNC_ADDRESS = 0xb1
    private const val CAPA_TRACKER_FEATURE = 0xb3
    private const val CAPA_MESSAGE_TYPE = 0xc0
    private const val CAPA_SENDER = 0xc1
    private const val CAPA_RECEIVER = 0xc2
    private const val CAPA_WEARABLE_MESSAGE = 0xc3

    private const val HOST_PROTOCOL_MAJOR = 4
    private const val HOST_PROTOCOL_MINOR_BCD = 0x51
    private const val EMULATED_SHEALTH_VERSION = 7_006_011
    private const val FIT3_MIN_SHEALTH_VERSION = 6_040_000

    private val HEALTH_TYPE_VALUES = setOf(DATA_DEVICE_INFO, DATA_PEDO_STEP_COUNT, DATA_HEART_RATE, DATA_WATER_INTAKE,
        DATA_SLEEP, DATA_SLEEP_STAGE, DATA_STRESS, DATA_CALORIES_BURNED, DATA_OXYGEN_SATURATION,
        DATA_ACTIVITY_DAY_SUMMARY, DATA_FLOORS_CLIMBED, DATA_PEDOMETER_DAY_SUMMARY,
        DATA_SLEEP_DATA, DATA_SLEEP_COMBINED, DATA_SLEEP_GOAL, DATA_SLEEP_RAW_DATA,
        DATA_SLEEP_SNORING, DATA_STRESS_HISTOGRAM, DATA_FOOD_GOAL, DATA_HEALTH_PREFERENCES)

    /** Official generator emits a field count and E0 sequence, even for an empty CHECK_STATUS. */
    fun checkStatusRequest(sequence: Int): ByteArray {
        require(sequence in 1..0xffff)
        return byteArrayOf(
            SaMessageCodec.header(SaMessageCodec.FORMAT_FIXED, SaMessageCodec.TYPE_REQUEST, CMD_CHECK_STATUS),
            0x01, 0xe0.toByte(), sequence.toByte(), (sequence ushr 8).toByte(),
        )
    }

    /** The official plugin sends this one-byte request when registering a new Fit3 host. */
    val mobileCapabilityRequest: ByteArray = SaMessageCodec.fixedRequest(CMD_PLUGIN_HEALTH_CAPABILITY_REQUEST)

    /**
     * Stock REQUEST_DATA has no count byte. Its DeviceInfo body is 25 bytes.
     * A zero last-sync cursor asks for a full exchange. DeviceInfo's version minor is
     * decimal (createDeviceInfoByte), unlike CAPA's BCD.
     */
    fun requestData(sequence: Int, nowMillis: Long): ByteArray {
        require(sequence in 1..0xffff)
        val end = ((nowMillis / 1000L) - 631_152_000L).coerceIn(0, 0xffff_ffffL).toInt()
        return ByteWriter()
            .u8(3)
            .bytes(SaMessageCodec.shortParam(0xe0, sequence))
            .bytes(byteArrayOf(5, 25, 1, 0, 2, 0, 0, 3, 4, 51))
            .bytes(SaMessageCodec.intParam(4, 0))
            .bytes(SaMessageCodec.intParam(5, 0))
            .bytes(SaMessageCodec.intParam(6, end))
            .bytes(byteArrayOf(7, 1))
            .toByteArray()
    }

    fun sequence(message: ByteArray): Int? {
        val h = SaMessageCodec.parseHeader(message) ?: return null
        val offset = if (h.id == CMD_PEDOMETER_BACK_SYNC) 1 else
            if (h.id == CMD_SYNC_DATA || h.format == SaMessageCodec.FORMAT_VARIABLE) 2 else 1
        if (message.getOrNull(offset)?.toInt()?.and(0xff) != 0xe0) return null
        return readLe16(message, offset + 1)
    }

    fun isRequestDataSuccess(message: ByteArray, expectedSequence: Int): Boolean =
        message.size >= 8 && message[0].toInt() == 0x43 && sequence(message) == expectedSequence &&
            message.copyOfRange(4, 8).contentEquals(byteArrayOf(4, 2, 1, 1))

    fun handle(
        previous: HealthState,
        message: ByteArray,
        nowMillis: Long,
        zoneOffsetMillis: Int = 0,
    ): HealthIncoming {
        val h = SaMessageCodec.parseHeader(message)
            ?: return HealthIncoming(previous, status = "Invalid Health packet")
        val request = h.type == SaMessageCodec.TYPE_REQUEST
        return when (h.id) {
            CMD_GM_REQUEST_CAPABILITY -> {
                val gm = parseGmRequest(message)
                if (request && gm != null) {
                    HealthIncoming(
                        state = previous.copy(
                            sessionReady = true,
                            healthProtocolVersion = gm.protocolVersion,
                            lastTransportMillis = nowMillis,
                        ),
                        reply = gmCapabilityResponse(gm),
                        status = "Health handshake: Fit3 protocol ${gm.protocolVersion}",
                        event = HealthEvent.GM_CAPABILITY_REQUEST,
                    )
                } else HealthIncoming(
                    previous.copy(lastTransportMillis = nowMillis),
                    status = "Health capability response received",
                    event = HealthEvent.CAPABILITY,
                )
            }
            CMD_WEARABLE_REQUEST_CAPABILITY -> {
                val sequence = parseCapabilitySequence(message)
                if (request && sequence != null) {
                    HealthIncoming(
                        state = previous.copy(sessionReady = true, lastTransportMillis = nowMillis),
                        reply = wearableCapabilityResponse(sequence),
                        status = "Fit3 requested Samsung Health capability (4.51 sent)",
                        event = HealthEvent.WEARABLE_CAPABILITY_REQUEST,
                    )
                } else HealthIncoming(
                    previous.copy(lastTransportMillis = nowMillis),
                    status = "Health wearable capability response received",
                    event = HealthEvent.CAPABILITY,
                )
            }
            CMD_GM_CAPABILITY_NOTI, CMD_MOBILE_REQUEST_CAPABILITY -> HealthIncoming(
                previous.copy(lastTransportMillis = nowMillis),
                reply = null,
                status = "Health capability exchange received",
                event = HealthEvent.CAPABILITY,
            )
            CMD_PLUGIN_HEALTH_CAPABILITY_REQUEST -> HealthIncoming(
                previous.copy(lastTransportMillis = nowMillis),
                status = "Health capability request received",
                event = HealthEvent.CAPABILITY,
            )
            CMD_CHECK_STATUS -> HealthIncoming(
                previous.copy(lastTransportMillis = nowMillis),
                reply = if (request) SaMessageCodec.fixedResponse(CMD_CHECK_STATUS) else null,
                status = "Health channel responds",
                event = HealthEvent.CHECK_STATUS,
            )
            CMD_SYNC_DATA -> processSync(previous, message, nowMillis, request, zoneOffsetMillis)
            CMD_PEDOMETER_BACK_SYNC -> HealthIncoming(
                previous.copy(lastTransportMillis = nowMillis),
                status = "Step back-sync response received",
                event = HealthEvent.PEDOMETER_BACK_SYNC,
            )
            CMD_REQUEST_DATA -> HealthIncoming(
                previous.copy(lastTransportMillis = nowMillis),
                reply = if (request) requestDataEmptySuccessResponse(message) else null,
                status = "Fit3 requested Health data from phone",
                event = HealthEvent.REQUEST_DATA,
            )
            CMD_WEARABLE_MSG -> HealthIncoming(
                previous.copy(lastTransportMillis = nowMillis),
                reply = if (request) SaMessageCodec.fixedResponse(CMD_WEARABLE_MSG) else null,
                status = "Health wearable message received",
                event = HealthEvent.WEARABLE_MESSAGE,
            )
            else -> HealthIncoming(
                previous.copy(lastTransportMillis = nowMillis),
                status = "Unknown Health command ${h.id}",
            )
        }
    }

    private fun processSync(
        previous: HealthState,
        message: ByteArray,
        nowMillis: Long,
        request: Boolean,
        zoneOffsetMillis: Int,
    ): HealthIncoming {
        val (merged, types) = mergeSyncPayload(previous, message, nowMillis, zoneOffsetMillis)
        val changedMetrics = metricsChanged(previous, merged)
        val status = when {
            changedMetrics -> "Health data received: ${types.joinToString { dataTypeName(it) }}"
            types.isNotEmpty() -> "Health sync types ${types.joinToString { dataTypeName(it) }}"
            else -> "Health sync received; unknown layout"
        }
        return HealthIncoming(
            state = merged.copy(
                sessionReady = true,
                lastTransportMillis = nowMillis,
                lastDataTypes = if (types.isEmpty()) merged.lastDataTypes else types,
            ),
            reply = if (request) syncDataSuccessResponse(message) else null,
            status = status,
            event = HealthEvent.SYNC_DATA,
            parsedDataTypes = types,
        )
    }

    private fun syncDataSuccessResponse(request: ByteArray): ByteArray? {
        if (request.size < 5 || (request[2].toInt() and 0xff) != 0xe0) return null
        val sequence = readLe16(request, 3) ?: return null
        return byteArrayOf(
            0x42, 0x02, 0xe0.toByte(),
            sequence.toByte(), (sequence ushr 8).toByte(),
            0x04, 0x02, 0x01, 0x01,
        )
    }

    private fun requestDataEmptySuccessResponse(request: ByteArray): ByteArray? {
        if (request.size < 4 || (request[1].toInt() and 0xff) != 0xe0) return null
        val sequence = readLe16(request, 2) ?: return null
        return byteArrayOf(
            0x43, 0xe0.toByte(),
            sequence.toByte(), (sequence ushr 8).toByte(),
            0x04, 0x02, 0x01, 0x01,
        )
    }

    private fun parseCapabilitySequence(message: ByteArray): Int? {
        if (message.size >= 5 && (message[2].toInt() and 0xff) == 0xe0) {
            return readLe16(message, 3)
        }
        for (i in 2 until message.size - 2) {
            if ((message[i].toInt() and 0xff) == 0xe0) {
                return readLe16(message, i + 1)
            }
        }
        return null
    }

    private fun wearableCapabilityResponse(sequence: Int): ByteArray {
        // Binary Moden capability response. Values and layouts are verified against the
        // decompiled Samsung Health 7.1.4.003 WearableDeviceCapability/WearableCapabilityUtil
        // plus the stock plugin's ModenStringToByteParser.parseCapaStringToByte encoder.
        val params = mutableListOf<ByteArray>()

        // OpenFit3 retains the sequence echo from the watch request (extension; watch accepts it).
        params += byteArrayOf(0xe0.toByte(), (sequence and 0xff).toByte(), ((sequence ushr 8) and 0xff).toByte())

        // A1 protocol version 4.51
        params += byteArrayOf(CAPA_PROTOCOL_VERSION.toByte(), HOST_PROTOCOL_MAJOR.toByte(), HOST_PROTOCOL_MINOR_BCD.toByte())

        // A2 shealth version (le32)
        params += byteArrayOf(CAPA_SHEALTH_VERSION.toByte()) +
            byteArrayOf(
                (EMULATED_SHEALTH_VERSION and 0xff).toByte(),
                ((EMULATED_SHEALTH_VERSION ushr 8) and 0xff).toByte(),
                ((EMULATED_SHEALTH_VERSION ushr 16) and 0xff).toByte(),
                ((EMULATED_SHEALTH_VERSION ushr 24) and 0xff).toByte(),
            )

        // C0 capability type (2 = RESPONSE), C1 sender (0 = shealth), C2 receiver (2 = wearable)
        params += byteArrayOf(CAPA_MESSAGE_TYPE.toByte(), 2)
        params += byteArrayOf(CAPA_SENDER.toByte(), 0)
        params += byteArrayOf(CAPA_RECEIVER.toByte(), 2)

        // AE binning: stock Samsung Health only advertises pedometer binning (sleep is 0).
        params += byteArrayOf(CAPA_BINNING.toByte(), 1, 4, 3, 0)

        // AC config: OS 3 = Android
        params += byteArrayOf(CAPA_CONFIG.toByte(), 3)

        // AD launch support: stock Samsung Health reports unsupported.
        params += byteArrayOf(CAPA_LAUNCH_SUPPORT.toByte(), 1, 0)

        // B1 common sync address present
        params += byteArrayOf(CAPA_SYNC_ADDRESS.toByte(), 1)

        // B3 tracker_feature: sleep_message (sub-tag 12) with version 1001. The stock
        // plugin encoder writes tag, payload length, sub-param count, then sub-params;
        // advertising this capability enables the watch's sleep-stage analysis mode.
        params += byteArrayOf(
            CAPA_TRACKER_FEATURE.toByte(),
            4, // payload length: one count byte + one 3-byte sub-parameter
            1, // one sub-parameter
            12, // sleep_message
            0xe9.toByte(), 0x03, // version 1001, little-endian
        )

        // C3 wearable message capability (stock version is 5.03, size 10000, gzip).
        params += byteArrayOf(
            CAPA_WEARABLE_MESSAGE.toByte(),
            1, 1,          // message support = true
            3, 1,          // compression = true
            2, 5, 3,       // message version 5.03
            4, 0x10, 0x27, // message size 10000 le16
        )

        val writer = ByteWriter()
        writer.u8(SaMessageCodec.header(
            SaMessageCodec.FORMAT_VARIABLE, SaMessageCodec.TYPE_RESPONSE,
            CMD_WEARABLE_REQUEST_CAPABILITY,
        ).toInt() and 0xff)
        writer.u8(params.size)
        params.forEach { writer.bytes(it) }
        return writer.toByteArray()
    }

    private fun metricsChanged(a: HealthState, b: HealthState): Boolean =
        a.steps != b.steps || a.distanceMeters != b.distanceMeters || a.activeCalories != b.activeCalories ||
            a.activeMinutes != b.activeMinutes || a.floors != b.floors || a.heartRate != b.heartRate ||
            a.stress != b.stress || a.spo2 != b.spo2 || a.sleepMinutes != b.sleepMinutes ||
            a.sleepEpisodes != b.sleepEpisodes || a.sleepStages != b.sleepStages ||
            a.sleepCombined != b.sleepCombined || a.sleepSnoring != b.sleepSnoring ||
            a.sleepGoal != b.sleepGoal ||
            a.waterIntakes != b.waterIntakes

    private data class GmRequest(val sequence: Int, val protocolVersion: Int)

    private fun parseGmRequest(message: ByteArray): GmRequest? {
        val h = SaMessageCodec.parseHeader(message) ?: return null
        if (h.id != CMD_GM_REQUEST_CAPABILITY || h.format != SaMessageCodec.FORMAT_VARIABLE ||
            message.size < 2) return null
        val count = message[1].toInt() and 0xff
        var i = 2
        var seq: Int? = null
        var protocol: Int? = null
        repeat(count) {
            if (i >= message.size) return@repeat
            when (message[i++].toInt() and 0xff) {
                GM_SEQUENCE_NUMBER -> {
                    seq = readLe16(message, i)
                    i += 2
                }
                GM_HEALTH_PROTOCOL_VERSION -> {
                    protocol = readLe16(message, i)
                    i += 2
                }
                GM_STATUS, GM_RESULT -> i += 1
                GM_HOST_SHEALTH_VERSION, GM_HOST_SHEALTH_TARGET_VERSION -> i += 4
                else -> return@repeat
            }
        }
        return GmRequest(seq ?: return null, protocol ?: return null)
    }

    private fun gmCapabilityResponse(req: GmRequest): ByteArray = ByteWriter().apply {
        u8(SaMessageCodec.header(
            SaMessageCodec.FORMAT_VARIABLE, SaMessageCodec.TYPE_RESPONSE,
            CMD_GM_REQUEST_CAPABILITY,
        ).toInt() and 0xff)
        u8(6)
        bytes(SaMessageCodec.byteParam(GM_STATUS, GM_SHEALTH_INSTALLED))
        bytes(SaMessageCodec.byteParam(GM_RESULT, GM_RESULT_SUCCESS))
        bytes(SaMessageCodec.intParam(GM_HOST_SHEALTH_VERSION, EMULATED_SHEALTH_VERSION))
        bytes(SaMessageCodec.intParam(GM_HOST_SHEALTH_TARGET_VERSION, FIT3_MIN_SHEALTH_VERSION))
        bytes(SaMessageCodec.shortParam(GM_SEQUENCE_NUMBER, req.sequence))
        bytes(SaMessageCodec.shortParam(GM_HEALTH_PROTOCOL_VERSION, req.protocolVersion))
    }.toByteArray()

    fun mergeSyncPayload(
        previous: HealthState,
        message: ByteArray,
        nowMillis: Long,
        zoneOffsetMillis: Int = 0,
    ): Pair<HealthState, Set<Int>> {
        var next = previous
        val types = linkedSetOf<Int>()

        parsePedometerIntervals(message)?.let { intervals ->
            types += DATA_PEDO_STEP_COUNT
            val day = localEpochDay(nowMillis, zoneOffsetMillis)
            val base = if (previous.stepDay != null && previous.stepDay != day) previous.copy(
                steps = null, walkSteps = null, runSteps = null,
                distanceMeters = null, activeCalories = null, activeMinutes = null,
                stepHistory = emptyList(), stepRecords = emptyMap(), stepsPartial = false,
            ) else previous
            val records = mergeStepRecords(base.stepRecords, intervals, nowMillis, zoneOffsetMillis)
            next = base.copy(stepRecords = records, stepDay = day)
            val values = records.values
            if (values.isNotEmpty()) {
                val partialSteps = values.sumOf { it.count }
                next = next.copy(
                    steps = partialSteps,
                    stepsPartial = true,
                    walkSteps = values.sumOf { it.walk },
                    runSteps = values.sumOf { it.run },
                    distanceMeters = values.sumOf { it.distanceMeters },
                    activeCalories = values.sumOf { it.calories },
                    activeMinutes = (values.sumOf { it.durationMillis.toLong() } / 60_000L)
                        .coerceIn(0L, 1_440L).toInt(),
                    stepHistory = addStepHistory(base.stepHistory, base.steps, partialSteps),
                    lastSyncMillis = nowMillis,
                )
            }
        }

        FloorCodec.parse(message)?.let { records ->
            types += DATA_FLOORS_CLIMBED
            val today = localEpochDay(nowMillis, zoneOffsetMillis)
            val baseRecords = if (previous.floorDay != null && previous.floorDay != today) {
                emptyMap()
            } else {
                previous.floorRecords
            }
            val merged = baseRecords + records.associateBy { it.key }
            val todayRecords = merged.values.filter {
                localEpochDay(it.timestamp, zoneOffsetMillis) == today
            }
            next = next.copy(
                floorRecords = merged,
                floorDay = today,
                floors = todayRecords.takeIf { it.isNotEmpty() }?.sumOf { it.floors },
                lastSyncMillis = nowMillis,
            )
        }

        if (DeviceInfoCodec.parse(message) != null) {
            types += DATA_DEVICE_INFO
        }
        FoodGoalCodec.parse(message)?.let {
            types += DATA_FOOD_GOAL
        }

        val sleep = SleepCodec.merge(next.sleepEpisodes, next.sleepStages, message, nowMillis)
        next = next.copy(sleepEpisodes = sleep.episodes, sleepStages = sleep.stages)
        if (sleep.episodes != previous.sleepEpisodes || sleep.stages != previous.sleepStages) {
            next = next.copy(lastSyncMillis = nowMillis)
        }
        if (sleep.stages != previous.sleepStages) types += DATA_SLEEP_STAGE
        if (sleep.episodes != previous.sleepEpisodes) types += DATA_SLEEP
        SleepCodec.parseCombined(message)?.let { combined ->
            val merged = (next.sleepCombined + combined).associateBy { it.dataUuid }
                .values.sortedBy { it.start }
            if (merged != next.sleepCombined) {
                next = next.copy(sleepCombined = merged, lastSyncMillis = nowMillis)
            }
            // The episode record (16) may not contain score/efficiency, while the combined
            // summary (137) does. Enrich matching episodes so the persisted episode row and
            // sleep screen show the combined metadata too.
            var episodes = next.sleepEpisodes
            combined.forEach { summary ->
                episodes = episodes.map { episode ->
                    if (episode.id == summary.dataUuid || episode.combinedId == summary.dataUuid ||
                        (episode.start == summary.start && episode.end == summary.end)
                    ) {
                        episode.copy(
                            score = episode.score ?: summary.sleepScore,
                            efficiency = episode.efficiency ?: summary.efficiency,
                            totalRemDurationMin = episode.totalRemDurationMin
                                ?: summary.totalRemDurationMin,
                        )
                    } else {
                        episode
                    }
                }
            }
            if (episodes != next.sleepEpisodes) {
                next = next.copy(sleepEpisodes = episodes, lastSyncMillis = nowMillis)
                if (episodes != previous.sleepEpisodes) types += DATA_SLEEP
            }
            val scored = merged.lastOrNull { it.sleepScore != null }
            if (scored != null) {
                next = next.copy(
                    sleepScore = scored.sleepScore?.takeIf { it in 0..100 },
                    sleepEndAt = scored.end,
                )
            }
            types += DATA_SLEEP_COMBINED
        }
        SleepCodec.parseSnoring(message)?.let { snoring ->
            val merged = (next.sleepSnoring + snoring).associateBy { "${it.dataUuid}:${it.start}" }
                .values.sortedBy { it.start }
            if (merged != next.sleepSnoring) {
                next = next.copy(sleepSnoring = merged, lastSyncMillis = nowMillis)
            }
            types += DATA_SLEEP_SNORING
        }
        SleepCodec.parseGoal(message)?.lastOrNull()?.let { goal ->
            if (goal != next.sleepGoal) {
                next = next.copy(sleepGoal = goal, lastSyncMillis = nowMillis)
            }
            types += DATA_SLEEP_GOAL
        }
        if (SleepCodec.parseRawData(message)?.isNotEmpty() == true) types += DATA_SLEEP_RAW_DATA
        if (SleepCodec.parseSleepData(message)?.isNotEmpty() == true) types += DATA_SLEEP_DATA
        WaterCodec.parse(message)?.let { intakes ->
            types += DATA_WATER_INTAKE
            val merged = WaterCodec.merge(next.waterIntakes, intakes, nowMillis)
            if (merged != next.waterIntakes) next = next.copy(waterIntakes = merged, lastSyncMillis = nowMillis)
        }
        VitalCodec.parse(message)?.groupBy { it.type }?.forEach { (type, samples) ->
            types += type
            val sample = samples.maxByOrNull { it.measuredAt ?: Long.MIN_VALUE } ?: return@forEach
            val at = sample.measuredAt ?: return@forEach
            val maxFuture = nowMillis + 5 * 60_000L
            val maxAge = if (type == DATA_SLEEP) 48 * 60 * 60_000L else 24 * 60 * 60_000L
            if (at !in (nowMillis - maxAge)..maxFuture) return@forEach
            when (type) {
                DATA_HEART_RATE -> {
                    val hr = sample.value?.takeIf { it in 25..250 }
                    if (hr != null && (next.heartRateAt ?: Long.MIN_VALUE) <= at) {
                        next = next.copy(
                            heartRate = hr,
                            heartRateMin = sample.min?.takeIf { it in 25..250 },
                            heartRateMax = sample.max?.takeIf { it in 25..250 },
                            heartRateAt = at,
                            lastSyncMillis = nowMillis,
                        )
                    }
                }
                DATA_STRESS -> {
                    val stress = sample.value?.takeIf { it in 0..100 }
                    if (stress != null && (next.stressAt ?: Long.MIN_VALUE) <= at) {
                        next = next.copy(
                            stress = stress,
                            stressMin = sample.min?.takeIf { it in 0..100 },
                            stressMax = sample.max?.takeIf { it in 0..100 },
                            stressAt = at,
                            lastSyncMillis = nowMillis,
                        )
                    }
                }
                DATA_OXYGEN_SATURATION -> {
                    val spo2 = sample.value?.takeIf { it in 50..100 }
                    if (spo2 != null && (next.spo2At ?: Long.MIN_VALUE) <= at) {
                        next = next.copy(spo2 = spo2, spo2At = at, lastSyncMillis = nowMillis)
                    }
                }
                DATA_SLEEP -> {
                    val start = sample.startMillis
                    val end = sample.endMillis
                    val minutes = if (start != null && end != null && end > start) {
                        ((end - start) / 60_000L).toInt()
                    } else null
                    if (minutes != null && minutes in 15..1080 &&
                        (next.sleepEndAt ?: Long.MIN_VALUE) <= at) {
                        next = next.copy(
                            sleepMinutes = minutes,
                            sleepScore = sample.score?.takeIf { it in 0..100 },
                            sleepEndAt = at,
                            lastSyncMillis = nowMillis,
                        )
                    }
                }
            }
        }

        if (next.sleepEpisodes.isNotEmpty()) {
            next = next.copy(sleepMinutes = SleepCodec.todayMinutes(
                next.sleepEpisodes, next.sleepStages, nowMillis, zoneOffsetMillis,
            ))
        }
        return next to types
    }

    private fun mergeStepRecords(
        old: Map<Long, StepRecord>,
        fresh: Map<Long, StepRecord>,
        nowMillis: Long,
        zoneOffsetMillis: Int,
    ): Map<Long, StepRecord> {
        val day = localEpochDay(nowMillis, zoneOffsetMillis)
        val result = sortedMapOf<Long, StepRecord>()
        (old.entries + fresh.entries).forEach { (at, record) ->
            if (localEpochDay(at, zoneOffsetMillis) != day || at > nowMillis + 5 * 60_000L ||
                !validStepRecord(record)) return@forEach
            val minute = at / 60_000L * 60_000L
            val previous = result[minute]
            if (previous == null || record.count > previous.count ||
                record.count == previous.count && record.durationMillis >= previous.durationMillis) {
                result[minute] = record
            }
        }
        return result
    }

    private fun validStepRecord(r: StepRecord): Boolean = r.count in 0..100_000 &&
        r.walk in 0..r.count && r.run in 0..r.count && r.walk.toLong() + r.run <= r.count &&
        r.calories.isFinite() && r.calories in 0.0..10_000.0 &&
        r.distanceMeters.isFinite() && r.distanceMeters in 0.0..100_000.0 &&
        r.durationMillis in 0..86_400_000

    /** Samsung's type-7 PedometerStepCount: continuation byte, then 12 fixed fields. */
    private fun parsePedometerIntervals(message: ByteArray): Map<Long, StepRecord>? {
        val frame = ModemSyncFrame.parse(message) ?: return null
        val blocks = frame.features.filter { it.type == DATA_PEDO_STEP_COUNT }
        if (blocks.isEmpty()) return null
        val result = linkedMapOf<Long, StepRecord>()
        for (block in blocks) {
            val bytes = block.payload
            var i = 0
            var records = 0
            while (true) {
                if (records++ >= 128 || i >= bytes.size) return null
                val more = bytes[i++].toInt() and 0xff
                if (more !in 0..1) return null
                var start: Long? = null
                var count: Int? = null
                var walk = 0
                var run = 0
                var distance = 0.0
                var calories = 0.0
                var duration = 0
                val fields = intArrayOf(5, 1, 2, 3, 16, 17, 18, 19, 20, 21, 22, 23)
                for (field in fields) {
                    if (i >= bytes.size || (bytes[i++].toInt() and 0xff) != field) return null
                    val width = if (field == 23) 1 else 4
                    if (i + width > bytes.size) return null
                    if (width == 4) {
                        val raw = readLe32(bytes, i) ?: return null
                        when (field) {
                            1 -> start = (raw.toLong() and 0xffff_ffffL) * 1000L + 631_152_000_000L
                            16 -> count = raw.takeIf { it in 0..100_000 }
                            17 -> distance = Float.fromBits(raw).toDouble()
                            19 -> calories = Float.fromBits(raw).toDouble()
                            20 -> run = raw
                            21 -> walk = raw
                            22 -> duration = raw
                        }
                    }
                    i += width
                }
                val key = start ?: return null
                val steps = count ?: return null
                if (walk !in 0..steps || run !in 0..steps ||
                    !distance.isFinite() || distance !in 0.0..100_000.0 ||
                    !calories.isFinite() || calories !in 0.0..10_000.0 ||
                    duration !in 0..86_400_000) return null
                result[key] = StepRecord(steps, walk, run, distance, calories, duration)
                if (more == 0) {
                    if (i != bytes.size) return null
                    break
                }
            }
        }
        return result.takeIf { it.isNotEmpty() }
    }

    private fun addStepHistory(history: List<Int>, previousSteps: Int?, newSteps: Int?): List<Int> =
        if (newSteps != null && newSteps != previousSteps) (history + newSteps).takeLast(24) else history

    fun describe(message: ByteArray): String? {
        val h = SaMessageCodec.parseHeader(message) ?: return null
        val dir = if (h.type == SaMessageCodec.TYPE_REQUEST) "REQ" else "RSP"
        val name = when (h.id) {
            CMD_CHECK_STATUS -> "CHECK_STATUS"
            CMD_SYNC_DATA -> "SYNC_DATA"
            CMD_REQUEST_DATA -> "REQUEST_DATA"
            CMD_WEARABLE_MSG -> "WEARABLE_MSG"
            CMD_NETWORK_IMAGE_DOWNLOAD -> "NETWORK_IMAGE"
            CMD_PEDOMETER_BACK_SYNC -> "PEDOMETER_BACK_SYNC"
            CMD_CYCLE_PREDICTION_WMSG -> "CYCLE_WMSG"
            CMD_SOUND_RELAY_WMSG -> "SOUND_RELAY"
            CMD_WEARABLE_REQUEST_CAPABILITY -> "WEARABLE_CAPABILITY"
            CMD_MOBILE_REQUEST_CAPABILITY -> "MOBILE_CAPABILITY"
            CMD_GM_REQUEST_CAPABILITY -> "GM_REQUEST_CAPABILITY"
            CMD_GM_CAPABILITY_NOTI -> "GM_CAPABILITY_NOTI"
            CMD_PLUGIN_HEALTH_CAPABILITY_REQUEST -> "HOST_CAPABILITY"
            else -> return "[HEALTH id=${h.id} $dir fmt=${h.format}]"
        }
        val extra = if (h.id == CMD_GM_REQUEST_CAPABILITY) {
            parseGmRequest(message)?.let { " seq=${it.sequence} proto=${it.protocolVersion}" }.orEmpty()
        } else ""
        return "[$name $dir$extra]"
    }

    fun dataTypeName(type: Int): String = when (type) {
        DATA_DEVICE_INFO -> "device-info"
        DATA_PEDO_STEP_COUNT -> "steps"
        DATA_HEART_RATE -> "heart-rate"
        DATA_WATER_INTAKE -> "water"
        DATA_SLEEP -> "sleep"
        DATA_SLEEP_STAGE -> "sleep-stage"
        DATA_SLEEP_DATA -> "sleep-status"
        DATA_SLEEP_COMBINED -> "sleep-combined"
        DATA_SLEEP_GOAL -> "sleep-goal"
        DATA_SLEEP_RAW_DATA -> "sleep-raw"
        DATA_SLEEP_SNORING -> "sleep-snoring"
        DATA_STRESS -> "stress"
        DATA_STRESS_HISTOGRAM -> "stress-histogram"
        DATA_CALORIES_BURNED -> "calories"
        DATA_OXYGEN_SATURATION -> "SpO2"
        DATA_ACTIVITY_DAY_SUMMARY -> "activity-summary"
        DATA_FOOD_GOAL -> "food-goal"
        DATA_FLOORS_CLIMBED -> "floors"
        DATA_PEDOMETER_DAY_SUMMARY -> "pedometer-summary"
        DATA_HEALTH_PREFERENCES -> "health-preferences"
        else -> "type-$type"
    }

    @Suppress("unused")
    private fun isKnownType(type: Int) = type in HEALTH_TYPE_VALUES
}
