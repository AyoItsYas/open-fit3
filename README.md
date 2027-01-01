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

## Features

- Connect to Galaxy Fit3 and sync activity and health data
- Forward notifications with app names and icons
- Install watch faces and manage a local library
- Configure band settings
- Back up settings and saved data
- Light, dark, and AMOLED themes
- Bi-Directional Mode sync DND, Sleep Mode, (Requires shizuku for Digital Well Being sleep sync)
- Quick Replies configuration
- Telephone and VoIP call system synchronization (support for 3rd Party Application based calls Discord, Telegram, & WhatsApp)
- Band setting preset configuration and automatic triggers (to between a battery saving profile, or work profile that pushes only certain app notifications, re-order tiles on a particular mode etc)
- One way health data syncing to android Health Now subsystem (to work with (OpenVitals)[https://github.com/Hale-MTU/OpenVitals] or anyother Health Now capable application)
- Comprehensive health metrics system

### TODO

- Smarter quick replies & notifications
  - quick replies based on profiles, contacts, previous notifications, etc, 
  - to push non-priority notifications on demand when watch screen is woken up
  - to bundle notifications based on priority
  - notification cooldowns
- Deeper GPS integration
   - automated band profiles based on location (be more liberal with battery near home, or setting work profile at work etc.)
   - to get better step count readings
- Battery management system
  - for charging reminders
  - for battery time estimations
  - for ensuring band stays charged for most critical parts of the day or the week based on usage
  - for ensuring band stays charged for better sleep data coverage
- Open band setting configurations to other apps (Tasker, Termux & Android Broadcasts)
- Weather data sync
- Calandar data sync
- Setting daily goals
  - for steps, active time, and activity calories goals
  - for food & water goals
  - for sleep goals
  - inactivity reminders
- Cycle tracking
- Workouts & Automatic Workout detection
- Find my phone
- Safety & Emergency features & Fall detection
- Disconnection alerts
- Health data post-processing & calibrations for more accurate readings
- Coaching features
  - integrate the health metrics for sleep coaching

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

## License

Copyright © 2027 AyoItsYas. The Fit3 App source code is licensed under GNU GPLv3 (GPL-3.0-only).

> [!WARNING]
> **Third-party notice:** OpenFit3 is an independent project. It is not affiliated with
> or endorsed by Samsung. Names and trademarks belong to their respective owners. Samsung
> artwork, third-party watch-face previews and content, and other third-party components
> remain the property of their respective rights holders.

## Credits

- [Fit3-App](https://github.com/yuriyurin/Fit3-App)
- [fit3-toolkit](https://github.com/yksen/fit3-toolkit)
- [OpenVitals](https://github.com/Hale-MTU/OpenVitals)
