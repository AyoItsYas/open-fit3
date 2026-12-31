package com.openfit3.notifications

import com.openfit3.platform.SettingsStorage
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationSyncSettingsTest {
    @Test
    fun allAppsEnabledBypassesDisabledAppFiltering() {
        val settings = NotificationSyncSettings(
            enabled = true,
            allAppsEnabled = true,
            disabledApps = setOf("org.adaway"),
        )
        assertTrue(settings.shouldSync("org.adaway", "default"))
        assertTrue(settings.shouldSync("com.whatsapp", "messages"))
    }

    @Test
    fun disabledAppIsFilteredWhenAllAppsDisabled() {
        val settings = NotificationSyncSettings(
            enabled = true,
            allAppsEnabled = false,
            disabledApps = setOf("org.adaway"),
        )
        assertFalse(settings.shouldSync("org.adaway", "default"))
        assertTrue(settings.shouldSync("com.whatsapp", "messages"))
    }

    @Test
    fun masterToggleAndAppSelectionFilterApply() {
        assertFalse(NotificationSyncSettings(enabled = false).shouldSync("com.whatsapp"))
        val settings = NotificationSyncSettings(
            enabled = true,
            allAppsEnabled = false,
            disabledApps = setOf("org.adaway"),
        )
        assertTrue(settings.shouldSync("com.whatsapp", "messages"))
        assertFalse(settings.shouldSync("org.adaway", "default"))
    }

    @Test
    fun storeChangesAreImmediatelyVisibleToTheHandler() {
        val storage = InMemorySettingsStorage()
        NotificationSyncSettingsStore.save(
            storage,
            NotificationSyncSettings(enabled = true, allAppsEnabled = true),
        )
        assertTrue(NotificationSyncSettingsStore.current(storage).shouldSync("com.whatsapp"))

        NotificationSyncSettingsStore.update(storage) {
            it.copy(enabled = false)
        }
        val refreshed = NotificationSyncSettingsStore.current(storage)
        assertFalse(refreshed.enabled)
        assertFalse(refreshed.shouldSync("com.whatsapp"))
    }

    private class InMemorySettingsStorage : SettingsStorage {
        private val values = mutableMapOf<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) {
            values[key] = value
        }
    }
}
