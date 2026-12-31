# Galaxy Fit3 protocol architecture

The protocol implementation is split into a pure-Kotlin core and an Android transport so
codecs and handshake logic can be tested without Bluetooth hardware.

## Layers

| Layer | Location | Responsibility |
| --- | --- | --- |
| Byte & framing primitives | `shared/src/commonMain/kotlin/com/openfit3/protocol/core` | Little-endian readers/writers, CRC-16/MODBUS, Samsung `SaMessage` headers/params, SAP framing and fragment reassembly. |
| Feature codecs | `shared/src/commonMain/kotlin/com/openfit3/protocol/codec` | OOBE, battery, settings, health, vitals, sleep, water, and large-data reassembly. All pure Kotlin. |
| Protocol state machine | `shared/src/commonMain/kotlin/com/openfit3/protocol/session/Fit3ProtocolSession.kt` | Consumes raw GATT notification bytes and returns ordered `ProtocolCommand` writes. Owns capability negotiation, setup, health handshake, request sequencing, and state updates. |
| Android BLE transport | `shared/src/androidMain/kotlin/com/openfit3/bluetooth/Fit3BleClient.kt` | Scanning, GATT connect, MTU 517, notify subscription, write queue/flow control, reconnection. No protocol parsing beyond delegating to the session. |
| Foreground service | `shared/src/androidMain/kotlin/com/openfit3/bluetooth/Fit3ConnectionService.kt` | Keeps the connection alive with `connectedDevice` FGS type, periodic 5-minute refresh, time/timezone sync. |
| Raw stream recorder | `shared/src/androidMain/kotlin/com/openfit3/bluetooth/RawStreamRecorder.kt` | Optional developer capture of every TX/RX GATT frame under `files/raw_stream/*.log`. Nothing is persisted by default. |
| UI | `Fit3Controller.android.kt`, `ui/HomeScreen.kt`, `ui/HealthScreen.kt`, `ui/SleepScreen.kt`, `ui/SettingsScreen.kt` | Controller binding, Compose dashboard, health summary, sleep detail screen with refresh, and the Settings toggle for raw stream capture. |

## BLE transport

- Service UUID: `00001a1a-0000-1000-8000-00805f9b34fb`
- Notify characteristic: `797ae4e9-2e58-4fe8-b48d-b5c79599fb9b`
- Write characteristic: `63e30bad-4206-4596-839f-e47cbf7a4b5d`
- CCCD: `00002902-0000-1000-8000-00805f9b34fb`

After connect, request MTU 517, discover services, subscribe to notifications, then wait
for a raw 105-byte capability request (`byte[0] == 104`, `byte[1] == 0x14`). The negotiated
SAP transport MTU is big-endian at `byte[0x2c..0x2d]`. Reply by flipping byte 1 to `0x15`
and keep all other bytes identical.

## SAP framing

Frame = `[length prefix][body][CRC16(body)]`, CRC-16/MODBUS big-endian.

- Short prefix (transport MTU < 256): `length` as two equal bytes.
- Long prefix: `[lenHi][lenLo][crc(lenHi,lenLo)]`.
- Body flags: `(kind << 1)`, where kind `0` = single, `1` = FIRST, `2` = CONTINUE, `3` = LAST.
- Second byte: `(stream << 5) | sequence` (sequence 0..15).
- FIRST/single bodies include `serviceId` twice, then payload. Continuations carry only
  header bytes 0..1 then payload.

Service ids: OOBE 1, call 3, weather 5, watchface 6, notifications 7, media 9, health 10,
settings 11, alarm 13, widgets 15, quick messages 18, quick panel 19, apps 24, OTA 30.

## Message headers

`SaMessageCodec` implements Samsung message headers:
`format:1 | type:1 | messageId:6` (format fixed=0/variable=1, type request=0/response=1).

## Handshake and data pull

1. **OOBE (service 1)**: `watchInfoRequest` → response `0x41` → `deviceStatusRequest`
   (`02 01 00`) → response `0x42` → `initSettingsRequest` (time/zone/locale) → response `0x43`
   → `userAgreementRequest` (`84 01 01`) → response `0x44`.
2. **Health capability (service 10)**:
   - Phone sends `0x34` (`mobileCapabilityRequest`) to probe.
   - Watch sends `A2` (`GM_REQUEST_CAPABILITY`); reply `E2` with 6 params.
   - Watch sends `A0` (`WEARABLE_REQUEST_CAPABILITY`) containing sequence at `E0`;
     reply `E0` with a **binary Moden capability response** advertising protocol 4.51.
     The stock Samsung Health 7.1.4.003 builder (`WearableDeviceCapability.a`) emits:
     `A1 04 51` protocol, `A2 <le32>` SHealth version, `C0 02` response,
     `C1 00` sender shealth, `C2 02` receiver wearable,
     `AE 01 04 03 00` binning (pedometer=4, sleep=0),
     `AC 03` Android config, `AD 01 00` launch unsupported, `B1 01` common sync,
     and `C3` wearable-message capability (`message_version` 5.03, gzip, size 10000).
     The stock phone response does **not** include request_data_manifest, device_feature
     or 2way_data; those keys are parsed from the watch's incoming capability. OpenFit3
     also echoes the `E0` sequence as a harmless extension. Response fits in one SAP
     frame (~42 bytes) and is written verbatim.
   - Phone sends `0x03` (`REQUEST_DATA`) with a 25-byte DeviceInfo body.
3. **Health sync (service 10)**:
   - Watch sends `0x82` (`SYNC_DATA`) batches. Reply with sequence ACK:
     `42 02 E0 <seqLo> <seqHi> 04 02 01 01`.
   - Watch may send `0x03` (`REQUEST_DATA`, phone data); reply with
     `43 E0 <seqLo> <seqHi> 04 02 01 01` (empty success).
   - Large payloads use chunk id `63` (header: flag, 4-byte chunk index); acknowledge with
     id `62`: `[62, 09|08, 4-byte count/index]`.
4. **Battery/settings (service 11)**: battery is message id 2 with params 5=percent,
   6=charging mode. After `BatteryCodec` decodes the frame and updates `ProtocolState.battery`,
   `Fit3ProtocolSession.onBatteryReading` fires; the BLE client forwards that typed reading to
   the profile trigger subsystem (`band/profile/trigger`) rather than reparsing raw frames.
   Full settings is message id 32 (`0x60`). The watch's Sleep mode toggle
   arrives as a fixed request message id 11 with parameter 22 (`0b 16 01` = on,
   `0b 16 00` = off). Other watch-initiated setting changes arrive as fixed requests using
   the same id/parameter layout as the phone setters (captured: `06 08 01`/`06 08 00` for
   Auto brightness on/off, service 11); `SettingsCodec.merge` accepts both request and
   response types and updates the synchronized settings state. Watch vibration-mode
   broadcasts arrive as fixed request message id 3 with parameter 0 (`03 00 01` = muted/off,
   `03 00 00` = on — inverted relative to the stored enabled flag); full settings exposes the
   same value at field 3. The phone tries to mirror
   this to the system Bedtime automatic zen
   rule (Digital Wellbeing) via `NotificationManager.setAutomaticZenRuleState` using
   notification policy access. On Android 15+ the framework hides and ignores rules owned by
   other apps, so if Shizuku is installed and permitted the phone toggles Digital Wellbeing's
   real Bedtime mode through its privileged `setDeviceStateItem` AppFunction (`bedtimeModeState`)
   as shell; otherwise it falls back to an app-owned `AutomaticZenRule` with the same Bedtime
   zen policy and `ZenDeviceEffects` (grayscale, dim wallpaper). The phone always replies
   with the fixed response `4b 16 <0|1>` so the watch enters/leaves Sleep mode even when
   phone Bedtime cannot be applied.
5. **Watch faces (service 6)**: fixed packets mirror the Samsung host-manager builders.
   `GET_ALL_INFO` id 0, `GET_BANDFACE_LIST` id 1, `GET_CURRENT_BANDFACE` id 2,
   `SET_CURRENT_BANDFACE` id 3 (`WF_ID`=4, `WF_SAMPLER_ID`=29), `INSTALL_BANDFACE` id 4
   (`WF_ID`=4, `WF_SAMPLER_ID`=29), `DELETE_BANDFACE` id 5 (same params). The watch broadcasts
   face switches as a fixed request id 3 (captured `03 04 fe 1d 00` = face 254, sampler 0).
   Install responses are `[22, status, 4, id, 29, sampler]` to response id 4; delete responses
   are `[4, id, 29, sampler, 26, ok]` to response id 5 (captured
   `45 04 6e 1d 00 1a 01` = deleted id 110 sampler 0, success). Face binaries are installed through
   the host-manager OTA file-transfer path (`sendFileTransferReq(6, file)`), not inline in
   service-6 messages; catalog/package metadata comes from Samsung VAS
   (`https://vas.samsungapps.com/`, `product/getContentCategoryProductList.as` and
   `stub/gearAppDownload.as`).
   - **OTA transfer (service 30 + classic Bluetooth SPP)**: after the watch accepts
     `INSTALL_BANDFACE` (service-6 id 4 response status 1), the phone sends
     `MGR_SEND_FILE_INFO` (fixed request id 1): param 3 feature id (`6` = watch face),
     param 4 file name (u8 length + UTF-8), param 5 file size (le32). The Samsung builder
     omits a param-count byte for this schema. Watch response `0x41` carries fixed params
     `[1,status][2,reason][3,feature][6,le32 availableMemory]`; `MGR_BT_OPEN` id 2 and
     `MGR_BT_CLOSE` id 3 use the same fixed layout `[1,status][2,reason]`, and the requests
     are bare header bytes `02`/`03`. One second after a successful file-info response the
     phone sends `MGR_BT_OPEN`, then connects classic RFCOMM UUID
     `db764ac8-4b08-7f25-aafe-59d03c27bae3` and speaks the ASCII SPP protocol: phone `30`
     → watch `300`; phone `33<ext>,/<destination>/<file>,<size>` (watch faces use
     `user/wf`) → watch `330`; send the file in 39,600-byte blocks as consecutive
     960-byte packets. The last packet of each block carries a le32 CRC-32 of that block;
     the watch acknowledges each full block with `310` (`311` requests a block resend).
     After the final block the phone sends `32` (or the watch sends `320` directly),
     waits for `320`, sends `34`, and waits for `340` before requesting the installed-face
     list again.
6. **Notifications (service 7)**: Android's `NotificationListenerService` callback filters
   notifications with `NotificationSyncSettings.shouldSync(packageName, channelId)` before
   building a `NotificationCodec.Notification`. After setup, the phone sends capability
   request `0d` (fixed request id 13) and waits for the watch response with id 13; until then
   notifications are not transmitted. New notifications use a variable request header with
   message id 0 (popup) or 5 (silent), an attribute count, then TLV fields: 0 fixed=1,
   1 sequence (le32), 6 app id (short text, stable per package; Telegram = 226), 2 timestamp
   (le64 ms), 3 title (short text ≤60 bytes), 4 body (u8 id + le16 length + ≤100 bytes),
   14 app name (short text), 15 fixed=1, 16 fixed=0, optional 12 category, optional 13
   can-reply, and 18 package name (short text). The watch acknowledges with an 8-byte packet
   starting `40 01 <le32 sequence> 0b <accepted>` and emits band commands (delete, show on
   phone, clear all, reply). The watch also reports Do Not Disturb changes on service 7 as
   fixed request message id 21 with parameter 20 (`15 14 01` = DND on, `15 14 00` = DND off);
   the phone mirrors this to the Android interruption filter using notification policy access.
   Phone-side DND changes are sent back to the watch with the same service-7 message, with
   duplicate state broadcasts suppressed. The watch's "Mute notifications on the phone" setting
   arrives as fixed request message id 23 with parameter 20 (`17 14 01` = on, `17 14 00` = off)
   on service 7; it is persisted as `NotificationSyncSettings.mutePhoneNotifications`, sent back
   to the watch when its toggle changes or during setup, and forwarded notifications are
   dismissed/muted on the phone when enabled. The watch's inactive-only notification setting is a
   separate packet: fixed request message id 24 with parameter 20 with inverted wire polarity
   (`18 14 00` = on, `18 14 01` = off), persisted as `NotificationSyncSettings.screenOffOnly`
   and synced both ways. The protocol session wraps packets in
   `SERVICE_NOTIFICATIONS` SAP frames; notifications are only transmitted once `sapReady`,
   setup, and notification capability are ready, and are dropped while disconnected.
7. **Calls (service 3)**: follows the stock plugin's `SACallHandlerService` and
   `CallPacketConstructor`. Phone → watch packets use `SAMessageData` headers:
   enable-notification is fixed request id 8 with one byte (`08 01`/`08 00`), call state is
   fixed request id 3 with one byte (`1` ringing, `2` offhook, `0` idle), and contact name is
   variable request id 2 with seven ordered params: 0 call type (1 voice, 0 video), 7
   sequence int=1, 5 app id string `com.samsung.android.providers.sacall.SACallHandlerService`,
   6 timestamp long (le64), 4 contact name string, 3 phone number string, 9 DND flag bool.
   Variable packets carry a one-byte param count and strings are `[id][len][utf8]` (max 127
   bytes for call text). An incoming call sends enable-notification, contact name, then
   ringing state. Missed calls are variable request id 6 (or update id 10) with params
   4 name, 3 number, 6 timestamp; delete is fixed id 7. Voicemail is variable id 11 with
   params 3 number, 6 timestamp; delete is fixed id 12. Watch → phone commands are fixed
   request ids 1 silence ringer, 4 show call log, 5 reject call, 9 missed-call sync, 15 clear
   missed calls, fixed id 13 with string param 3 requesting a call, and variable id 14 with
   string param 8 rejecting with a message. On Android, telephony calls are observed with a
   `PhoneStateListener` (`READ_PHONE_STATE`, caller lookup with `READ_CONTACTS`), VoIP calls
   such as WhatsApp are detected from `CATEGORY_CALL` notifications in the notification
   listener, and watch decisions map to `TelecomManager` end/accept (`ANSWER_PHONE_CALLS`),
   SMS reject messages (`SEND_SMS`), ringer silencing, call-log launch, or `ACTION_CALL` /
   `ACTION_DIAL` (`CALL_PHONE`).
8. **Quick messages / call reject messages (service 18)**: after setup completes the phone
   sends fixed-format requests: id 2 quick-response switch `[02 03 01]` (param 3 enabled),
   id 0 quick response list, and id 1 call-reject list. Both lists are
   `[id][0x00][count]` followed by repeated `[0x01][len][utf8]` entries. OpenFit3 seeds the
   stock default call-reject messages ("Please text me.", "Can you call back?",
   "I'll call you back.") so the watch's decline-with-message UI is populated.
9. **Watch faces (service 6)**: after setup completes and on every refresh, the phone
   requests the current face (message id 2), then 120 ms later requests all faces info
   (message id 0), then 240 ms later requests the current order type (message id 9).
   The response carries maximum slots and a schema-tagged entry list
   (`tag 24`, field count, field/value pairs: 4=wire id, 8/29=sampler/style,
   6=name, 5=version, 11=current flag). Id-1 responses carry the same entry list;
   id-2 responses carry the current face id/sampler and trigger a full list request
   when the low-byte id alias is ambiguous. Unknown field widths are rejected.
   Reordering sends `SET_CURRENT_ORDER` id 10: fixed request `[0a 19 type count
   (04 id 1d sampler)*]` where type is 1 (recent) or 2 (custom). Id-9 responses are
   `[49 19 type]`; id-10 responses echo `[4a 19 type count (04 id 1d sampler)*]`.
   The installed face list is re-ordered locally from that response, and deletes remove
   the entry from the cached order as well. Faces are tracked in protocol/controller state
   together with loading/ready flags and an 8-second timeout. The Debug screen exposes
   sync, activate, delete, up/down reorder, and the Big hours test install action, all
   routed through the band command bindings.

## Health data types

Health feature type ids are separate from outer command ids. Every `SYNC_DATA` body carries
the feature type as `message[5]` (after the sequence field `E0`), then a per-record stream:

- **Length-prefixed records** — `[continuation byte][le32 length][record bytes]`.
  Uses: 16 sleep, 14 water, 19 stress, 10 heart rate, 112 SpO2, 18 sleep-data,
  128 exercise, 137 sleep-combined, 139 sleep-raw.
- **Fixed field-count records** — `[continuation byte][N tagged fields]` (no length).
  Uses: 7 pedometer intervals (12 fields), 17 sleep-stage (8), 141 floors (7),
  140 sleep-snoring (8), 138 sleep-goal (8).

Field encodings (Samsung "Moden" convention, all little-endian on the wire):

| Encoding | Width | Used for |
| --- | --- | --- |
| `time` | 4 bytes | start/stop/update times. `(le32 + 631152000) * 1000` ms; `0` stays `0`. |
| `time_offset` | 4 bytes | UTC offset. `le32` signed (the Fit3 stores milliseconds here, e.g. `19800000` = +05:30). |
| `int`/`long` | 4 bytes | counters, versions (create/modify `sh_ver` = `151`/`153`). |
| `float` | 4 bytes | efficiency, recovery, awakening (IEEE-754). |
| `u16` | 2 bytes | durations in minutes, sleep factors. |
| `u8`/`byte` | 1 byte | score, has-sleep-data, sleep cycle, result type. |
| `data-uuid` | 16 bytes | identity fields `117`, `82`, `83`, `85` (see below). |
| `blob` | `le32` length + payload | sleep-status (84) and raw binning (173). |

### The 16-byte identity ("UUID") convention

All 16-byte identity fields follow the stock plugin's `read16BytesDataUUID`: hex-encode the
bytes in **reverse order**, then hyphenate as a UUID (`xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx`).
`SleepCodec`/`VitalCodec` implement this as `ByteArray.toSamsungUuid()`. A captured Fit3
episode uuid stored on the wire as ASCII `179859380171985\0` therefore decodes to
`00353839-3137-3130-3833-393538393731`. Episodes, stages, and combined summaries correlate by
this id (`stage.sleepId == episode.id`, with `episode.combinedId` as a fallback).

## Sleep data model

The Fit3 sleep pipeline uses eight feature types (ids from `ModenParameterConstants`):

| Id | Feature | Record framing | Model |
| --- | --- | --- | --- |
| 16 | sleep episode | length-prefixed | `SleepCodec.Episode` |
| 17 | sleep stage | fixed 8 fields | `SleepCodec.Stage` |
| 18 | sleep data (status binning) | length-prefixed | `SleepCodec.SleepStatus` |
| 137 | sleep combined | length-prefixed | `SleepCodec.Combined` |
| 138 | sleep goal | fixed 8 fields | `SleepCodec.SleepGoal` |
| 139 | sleep raw data | length-prefixed | `SleepCodec.RawData` |
| 140 | sleep snoring | fixed 8 fields | `SleepCodec.Snoring` |
| 82/83/85 | ids inside the above | — | correlation keys |

Stage `kind` values are Samsung's SleepStage enum: `40001` awake, `40002` light,
`40003` deep, `40004` rem. The current OpenFit3 decoder only accepts these values.

Detailed sleep stages are produced by the watch's sensor-hub
`SH_LIBRARY_SLEEP_ANALYZER` only when continuous HR/RRI data is available. If the watch
has only 10-minute HR samples, the episode tag `86` (`extra_data`) is `1` (`STATE`) and
only features 16+139 are sent; with continuous HR (watch `05-measure.period = 0`) the
watch syncs feature 17 stage segments and 137 combined summary (`extra_data = 4` `STAGE`).
OpenFit3 correlates stage `sleep_id` with episode `117` data-uuid, enriches episode
score/efficiency/total-REM from the combined summary, persists episodes, stages,
combined, snoring and goal rows, and the Sleep screen shows per-stage time frames
(`start → end`) plus durations.

Floors climbed (141) uses 7 tagged fields per record after the continuation byte:
1=start time, 2=end time, 3=time offset, 5=update time, 16=floor count (f32),
17=raw list (`le32` byte length, then 8-byte `{f32 floor, time32 endTime}` entries),
117=16-byte data-uuid. Multiple records can appear in one S10 message; the daily
total is the sum of records whose start falls on the current local day, deduplicated
by data-uuid.

S10 sync metadata: `DEVICE_INFO` (type 5) carries tags 1=device, 2=device type,
3=version, 4=last sync time, 5=sync start, 6=sync end, 7=is-last-chunk, 8=reset time.
`FOOD_GOAL` (type 134) is length-prefixed per record with tags 3=time offset,
5=update time, 6=set time, 7=goal type, 8=goal value (f32), 9=goal-by,
16=comment, 117=data-uuid. Feature parsers require the enclosing feature type and
must not scan arbitrary payload bytes for a type id.

### Field maps (authoritative, from `Sleep*Constants` + the plugin parser)

Sleep episode (16) — every field optional except start/stop/uuid:

| Id | Name | Width | Notes |
| --- | --- | --- | --- |
| 117 | data-uuid | 16 | primary key; shared by stage `sleep-id` for correlation |
| 1 / 2 | start / stop | 4 | `time` |
| 3 / 5 | time-offset / update | 4 | `time` (5) / offset (3) |
| 80 | efficiency | 4 | `float` |
| 81 | has-sleep-data | 1 | `0xff` → `-1` (none) |
| 82 | combined-id | 16 | groups multi-device nights |
| 83 | sleep-score | 1 | `u8` |
| 86 | extra-data | 1 | 1=STATE, 2=state-not-enough-hr, 3=state-cont-hr-off, 4=STAGE |
| 40 | total rem duration | 4 | `int` minutes |
| 28–37 | factor 01–10 | 2 | sleep quality factors |
| 151 / 153 | create/modify version | 4 | `int` |

Sleep stage (17) — fixed 8 fields `85, 5, 1, 2, 3, 82, 151, 153`:

| Id | Name | Width |
| --- | --- | --- |
| 85 | sleep-id | 16 (data-uuid of the episode) |
| 1 / 2 | start / stop | 4 |
| 3 / 5 | time-offset / update | 4 |
| 82 | stage | 4 (`int`, SleepStage enum) |
| 151 / 153 | versions | 4 |

Sleep combined (137) — length-prefixed. This is where Fit3 places the real sleep score:

| Id | Name | Width |
| --- | --- | --- |
| 117 | data-uuid | 16 |
| 1 / 2 / 3 / 5 | start / stop / offset / update | 4 |
| 16 / 17 | quality / efficiency | 4 / 4 (float) |
| 18 / 19 / 20 | has-sleep-data / original bed / original wake | 1 / 4 / 4 |
| 21 / 22 | original efficiency / sleep-score | 4 (float) / 1 |
| 23 / 24 | sleep-duration / sleep-cycle | 2 / 1 |
| 25 / 26 / 27 | movement-awakening / physical / mental recovery | 4 (float each) |
| 28–37 | factor 01–10 | 2 (factor 8 = 1) |
| 38 / 40 | data-version / total rem duration | 4 / 4 |
| 151 / 153 | versions | 4 |

Sleep raw (139) — length-prefixed. Field `173` is a `blob`: `le32` byte length, then
repeated `SleepAccRIIData` = 7×`u16` accelerometer bins, `le32` RRI count, then that many
`[u8 heart][u8 flags][u16 RRI]` samples.

Sleep status (18) — length-prefixed. Field `84` is a `blob`: `le32` byte length, then
repeated `[float status][time start]` pairs. Field `83` is the shared sleep-uuid.

Sleep snoring (140) / goal (138) — fixed 8 fields each. Snoring's `16` duration is **8 bytes**;
goal's `16/17/18/19` hold set/bed/wake/sleep times.

### Sleep UI and refresh

`HealthSummaryMapper` feeds the Health tab (duration tile and stage-graph when stages exist,
otherwise a single "Asleep" band over the episode window). Tapping the Sleep tile opens
`SleepScreen`, which lists every persisted episode with its time range, score/efficiency
badges, and stage breakdown from `SleepDetailMapper` (`health/SleepModels.kt`). The screen's
refresh action calls `Fit3Controller.refresh()`, which requests a health snapshot from the
watch; the screen re-renders automatically when `HealthRepository` reports new persisted data.

Legacy sleep ids saved before the UUID fix (plain hex, e.g. `31373938…`) are repaired once at
database open (`OpenFitDatabase.android.kt` `migrateLegacySleepIds`) to the canonical Samsung
UUID so existing episodes match newly captured data.

## Raw stream capture

## Raw stream capture

Enable **Settings → Developer → Record raw Bluetooth stream** to write every actual GATT
write and notification to the app's internal data folder:

```
<app files>/raw_stream/sap_<yyyyMMdd_HHmmss_SSS>.log
```

Each line is tab-separated: `epochMillis`, `TX`/`RX`/`EVENT`, and the exact frame bytes as
lowercase hex (events describe connects, disconnects, and recording changes). A new file
is opened per connection session when packets or events arrive. Recording is off by default.
Separately from this developer capture, decoded watch state and detailed health rows are
persisted by `WatchDataPersister` into the local SQLite database (see `docs/DATABASE.md`),
which can then sync supported records to Android Health.

## Adding new protocol features

1. Add a pure codec under `protocol/codec` (deriving byte grammars strictly; reject
   unknown lengths instead of scanning bytes).
2. Handle its service id in `Fit3ProtocolSession.handleNotification`, mutate
   `ProtocolState`, and return `ProtocolCommand`s for any response frames.
3. Add test vectors from captures under `shared/src/commonTest/kotlin/com/openfit3/protocol`.
4. Only touch `Fit3BleClient` if the feature needs a new transport mechanism (e.g. the
   classic-Bluetooth SPP socket used by service-30 watch-face file transfer). Current
   implementation covers data pull (health, battery, settings, watch-face fetch), time
   sync, phone-to-watch notifications, watch-face selection/delete, and runtime watch-face
   file upload. Pedometer back-sync, media, weather, and firmware/OTA remain extension
   points.
