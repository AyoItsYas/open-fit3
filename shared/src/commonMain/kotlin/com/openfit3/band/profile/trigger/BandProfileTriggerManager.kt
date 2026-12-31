package com.openfit3.band.profile.trigger

import com.openfit3.database.BandProfileApplyResult
import com.openfit3.database.BandProfileTriggerRow
import com.openfit3.database.BandProfileTriggerStore
import com.openfit3.health.currentEpochMillis
import kotlin.random.Random

/** Result of a trigger applying a profile. */
data class BandProfileTriggerFiring(
    val triggerId: String,
    val profileId: String,
    val result: BandProfileApplyResult,
)

/**
 * Evaluates registered profile triggers against typed events and applies the requested band
 * profile when a trigger's condition passes. Trigger types are pluggable through
 * [BandProfileTriggerType]; registrations and arbitrary string config values are persisted
 * through [BandProfileTriggerStore].
 */
class BandProfileTriggerManager(
    private val store: BandProfileTriggerStore,
    private val applyProfile: (String) -> BandProfileApplyResult,
    private val activeProfileId: () -> String? = { null },
    private val triggerTypes: List<BandProfileTriggerType> = DEFAULT_BAND_PROFILE_TRIGGER_TYPES,
    private val nowMillis: () -> Long = { currentEpochMillis() },
    private val generateId: (Long) -> String = { now ->
        "trigger_${now}_${Random.nextInt(100_000, 999_999)}"
    },
) {
    private data class RegisteredTrigger(
        val registration: BandProfileTriggerRegistration,
        val trigger: BandProfileTrigger,
        val eventTypes: Set<BandProfileTriggerEventType>,
    )

    private val typesById = triggerTypes.associateBy { it.id }
    private val runtimeTriggers = linkedMapOf<String, RegisteredTrigger>()

    init {
        reload()
    }

    fun reload() {
        runtimeTriggers.clear()
        store.listBandProfileTriggers().forEach { row ->
            reloadRow(row)
        }
    }

    fun listAvailableTriggers(): List<BandProfileTriggerDefinition> =
        triggerTypes.map { type ->
            BandProfileTriggerDefinition(
                typeId = type.id,
                name = type.displayName,
                description = type.description,
                configFields = type.configFields,
            )
        }

    fun listTriggers(): List<BandProfileTriggerRegistration> =
        store.listBandProfileTriggers().mapNotNull { it.toRegistration() }

    fun getTrigger(triggerId: String): BandProfileTrigger? =
        runtimeTriggers[triggerId]?.trigger

    fun registerTrigger(
        typeId: String,
        profileId: String,
        config: Map<String, String> = emptyMap(),
        enabled: Boolean = true,
    ): BandProfileTriggerRegistration? {
        val type = typesById[typeId] ?: return null
        val cleanedProfileId = profileId.trim().ifBlank { return null }
        val resolvedConfig = buildMap {
            putAll(config)
            type.configFields.forEach { field ->
                if (field.key !in this && field.defaultValue != null) {
                    put(field.key, field.defaultValue)
                }
            }
        }
        if (!type.isConfigValid(resolvedConfig) || !type.validate(resolvedConfig)) return null

        val now = nowMillis()
        var triggerId = generateId(now)
        while (store.readBandProfileTrigger(triggerId) != null) {
            triggerId = generateId(now)
        }
        val trigger = type.create(
            id = triggerId,
            profileId = cleanedProfileId,
            enabled = enabled,
            config = resolvedConfig,
        ) ?: return null
        val row = BandProfileTriggerRow(
            triggerId = triggerId,
            triggerType = typeId,
            profileId = cleanedProfileId,
            enabled = enabled,
            config = resolvedConfig,
            createdAtMs = now,
            updatedAtMs = now,
        )
        store.upsertBandProfileTrigger(row)
        val registration = row.toRegistration() ?: return null
        runtimeTriggers[registration.triggerId] = RegisteredTrigger(
            registration = registration,
            trigger = trigger,
            eventTypes = type.eventTypes,
        )
        return registration
    }

    fun unregisterTrigger(triggerId: String): Boolean {
        runtimeTriggers.remove(triggerId)
        return store.deleteBandProfileTrigger(triggerId)
    }

    fun onEvent(event: BandProfileTriggerEvent): List<BandProfileTriggerFiring> {
        val firings = mutableListOf<BandProfileTriggerFiring>()
        runtimeTriggers.values.toList().forEach { entry ->
            if (event.type !in entry.eventTypes) return@forEach
            val targetProfileId = entry.trigger.evaluate(event) ?: return@forEach
            // Avoid re-applying the profile that is already active to prevent redundant
            // setting writes and profile thrashing.
            if (activeProfileId() == targetProfileId) return@forEach
            val result = runCatching { applyProfile(targetProfileId) }.getOrElse { throwable ->
                BandProfileApplyResult(
                    success = false,
                    error = throwable.message ?: "Failed to apply profile",
                )
            }
            firings += BandProfileTriggerFiring(
                triggerId = entry.trigger.id,
                profileId = targetProfileId,
                result = result,
            )
        }
        return firings
    }

    /** Backwards-compatible alias for protocol-originated trigger events. */
    fun onProtocolEvent(event: BandProfileTriggerEvent): List<BandProfileTriggerFiring> =
        onEvent(event)

    private fun reloadRow(row: BandProfileTriggerRow) {
        val type = typesById[row.triggerType] ?: return
        if (!type.isConfigValid(row.config) || !type.validate(row.config)) return
        val trigger = type.create(
            id = row.triggerId,
            profileId = row.profileId,
            enabled = row.enabled,
            config = row.config,
        ) ?: return
        val registration = row.toRegistration() ?: return
        runtimeTriggers[registration.triggerId] = RegisteredTrigger(
            registration = registration,
            trigger = trigger,
            eventTypes = type.eventTypes,
        )
    }

    private fun BandProfileTriggerType.toDefinition(): BandProfileTriggerDefinition =
        BandProfileTriggerDefinition(
            typeId = id,
            name = displayName,
            description = description,
            configFields = configFields,
        )

    private fun BandProfileTriggerType.isConfigValid(config: Map<String, String>): Boolean =
        toDefinition().isConfigValid(config)

    private fun BandProfileTriggerRow.toRegistration(): BandProfileTriggerRegistration? {
        val type = typesById[triggerType] ?: return null
        return BandProfileTriggerRegistration(
            triggerId = triggerId,
            typeId = triggerType,
            typeName = type.displayName,
            profileId = profileId,
            enabled = enabled,
            config = config,
            summary = type.formatSummary(config),
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs,
        )
    }
}
