package com.openfit3.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.openfit3.platform.getSettingsStorage
import com.openfit3.ui.components.KeyedCarousel
import com.openfit3.ui.components.NotificationAppList
import com.openfit3.ui.components.QuickRepliesEditor
import com.openfit3.ui.components.SettingsSectionHeader
import com.openfit3.ui.components.SettingsToggleRow
import com.openfit3.ui.components.rememberWatchFacePreview
import com.openfit3.ui.format.formatWatchFaceTitle
import com.openfit3.bluetooth.Fit3ControllerState
import com.openfit3.notifications.NotificationAppOption
import com.openfit3.notifications.NotificationSyncSettings
import com.openfit3.notifications.NotificationSyncSettingsStore
import com.openfit3.notifications.hasNotificationAccess
import com.openfit3.notifications.hasNotificationPermission
import com.openfit3.notifications.loadNotificationApps
import com.openfit3.notifications.requestNotificationAccess
import com.openfit3.notifications.requestNotificationPermission
import com.openfit3.notifications.setNotificationSyncActive
import com.openfit3.band.profile.listBandProfiles
import com.openfit3.band.profile.applyBandProfile
import com.openfit3.band.profile.deleteBandProfile
import com.openfit3.band.profile.trigger.listBandProfileTriggers
import com.openfit3.band.profile.trigger.listAvailableBandProfileTriggers
import com.openfit3.band.profile.trigger.unregisterBandProfileTrigger
import com.openfit3.band.BandSetting
import com.openfit3.band.BandSettingGroup
import com.openfit3.band.getBandCommandBindings
import com.openfit3.band.getBandPhoneModeSync
import com.openfit3.band.profile.applyBandProfile
import com.openfit3.band.profile.createBandProfile
import com.openfit3.band.profile.deleteBandProfile
import com.openfit3.band.profile.listBandProfiles
import com.openfit3.band.profile.updateBandProfileSettings
import com.openfit3.band.profile.trigger.BandProfileTriggerConfigField
import com.openfit3.band.profile.trigger.BandProfileTriggerDefinition
import com.openfit3.band.profile.trigger.BandProfileTriggerFieldKind
import com.openfit3.band.profile.trigger.BandProfileTriggerRegistration
import com.openfit3.band.profile.trigger.listAvailableBandProfileTriggers
import com.openfit3.band.profile.trigger.listBandProfileTriggers
import com.openfit3.band.profile.trigger.registerBandProfileTrigger
import com.openfit3.band.profile.trigger.unregisterBandProfileTrigger
import com.openfit3.band.watchface.getWatchFacePhoneStore
import com.openfit3.database.BAND_PROFILE_DEFAULT_DESCRIPTION
import com.openfit3.database.BAND_PROFILE_DEFAULT_ID
import com.openfit3.database.BandProfileSummary
import com.openfit3.database.captureBandProfileNotificationSettings
import com.openfit3.database.captureBandProfileSettings
import com.openfit3.onboarding.hasCallOnboardingPermissions
import com.openfit3.onboarding.requestCallOnboardingPermissions
import com.openfit3.protocol.codec.QuickMessageCodec
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.protocol.codec.WatchFaceCodec
import com.openfit3.band.QuickMessageSettings
import com.openfit3.ui.theme.OpenFitTheme
import com.openfit3.ui.theme.ThemeMode
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BandSettingsScreen(
    state: Fit3ControllerState,
    onSendSettings: (ByteArray) -> Unit,
    quickResponses: List<String> = QuickMessageCodec.DEFAULT_QUICK_RESPONSES,
    callRejectMessages: List<String> = QuickMessageCodec.DEFAULT_CALL_REJECT_MESSAGES,
    onSaveQuickMessages: (List<String>, List<String>) -> Unit = { _, _ -> },
    onOpenWatchFaceStore: () -> Unit = {},
    onSelectWatchFace: (Int, Int) -> Unit = { _, _ -> },
    onReorderWatchFaces: (List<WatchFaceCodec.FaceRef>) -> Unit = {},
    onDeleteWatchFace: (Int, Int) -> Unit = { _, _ -> },
    showBackButton: Boolean,
    onBack: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                expandedHeight = 56.dp,
                title = { Text("Band settings") },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        val settings = state.settings
        val enabled = state.connected && state.sapReady
        val storage = remember { getSettingsStorage() }
        var syncSettings by remember {
            mutableStateOf(NotificationSyncSettingsStore.current(storage))
        }
        val storedSyncSettings by NotificationSyncSettingsStore.updates.collectAsState()
        LaunchedEffect(storedSyncSettings) {
            storedSyncSettings?.let { syncSettings = it }
        }
        val updateSyncSettings: (NotificationSyncSettings) -> Unit = { updated ->
            syncSettings = NotificationSyncSettingsStore.save(storage, updated)
        }
        var notificationApps by remember { mutableStateOf<List<NotificationAppOption>>(emptyList()) }
        var appsLoading by remember { mutableStateOf(false) }
        var callPermissionsGranted by remember { mutableStateOf(hasCallOnboardingPermissions()) }
        var editedQuickResponses by remember { mutableStateOf(quickResponses) }
        var editedCallRejectMessages by remember { mutableStateOf(callRejectMessages) }
        var quickRepliesMessage by remember { mutableStateOf<String?>(null) }
        var quickRepliesError by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(Unit) {
            if (notificationApps.isEmpty()) {
                appsLoading = true
                notificationApps = loadNotificationApps()
                appsLoading = false
            }
        }
        LaunchedEffect(Unit) {
            while (true) {
                callPermissionsGranted = hasCallOnboardingPermissions()
                delay(600)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
        ) {
            WatchFacesSection(
                state = state,
                onOpenWatchFaceStore = onOpenWatchFaceStore,
                onSelectWatchFace = onSelectWatchFace,
                onReorderWatchFaces = onReorderWatchFaces,
                onDeleteWatchFace = onDeleteWatchFace,
            )

            ProfilesSection(
                state = state,
                enabled = enabled,
                notificationSettings = syncSettings,
            )

            if (!enabled) {
                Text(
                    text = "Connect to your watch to change band settings",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }

            BandSettingGroup.entries.forEach { group ->
                SettingsSectionHeader(group.title)
                BandSetting.inGroup(group).forEach { setting ->
                    SettingsToggleRow(
                        title = setting.label,
                        description = setting.description,
                        checked = setting.isEnabled(settings),
                        enabled = enabled,
                        onCheckedChange = { onSendSettings(setting.packet(it)) },
                    )
                }
            }

            SettingsSectionHeader("Quick replies")

            QuickRepliesEditor(
                quickResponses = editedQuickResponses,
                onQuickResponsesChange = {
                    editedQuickResponses = it
                    quickRepliesMessage = null
                    quickRepliesError = null
                },
                callRejectMessages = editedCallRejectMessages,
                onCallRejectMessagesChange = {
                    editedCallRejectMessages = it
                    quickRepliesMessage = null
                    quickRepliesError = null
                },
                connected = enabled,
                statusMessage = quickRepliesMessage,
                errorMessage = quickRepliesError,
                onSave = {
                    val cleanedQuick = QuickMessageSettings.sanitizeQuickResponses(editedQuickResponses)
                    val cleanedReject = QuickMessageSettings.sanitizeCallRejectMessages(editedCallRejectMessages)
                    if (cleanedQuick.isEmpty() || cleanedReject.isEmpty()) {
                        quickRepliesError = "Add at least one quick reply and one call decline message."
                    } else {
                        editedQuickResponses = cleanedQuick
                        editedCallRejectMessages = cleanedReject
                        onSaveQuickMessages(cleanedQuick, cleanedReject)
                        quickRepliesError = null
                        quickRepliesMessage = if (enabled) {
                            "Quick replies saved and synced to watch"
                        } else {
                            "Quick replies saved; reconnect watch to sync"
                        }
                    }
                },
            )

            SettingsSectionHeader("Phone calls")

            CallPermissionsRow(
                granted = callPermissionsGranted,
                onRequest = ::requestCallOnboardingPermissions,
            )

            SettingsSectionHeader("Notifications")

            SettingsToggleRow(
                title = "Push notifications to band",
                description = "Mirror phone notifications on your watch",
                checked = syncSettings.enabled,
                enabled = true,
                onCheckedChange = { checked ->
                    updateSyncSettings(syncSettings.copy(enabled = checked))
                    setNotificationSyncActive(checked)
                    if (checked) {
                        var prompted = false
                        if (!hasNotificationPermission()) {
                            requestNotificationPermission()
                            prompted = true
                        }
                        if (!hasNotificationAccess()) {
                            requestNotificationAccess()
                            prompted = true
                        }
                        if (!prompted && !getBandPhoneModeSync().hasDndAccess()) {
                            getBandPhoneModeSync().requestDndAccess()
                        }
                    }
                },
            )
            SettingsToggleRow(
                title = "Only when phone is not in use",
                description = "Only mirror notifications while the screen is off",
                checked = syncSettings.screenOffOnly,
                enabled = syncSettings.enabled,
                onCheckedChange = { checked ->
                    updateSyncSettings(syncSettings.copy(screenOffOnly = checked))
                    getBandCommandBindings().setNotificationScreenOffOnly(checked)
                },
            )
            SettingsToggleRow(
                title = "Mute notifications on the phone",
                description = "Silence phone notifications when delivered to the watch",
                checked = syncSettings.mutePhoneNotifications,
                enabled = syncSettings.enabled,
                onCheckedChange = { checked ->
                    updateSyncSettings(syncSettings.copy(mutePhoneNotifications = checked))
                    getBandCommandBindings().setNotificationMutePhoneNotifications(checked)
                },
            )
            SettingsToggleRow(
                title = "Push all app notifications",
                description = if (syncSettings.allAppsEnabled) {
                    "Send notifications from every installed app"
                } else {
                    "Choose which apps to send"
                },
                checked = syncSettings.allAppsEnabled,
                enabled = syncSettings.enabled,
                onCheckedChange = { checked ->
                    updateSyncSettings(syncSettings.copy(allAppsEnabled = checked))
                },
            )

            NotificationAppList(
                apps = notificationApps,
                loading = appsLoading,
                enabled = syncSettings.enabled && !syncSettings.allAppsEnabled,
                disabledApps = syncSettings.disabledApps,
                onAppCheckedChange = { packageName, checked ->
                    updateSyncSettings(syncSettings.withAppEnabled(packageName, checked))
                },
            )
        }
    }
}

@Composable
private fun ProfilesSection(
    state: Fit3ControllerState,
    enabled: Boolean,
    notificationSettings: NotificationSyncSettings,
) {
    var profiles by remember { mutableStateOf<List<BandProfileSummary>>(emptyList()) }
    var triggers by remember { mutableStateOf<List<BandProfileTriggerRegistration>>(emptyList()) }
    var availableTriggers by remember {
        mutableStateOf<List<BandProfileTriggerDefinition>>(emptyList())
    }
    var message by remember { mutableStateOf<String?>(null) }
    var showAddProfileDialog by remember { mutableStateOf(false) }
    var newProfileName by remember { mutableStateOf("") }
    var newProfileDescription by remember { mutableStateOf("") }
    var showRegisterTriggerDialog by remember { mutableStateOf(false) }
    var selectedTriggerTypeId by remember { mutableStateOf("") }
    var selectedTriggerProfileId by remember { mutableStateOf(BAND_PROFILE_DEFAULT_ID) }
    var triggerConfigValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var triggerProfileMenuExpanded by remember { mutableStateOf(false) }

    fun defaultsFor(definition: BandProfileTriggerDefinition?): Map<String, String> =
        definition?.configFields.orEmpty()
            .associate { field -> field.key to (field.defaultValue ?: "") }

    fun openRegisterTriggerDialog() {
        val firstDefinition = availableTriggers.firstOrNull()
        val defaultProfile = profiles.firstOrNull { it.isDefault } ?: profiles.firstOrNull()
        selectedTriggerTypeId = firstDefinition?.typeId.orEmpty()
        selectedTriggerProfileId = defaultProfile?.profileId ?: BAND_PROFILE_DEFAULT_ID
        triggerConfigValues = defaultsFor(firstDefinition)
        triggerProfileMenuExpanded = false
        showRegisterTriggerDialog = true
    }

    fun refresh() {
        profiles = runCatching { listBandProfiles() }.getOrDefault(profiles)
        triggers = runCatching { listBandProfileTriggers() }.getOrDefault(triggers)
        availableTriggers = runCatching { listAvailableBandProfileTriggers() }
            .getOrDefault(availableTriggers)
    }

    LaunchedEffect(Unit) {
        refresh()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Profiles",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = {
                newProfileName = ""
                newProfileDescription = ""
                showAddProfileDialog = true
            },
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "Add profile",
            )
        }
    }

    message?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
        )
    }

    profiles.forEach { profile ->
        val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
        val saveCircleColor = if (isDarkTheme) Color.White else Color.Black
        val saveIconColor = if (isDarkTheme) Color.Black else Color.White
        val deleteCircleColor = MaterialTheme.colorScheme.errorContainer
        val deleteIconColor = MaterialTheme.colorScheme.error
        val description = profile.description?.takeIf { it.isNotBlank() }
            ?: if (profile.isDefault) BAND_PROFILE_DEFAULT_DESCRIPTION else null
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    val loaded = runCatching { applyBandProfile(profile.profileId) }.getOrNull()
                    message = when {
                        loaded == null -> "Could not load ${profile.name}"
                        loaded.success -> "Loaded ${profile.name}"
                        loaded.error != null -> loaded.error
                        else -> "Failed to load ${profile.name}"
                    }
                }
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (description != null) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!profile.isDefault) {
                    ProfileCircleButton(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete ${profile.name}",
                        circleColor = deleteCircleColor,
                        iconColor = deleteIconColor,
                        onClick = {
                            val deleted = runCatching {
                                deleteBandProfile(profile.profileId)
                            }.getOrDefault(false)
                            refresh()
                            message = if (deleted) {
                                "Deleted ${profile.name}"
                            } else {
                                "Could not delete ${profile.name}"
                            }
                        },
                    )
                }
                ProfileCircleButton(
                    imageVector = Icons.Default.Download,
                    contentDescription = "Save current settings to ${profile.name}",
                    circleColor = saveCircleColor,
                    iconColor = saveIconColor,
                    enabled = enabled,
                    onClick = {
                        val updated = runCatching {
                            updateBandProfileSettings(
                                profile.profileId,
                                captureBandProfileSettings(state.settings),
                                captureBandProfileNotificationSettings(notificationSettings),
                            )
                        }.getOrNull()
                        if (updated != null) {
                            refresh()
                            message = "Saved current settings to ${updated.name}"
                        } else {
                            message = "Could not save ${profile.name}"
                        }
                    },
                )
            }
        }
    }

    triggers.forEach { trigger ->
        val profileName = profiles.firstOrNull { it.profileId == trigger.profileId }?.name
            ?: trigger.profileId
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = trigger.typeName,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = "${trigger.summary} → $profileName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val deleteCircleColor = MaterialTheme.colorScheme.errorContainer
            val deleteIconColor = MaterialTheme.colorScheme.error
            ProfileCircleButton(
                imageVector = Icons.Default.Delete,
                contentDescription = "Deregister trigger",
                circleColor = deleteCircleColor,
                iconColor = deleteIconColor,
                onClick = {
                    val removed = runCatching {
                        unregisterBandProfileTrigger(trigger.triggerId)
                    }.getOrDefault(false)
                    refresh()
                    message = if (removed) {
                        "Deregistered trigger"
                    } else {
                        "Could not deregister trigger"
                    }
                },
            )
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { openRegisterTriggerDialog() }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Register trigger",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "Automatically apply a band profile from watch events",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = "Register trigger",
            tint = MaterialTheme.colorScheme.primary,
        )
    }

    if (showAddProfileDialog) {
        AlertDialog(
            onDismissRequest = { showAddProfileDialog = false },
            title = { Text("New profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newProfileName,
                        onValueChange = { newProfileName = it },
                        label = { Text("Profile name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newProfileDescription,
                        onValueChange = { newProfileDescription = it },
                        label = { Text("Description") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = newProfileName.trim()
                        if (cleaned.isNotEmpty()) {
                            val created = runCatching {
                                createBandProfile(
                                    cleaned,
                                    newProfileDescription.trim().ifBlank { null },
                                    captureBandProfileSettings(state.settings),
                                    captureBandProfileNotificationSettings(notificationSettings),
                                )
                            }.getOrNull()
                            if (created != null) {
                                refresh()
                                message = "Created ${created.name}"
                            } else {
                                message = "Could not create profile"
                            }
                            showAddProfileDialog = false
                        }
                    },
                    enabled = newProfileName.isNotBlank(),
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddProfileDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showRegisterTriggerDialog) {
        val selectedDefinition = availableTriggers.firstOrNull {
            it.typeId == selectedTriggerTypeId
        }
        val canRegister = availableTriggers.isNotEmpty() &&
            selectedDefinition != null &&
            selectedTriggerProfileId.isNotBlank() &&
            selectedDefinition.isConfigValid(triggerConfigValues)
        AlertDialog(
            onDismissRequest = { showRegisterTriggerDialog = false },
            title = { Text("Register trigger") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Trigger",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    availableTriggers.forEach { definition ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedTriggerTypeId = definition.typeId
                                    triggerConfigValues = defaultsFor(definition)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedTriggerTypeId == definition.typeId,
                                onClick = {
                                    selectedTriggerTypeId = definition.typeId
                                    triggerConfigValues = defaultsFor(definition)
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = definition.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = definition.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Text(
                        text = "Profile",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { triggerProfileMenuExpanded = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val selectedName = profiles.firstOrNull {
                                it.profileId == selectedTriggerProfileId
                            }?.name ?: "Select profile"
                            Text(selectedName)
                        }
                        DropdownMenu(
                            expanded = triggerProfileMenuExpanded,
                            onDismissRequest = { triggerProfileMenuExpanded = false },
                        ) {
                            profiles.forEach { profile ->
                                DropdownMenuItem(
                                    text = { Text(profile.name) },
                                    onClick = {
                                        selectedTriggerProfileId = profile.profileId
                                        triggerProfileMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }

                    selectedDefinition?.configFields?.forEach { field ->
                        TriggerConfigFieldInput(
                            field = field,
                            value = triggerConfigValues[field.key].orEmpty(),
                            onValueChange = { newValue ->
                                triggerConfigValues = triggerConfigValues + (field.key to newValue)
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val registered = runCatching {
                            registerBandProfileTrigger(
                                typeId = selectedTriggerTypeId,
                                profileId = selectedTriggerProfileId,
                                config = triggerConfigValues,
                            )
                        }.getOrNull()
                        if (registered != null) {
                            refresh()
                            message = "Registered trigger"
                        } else {
                            message = "Could not register trigger"
                        }
                        showRegisterTriggerDialog = false
                    },
                    enabled = canRegister,
                ) {
                    Text("Register")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRegisterTriggerDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun TriggerConfigFieldInput(
    field: BandProfileTriggerConfigField,
    value: String,
    onValueChange: (String) -> Unit,
) {
    when (field.kind) {
        BandProfileTriggerFieldKind.NUMBER -> OutlinedTextField(
            value = value,
            onValueChange = { newValue ->
                if (newValue.matches(Regex("-?\\d*(\\.\\d*)?"))) {
                    onValueChange(newValue)
                }
            },
            label = { Text(field.label) },
            supportingText = field.description?.let { description ->
                { Text(description) }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        BandProfileTriggerFieldKind.TEXT -> OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(field.label) },
            supportingText = field.description?.let { description ->
                { Text(description) }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        BandProfileTriggerFieldKind.BOOLEAN -> {
            val checked = value == "true"
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (checked) {
                            field.trueLabel ?: field.label
                        } else {
                            field.falseLabel ?: field.label
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    val description = if (checked) {
                        field.trueDescription ?: field.description
                    } else {
                        field.falseDescription ?: field.description
                    }
                    if (description != null) {
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = checked,
                    onCheckedChange = { onValueChange(it.toString()) },
                )
            }
        }

        BandProfileTriggerFieldKind.CHOICE -> {
            var expanded by remember(field.key) { mutableStateOf(false) }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = field.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { expanded = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val selectedLabel = field.choices.firstOrNull {
                            it.value == value
                        }?.label ?: value.ifBlank { "Select" }
                        Text(selectedLabel)
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                    ) {
                        field.choices.forEach { choice ->
                            DropdownMenuItem(
                                text = { Text(choice.label) },
                                onClick = {
                                    onValueChange(choice.value)
                                    expanded = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileCircleButton(
    imageVector: ImageVector,
    contentDescription: String,
    circleColor: Color,
    iconColor: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(
                    if (enabled) circleColor else circleColor.copy(alpha = 0.5f),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = imageVector,
                contentDescription = contentDescription,
                tint = if (enabled) iconColor else iconColor.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun WatchFacesSection(
    state: Fit3ControllerState,
    onOpenWatchFaceStore: () -> Unit,
    onSelectWatchFace: (Int, Int) -> Unit,
    onReorderWatchFaces: (List<WatchFaceCodec.FaceRef>) -> Unit,
    onDeleteWatchFace: (Int, Int) -> Unit,
) {
    val pendingAction = state.watchFaceAction
    val actionPending = pendingAction != null
    var facePendingDelete by remember { mutableStateOf<WatchFaceCodec.InstalledFace?>(null) }
    var catalogNames by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(Unit) {
        val store = runCatching { getWatchFacePhoneStore() }.getOrNull() ?: return@LaunchedEffect
        val snapshot = runCatching { store.load() }.getOrNull() ?: return@LaunchedEffect
        catalogNames = buildMap {
            snapshot.library.forEach { face ->
                if (face.name.isNotBlank()) put(face.faceId, face.name)
            }
            snapshot.catalog.forEach { face ->
                if (face.name.isNotBlank()) put(face.faceId, face.name)
            }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Watch Faces",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            if (actionPending) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                    Text(
                        text = "$pendingAction…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    text = "Tap & hold to reorder",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onOpenWatchFaceStore, enabled = !actionPending) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "Add watch face",
            )
        }
    }
    if (state.watchFaces.isEmpty()) {
        Text(
            text = if (state.watchFacesLoading) {
                "Loading watch faces…"
            } else {
                "No watch faces loaded from the band yet."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
    } else {
        KeyedCarousel(
            items = state.watchFaces,
            key = { it.id to it.sampler },
            onReorder = { reordered ->
                onReorderWatchFaces(reordered.map { WatchFaceCodec.FaceRef(it.id, it.sampler) })
            },
            itemWidth = 132.dp,
            spacing = 12.dp,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
            disabled = !(state.connected && state.sapReady) || actionPending,
            onItemClick = { face -> onSelectWatchFace(face.id, face.sampler) },
        ) { face ->
            val preview = rememberWatchFacePreview(face.id, face.sampler)
            val isCurrent = face.id == state.currentWatchFaceId &&
                face.sampler == state.currentWatchFaceSampler
            val watchReady = state.connected && state.sapReady
            val caption = catalogNames[face.id]?.let(::formatWatchFaceTitle)
                ?: face.name?.takeIf { it.isNotBlank() }
                ?: "Face ${face.id}"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(256f / 402f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .then(
                            if (isCurrent) {
                                Modifier.border(
                                    width = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(18.dp),
                                )
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (preview != null) {
                        Image(
                            bitmap = preview,
                            contentDescription = face.name ?: "Watch face ${face.id}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = face.name ?: "Face ${face.id}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val deleteBadgeColor = if (isDarkTheme) Color.White else Color.Black
                    val deleteIconColor = if (isDarkTheme) Color.Black else Color.White
                    val deleteEnabled = watchReady && !isCurrent && !actionPending
                    // Placed as the last child in the preview Box so it is drawn above the image.
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(32.dp)
                            .clickable(
                                enabled = deleteEnabled,
                                onClick = { facePendingDelete = face },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(deleteBadgeColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = if (isCurrent) {
                                    "Cannot delete active watch face"
                                } else {
                                    "Delete ${face.name ?: "watch face"}"
                                },
                                tint = deleteIconColor,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
                Text(
                    text = caption,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Style ${face.sampler + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    facePendingDelete?.let { face ->
        AlertDialog(
            onDismissRequest = { facePendingDelete = null },
            title = { Text("Delete watch face?") },
            text = {
                Text("Remove ${face.name ?: "Face ${face.id}"} from the watch?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        facePendingDelete = null
                        onDeleteWatchFace(face.id, face.sampler)
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { facePendingDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun CallPermissionsRow(
    granted: Boolean,
    onRequest: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Allow call access",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (granted) {
                    "Granted. Incoming calls can be shown on your watch."
                } else {
                    "Required to read incoming calls, contacts, and phone state so calls " +
                        "can be shown on your watch."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        if (granted) {
            Text(
                text = "Granted",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            OutlinedButton(onClick = onRequest) {
                Text("Grant")
            }
        }
    }
}

@Preview
@Composable
private fun BandSettingsScreenPreview() {
    OpenFitTheme(themeMode = ThemeMode.Light, amoledDark = false) {
        BandSettingsScreen(
            state = Fit3ControllerState(
                connected = true,
                sapReady = true,
                settings = SettingsCodec.State(
                    autoBrightness = true,
                    alwaysOnDisplay = false,
                    raiseToWake = true,
                ),
            ),
            onSendSettings = {},
            showBackButton = true,
            onBack = {},
        )
    }
}
