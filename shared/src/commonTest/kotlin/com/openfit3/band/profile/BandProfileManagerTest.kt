package com.openfit3.band.profile

import com.openfit3.band.BandCommandBindings
import com.openfit3.band.BandSetting
import com.openfit3.database.BAND_PROFILE_DEFAULT_ID
import com.openfit3.database.BAND_PROFILE_SETTINGS
import com.openfit3.database.BandProfileNotificationSettings
import com.openfit3.database.BandProfileRow
import com.openfit3.database.BandProfileStore
import com.openfit3.notifications.NotificationSyncSettings
import com.openfit3.protocol.codec.SettingsCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class InMemoryBandProfileStore : BandProfileStore {
    private val rows = linkedMapOf<String, BandProfileRow>()

    override fun upsertBandProfile(row: BandProfileRow) {
        rows[row.profileId] = row
    }

    override fun readBandProfile(profileId: String): BandProfileRow? = rows[profileId]

    override fun listBandProfiles(): List<BandProfileRow> =
        rows.values.sortedWith(
            compareByDescending<BandProfileRow> { it.isDefault }.thenBy { it.profileId },
        )

    override fun deleteBandProfile(profileId: String): Boolean =
        rows.remove(profileId) != null
}

private class RecordingBindings : BandCommandBindings {
    val applied = mutableListOf<Pair<BandSetting, Boolean>>()

    override fun sendPacket(packet: ByteArray) = Unit
    override fun applySetting(setting: BandSetting, enabled: Boolean) {
        applied += setting to enabled
    }
    override fun setSleepMode(enabled: Boolean) = Unit
    override fun setDndState(enabled: Boolean) = Unit
    override fun setNotificationMutePhoneNotifications(enabled: Boolean) = Unit
    override fun setNotificationScreenOffOnly(enabled: Boolean) = Unit
    override fun syncQuickMessages(quickResponses: List<String>, callRejectMessages: List<String>) = Unit
    override fun syncTime() = Unit
    override fun syncWatchFaces() = Unit
    override fun setCurrentWatchFace(faceId: Int, sampler: Int) = Unit
    override fun deleteWatchFace(faceId: Int, sampler: Int) = Unit
    override fun installWatchFaceFromFile(faceId: Int, sampler: Int, filePath: String) = Unit
    override fun reorderWatchFaces(orderedFaces: List<com.openfit3.protocol.codec.WatchFaceCodec.FaceRef>) =
        Unit
}

class BandProfileManagerTest {
    private fun subsystem(
        store: InMemoryBandProfileStore,
        bindings: RecordingBindings = RecordingBindings(),
        settings: () -> SettingsCodec.State = {
            SettingsCodec.State(
                brightness = 77,
                autoBrightness = true,
                alwaysOnDisplay = true,
                raiseToWake = false,
                rightWrist = true,
            )
        },
        notifications: () -> NotificationSyncSettings = { NotificationSyncSettings() },
        applyNotifications: (NotificationSyncSettings) -> Unit = {},
        activeProfileId: () -> String? = { null },
        setActiveProfileId: (String?) -> Unit = {},
        connected: Boolean = true,
    ) = BandProfileManager(
        profiles = store,
        commands = bindings,
        currentSettings = settings,
        currentNotificationSettings = notifications,
        applyNotificationSettings = applyNotifications,
        canApply = { connected },
        activeProfileId = activeProfileId,
        setActiveProfileId = setActiveProfileId,
        nowMillis = { 1_000L },
    )

    @Test
    fun defaultProfileIsCreatedWhitelistedAndProtected() {
        val store = InMemoryBandProfileStore()
        val system = subsystem(store)

        val profiles = system.listProfiles()
        assertEquals(1, profiles.size)
        assertTrue(profiles.single().isDefault)
        assertEquals(BAND_PROFILE_DEFAULT_ID, profiles.single().profileId)

        val default = assertNotNull(system.getProfile(BAND_PROFILE_DEFAULT_ID))
        assertEquals(
            setOf(
                BandSetting.AUTO_BRIGHTNESS,
                BandSetting.ALWAYS_ON_DISPLAY,
                BandSetting.RIGHT_WRIST,
            ),
            default.settings.filterValues { it }.keys,
        )
        assertTrue(default.settings.keys.all { it in BAND_PROFILE_SETTINGS })
        assertFalse(system.deleteProfile(BAND_PROFILE_DEFAULT_ID))
    }

    @Test
    fun createRenameDeleteAndApplyProfile() {
        val store = InMemoryBandProfileStore()
        val bindings = RecordingBindings()
        val system = subsystem(store, bindings)

        val work = assertNotNull(
            system.createProfile(
                name = "Work",
                description = "Focus mode",
                settings = mapOf(
                    BandSetting.RIGHT_WRIST to true,
                    BandSetting.AUTO_BRIGHTNESS to true,
                    BandSetting.ALWAYS_ON_DISPLAY to false,
                ),
            ),
        )
        assertFalse(work.isDefault)
        assertEquals("Focus mode", work.description)
        assertEquals(2, system.listProfiles().size)

        val renamed = assertNotNull(system.renameProfile(work.profileId, "Office"))
        assertEquals("Office", renamed.name)

        val result = system.applyProfile(work.profileId)
        assertTrue(result.success)
        assertEquals(
            listOf(BandSetting.ALWAYS_ON_DISPLAY to false),
            bindings.applied,
        )
        assertEquals(BAND_PROFILE_SETTINGS.size - 1, result.skipped.size)
        assertTrue(result.failed.isEmpty())

        // Re-applying when current state already matches sends nothing.
        bindings.applied.clear()
        val unchangedState = SettingsCodec.State(
            autoBrightness = true,
            alwaysOnDisplay = false,
            rightWrist = true,
        )
        val unchanged = subsystem(store, bindings, settings = { unchangedState })
        val again = unchanged.applyProfile(work.profileId)
        assertTrue(again.success)
        assertTrue(bindings.applied.isEmpty())
        assertEquals(BAND_PROFILE_SETTINGS.size, again.skipped.size)

        assertTrue(system.deleteProfile(work.profileId))
        assertNull(system.getProfile(work.profileId))
        assertEquals(1, system.listProfiles().size)
    }

    @Test
    fun partialProfileSkipsMissingSettingsAndReportsDisconnected() {
        val store = InMemoryBandProfileStore()
        val bindings = RecordingBindings()
        val system = subsystem(store, bindings)
        assertNotNull(system.ensureDefaultProfile())
        store.upsertBandProfile(
            BandProfileRow(
                profileId = "partial",
                name = "Partial",
                isDefault = false,
                autoBrightness = false,
                createdAtMs = 1L,
                updatedAtMs = 1L,
            ),
        )
        val result = system.applyProfile("partial")
        assertTrue(result.success)
        assertEquals(listOf(BandSetting.AUTO_BRIGHTNESS to false), bindings.applied)
        assertEquals(BAND_PROFILE_SETTINGS.size - 1, result.skipped.size)

        val disconnected = subsystem(store, RecordingBindings(), connected = false)
        val failed = disconnected.applyProfile("partial")
        assertFalse(failed.success)
        assertEquals("Watch not connected", failed.error)
        assertTrue(failed.applied.isEmpty())
    }

    @Test
    fun updateProfileSettingsReplacesWhitelistedValues() {
        val store = InMemoryBandProfileStore()
        val system = subsystem(store)
        val profile = assertNotNull(
            system.createProfile("Work", settings = mapOf(BandSetting.AUTO_BRIGHTNESS to true)),
        )
        val updated = assertNotNull(
            system.updateProfileSettings(
                profile.profileId,
                mapOf(
                    BandSetting.THEATRE_MODE to true,
                    BandSetting.BUTTON_ON_RIGHT to false,
                ),
            ),
        )
        assertEquals(
            mapOf(
                BandSetting.THEATRE_MODE to true,
                BandSetting.BUTTON_ON_RIGHT to false,
            ),
            updated.settings,
        )
    }

    @Test
    fun activeProfileIsTrackedOnApplyAndClearedWhenDeleted() {
        val store = InMemoryBandProfileStore()
        var active: String? = null
        val system = subsystem(
            store = store,
            activeProfileId = { active },
            setActiveProfileId = { active = it },
        )
        val work = assertNotNull(
            system.createProfile("Work", settings = mapOf(BandSetting.AUTO_BRIGHTNESS to false)),
        )
        assertNull(active)
        assertTrue(system.applyProfile(work.profileId).success)
        assertEquals(work.profileId, active)
        assertTrue(system.deleteProfile(work.profileId))
        assertNull(active)
    }

    @Test
    fun notificationSettingsAreWhitelistedCapturedAndApplied() {
        val store = InMemoryBandProfileStore()
        val bindings = RecordingBindings()
        val currentNotifications = NotificationSyncSettings(
            enabled = false,
            allAppsEnabled = true,
            screenOffOnly = false,
            mutePhoneNotifications = false,
            disabledApps = setOf("com.example.a"),
        )
        var appliedNotifications: NotificationSyncSettings? = null
        val system = subsystem(
            store = store,
            bindings = bindings,
            notifications = { currentNotifications },
            applyNotifications = { appliedNotifications = it },
        )

        val profile = assertNotNull(
            system.createProfile(
                name = "Night",
                notificationSettings = BandProfileNotificationSettings(
                    enabled = true,
                    allAppsEnabled = false,
                    screenOffOnly = true,
                    mutePhoneNotifications = true,
                    disabledApps = setOf("com.example.b", "com.example.a"),
                ),
            ),
        )
        assertEquals(
            BandProfileNotificationSettings(
                enabled = true,
                allAppsEnabled = false,
                screenOffOnly = true,
                mutePhoneNotifications = true,
                disabledApps = setOf("com.example.a", "com.example.b"),
            ),
            profile.notificationSettings,
        )

        val result = system.applyProfile(profile.profileId)
        assertTrue(result.success)
        assertEquals(
            setOf(
                "enabled",
                "allAppsEnabled",
                "screenOffOnly",
                "mutePhoneNotifications",
                "disabledApps",
            ),
            result.appliedNotificationSettings.toSet(),
        )
        assertEquals(
            NotificationSyncSettings(
                enabled = true,
                allAppsEnabled = false,
                screenOffOnly = true,
                mutePhoneNotifications = true,
                disabledApps = setOf("com.example.a", "com.example.b"),
            ),
            appliedNotifications,
        )

        // Matching notification state does not apply again.
        var current = NotificationSyncSettings(
            enabled = true,
            allAppsEnabled = false,
            screenOffOnly = true,
            mutePhoneNotifications = true,
            disabledApps = setOf("com.example.a", "com.example.b"),
        )
        var reapplyCount = 0
        val unchanged = subsystem(
            store = store,
            bindings = bindings,
            notifications = { current },
            applyNotifications = {
                reapplyCount++
                current = it
            },
        )
        val again = unchanged.applyProfile(profile.profileId)
        assertTrue(again.success)
        assertEquals(0, reapplyCount)
        assertTrue(again.appliedNotificationSettings.isEmpty())
        assertEquals(5, again.skippedNotificationSettings.size)
    }
}
