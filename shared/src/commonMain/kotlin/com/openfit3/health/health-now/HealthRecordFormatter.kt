package com.openfit3.health.now

/** Reusable identity and fingerprint formatting for portable health records. */
object HealthRecordFormatter {
    private val HEX = "0123456789abcdef"

    /** Stable content comparison used by the sync ledger to skip unchanged records. */
    fun formatFingerprint(record: HealthRecord): String = when (record) {
        is HealthRecord.Steps ->
            "steps|${record.start}|${record.end}|${record.count}"
        is HealthRecord.HeartRate ->
            "heart-rate|${record.time}|${record.beatsPerMinute}"
        is HealthRecord.OxygenSaturation ->
            "spo2|${record.time}|${record.percent}"
        is HealthRecord.Sleep ->
            "sleep|${record.start}|${record.end}|" + record.stages.joinToString(",") {
                "${it.start}:${it.end}:${it.kind}"
            }
        is HealthRecord.ActiveCalories ->
            "calories|${record.start}|${record.end}|${record.kilocalories}"
        is HealthRecord.Distance ->
            "distance|${record.start}|${record.end}|${record.meters}"
        is HealthRecord.FloorsClimbed ->
            "floors|${record.start}|${record.end}|${record.floors}"
        is HealthRecord.Hydration ->
            "hydration|${record.start}|${record.end}|${record.milliliters}|" +
                "${record.zoneOffsetSeconds ?: ""}"
    }

    /** Stable, short client record id derived from source and record identity. */
    fun formatClientRecordId(sourceId: String, record: HealthRecord): String {
        val key = "$sourceId|${record.dataType}|${record.stableId}"
        val first = fnv1a64(key, 0xcbf29ce484222325UL)
        val second = fnv1a64(key, 0x84222325cbf29ce4UL)
        return "openfit3-" + hex(first) + hex(second)
    }

    private fun fnv1a64(value: String, offsetBasis: ULong): ULong {
        var hash = offsetBasis
        for (byte in value.encodeToByteArray()) {
            hash = hash xor (byte.toInt() and 0xff).toULong()
            hash *= 0x100000001b3UL
        }
        return hash
    }

    private fun hex(value: ULong): String = buildString(16) {
        for (shift in 60 downTo 0 step 4) {
            append(HEX[((value shr shift) and 0xFUL).toInt()])
        }
    }
}
