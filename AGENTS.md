# AGENTS.md

## Build & Verify

- Lint: ./gradlew :androidApp:lintDebug
- Apply safe auto fixes: ./gradlew :androidApp:lintFix
- Lint + All Checks: ./gradlew :androidApp:check 
- Build APK: `./gradlew :androidApp:assembleDebug`
  (output: `androidApp/build/outputs/apk/debug/androidApp-debug.apk`)
- Run host tests (common + android host): `./gradlew :shared:testAndroidHostTest`
- Single test class: add `--tests 'com.openfit3.protocol.SleepCodecTest'`
- On a connected device: `adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk`,
  launch `am start -n com.openfit3/.MainActivity`, verify UI with `screencap`,
  `uiautomator dump` (content descriptions expose chart data), and check `logcat` for crashes.
- On-device debug database: `adb exec-out run-as com.openfit3 cat databases/openfit3.db > /tmp/openfit3.db`.
- Raw GATT capture logs (off by default; toggle in Settings): `files/raw_stream/sap_*.log`,
  tab-separated `epochMillis, TX|RX|EVENT, hex`.

## Layout & Platform Boundaries

- `:androidApp` — Compose `MainActivity`, Android widgets, manifests/resources. App id `com.openfit3`.
- `:shared` — everything else. `commonMain` is shared Kotlin (no Android imports); platform needs
  go through `expect`/`actual` in `androidMain` (`getOpenFitDatabase`, `getFit3Controller`,
  `getSettingsStorage`, `currentEpochMillis`, `currentZoneOffsetMillis`, `rememberIsGestureNavigation`).
- Only `androidMain` exists (no ios/jvm targets despite README boilerplate).
- Pure protocol/codec code lives in `shared/src/commonMain/kotlin/com/openfit3/protocol`;
  tests in `shared/src/commonTest` run on the host.

## Architecture (read `docs/PROTOCOL.md` and `docs/DATABASE.md` before protocol/schema work)

- BLE transport (`Fit3BleClient`, `Fit3ConnectionService`) only moves frames; all framing,
  capability negotiation and state updates live in `Fit3ProtocolSession` (pure, deterministic).
- Codecs stay stateless and strict: reject unknown field widths/lengths instead of scanning
  or guessing bytes. `HealthPacketCollector` (pipeline side) accumulates detailed history;
  `band/WatchPersistenceMapper` + `WatchDataPersister` persist it to SQLite on a background coroutine.
- Health data is one-way: watch → local SQLite → Android Health Connect via
  `HealthDataReshaper` + `HealthSyncEngine` (separate ledger DB, unchanged records skipped).
- Health feature type ids are NOT outer command ids; see `HealthConstants`, `SleepCodec`,
  and `docs/PROTOCOL.md` field maps. 16-byte Samsung identity fields use `toSamsungUuid()`
  (reversed hex UUID); sleep episode/stage/raw correlation depends on this.
- UI navigation is manual state in `App.kt` (`showSettings`, `showDebug`, `showSleep`) plus a
  pager in `ui/AppShell.kt`; there is no Navigation library. New screens take
  `showBackButton`/`onBack` and follow the existing `Scaffold`/top-bar style.
- Android widget data comes from `HealthMetricFormat` shared with the Health screen.

## Database rules

- `DatabaseSchema` is additive-only: never drop/rename/repurpose tables or columns. Bump
  `DatabaseSchema.VERSION` and append a contiguous `SchemaMigration` in `migrations`.
- Backups are generated from `DatabaseSchema.tables`; new columns must be nullable/defaulted
  so older backups restore. Importing a newer schema version is rejected.
- SQLite access lives in `androidMain` (`WatchDataSqliteStore`, `OpenFitDatabase.android.kt`);
  rows are upserted with stable natural keys (device address + timestamp/id).

## Conventions

- Protocols captured from the Fit3 plugin are documented with the stock parser names in
  `docs/PROTOCOL.md`; add real capture test vectors under `shared/src/commonTest/.../protocol`
  when extending codecs.
- Keep protocol/codec changes covered by host tests; `:shared:testAndroidHostTest` is the fast
  verification loop before installing on the watch/phone.
- Update `docs/PROTOCOL.md` / `docs/DATABASE.md` whenever wire formats or schema change.

## Directory structure (reviewed)

```
androidApp/src/main/
  AndroidManifest.xml, res/, widget resources
  kotlin/com/openfit3/
    MainActivity.kt, OpenFitApplication.kt
    TestNotificationReceiver.kt   # debug-only adb reply-test helper
    widget/                       # RemoteViews widgets/provider/updater/config/preferences

shared/src/
  commonMain/kotlin/com/openfit3/
    App.kt                        # composition root + app-level state wiring
    band/
      BandSetting.kt              # band setting enum/groups, state mapping, packets
      BandSettings.kt             # quick-tile storage + ordering/toggle helpers
      BandQuickTile.kt            # quick-tile model, notification prefs, state mapping
      BandSettingsSync.kt         # pure watch/phone setting packet -> state helpers
      BandSettingsMapper.kt       # persisted watch settings row <-> protocol state
      BandCommandBindings.kt      # portable band command bindings (UI/widgets/notifications)
      BandPhoneModeSync.kt        # portable phone DND/Bedtime sync bindings
      BandModeSyncAdapter.kt      # pure phone DND/Bedtime dedupe + sync state adapter
      WatchPersistenceMapper.kt   # protocol/device/health snapshot -> DB write batch mapper
      QuickMessageSettings.kt     # persisted quick replies + call-decline messages
    bluetooth/
      Fit3Controller.kt           # controller contract + device/protocol UI state
    database/
      DatabaseSchema.kt, DatabaseModels.kt, Database.kt
      DatabaseDiagnostics.kt      # DataMetrics, loadDataMetrics, formatByteCount
      backup/                     # BackupArchive/Models/Restore, JsonCodec, ZipArchive
    health/
      HealthSummaryModels.kt      # summary/chart data models
      HealthSummaryMapper.kt      # thin orchestrator over metric calculators
      HealthCalendar.kt               # calendar/local-time helpers, date/period labels
      HealthClock.kt              # expect currentEpochMillis/currentZoneOffsetMillis
      HealthSamples.kt, HealthPacketCollector.kt
      HealthDataHelpers.kt        # shared WatchHealthData snapshot/query helpers
      HealthRepository.kt
      SleepModels.kt              # sleep detail + summary models
      health-now/                 # one-way Android Health/Health Connect export subsystem
        HealthRecordModels.kt     # HealthRecord/DataType/SleepStage models
        HealthSyncContracts.kt    # HealthPlatform, data source, ledger, sync result contracts
        HealthRecordFormatter.kt  # client record id + content fingerprint formatters
        HealthDataReshaper.kt     # watch rows -> platform-neutral health records
        WatchHealthDataSource.kt  # database-backed HealthDataSource
        HealthSyncEngine.kt       # permission filtering, dedupe, batched sync
      metrics/
        HealthMetrics.kt          # metric goals, windows, validation ranges, value helpers
        StepsMetrics.kt           # today steps/distance/calories + hourly/daily/weekly/
                                  # monthly/weekday activity timelines
        WaterMetrics.kt           # today water ml/glasses
        HeartRateMetrics.kt       # today HR summary + hourly/daily/weekly/monthly/hour-of-week
        StressMetrics.kt          # today stress summary + 7-day hour-of-day timeline
        SleepMetrics.kt           # sleep minutes/schedule/daily/weekly/monthly/timeline
        BloodOxygenMetrics.kt     # today SpO2
    notifications/
      NotificationAccess.kt       # expect permission/access/DND/bedtime platform contract
      NotificationSyncSettings.kt, NotificationSyncSettingsStore.kt
    onboarding/
      OnboardingPermissions.kt    # expect permission/Bluetooth/Health Connect bridges
      OnboardingStore.kt          # onboarding completion/wear preferences keys
    platform/
      SettingsStorage.kt          # expect key-value preferences
      NavigationMode.kt           # expect gesture-navigation detection
    protocol/
      core/                       # ByteCoding, Crc16, SamsungUuid, TimeMath,
                                  # SaMessageCodec, SapCodec, SapReassembler
      codec/                      # stateless strict codecs: Battery, Call, DeviceInfo,
                                  # Floor, FoodGoal, Health, HealthProtocolModels,
                                  # Notification, Oobe, QuickMessage, Settings, Sleep,
                                  # Vital, WatchFace, Water
      session/                    # Fit3ProtocolSession, ProtocolModels, LargeDataAssembler
    ui/                           # Compose UI ONLY
      chart/                      # pure chart math + pluggable value formatting
        ChartMath.kt              # axis scale/ticks, HR log fraction, stress fraction
        ChartFormatting.kt        # ChartValueFormatter contract + generic formatters
        HealthChartFormatting.kt  # distance/steps/sleep/HR/weekday chart formatting
      format/                     # UI text formatting: TimeFormat, HealthMetricFormat,
                                  # SleepFormat, signal/sync labels
      AppShell.kt                 # post-onboarding app shell (Home/Health pager + bottom nav)
      OnboardingShell.kt          # pre-onboarding permission/pair/wear flow shell
      screens/                    # top-level routes: HomeScreen, HealthScreen, SleepScreen,
                                  # BandSettingsScreen, SettingsScreen, DebugScreen
      theme/                      # Theme.kt, ThemeMode.kt, DynamicColor.kt
      BackupTransfer.kt           # Compose ActivityResult backup glue
      BandSettingIcon.kt          # BandSetting -> Compose ImageVector
      components/                 # generic reusable base components only
        ChartCaptions.kt, ChartToggleContainer.kt,
        TimelineBarChart.kt, LineChart.kt, HourlyRangeBarChart.kt,
        CategoryRangeBarChart.kt, SegmentedGaugeChart.kt, ZoneTimelineChart.kt,
        TileComponents.kt,
        WatchOverviewTile.kt, WatchFacePreview.kt, WatchFacePreviewFrame.kt
        QuickRepliesEditor.kt, NotificationAppList.kt, SettingsComponents.kt
  androidMain/kotlin/com/openfit3/
    bluetooth/                    # Fit3BleClient, connection service, controller actual,
                                  # boot receiver, raw stream recorder
    calls/                        # CallCoordinator, CallPermissions
    database/                     # SQLite database + WatchDataSqliteStore
    band/                         # WatchDataPersister, Android band command/phone-mode
                                  # bindings, BandModeSyncReceiver (DND/Bedtime bridge),
                                  # PhoneDnd, PhoneBedtime, ShizukuBedtime
    health/                       # HealthWidgetRefresh,
                                  # HealthClock.android
      health-now/                 # Android Health adapters for the health-now subsystem
                                  # HealthSyncCoordinator (debounce + init + permissions),
                                  # HealthConnectPlatform, HealthConnectPermissions,
                                  # HealthConnectRecordReshaper, AndroidHealthSyncLedger
    notifications/                # NotificationAccess.android, listener service,
                                  # notification sync settings/forwarding
    onboarding/                   # OnboardingPermissions.android
    platform/                     # SettingsStorage.android, NavigationMode.android
    ui/                           # BackupTransfer.android, components/WatchFacePreview.android
      format/                     # TimeFormat.android actual
      theme/                      # DynamicColor.android
    watchface/                    # OfficialFaceCatalog assets
  commonTest/kotlin/com/openfit3/ # domain-package tests: band, database, health,
                                  # notifications, protocol
  androidHostTest/kotlin/com/openfit3/ # Android-context host checks (time formatting)
```

### Placement rules
- `ui/` is Compose rendering, layout, drawing, and interaction only. `AppShell` owns the
  post-onboarding shell (Home/Health pager, bottom navigation, shared health loading),
  `OnboardingShell` owns the pre-onboarding flow, top-level routes live in `ui/screens/`, and
  reusable chart/tile/settings widgets live in `ui/components/`. Compose theming lives in
  `ui/theme/` (`Theme.kt`, `ThemeMode.kt`, `DynamicColor.kt`). `HomeScreen` is the Home tab content. Do not put protocol parsing, settings persistence, DB
  queries, aggregation, axis math, or reusable timestamp/number formatting there. UI-only canvas
  paths and layout tick helpers may remain in `ui/components`.
- Domain grouping is by feature, not file type: `band`, `bluetooth`, `database`, `health`,
  `notifications`, `onboarding`, `platform`, `protocol`, `ui` (UI theming lives in `ui/theme/`).
- `commonMain`/`androidMain`/`commonTest`/`androidHostTest` mirror the same domains; platform
  APIs stay in `androidMain`.
- Chart math lives in `ui/chart/ChartMath.kt`; pluggable chart formatters live in
  `ui/chart/ChartFormatting.kt` and `ui/chart/HealthChartFormatting.kt`; reusable date/time
  and UI text formatting lives in `ui/format/` (`TimeFormat.kt` / `TimeFormat.android.kt`,
  `HealthMetricFormat.kt`, `SleepFormat.kt`), including health tile/widget formatting. Base chart components in `ui/components/`
  stay metric-agnostic and accept data plus formatter/mapper lambdas; screen-specific
  adapters live privately in their screen (`HealthScreen.kt`). Metric-specific aggregation lives under
  `health/metrics/`
  (per metric, with daily/weekly/monthly/hour-of-day timelines where applicable), metric
  goals/windows/validation/device/aggregation helpers live in
  `health/metrics/HealthMetrics.kt`, calendar and local-time helpers live in
  `health/HealthCalendar.kt`, and `HealthSummaryMapper` only orchestrates those calculators into
  `HealthSummary`.
- Band-setting domain logic lives in `band/BandSetting.kt`; persisted quick-reply/call-decline
  lists live in `band/QuickMessageSettings.kt` (wire codec remains in
  `protocol/codec/QuickMessageCodec.kt`); only the Compose icon mapping lives in
  `ui/BandSettingIcon.kt`.
- Database diagnostics (`DataMetrics`, `loadDataMetrics`, `formatByteCount`) live in
  `database/DatabaseDiagnostics.kt`, not in `SettingsScreen`.
- Protocol core helpers are split by purpose (`ByteCoding`, `Crc16`, `SamsungUuid`, `TimeMath`,
  `SapCodec`, `SapReassembler`); stateful large-data chunk assembly lives in
  `protocol/session/LargeDataAssembler.kt`, not in stateless codecs.
- `TestNotificationReceiver` is debug-only (manifest receiver + adb action
  `com.openfit3.action.TEST_NOTIFICATION`) and posts a real RemoteInput notification to verify
  watch replies end-to-end.
