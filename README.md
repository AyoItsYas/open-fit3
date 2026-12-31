# OpenFit3

> [!WARNING]
> **Beta software — use at your own risk.** OpenFit3 is third-party, community-built
> software that is not affiliated with or endorsed by Samsung. It is still in beta and may
> contain bugs, incomplete features, or cause data loss or device issues. This software is
> provided **"as is"**, without warranty of any kind, express or implied, and the authors
> accept **no liability** for any damages, data loss, or other harm arising from its use.

OpenFit3 is a free, open-source Android companion app for the **Samsung Galaxy Fit3**.
It talks to the watch directly over Bluetooth Low Energy using the Galaxy Fit3 SAP/BLE
protocol, without Samsung Health, a Samsung account, or any cloud service.

All watch data is stored locally. The app can optionally mirror phone
notifications and calls to the watch and export recorded health data one-way into Android
Health Connect.

## Building

OpenFit3 targets Android phones only (min SDK 34). It is a Kotlin Multiplatform project
configured with a single Android target: `:androidApp` holds the Android app shell and
`:shared` holds all shared Compose UI, protocol codecs, BLE transport and persistence.

- Build the debug APK: `./gradlew :androidApp:assembleDebug`
  (output: `androidApp/build/outputs/apk/debug/androidApp-debug.apk`)

### Running tests

- Run host tests (common + Android host): `./gradlew :shared:testAndroidHostTest`
- Single test class: add `--tests 'com.openfit3.protocol.SleepCodecTest'`

## Documentation

- [docs/PROTOCOL.md](docs/PROTOCOL.md) — Galaxy Fit3 BLE/SAP protocol architecture.
- [docs/DATABASE.md](docs/DATABASE.md) — local SQLite schema, backup format and Health
  Connect export pipeline.
