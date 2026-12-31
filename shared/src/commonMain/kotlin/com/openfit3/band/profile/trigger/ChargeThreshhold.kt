package com.openfit3.band.profile.trigger

import com.openfit3.database.BAND_PROFILE_DEFAULT_ID
import com.openfit3.protocol.codec.BatteryCodec

/**
 * Applies [profileId] when the watch battery level crosses [thresholdPercent] in the
 * configured direction ([greaterThan] or less than).
 *
 * The battery reading is emitted by the protocol session after [BatteryCodec.parse] has
 * decoded the frame, so triggers never need to inspect raw SAP frames. The condition is
 * edge-triggered: it fires when the battery enters the threshold range and latches until a
 * reading leaves it again.
 */
class ChargeThreshhold(
    override val id: String,
    override var enabled: Boolean = true,
    thresholdPercent: Int = DEFAULT_THRESHOLD_PERCENT,
    greaterThan: Boolean = DEFAULT_GREATER_THAN,
    override var profileId: String = BAND_PROFILE_DEFAULT_ID,
) : BandProfileTrigger {
    override val typeId: String = ChargeThreshholdType.id

    var thresholdPercent: Int = thresholdPercent
        set(value) {
            require(value in 0..100) { "Charge threshold must be between 0 and 100: $value" }
            field = value
            conditionMet = false
        }

    var greaterThan: Boolean = greaterThan
        set(value) {
            field = value
            conditionMet = false
        }

    private var conditionMet = false

    init {
        require(thresholdPercent in 0..100) {
            "Charge threshold must be between 0 and 100: $thresholdPercent"
        }
        require(profileId.isNotBlank()) { "Profile id must not be blank" }
    }

    fun configure(
        thresholdPercent: Int = this.thresholdPercent,
        greaterThan: Boolean = this.greaterThan,
        profileId: String = this.profileId,
        enabled: Boolean = this.enabled,
    ): ChargeThreshhold {
        require(thresholdPercent in 0..100) {
            "Charge threshold must be between 0 and 100: $thresholdPercent"
        }
        require(profileId.isNotBlank()) { "Profile id must not be blank" }
        this.thresholdPercent = thresholdPercent
        this.greaterThan = greaterThan
        this.profileId = profileId
        this.enabled = enabled
        conditionMet = false
        return this
    }

    override fun evaluate(event: BandProfileTriggerEvent): String? {
        val reading = (event as? BandProfileTriggerEvent.Battery)?.reading ?: return null
        if (!enabled) {
            conditionMet = false
            return null
        }
        val matches = if (greaterThan) {
            reading.percent >= thresholdPercent
        } else {
            reading.percent <= thresholdPercent
        }
        val shouldApply = matches && !conditionMet
        conditionMet = matches
        return if (shouldApply) profileId else null
    }

    companion object {
        const val DEFAULT_THRESHOLD_PERCENT = 20
        const val DEFAULT_GREATER_THAN = false
    }
}

object ChargeThreshholdType : BandProfileTriggerType {
    const val KEY_THRESHOLD_PERCENT = "thresholdPercent"
    const val KEY_GREATER_THAN = "greaterThan"

    override val id: String = "charge_threshold"
    override val displayName: String = "Charge threshold"
    override val description: String =
        "Apply a profile when the battery level crosses a threshold"
    override val eventTypes: Set<BandProfileTriggerEventType> =
        setOf(BandProfileTriggerEventType.BATTERY)
    override val configFields: List<BandProfileTriggerConfigField> = listOf(
        BandProfileTriggerConfigField(
            key = KEY_THRESHOLD_PERCENT,
            label = "Battery level (%)",
            kind = BandProfileTriggerFieldKind.NUMBER,
            minNumber = 0.0,
            maxNumber = 100.0,
            defaultValue = ChargeThreshhold.DEFAULT_THRESHOLD_PERCENT.toString(),
        ),
        BandProfileTriggerConfigField(
            key = KEY_GREATER_THAN,
            label = "Battery is greater than threshold",
            kind = BandProfileTriggerFieldKind.BOOLEAN,
            defaultValue = ChargeThreshhold.DEFAULT_GREATER_THAN.toString(),
            trueLabel = "Greater than",
            falseLabel = "Less than",
            trueDescription = "Apply when battery is at or above this level",
            falseDescription = "Apply when battery is at or below this level",
        ),
    )

    override fun validate(config: Map<String, String>): Boolean {
        val threshold = config[KEY_THRESHOLD_PERCENT]?.toIntOrNull()
        val greaterThan = config[KEY_GREATER_THAN]?.toBooleanStrictOrNull()
        return threshold != null && threshold in 0..100 && greaterThan != null
    }

    override fun create(
        id: String,
        profileId: String,
        enabled: Boolean,
        config: Map<String, String>,
    ): BandProfileTrigger? {
        if (!validate(config)) return null
        return ChargeThreshhold(
            id = id,
            enabled = enabled,
            thresholdPercent = config.getValue(KEY_THRESHOLD_PERCENT).toInt(),
            greaterThan = config.getValue(KEY_GREATER_THAN).toBooleanStrict(),
            profileId = profileId,
        )
    }

    override fun formatSummary(config: Map<String, String>): String {
        val threshold = config[KEY_THRESHOLD_PERCENT] ?: "?"
        val greaterThan = config[KEY_GREATER_THAN]?.toBooleanStrictOrNull() ?: false
        val operator = if (greaterThan) "≥" else "≤"
        return "Battery $operator $threshold%"
    }
}

/** Trigger types available to the app. Add future trigger implementations here. */
val DEFAULT_BAND_PROFILE_TRIGGER_TYPES: List<BandProfileTriggerType> = listOf(
    ChargeThreshholdType,
)
