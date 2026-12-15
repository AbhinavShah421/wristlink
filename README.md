# Wristlink

Use a Wear OS watch (Samsung Galaxy Watch4 and newer, Pixel Watch, …) with an **iPhone**.

Everything is built on public, documented interfaces. Apple's **ANCS** (Apple Notification Center
Service) and **AMS** (Apple Media Service) are Bluetooth LE services that every iPhone exposes to
paired accessories. No iPhone app is needed for notifications.

## Status

| Step | Feature | State |
|---|---|---|
| 1 | iPhone notifications on the watch (ANCS), with actions and swipe-to-clear | **Implemented: needs real-device testing** |
| 2 | Media controls: now playing, play/pause, skip, volume via buttons or bezel (AMS) | **Implemented: needs real-device testing** |
| 3 | iPhone companion app (Swift, CoreBluetooth): Find my iPhone ↔ Find my watch, watch battery; built in the cloud, installed with SideStore | **Implemented: not yet compiled (needs the GitHub cloud build) or device-tested** |
| 4a | Find my iPhone ↔ Find my watch | **Implemented: needs device testing** |
| 4b | Health → Apple Health: heart rate, steps, distance | **Implemented: needs device testing** |
| 4c | Contacts (iPhone → watch) and camera remote (watch shutter for the iPhone camera) | **Implemented: needs device testing** |
| 4d | Album art on Now Playing, looked up by the iPhone app | **Implemented: needs device testing** |
| 5 | Tiles (iPhone music; iPhone status + notifications + Find) and watch-face complications (iPhone battery, notification count) | **Implemented: needs device testing** |

## How the link works

```
 Galaxy Watch (Wear OS)                                  iPhone (iOS)
 ───────────────────────                                 ─────────────
 1. Advertises, soliciting the ANCS UUID ───────────▶    Settings › Bluetooth lists the watch
                                         ◀───────────    2. User taps it → iPhone connects
 3. GATT client back over the same link,
    pairs (prompt on both screens)       ◀──────────▶    bonded, encrypted link
 4. Subscribes to ANCS Data Source + Notification Source
                                         ◀───────────    5. Notification Source: "added uid=42"
 6. Control Point: GetNotificationAttributes(42) ────▶
                                         ◀───────────    7. Data Source: app, title, message, date…
 8. Posts a native Wear OS notification
 9. Swipe / button → PerformNotificationAction ─────▶    notification cleared / call declined

 Media (AMS), on the same link:
10. Subscribes to Entity Update + Remote Command
11. Registers Player / Queue / Track attributes ─────▶
                                         ◀───────────    12. Player name, playback state, volume,
                                                              title, artist, album, duration
13. Play/pause, skip, volume ─── Remote Command ────▶    controls whatever app is playing
```

iOS reconnects to a bonded accessory on its own when it sees its advertisement again. That is why
the watch keeps advertising whenever it is disconnected.

## Repository layout

| Path | What |
|---|---|
| `wear/` | Wear OS app (Kotlin, Compose for Wear) |
| `ios/` | iPhone app (SwiftUI). `project.yml` is an [XcodeGen](https://github.com/yonaskolb/XcodeGen) spec: no Xcode project is committed |
| `.github/workflows/` | Cloud builds: `wear.yml` (APK on Linux), `ios.yml` (unsigned `.ipa` on a macOS runner) |
| `docs/INSTALL_IPHONE_SIDESTORE.md` | Installing the iPhone app without a Mac |

## Wristlink protocol (watch ↔ iPhone app)

The watch hosts GATT service `5a1e0001-…`. Its characteristics: `…0002` protocol version (read),
`…0003` watch → phone (notify), `…0004` phone → watch (write). Both require an encrypted, bonded link.
Each packet is one message, `[type][payload]`:

| Type | Direction | Message |
|---|---|---|
| `0x10` | both | Find device: start ringing |
| `0x11` | both | Find device: stop |
| `0x20` | phone → watch | Status request |
| `0x21` | watch → phone | Watch status: battery %, charging |
| `0x30` | phone → watch | Health sync request: send records with id > `afterId` (u32) |
| `0x31` | watch → phone | Health batch: `epoch` u32, count u8, then records of id u32, type u8, start u32 (Unix s), duration u16 (s), value f32 |
| `0x32` | watch → phone | Health sync done: `lastId` u32, `more` u8 |
| `0x33` | phone → watch | Health ack: records ≤ `lastId` are in Apple Health (watch deletes them) |
| `0x34` | watch → phone | Health data available (wakes the iPhone app to sync) |
| `0x40` | phone → watch | Contacts begin: `syncId` u32, total bytes u32 |
| `0x41` | phone → watch | Contacts chunk: `syncId` u32, offset u32, bytes |
| `0x42` | phone → watch | Contacts end: `syncId` u32, CRC-32 u32 (watch saves only if it matches) |
| `0x43` | watch → phone | Contacts state: CRC-32 of the watch's copy (0 = none); phone resends if different |
| `0x50` | phone → watch | Camera state: open u8 |
| `0x51` | watch → phone | Camera shutter: delay seconds u8 |
| `0x52` | phone → watch | Camera result: saved u8 |
| `0x53` | watch → phone | Camera switch (front/back) |
| `0x60` | watch → phone | Artwork request: id u32, then title, artist, album as NUL-terminated UTF-8 |
| `0x61` | phone → watch | Artwork begin: id u32, total bytes u32 (0 = none found) |
| `0x62` | phone → watch | Artwork chunk: id u32, offset u32, JPEG bytes |
| `0x63` | phone → watch | Artwork end: id u32, CRC-32 u32 |

All integers are little-endian. The record types are 1 = heart rate (bpm), 2 = steps, and
3 = distance (m). Each HealthKit sample gets the sync identifier `wristlink.<epoch>.<id>`, so
re-sent records never duplicate.

The contacts blob is UTF-8 text with one contact per line:
`name \t label \u001F number \t label \u001F number …`.

## Code map (`wear/`)

| File | Purpose |
|---|---|
| `ancs/Ancs.kt` | UUIDs and constants from Apple's ANCS spec |
| `ancs/AncsProtocol.kt` | Event parsing, command builders, Data Source reassembly (unit-tested) |
| `ble/GattSession.kt` | Coroutine wrapper that serializes Android GATT operations |
| `ble/Bonding.kt` | Waits for pairing to finish |
| `ble/IphoneLink.kt` | Advertising, incoming connection, ANCS subscribe, notification pipeline |
| `companion/` | Wristlink protocol and the GATT server the iPhone app talks to |
| `health/` | Health Services passive monitoring → local SQLite queue → sync to iPhone |
| `contacts/` | Contacts blob format and storage (verified with CRC-32, saved atomically) |
| `ui/ContactsScreen.kt`, `ui/CameraScreen.kt` | Contact list and details; remote shutter with 3 s timer |
| `notify/WatchRinger.kt` | Rings and vibrates the watch for "Find my watch" |
| `ams/Ams.kt` | UUIDs and constants from Apple's AMS spec |
| `ams/AmsProtocol.kt` | Entity Update parsing, registrations, `MediaState` (unit-tested) |
| `ams/Artwork.kt` | Album key and small LRU cache for cover art |
| `companion/BlobReceiver.kt` | Reassembles chunked files (contacts, artwork) and checks their CRC-32 |
| `notify/WatchNotifier.kt` | Native watch notifications and their actions |
| `service/LinkService.kt` | `connectedDevice` foreground service that keeps the link alive |
| `ui/HomeScreen.kt` | Status, Now Playing chip, notification list, permissions |
| `tiles/` | Now Playing and iPhone tiles; `SurfaceUpdates` refreshes tiles and complications on change |
| `complications/` | iPhone battery (ring or text) and notification count for watch faces |
| `ble/BatteryService.kt` | Standard Bluetooth Battery Service, read from the iPhone (no app needed) |
| `ui/NowPlayingScreen.kt` | Track info, progress ring, play/pause/skip, volume (buttons or bezel/crown) |

## Build

Requires JDK 17+ and the Android SDK (platform 36).

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew :wear:testDebugUnitTest :wear:assembleDebug
# → wear/build/outputs/apk/debug/wear-debug.apk
```

## Install on a Galaxy Watch

1. On the watch: **Settings › About watch › Software › tap Software version 5×** to enable
   Developer options. Then **Developer options › ADB debugging** and **Wireless debugging** on.
2. In **Wireless debugging › Pair new device**, note the IP:port and code, then on your computer:
   ```bash
   adb pair <ip>:<pair-port>        # enter the code
   adb connect <ip>:<port>
   adb install -r wear/build/outputs/apk/debug/wear-debug.apk
   ```
3. Open **Wristlink** on the watch and tap **Allow Bluetooth**.
4. On the iPhone: **Settings › Bluetooth** → tap the watch under *Other Devices* → **Pair** on
   both screens → allow **Share System Notifications**.

To debug: `adb logcat -s IphoneLink`.

### Tiles and watch-face complications

- **Tiles:** swipe left from the watch face to the end, tap **+ Add tile**, and pick
  **iPhone music** or **iPhone**. The music tile has play/pause/skip and album art; tapping
  elsewhere opens Now Playing. The iPhone tile shows connection, iPhone battery, the two latest
  notifications and, when the iPhone app is connected, a **Find iPhone** button.
- **Complications:** long-press the watch face › **Customize** › tap a slot › **Wristlink** ›
  **iPhone battery** or **iPhone notifications**. Samsung's own faces only offer some slots to
  other apps; most Wear OS faces work.
- iPhone battery comes straight from the iPhone over Bluetooth, so it works without the iPhone app.

## Known limits

- **A Galaxy Watch needs an Android phone for first-time setup** (Galaxy Wearable app).
  Afterwards it can be used with the iPhone. No app can avoid this.
- **No replying to iMessage/SMS**: ANCS only exposes a positive and a negative action.
- **Media**: AMS has no absolute volume or seek, only volume up/down steps and skip. Album art is not
  part of AMS, and iOS does not let apps read another app's artwork, so the iPhone app looks the
  cover up by name in Apple's iTunes catalogue. Usually right for music; often missing for
  podcasts, radio and videos. Needs the iPhone app running (it can be in the background).
- **Health**: no sleep data. Health Services doesn't provide it, and Samsung's sensor SDK needs
  partner approval. Heart rate is recorded only as often as the watch measures it (see the Samsung
  Health heart-rate setting). Data waits on the watch for up to 14 days if the iPhone is away.
- **Contacts**: names and numbers only, and read-only on the watch. Tapping a number dials only on
  watches with their own mobile service (LTE); a paired iPhone can't be told to place a call.
- **Camera remote**: iOS allows the camera only while the iPhone app is on screen, so open
  *Camera remote* on the iPhone first. Bluetooth is too slow for a live preview on the watch.
- **Calls**: you can see, accept or decline incoming calls. Call *audio* stays on the iPhone.
- Advertising with the ANCS solicitation needs Wear OS 4+ (API 31). On Wear OS 3 the watch will not
  show up in iOS Bluetooth settings until the companion app (step 3) exists.
- Untested on hardware so far: the protocol code is unit-tested, but pairing and reconnect behaviour
  must be verified on a real watch and iPhone.
