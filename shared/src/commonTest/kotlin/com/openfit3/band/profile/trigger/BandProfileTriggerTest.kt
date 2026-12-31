package com.openfit3.band.profile.trigger

import com.openfit3.database.BandProfileApplyResult
import com.openfit3.database.BandProfileTriggerRow
import com.openfit3.database.BandProfileTriggerStore
import com.openfit3.protocol.codec.BatteryCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class InMemoryBandProfileTriggerStore : BandProfileTriggerStore {
    private val rows = linkedMapOf<String, BandProfileTriggerRow>()

    override fun upsertBandProfileTrigger(row: BandProfileTriggerRow) {
        rows[row.triggerId] = row
    }

    override fun readBandProfileTrigger(triggerId: String): BandProfileTriggerRow? = rows[triggerId]

    override fun listBandProfileTriggers(): List<BandProfileTriggerRow> =
        rows.values.sortedWith(
            compareBy<BandProfileTriggerRow> { it.createdAtMs }.thenBy { it.triggerId },
        )

    override fun deleteBandProfileTrigger(triggerId: String): Boolean =
        rows.remove(triggerId) != null
}

private object TestCustomBatteryType : BandProfileTriggerType {
    override val id: String = "test_battery"
    override val displayName: String = "Test battery trigger"
    override val description: String = "Test-only trigger type"
    override val eventTypes: Set<BandProfileTriggerEventType> =
        setOf(BandProfileTriggerEventType.BATTERY)
    override val configFields: List<BandProfileTriggerConfigField> = listOf(
        BandProfileTriggerConfigField(
            key = "level",
            label = "Level",
            kind = BandProfileTriggerFieldKind.NUMBER,
            minNumber = 0.0,
            maxNumber = 100.0,
            defaultValue = "10",
        ),
    )

    override fun validate(config: Map<String, String>): Boolean {
        val level = config["level"]?.toIntOrNull()
        return level != null && level in 0..100
    }

    override fun create(
        id: String,
        profileId: String,
        enabled: Boolean,
        config: Map<String, String>,
    ): BandProfileTrigger? {
        if (!validate(config)) return null
        val level = config.getValue("level").toInt()
        return object : BandProfileTrigger {
            override val id: String = id
            override val typeId: String = TestCustomBatteryType.id
            override val enabled: Boolean = enabled
            override val profileId: String = profileId
            override fun evaluate(event: BandProfileTriggerEvent): String? =
                (event as? BandProfileTriggerEvent.Battery)
                    ?.reading
                    ?.takeIf { it.percent <= level }
                    ?.let { profileId }
        }
    }

    override fun formatSummary(config: Map<String, String>): String =
        "Battery <= ${config["level"]}%"
}

class BandProfileTriggerTest {
    private fun battery(percent: Int) =
        BandProfileTriggerEvent.Battery(BatteryCodec.Reading(percent, charging = false))

    private fun chargeConfig(threshold: Int, greaterThan: Boolean = false): Map<String, String> =
        mapOf(
            ChargeThreshholdType.KEY_THRESHOLD_PERCENT to threshold.toString(),
            ChargeThreshholdType.KEY_GREATER_THAN to greaterThan.toString(),
        )

    @Test
    fun chargeThresholdFiresOncePerCrossingBelow() {
        val trigger = ChargeThreshhold(
            id = "low",
            enabled = true,
            thresholdPercent = 20,
            greaterThan = false,
            profileId = "low_battery",
        )

        assertNull(trigger.evaluate(battery(50)))
        assertEquals("low_battery", trigger.evaluate(battery(20)))
        assertNull(trigger.evaluate(battery(10)))
        assertNull(trigger.evaluate(battery(5)))
        assertNull(trigger.evaluate(battery(21)))
        assertEquals("low_battery", trigger.evaluate(battery(19)))
    }

    @Test
    fun chargeThresholdFiresOncePerCrossingAbove() {
        val trigger = ChargeThreshhold(
            id = "high",
            enabled = true,
            thresholdPercent = 80,
            greaterThan = true,
            profileId = "charging",
        )

        assertNull(trigger.evaluate(battery(50)))
        assertEquals("charging", trigger.evaluate(battery(80)))
        assertNull(trigger.evaluate(battery(95)))
        assertNull(trigger.evaluate(battery(79)))
        assertEquals("charging", trigger.evaluate(battery(81)))
    }

    @Test
    fun chargeThresholdRespectsEnabledAndConfiguration() {
        val trigger = ChargeThreshhold(
            id = "low",
            enabled = true,
            thresholdPercent = 20,
            greaterThan = false,
            profileId = "low_battery",
        )
        trigger.configure(
            thresholdPercent = 30,
            greaterThan = true,
            profileId = "night",
            enabled = false,
        )

        assertNull(trigger.evaluate(battery(10)))
        assertNull(trigger.evaluate(battery(50)))

        trigger.configure(
            thresholdPercent = 30,
            greaterThan = true,
            profileId = "night",
            enabled = true,
        )
        assertEquals("night", trigger.evaluate(battery(30)))
        assertFailsWith<IllegalArgumentException> { trigger.thresholdPercent = 101 }
    }

    @Test
    fun managerPersistsRegistersDeregistersAndAppliesProfile() {
        val store = InMemoryBandProfileTriggerStore()
        val appliedProfiles = mutableListOf<String>()
        val manager = BandProfileTriggerManager(
            store = store,
            applyProfile = { profileId ->
                appliedProfiles += profileId
                BandProfileApplyResult(success = true)
            },
            nowMillis = { 1_000L },
            generateId = { "trigger_test" },
        )

        val definition = manager.listAvailableTriggers().single()
        assertEquals(ChargeThreshholdType.id, definition.typeId)
        assertEquals(2, definition.configFields.size)

        val registered = assertNotNull(
            manager.registerTrigger(
                typeId = ChargeThreshholdType.id,
                profileId = "battery_saver",
                config = chargeConfig(15),
            ),
        )
        assertEquals("trigger_test", registered.triggerId)
        assertEquals("15", registered.config[ChargeThreshholdType.KEY_THRESHOLD_PERCENT])
        assertEquals("false", registered.config[ChargeThreshholdType.KEY_GREATER_THAN])
        assertEquals("Battery ≤ 15%", registered.summary)
        assertEquals(1, store.listBandProfileTriggers().size)
        assertEquals(registered, manager.listTriggers().single())

        // A fresh manager reloads persisted registrations from the store.
        val reloaded = BandProfileTriggerManager(
            store = store,
            applyProfile = { BandProfileApplyResult(success = true) },
        )
        assertEquals(registered, reloaded.listTriggers().single())

        assertTrue(manager.onEvent(battery(50)).isEmpty())
        val firings = manager.onEvent(battery(15))
        assertEquals(1, firings.size)
        assertEquals("battery_saver", firings.single().profileId)
        assertTrue(firings.single().result.success)
        assertEquals(listOf("battery_saver"), appliedProfiles)

        assertTrue(manager.onEvent(battery(10)).isEmpty())
        assertTrue(manager.unregisterTrigger("trigger_test"))
        assertTrue(store.listBandProfileTriggers().isEmpty())
        assertNull(manager.getTrigger("trigger_test"))
        assertTrue(manager.onEvent(battery(5)).isEmpty())
    }

    @Test
    fun managerSupportsCustomTriggerTypesWithoutChanges() {
        val store = InMemoryBandProfileTriggerStore()
        val appliedProfiles = mutableListOf<String>()
        val manager = BandProfileTriggerManager(
            store = store,
            applyProfile = { profileId ->
                appliedProfiles += profileId
                BandProfileApplyResult(success = true)
            },
            triggerTypes = listOf(TestCustomBatteryType),
            nowMillis = { 1_000L },
            generateId = { "custom_test" },
        )

        assertEquals(TestCustomBatteryType.id, manager.listAvailableTriggers().single().typeId)
        val registered = assertNotNull(
            manager.registerTrigger(
                typeId = TestCustomBatteryType.id,
                profileId = "custom_profile",
                config = mapOf("level" to "25"),
            ),
        )
        assertEquals("Battery <= 25%", registered.summary)
        assertEquals(listOf("custom_profile"), manager.onEvent(battery(20)).map { it.profileId })
        assertEquals(listOf("custom_profile"), appliedProfiles)
        assertTrue(manager.unregisterTrigger("custom_test"))
        assertTrue(store.listBandProfileTriggers().isEmpty())
    }

    @Test
    fun managerSkipsApplyingProfileThatIsAlreadyActive() {
        val store = InMemoryBandProfileTriggerStore()
        val appliedProfiles = mutableListOf<String>()
        var activeProfileId: String? = "battery_saver"
        val manager = BandProfileTriggerManager(
            store = store,
            applyProfile = { profileId ->
                appliedProfiles += profileId
                BandProfileApplyResult(success = true)
            },
            activeProfileId = { activeProfileId },
            nowMillis = { 1_000L },
            generateId = { "trigger_test" },
        )
        manager.registerTrigger(
            typeId = ChargeThreshholdType.id,
            profileId = "battery_saver",
            config = chargeConfig(15),
        )

        assertTrue(manager.onEvent(battery(10)).isEmpty())
        assertTrue(appliedProfiles.isEmpty())

        activeProfileId = "default"
        assertTrue(manager.onEvent(battery(50)).isEmpty())
        val firing = manager.onEvent(battery(5)).single()
        assertEquals("battery_saver", firing.profileId)
        assertEquals(listOf("battery_saver"), appliedProfiles)
    }

    @Test
    fun managerRejectsInvalidTriggerConfigurations() {
        val store = InMemoryBandProfileTriggerStore()
        val manager = BandProfileTriggerManager(
            store = store,
            applyProfile = { BandProfileApplyResult(success = true) },
            nowMillis = { 1_000L },
        )

        assertNull(
            manager.registerTrigger(
                typeId = "unknown",
                profileId = "default",
                config = chargeConfig(20),
            ),
        )
        assertNull(
            manager.registerTrigger(
                typeId = ChargeThreshholdType.id,
                profileId = " ",
                config = chargeConfig(20),
            ),
        )
        assertNull(
            manager.registerTrigger(
                typeId = ChargeThreshholdType.id,
                profileId = "default",
                config = chargeConfig(101),
            ),
        )
        assertNull(
            manager.registerTrigger(
                typeId = ChargeThreshholdType.id,
                profileId = "default",
                config = mapOf(
                    ChargeThreshholdType.KEY_THRESHOLD_PERCENT to "20",
                    ChargeThreshholdType.KEY_GREATER_THAN to "maybe",
                ),
            ),
        )
        assertTrue(store.listBandProfileTriggers().isEmpty())
    }

    @Test
    fun managerReportsApplyFailureWithoutThrowing() {
        val store = InMemoryBandProfileTriggerStore()
        val manager = BandProfileTriggerManager(
            store = store,
            applyProfile = { throw IllegalStateException("Watch not connected") },
            nowMillis = { 1_000L },
            generateId = { "trigger_test" },
        )
        manager.registerTrigger(
            typeId = ChargeThreshholdType.id,
            profileId = "battery_saver",
            config = chargeConfig(15),
        )

        val firing = manager.onEvent(battery(10)).single()
        assertEquals("battery_saver", firing.profileId)
        assertEquals(false, firing.result.success)
        assertEquals("Watch not connected", firing.result.error)
    }
}
