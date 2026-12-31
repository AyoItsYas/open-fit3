package com.openfit3.database

/** Persisted registration of a profile trigger and its generic string config values. */
data class BandProfileTriggerRow(
    val triggerId: String,
    val triggerType: String,
    val profileId: String,
    val enabled: Boolean,
    val config: Map<String, String> = emptyMap(),
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

/** Band profile trigger persistence (global for the app's single watch). */
interface BandProfileTriggerStore {
    fun upsertBandProfileTrigger(row: BandProfileTriggerRow)
    fun readBandProfileTrigger(triggerId: String): BandProfileTriggerRow?
    fun listBandProfileTriggers(): List<BandProfileTriggerRow>
    fun deleteBandProfileTrigger(triggerId: String): Boolean
}
