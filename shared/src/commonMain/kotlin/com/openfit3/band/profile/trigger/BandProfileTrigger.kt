package com.openfit3.band.profile.trigger

import com.openfit3.protocol.codec.BatteryCodec

/** Event channels a trigger type can subscribe to. */
enum class BandProfileTriggerEventType(val id: String) {
    BATTERY("battery"),
    HEALTH("health"),
    TIME("time"),
    LOCATION("location"),
}

/** Events emitted by protocol codecs or platform data sources for trigger evaluation. */
sealed interface BandProfileTriggerEvent {
    val type: BandProfileTriggerEventType

    data class Battery(val reading: BatteryCodec.Reading) : BandProfileTriggerEvent {
        override val type: BandProfileTriggerEventType = BandProfileTriggerEventType.BATTERY
    }
}

enum class BandProfileTriggerFieldKind {
    NUMBER,
    BOOLEAN,
    TEXT,
    CHOICE,
}

data class BandProfileTriggerChoice(
    val value: String,
    val label: String,
)

/** Declarative configuration field rendered by generic trigger UI. */
data class BandProfileTriggerConfigField(
    val key: String,
    val label: String,
    val kind: BandProfileTriggerFieldKind,
    val description: String? = null,
    val required: Boolean = true,
    val minNumber: Double? = null,
    val maxNumber: Double? = null,
    val defaultValue: String? = null,
    val choices: List<BandProfileTriggerChoice> = emptyList(),
    val trueLabel: String? = null,
    val falseLabel: String? = null,
    val trueDescription: String? = null,
    val falseDescription: String? = null,
) {
    fun isValueValid(value: String?): Boolean = when (kind) {
        BandProfileTriggerFieldKind.NUMBER -> {
            val parsed = value?.trim()?.toDoubleOrNull()
            when {
                parsed == null -> !required && value.isNullOrBlank()
                minNumber != null && parsed < minNumber -> false
                maxNumber != null && parsed > maxNumber -> false
                else -> true
            }
        }
        BandProfileTriggerFieldKind.BOOLEAN -> value == "true" || value == "false"
        BandProfileTriggerFieldKind.TEXT -> !required || !value.isNullOrBlank()
        BandProfileTriggerFieldKind.CHOICE -> value != null && choices.any { it.value == value }
    }
}

/** UI-facing description of a registered trigger type and its declarative config fields. */
data class BandProfileTriggerDefinition(
    val typeId: String,
    val name: String,
    val description: String,
    val configFields: List<BandProfileTriggerConfigField> = emptyList(),
) {
    fun isConfigValid(config: Map<String, String>): Boolean =
        configFields.all { field -> field.isValueValid(config[field.key]) }
}

/** Persisted trigger registration exposed to the UI and trigger manager. */
data class BandProfileTriggerRegistration(
    val triggerId: String,
    val typeId: String,
    val typeName: String,
    val profileId: String,
    val enabled: Boolean,
    val config: Map<String, String>,
    val summary: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

/**
 * Pluggable trigger type. Adding a new trigger means implementing this interface and adding
 * it to [DEFAULT_BAND_PROFILE_TRIGGER_TYPES]: the manager, storage and UI stay unchanged.
 */
interface BandProfileTriggerType {
    val id: String
    val displayName: String
    val description: String
    val eventTypes: Set<BandProfileTriggerEventType>
    val configFields: List<BandProfileTriggerConfigField>

    fun validate(config: Map<String, String>): Boolean

    fun create(
        id: String,
        profileId: String,
        enabled: Boolean,
        config: Map<String, String>,
    ): BandProfileTrigger?

    fun formatSummary(config: Map<String, String>): String
}

/** Runtime trigger instance evaluated against matching events. */
interface BandProfileTrigger {
    val id: String
    val typeId: String
    val enabled: Boolean
    val profileId: String

    fun evaluate(event: BandProfileTriggerEvent): String?
}
