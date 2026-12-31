package com.openfit3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState
import com.openfit3.band.BandNotificationPreference
import com.openfit3.band.BandQuickTile
import com.openfit3.band.BandSettingsStore
import com.openfit3.band.getBandCommandBindings
import com.openfit3.band.isEnabled
import com.openfit3.band.profile.BandProfileState
import com.openfit3.band.profile.getActiveBandProfileId
import com.openfit3.band.profile.getBandProfile
import com.openfit3.band.setNotificationPreference
import com.openfit3.bluetooth.getFit3Controller
import com.openfit3.onboarding.KEY_ONBOARDING_BUTTON_ON_RIGHT
import com.openfit3.onboarding.KEY_ONBOARDING_COMPLETE
import com.openfit3.onboarding.KEY_ONBOARDING_RIGHT_WRIST
import com.openfit3.onboarding.isOnboardingComplete
import com.openfit3.band.QuickMessageSettings
import com.openfit3.ui.theme.OpenFitTheme
import com.openfit3.ui.theme.ThemeMode
import com.openfit3.ui.theme.isDynamicColorSupported
import com.openfit3.ui.screens.BandSettingsScreen
import com.openfit3.ui.screens.DebugScreen
import com.openfit3.ui.AppShell
import com.openfit3.ui.OnboardingShell
import com.openfit3.ui.screens.SettingsScreen
import com.openfit3.ui.screens.SleepScreen
import com.openfit3.ui.screens.WatchFaceStoreScreen
import com.openfit3.platform.getSettingsStorage
import com.openfit3.notifications.NotificationSyncSettingsStore
import com.openfit3.platform.rememberIsGestureNavigation

const val KEY_THEME_MODE = "theme_mode"
private const val KEY_AMOLED_DARK = "amoled_dark"
private const val KEY_FOLLOW_SYSTEM_PALETTE = "follow_system_palette"
private const val KEY_RECORD_RAW_STREAM = "record_raw_stream"
private const val KEY_STICKY_BOTTOM_BAR = "sticky_bottom_bar"

@Composable
@Preview
fun App() {
    val dispatcherOwner = LocalNavigationEventDispatcherOwner.current
    if (dispatcherOwner != null) {
        AppContent()
    } else {
        val previewOwner = rememberNavigationEventDispatcherOwner(parent = null)
        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides previewOwner) {
            AppContent()
        }
    }
}

@Composable
private fun AppContent() {
    val storage = remember { getSettingsStorage() }
    val dynamicColorSupported = remember { isDynamicColorSupported() }
    val controller = remember { getFit3Controller() }
    val controllerState by controller.state.collectAsState()
    var themeMode by remember {
        mutableStateOf(ThemeMode.fromStorage(storage.getString(KEY_THEME_MODE)))
    }
    var amoledDark by remember {
        mutableStateOf(storage.getString(KEY_AMOLED_DARK)?.toBoolean() ?: true)
    }
    var followSystemPalette by remember {
        mutableStateOf(storage.getString(KEY_FOLLOW_SYSTEM_PALETTE)?.toBoolean() ?: true)
    }
    var recordRawStream by remember {
        mutableStateOf(storage.getString(KEY_RECORD_RAW_STREAM).toBoolean())
    }
    var stickyBottomBar by remember {
        mutableStateOf(storage.getString(KEY_STICKY_BOTTOM_BAR)?.toBoolean() ?: true)
    }
    var quickTiles by remember {
        mutableStateOf(BandSettingsStore.loadQuickTiles(storage))
    }
    var notificationSettings by remember {
        mutableStateOf(NotificationSyncSettingsStore.current(storage))
    }
    val liveNotificationSettings by NotificationSyncSettingsStore.updates.collectAsState()
    LaunchedEffect(liveNotificationSettings) {
        liveNotificationSettings?.let { notificationSettings = it }
    }
    var quickResponses by remember {
        mutableStateOf(QuickMessageSettings.loadQuickResponses(storage))
    }
    var callRejectMessages by remember {
        mutableStateOf(QuickMessageSettings.loadCallRejectMessages(storage))
    }
    var onboardingComplete by remember { mutableStateOf(isOnboardingComplete(storage)) }
    var activeProfileId by remember { mutableStateOf(getActiveBandProfileId()) }
    val liveActiveProfileId by BandProfileState.activeProfileId.collectAsState()
    LaunchedEffect(liveActiveProfileId) {
        activeProfileId = liveActiveProfileId ?: getActiveBandProfileId()
    }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showDebug by rememberSaveable { mutableStateOf(false) }
    var showSleep by rememberSaveable { mutableStateOf(false) }
    var showBandSettings by rememberSaveable { mutableStateOf(false) }
    var showWatchFaceStore by rememberSaveable { mutableStateOf(false) }
    val activeProfileName by produceState<String?>(
        initialValue = null,
        activeProfileId,
        showBandSettings,
        showSettings,
    ) {
        value = activeProfileId?.let { profileId ->
            runCatching { getBandProfile(profileId)?.name }.getOrNull()
        }
    }
    val saveableStateHolder = rememberSaveableStateHolder()
    val openSettings = remember {
        {
            showDebug = false
            showSleep = false
            showBandSettings = false
            showWatchFaceStore = false
            showSettings = true
        }
    }
    val openDebug = remember {
        {
            showSettings = false
            showSleep = false
            showBandSettings = false
            showWatchFaceStore = false
            showDebug = true
        }
    }
    val openSleep = remember {
        {
            showSettings = false
            showDebug = false
            showBandSettings = false
            showWatchFaceStore = false
            showSleep = true
        }
    }
    val openBandSettings = remember {
        {
            showSettings = false
            showDebug = false
            showSleep = false
            showWatchFaceStore = false
            showBandSettings = true
        }
    }
    val bandCommands = remember { getBandCommandBindings() }
    val sendSettings: (ByteArray) -> Unit = bandCommands::sendPacket
    val navigationState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
    val showBackButton = !rememberIsGestureNavigation()

    NavigationBackHandler(
        state = navigationState,
        isBackEnabled = showSettings || showDebug || showSleep || showBandSettings || showWatchFaceStore,
        onBackCompleted = {
            if (showWatchFaceStore) {
                showWatchFaceStore = false
            } else {
                showSettings = false
                showDebug = false
                showSleep = false
                showBandSettings = false
            }
        },
    )

    LaunchedEffect(recordRawStream) {
        controller.setRawRecording(recordRawStream)
    }

    OpenFitTheme(
        themeMode = themeMode,
        amoledDark = amoledDark,
        followSystemPalette = followSystemPalette && dynamicColorSupported,
    ) {
        when {
            !onboardingComplete -> OnboardingShell(
                state = controllerState,
                themeMode = themeMode,
                amoledDark = amoledDark,
                followSystemPalette = followSystemPalette,
                dynamicColorSupported = dynamicColorSupported,
                onThemeModeChange = { mode ->
                    themeMode = mode
                    storage.putString(KEY_THEME_MODE, mode.storageValue)
                },
                onAmoledDarkChange = { enabled ->
                    amoledDark = enabled
                    storage.putString(KEY_AMOLED_DARK, enabled.toString())
                },
                onFollowSystemPaletteChange = { enabled ->
                    followSystemPalette = enabled
                    storage.putString(KEY_FOLLOW_SYSTEM_PALETTE, enabled.toString())
                },
                onStartScan = controller::startScan,
                onStopScan = controller::stopScan,
                onConnect = controller::connect,
                onSendSettings = bandCommands::sendPacket,
                onComplete = { rightWrist, buttonOnRight ->
                    storage.putString(KEY_ONBOARDING_RIGHT_WRIST, rightWrist.toString())
                    storage.putString(KEY_ONBOARDING_BUTTON_ON_RIGHT, buttonOnRight.toString())
                    storage.putString(KEY_ONBOARDING_COMPLETE, "true")
                    onboardingComplete = true
                },
            )

            showSettings -> SettingsScreen(
                themeMode = themeMode,
                onThemeModeChange = { mode ->
                    themeMode = mode
                    storage.putString(KEY_THEME_MODE, mode.storageValue)
                },
                amoledDark = amoledDark,
                onAmoledDarkChange = { enabled ->
                    amoledDark = enabled
                    storage.putString(KEY_AMOLED_DARK, enabled.toString())
                },
                followSystemPalette = followSystemPalette,
                onFollowSystemPaletteChange = { enabled ->
                    followSystemPalette = enabled
                    storage.putString(KEY_FOLLOW_SYSTEM_PALETTE, enabled.toString())
                },
                dynamicColorSupported = dynamicColorSupported,
                stickyBottomBar = stickyBottomBar,
                onStickyBottomBarChange = { enabled ->
                    stickyBottomBar = enabled
                    storage.putString(KEY_STICKY_BOTTOM_BAR, enabled.toString())
                },
                recordRawStream = recordRawStream,
                onRecordRawStreamChange = { enabled ->
                    recordRawStream = enabled
                    storage.putString(KEY_RECORD_RAW_STREAM, enabled.toString())
                },
                showBackButton = showBackButton,
                onBack = { showSettings = false },
            )

            showDebug -> DebugScreen(
                state = controllerState,
                onStartScan = controller::startScan,
                onStopScan = controller::stopScan,
                onConnect = controller::connect,
                onDisconnect = controller::disconnect,
                onRefresh = controller::refresh,
                onSyncTime = controller::syncTime,
                onClearLogs = controller::clearLogs,
                onRequestPermissions = controller::requestPermissions,
                onSimulateIncomingCall = controller::postIncomingCall,
                onSimulateCallState = controller::postCallState,
                onSimulateMissedCall = controller::postMissedCall,
                onSyncWatchFaces = bandCommands::syncWatchFaces,
                onSetWatchFace = bandCommands::setCurrentWatchFace,
                onDeleteWatchFace = bandCommands::deleteWatchFace,
                onReorderWatchFaces = bandCommands::reorderWatchFaces,
                onInstallTestWatchFace = {
                    bandCommands.installWatchFaceFromFile(
                        faceId = 110,
                        sampler = 0,
                        filePath = "SM-R390_00110_256x402.bin",
                    )
                },
                showBackButton = showBackButton,
                onBack = { showDebug = false },
            )

            showSleep -> SleepScreen(
                refreshing = controllerState.refreshing,
                showBackButton = showBackButton,
                onRefresh = controller::refresh,
                onBack = { showSleep = false },
            )

            showWatchFaceStore -> WatchFaceStoreScreen(
                showBackButton = showBackButton,
                onBack = { showWatchFaceStore = false },
                watchFaceAction = controllerState.watchFaceAction,
                watchConnected = controllerState.connected && controllerState.sapReady,
                onInstallStoredWatchFace = { faceId, sampler, binaryPath ->
                    bandCommands.installWatchFaceFromFile(faceId, sampler, binaryPath)
                },
            )

            showBandSettings -> BandSettingsScreen(
                state = controllerState,
                onSendSettings = sendSettings,
                quickResponses = quickResponses,
                callRejectMessages = callRejectMessages,
                onSaveQuickMessages = { updatedQuick, updatedReject ->
                    quickResponses = updatedQuick
                    callRejectMessages = updatedReject
                    QuickMessageSettings.saveQuickResponses(storage, updatedQuick)
                    QuickMessageSettings.saveCallRejectMessages(storage, updatedReject)
                    bandCommands.syncQuickMessages(updatedQuick, updatedReject)
                },
                onOpenWatchFaceStore = { showWatchFaceStore = true },
                onSelectWatchFace = bandCommands::setCurrentWatchFace,
                onReorderWatchFaces = bandCommands::reorderWatchFaces,
                onDeleteWatchFace = bandCommands::deleteWatchFace,
                showBackButton = showBackButton,
                onBack = { showBandSettings = false },
            )

            else -> saveableStateHolder.SaveableStateProvider("main") {
                AppShell(
                    onOpenSettings = openSettings,
                    onOpenDebug = openDebug,
                    onOpenSleep = openSleep,
                    onOpenBandSettings = openBandSettings,
                    quickTiles = quickTiles,
                    notificationSettings = notificationSettings,
                    onQuickTilesChange = { updated ->
                        quickTiles = updated
                        BandSettingsStore.saveQuickTiles(storage, updated)
                    },
                    onToggleQuickTile = { tile ->
                        when (tile) {
                            is BandQuickTile.Control -> {
                                val enabled = !tile.setting.isEnabled(controllerState.settings)
                                bandCommands.applySetting(tile.setting, enabled)
                            }
                            is BandQuickTile.NotificationPreference -> {
                                val updated = NotificationSyncSettingsStore.update(storage) { current ->
                                    tile.preference.withEnabled(
                                        current,
                                        !tile.preference.isEnabled(current),
                                    )
                                }
                                notificationSettings = updated
                                bandCommands.setNotificationPreference(
                                    tile.preference,
                                    tile.preference.isEnabled(updated),
                                )
                            }
                        }
                    },
                    onReconnect = controller::reconnect,
                    stickyBottomBar = stickyBottomBar,
                    state = controllerState,
                    activeProfileName = activeProfileName,
                )
            }
        }
    }
}
