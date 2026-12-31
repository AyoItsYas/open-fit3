package com.openfit3.notifications

import com.openfit3.platform.SettingsStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single entry point for notification sync settings shared by the settings UI and the
 * notification listener. Every read reloads from [SettingsStorage], so changes made by the
 * UI (or restored settings) take effect on the very next notification callback.
 */
object NotificationSyncSettingsStore {
    private val _updates = MutableStateFlow<NotificationSyncSettings?>(null)
    val updates: StateFlow<NotificationSyncSettings?> = _updates.asStateFlow()

    fun current(storage: SettingsStorage): NotificationSyncSettings =
        NotificationSyncSettings.load(storage).also { _updates.value = it }

    fun save(
        storage: SettingsStorage,
        settings: NotificationSyncSettings,
    ): NotificationSyncSettings {
        NotificationSyncSettings.save(storage, settings)
        _updates.value = settings
        return settings
    }

    fun update(
        storage: SettingsStorage,
        transform: (NotificationSyncSettings) -> NotificationSyncSettings,
    ): NotificationSyncSettings =
        save(storage, transform(current(storage)))
}
