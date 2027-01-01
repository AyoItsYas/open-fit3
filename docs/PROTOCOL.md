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
for a raw 105-byte link handshake (`byte[0] == 0x68`, `byte[1] == 0x14`). This is a GATT
notification sent as a raw packet (not SAP-framed) almost immediately after the CCCD write
(observed ~3 ms later). Verified on a stock watch:

- Reply by flipping byte 1 to `0x15` and keeping every other byte identical.
- If the handshake is left unanswered, the watch drops the link about 10 s later
  (GATT status 19) and sends the same handshake again after reconnecting.
- Layout observed in the 105-byte packet: byte 0 `0x68`; byte 1 `0x14` request / `0x15`
  reply; ASCII `SAMSUNG_ACCESSORY__` at offset 6; watch name (`Galaxy Fit3 (F684)`) at
  offset 0x32; a second `SAMSUNG` at offset 0x42; **negotiated SAP transport MTU** as
  big-endian u16 at `byte[0x2c..0x2d]`, observed `01 f4` = **500**.
- The GATT MTU reported by Android is 512 (`requestMtu(517)`); the SAP transport MTU of
  500 from the handshake is what governs SAP framing below.
- Because the handshake arrives before a host client can connect, the `fit3-bridge`
  service retains the latest notification while no host client is attached and replays it
  to the first client. In `probe.py` the reply is automatic.

## SAP framing

Frame = `[length prefix][body][CRC16(body)]`. CRC is CRC-16/MODBUS (reflected polynomial
`0xA001`, initial value 0, no final xor), stored **big-endian** for both the prefix CRC and
the body CRC.

- With SAP transport MTU 500 (the value negotiated in the link handshake), every observed
  frame uses the long prefix, even one-byte payloads:
  `[lenHi][lenLo][crc16(lenHi,lenLo)]` then body then `crc16(body)`. `len` is the body
  length; total frame size = `4 + len + 2 <= 500`.
- Short prefix (transport MTU < 256, per original notes, not used with MTU 500):
  `length` as two equal bytes.
- Body layout: `[flags][b1]` then, for single/FIRST only, `[serviceId][serviceId]`, then
  payload. Continuations carry only `[flags][b1]` then payload.
- `flags = (kind << 1)` (bits 7-6 clear = data frame): kind `0` = single (`flags 0x00`),
  `1` = FIRST (`flags 0x02`), `2` = CONTINUE, `3` = LAST (`flags 0x06`). No control frames
  were seen in the verified sessions.
- `b1 = (stream << 5) | sequence`: OpenFit3 uses stream 2 on every frame, so first/single
  has `b1 = 0x40` and the single continuation has `b1 = 0x41`. Sequence 0 is the
  first/single frame; it is not varied per message in the observed captures.
- Maximum payload in a single/FIRST SAP frame is 490 bytes (body 494 + 4 prefix + 2 CRC =
  500). Longer payloads are split FIRST + LAST: e.g. the 875-byte capability payload is
  sent as 490 + 385 bytes, and a 970-byte health chunk as 490 + 480 bytes.

Service ids observed on the watch: OOBE 1, call 3, weather 5, watchface 6, notifications 7,
media 9, health 10, settings 11, alarm 13, widgets 15, quick messages 18, quick panel 19,
apps 24, OTA 30. Two additional ids appear in every fresh session and are not identified
yet: **4** (sends variable request id 6: `86 00`) and **8** (sends fixed requests
`0c`, `0d`, then `07 11 00 00 00 00 00 00 00 00`). Service 15 sends a repeated fixed
request id 0 with a 0x14-byte nested parameter list (83 bytes total, starting
`00 01 14 03 17 02 01 03 15 ...`), and service 24 replies with a variable response
id 0 (`c0 02 01 03 0a ...`) during setup.

## Message headers

`SaMessageCodec` implements Samsung message headers:
`format:1 | type:1 | messageId:6` (format fixed=0/variable=1, type request=0/response=1).
Observed examples: fixed request `0d`, fixed response `4d`, variable request `80`/`90`,
variable response `c0`; service 10 uses Moden-style headers (`03` request, `43` response,
`82` sync data, `42` sync ACK, `A0`/`E0` capability, `A2`/`E2` gateway-manager capability).

## Handshake and data pull

Verified on a stock watch with a fresh BLE connection (OpenFit3 disabled, independent
`fit3-bridge` + `probe.py`). Payloads below are SaMessage/Moden payloads inside the SAP
frame unless marked as a raw link packet.

1. **OOBE (service 1, phone-initiated)**. The watch does not start OOBE by itself. After
   the link handshake the phone sends, in order:
   - `watchInfoRequest`: TX `01 04 02 00 00 00 05 00 0e` (9 bytes) → RX header `41`
     (120 bytes). Decoded fields include tag 1 `R390XXU0AZA3`, tag 2 `Galaxy Fit3`,
     tag 3 `SM-R390`, plus serial/region/battery/TWiD fields.
   - `deviceStatusRequest`: TX `02 01 00` → RX header `42`, payload
     `01 01 02 01 03 01 04 01 05 01 06 01 07 01 09 00 0a 01 0b 01 0c 01 0d 01 0e 01`.
   - `initSettingsRequest`: TX
     `83 01 0d 00 02 00 03 0a <10-byte ASCII Unix seconds> 04 00 58 4d 05 01`
     (24 bytes with `1798808750`; `58 4d` = `"XM"`) → RX `43 01 1e 02 00 03 01`.
   - `userAgreementRequest`: TX `84 01 01` → RX `44` (single byte).
   - Timing/order in the observed fresh session: the watch's initial burst (below)
     arrives ~30 ms after the link handshake reply; OOBE runs over ~0.8 s. The pairing
     of `44` can arrive after the first health capability request (`A2`/`E2`), so drivers
     must not block waiting for `44` before servicing service 10.
   - Initial watch burst before OOBE: svc 4 `86 00`; svc 8 `0c`, `0d`; svc 7
     `90 01 06 01 31`; svc 9 `01 01 02`; svc 15 `00 01 14 03 17 02 01 03 15 ...` (83 bytes);
     svc 10 `89 e0 <seqLo> <seqHi> 22 85 01 02 4c 27 03 05 03 23 11 00 00 00 10 00 11 0a 00 00 00 65 6e 5f 47 42 65 6e 5f 47 42`.
     After setup the watch also sends svc 8 `07 11 00 00 00 00 00 00 00 00` and svc 24
     `c0 02 01 03 0a ...`.
2. **Health capability (service 10, Moden headers)**. Observed fresh-session order:
   - Watch sends `A2` (`GM_REQUEST_CAPABILITY`): `a2 02 e0 <seqLo> <seqHi> e1 2d 01`
     (8 bytes; count byte `02`, params `E0` sequence and `E1 2d 01`).
   - Phone replies `E2` with 6 params (22 bytes):
     `e2 06 d0 02 d1 00 d2 3b e7 6a 00 d3 c0 29 5c 00 e0 <seqLo> <seqHi> e1 2d 01`.
     `D2`/`D3` are little-endian u32 version values (observed `0x6ae73b` and `0x5c29c0`);
     `E0`/`E1` echo the request.
   - Watch sends a `0x03` (`REQUEST_DATA`) frame, e.g.
     `03 e0 <seq> 04 02 01 01 05 19 ...`; phone acknowledges
     `43 e0 <seq> 04 02 01 01`.
   - Watch sends `A0` (`WEARABLE_REQUEST_CAPABILITY`) as an **875-byte** payload split
     across two SAP frames: first frame payload 490 bytes (`flags 0x02`, includes svc 10
     twice), last continuation payload 385 bytes (`flags 0x06`, svc omitted). Payload
     starts `a0 17 e0 <seqLo> <seqHi> ...` (`0x17` = 23 top-level params).
   - Phone replies in one SAP frame with a **48-byte** binary Moden capability response
     advertising protocol 4.51:
     ```
     e0 0c e0 <seqLo> <seqHi> a1 04 51 a2 3b e7 6a 00 c0 02 c1 00 c2 02
     ae 01 04 03 00 ac 03 ad 01 00 b1 01 b3 04 01 0c e9 03
     c3 01 01 03 01 02 05 03 04 10 27
     ```
     `e0 0c` = header + 12 params; `E0` echoes the watch sequence; `A1 04 51` is
     protocol 4.51. The rest is the stock Samsung Health 7.1.4.003 builder
     (`WearableDeviceCapability.a`) as previously documented: `A2` SHealth version,
     `C0 02` response, `C1 00` sender shealth, `C2 02` receiver wearable,
     `AE 01 04 03 00` binning (pedometer=4, sleep=0), `AC 03` Android config,
     `AD 01 00` launch unsupported, `B1 01` common sync, `B3 04 01 0C E9 03` tracker
     feature (`sleep_message` version **1001**), `C3` wearable-message capability
     (`message_version` 5.03, gzip, size 10000). The stock phone response does **not**
     include request_data_manifest, device_feature or 2way_data; those are parsed from
     the watch's incoming `A0`.
   - After setup the phone sends `34` (`mobileCapabilityRequest`, fixed request id 52,
     no params) as a probe; the watch re-sends the same fragmented `A0` with a new
     sequence and the phone replies with the same `E0` (48 bytes) echoing that sequence.
     This was verified independently end-to-end.
3. **Health sync (service 10)**:
   - Phone requests data with `0x03`. Captured payload is **31 bytes** including the
     `03` header and `E0` sequence:
     `03 e0 <seqLo> <seqHi> 05 19 01 00 02 00 00 03 04 33 04 00 00 00 00 05 00 00 00 00 06 <le32 syncTime> 07 01`
     (example: `03 e0 14 27 05 19 01 00 02 00 00 03 04 33 04 00 00 00 00 05 00 00 00 00 06 bd d1 98 45 07 01`).
     The feature block begins with type `0x05` (DeviceInfo); earlier notes called this a
     25-byte body, but the observed payload is 31 bytes total (4 header/sequence + 27
     bytes starting with `05`).
   - Watch answers with **response** `43 e0 <seq> 04 02 01 01`, sometimes followed by
     DeviceInfo fields (`... 05 19 01 ...`). A watch→phone `0x03` request is also
     acknowledged by the phone with `43 e0 <seq> 04 02 01 01`. (The earlier note that the
     watch replies with `0x03` is not what was observed; `0x03` is the request header and
     `0x43` the response/ack header.)
   - Watch sends `0x82` (`SYNC_DATA`) frames: `82 <count> e0 <seqLo> <seqHi> ...`.
     Phone ACKs with `42 02 e0 <seqLo> <seqHi> 04 02 01 01`. The sequence is
     little-endian u16.
   - Large payloads are carried in **Moden chunks** with header byte **`0x3F`** (decimal
     63): `3f <flag> <u32le index>` followed by up to 964 bytes of data (970 bytes total
     for a full chunk). Observed flags: `08` first chunk (index 0), `09` middle chunks,
     `0a` final chunk. Each 970-byte chunk is itself split over SAP into 490 + 480 payload
     bytes. Reassembled chunk data starts with the normal Moden message, usually
     `82 ...`. After the final chunk the receiver ACKs once with **`0x3E`** (decimal 62):
     `3e 09 <u32le nextIndex>` where `nextIndex = lastIndex + 1` (observed
     `3e 09 02 00 00 00` after final index 1, and `3e 09 09 00 00 00` after final index 8).
     No per-intermediate-chunk ACK was observed. Earlier wording “chunk id 63 / id 62”
     meant these decimal byte values (`0x3F`/`0x3E`), not literal `0x63`/`0x62`.
4. **Battery/settings (service 11)**: battery is message id 2 with params 5=percent,
   6=charging mode. Verified read-only independently: TX `02` → RX
   `42 06 00 05 1e` (header `0x42` response id 2; parameter 6=charging mode 0, parameter
   5=percent `0x1e` = 30%). After `BatteryCodec` decodes the frame and updates
   `ProtocolState.battery`, `Fit3ProtocolSession.onBatteryReading` fires; the BLE client
   forwards that typed reading to the profile trigger subsystem (`band/profile/trigger`)
   rather than reparsing raw frames.
   Full settings is message id 32 (`0x60`). Verified independently: TX `20` → RX
   `60 16 00 00 01 00 02 00 03 01 04 01 05 01 00 06 01 00 07 01 08 00 09 00 0a 00 0b 00 0c 00 0d 01 0e 07 00 0f 14 00 10 00 00 11 01 00 12 00 00 13 01 14 00 15 00`
   (0x60 response id 32, `0x16` = 22 parameters, then parameter ids `0x00..0x15` with
   schema widths). Additional watch-initiated settings frames observed in the same fresh
   session: `10 20 00` (fixed request id 16, parameter 32=0) and `23 20 01` (fixed request
   id 35, parameter 32=1); their semantics are not yet confirmed. The watch's Sleep mode toggle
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
   (`WF_ID`=4, `WF_SAMPLER_ID`=29), `DELETE_BANDFACE` id 5 (same params). Read-only
   queries were re-run independently and returned the same replies as the reference:
   TX `02` → RX `42 04 6e 1d 00` (current face id 110, sampler 0);
   TX `00` → RX `c0 00 6e 01 0a 02 01 03 01 18 08 04 6e 05 05 31 30 30 30 32 06 0e 77 66 5f 6e 61 6d 65 2d 30 30 31 31 30 30 08 00 09 00 0a 00 0b 01 0c 00`
   (46 bytes); TX `09` → RX `49 19 01` (order type 1).
   The watch broadcasts face switches as a fixed request id 3 (captured `03 04 fe 1d 00` = face 254, sampler 0).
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
   notifications are not transmitted. Verified independently: TX `0d` → RX
   `4d 08 00 01 01 01 02 01 03 01 04 01 05 03 07 01 06 02 34 70` (20 bytes).
   The watch's initial service-7 frame is
   `90 01 06 01 31` (variable request id 16), and during a fresh session it also sends
   `16 15 00 16 00 17 01 18 01 19 01 20 00 21 00` (fixed request id 22 with parameters
   `0x15..0x21`). New notifications use a variable request header with
   message id 0 (popup) or 5 (silent), an attribute count, then TLV fields: 0 fixed=1,
   1 sequence (le32), 6 app id (short text, stable per package; Telegram = 226), 2 timestamp
   (le64 ms), 3 title (short text ≤60 bytes), **4 body (u16le length + ≤100 bytes text)**,
   14 app name (short text), 15 fixed=1, 16 fixed=0, optional 12 category, optional 13
   can-reply, and 18 package name (short text). (The earlier “u8 id + le16 length” body
   description was off by one: a captured notification frame is
   `80 0a 00 01 | 01 01 00 00 00 | 06 05 "49615" | 02 0e d7 e3 d0 a2 01 00 00 | 03 10 "Charging control" | 04 19 00 "Battery is charged to 70%" | 0e 0e "Android System" | 0f 01 | 10 00 | 12 07 "android"`.)
   The watch acknowledges with an 8-byte packet
   starting `40 01 <le32 sequence> 0b <accepted>` and emits band commands (delete, show on
   phone, clear all, reply). The watch also reports Do Not Disturb changes on service 7 as
   fixed request message id 21 with parameter 20 (`15 14 01` = DND on, `15 14 00` = DND off);
   the phone mirrors this to the Android interruption filter using notification policy access.
   Phone-side DND changes are sent back to the watch with the same service-7 message, with
   duplicate state broadcasts suppressed. The watch's "Mute notifications on the phone"
   setting: note that the captured `17 14 01` (fixed request id 23, parameter 20 = on) was a
   **phone→watch** frame sent right after the `4d` capability response, not a watch request;
   the watch's own initial service-7 state frame is the `16 15 00 ...` frame above.
   `17 14 01` is persisted as `NotificationSyncSettings.mutePhoneNotifications` and sent
   during setup; the watch's inactive-only notification setting is a separate packet:
   fixed request message id 24 with parameter 20 with inverted wire polarity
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
   `[id][0x00][count]` followed by repeated `[0x01][len][utf8]` entries. Captured examples
   from a fresh session:
   - TX id 0: `00 00 03 01 03 "Yes" 01 02 "No" 01 14 "Can't talk right now"` (header `00`,
     reserved `00`, count 3, then three `[01][len][utf8]` entries)
   - TX id 1: `01 00 03 01 0f "Please text me." 01 12 "Can you call back?" 01 13 "I'll call you back."`
   OpenFit3 seeds the stock default call-reject messages so the watch's
   decline-with-message UI is populated.
9. **Watch faces (service 6)**: after setup completes and on every refresh, the phone
   requests the current face (message id 2), then 120 ms later requests all faces info
   (message id 0), then 240 ms later requests the current order type (message id 9).
   Independent run of the three read-only requests: TX `02` → `42 04 6e 1d 00`,
   TX `00` → `c0 00 6e 01 0a ...`, TX `09` → `49 19 01` (identical to the reference).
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

Health feature type ids are separate from outer command ids. A `SYNC_DATA` frame is
`[0x82][numberOfTotalParams]` followed by that many top-level parameters:

- `0xE0` sequence number: 2 little-endian bytes.
- `0x05` DeviceInfo: 1-byte payload length followed by its tagged payload.
- a data feature type (e.g. 16, 17, 10, 141): a per-record stream. The watch may emit
  multiple feature parameters in one frame (captured floor frames repeat type 141 for
  each record and end with a DeviceInfo footer), so codecs must walk the whole parameter
  list rather than assuming the feature is at `message[5]`.

Feature record streams:

- **Length-prefixed records** — `[continuation byte][le32 length][record bytes]`.
  Uses: 16 sleep, 19 stress, 10 heart rate, 112 SpO2, 18 sleep-data,
  128 exercise, 137 sleep-combined, 139 sleep-raw, 134 food-goal.
- **Fixed field-count records** — `[continuation byte][N tagged fields]` (no length).
  Uses: 7 pedometer intervals (12 fields), 14 water (6), 17 sleep-stage (8),
  141 floors (7), 140 sleep-snoring (8), 138 sleep-goal (8).

Field encodings (Samsung "Moden" convention, all little-endian on the wire):

| Encoding | Width | Used for |
| --- | --- | --- |
| `time` | 4 bytes | start/stop/update times. `(le32 + 631152000) * 1000` ms; `0` stays `0`. |
| `time_offset` | 4 bytes | UTC offset. `le32` signed (the Fit3 stores milliseconds here, e.g. `19800000` = +05:30). |
| `int`/`long` | 4 bytes | counters, versions (create/modify `sh_ver` = `151`/`153`). |
| `float` | 4 bytes | efficiency, recovery, awakening (IEEE-754). |
| `u16` | 2 bytes | Sleep factors, sleep duration. (The sleep decoders also accept a 4-byte-slot variant.) |
| `u8`/`byte` | 1 byte | Sleep score, has-sleep-data, extra-data, sleep cycle. (The sleep decoders also accept a 4-byte-slot variant.) |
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
| 28–37 | factor 01–10 | 2 |
| 38 / 39 / 40 | data-version / extra-data / total rem duration | 4 / 1 / 4 |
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

## Hardware verification

On 2027-01-01 the phone↔watch protocol was exercised from the host with the independent
`fit3-bridge` service and `tools/fit3-bridge/probe.py` (OpenFit3 disabled, fresh BLE link):

- Link handshake `68 14 …` → `68 15 …`; negotiated SAP MTU 500 (`01 f4` at 0x2c).
- SAP long-prefix framing, CRC-16/MODBUS, single and FIRST/LAST fragments; 875-byte `A0`
  reassembled from 490 + 385 byte SAP frames.
- OOBE sequence (`01`/`41`, `02`/`42`, `83`/`43`, `84`/`44`) and the watch's initial
  service 4/8/7/9/15/10 burst.
- Health capability `A2`/`E2`, `A0`/`E0`, the `34` probe re-sending `A0`, and the exact
  48-byte capability response.
- Health sync: phone `03` request → watch `43` response; watch `82` → `42` ACK;
  `3F` chunk stream → `3E` final-chunk ACK (decoded from `3f 08/09/0a` chunks).
- Battery (`02`/`42`), full settings (`20`/`60`), notification capability (`0d`/`4d`),
  and watch-face reads (`02`/`42`, `00`/`c0`, `09`/`49`).

To reproduce a fresh session (the watch link must fully drop to re-trigger the raw
handshake):

```bash
tools/fit3-bridge/fit3-bridge.sh down
sleep 12   # wait for the BLE ACL to close
tools/fit3-bridge/fit3-bridge.sh up
python3 tools/fit3-bridge/probe.py sync
```

`probe.py` logs every RX/TX frame with timestamps; pass `--log work/logs/<name>.log`.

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
