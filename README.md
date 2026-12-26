# TUNIVO

TUNIVO is an offline-first native Android music player written in Kotlin and Jetpack Compose. It indexes the music already on the phone, plays it with Media3 ExoPlayer, and never copies, uploads or re-encodes audio. Bluetooth features are optional extras: playback never depends on them.

## Status

| Area | State |
| --- | --- |
| Phase 1: foundation (project, Room index, MediaStore/SAF scanning, metadata) | Done |
| Phase 2: local player (Media3 service, queue, notification, playlists, search, UI) | Done |
| Phase 3: performance (paging, bounded caches, no polling, on-device diagnostics) | Implemented; measured on the JVM only |
| Phase 4: Bluetooth single-device output (capability + preferred device) | Implemented; multi-device Bluetooth discontinued — use Room Session |
| Phase 5: polish | Design-system UI (Midnight Glass, splash, bottom nav, Home/Library/Room/Themes) matched to the TUNIVO reference |
| Phase 6: release | Signed release APK and AAB build with credentials kept out of the repo; no Play Store assets, no production key created yet |
| Support, About, Privacy, app exit cleanup | Implemented; exit cleanup and links tested on JVM and one emulator, not on physical phones (see [docs/APP_EXIT.md](docs/APP_EXIT.md)) |
| Room Session (Wi-Fi group listening) | Implemented; protocol and transfer tested over loopback sockets; not tested on multiple physical phones (see below) |

## Build, run, test

Requirements: JDK 17+, Android SDK with platform 36 (set `ANDROID_HOME` or `local.properties`).

```bash
./gradlew assembleDebug            # debug APK (application id com.tunivo.app.debug)
./gradlew testDebugUnitTest        # JVM, Robolectric and Compose UI tests
./gradlew lintDebug                # Android lint (aborts on errors)
./gradlew bundleRelease assembleRelease   # needs your signing credentials, see below
```

Release signing credentials come from the environment (`TUNIVO_STORE_FILE`, `TUNIVO_STORE_PASSWORD`, `TUNIVO_KEY_ALIAS`, `TUNIVO_KEY_PASSWORD`) or from an untracked `keystore.properties` (copy `keystore.properties.example`). No key or password is committed, and `assembleRelease` / `bundleRelease` stop with a clear message if they are missing instead of producing an unsigned or debug-signed file. Outputs: `app/build/outputs/bundle/release/app-release.aab` (upload to Play Console) and `app/build/outputs/apk/release/app-release.apk`. Full steps, the upload key versus Play app signing key, keystore backup and recovery, and verification commands are in [docs/RELEASE.md](docs/RELEASE.md).

The APKs under `releases/` and `download/` are signed with a throwaway test key. They are for trying the app, not production builds, and are not what the website should offer.

Install the debug APK on a device or emulator (`adb install app/build/outputs/apk/debug/app-debug.apk`), grant the audio permission on first launch (or pick a folder instead), and the library fills in the background.

## Versions

Kotlin 2.3, AGP 8.13, Gradle 8.13, minSdk 26, compileSdk/targetSdk 36. The Compose BOM is pinned to 2025.12.01 on purpose: newer BOMs require AGP 9.1 and compileSdk 37. Compose, Media3 (`exoplayer` + `session` only, no `media3-ui`; the UI is custom), Room, Paging 3, and coroutines are the only runtime dependencies. Each has a direct job: Room is the index, Paging keeps big lists lazy, Media3 is the player and media session, Compose is the UI. WorkManager is not used because nothing needs deferred background work.

## Architecture

```
app/src/main/java/com/tunivo/app/
  ui/            home, player, library, search, room, settings, theme, components, lyrics
  playback/      MusicPlaybackService (MediaSessionService), PlayerController, QueueManager
  library/       MediaStore + SAF scanning, ScanPlanner, metadata, artwork, repositories
  database/      Room entities, DAOs, migrations
  bluetooth/     single-device output listing and preferred-device routing
  performance/   timing monitor, cache manager, memory trimming
  permissions/   permission helpers
  core/ models/  prefs, text normalization, row models
```

- **Library engine.** MediaStore is the primary source. `ScanPlanner` compares each file's stored stamp (date modified, size) and classifies it as added, modified or unchanged, and reports removed ids; only changed rows are written, in batches of 500 from a streaming cursor. On Android 11+ the MediaStore generation number lets an unchanged library skip the walk entirely. A `ContentObserver` (registered only while the app is visible, debounced 1.5 s) triggers incremental scans, so there is no rescan on every launch. Optional SAF folders are walked recursively with persisted URI permission; files already present in MediaStore are skipped. Audio files are never copied.
- **Metadata.** Tags come from `MediaMetadataRetriever`, then MediaStore, then the filename. Values that had to be guessed are flagged rather than presented as fact. User edits live only in the database (the audio files are never modified) and survive re-scans.
- **Artwork.** Loaded lazily; a byte-bounded RAM LRU plus a negative cache. Embedded album art is preferred (decoded near target with high-quality downscale), then MediaStore thumbnails. Display targets: list 128, mini/small 256, library 512, Now Playing 1080. Disk cache holds ≤48 MB of WebP derivatives. Songs without art get one of four bundled fallback covers (`drawable-nodpi/artwork_*.webp`, also under `assets/artworks/`), assigned by a stable albumId/songId hash. Online artwork lookup is not enabled (no licensed source configured).
- **Branding.** Official note icon + wordmark (`TunivoIcon` / `TunivoWordmark` / `TunivoBrandLockup`), adaptive launcher, Compose splash with tagline, and Amphitter developer profile artwork on About / Support.
- **Playback.** `MediaSessionService` + `MediaController`. Controller items carry only a media id; the service resolves them from Room, and restores the last queue through `onPlaybackResumption`. Gapless playback, audio focus, becoming-noisy handling, notification, lock screen and headset buttons come from Media3. There is no equalizer, resampling or volume boosting; volume is the system volume. Unplayable files are skipped (at most 5 in a row). A play is counted after 30 s or half the track. Large queues are windowed to 1000 ids around the tapped song. ExoPlayer is released when playback stops.
- **Search.** Debounced (120 ms), `flatMapLatest`, over a normalized `searchKey` (NFD, diacritics stripped, lowercase) of title, artist, album, genre and filename. Songs use tokenized `LIKE` queries with `LIMIT 200`. There is deliberately no index on `searchKey`: a leading-wildcard `LIKE` cannot use a B-tree index, and at library sizes around 10k rows a table scan is a few milliseconds (see numbers below). Artists/albums/genres are filtered in Kotlin because SQLite `LIKE` cannot ignore diacritics. If you target far larger libraries, move to an FTS table.
- **Playlists.** Stored as references to song ids, with ordering. Missing songs show as "Song unavailable" instead of crashing. Favorites, recently played and recently added are built in.

## Permissions

| Permission | Why |
| --- | --- |
| `READ_MEDIA_AUDIO` (API 33+) / `READ_EXTERNAL_STORAGE` (<=32) | Index and play the user's music. Optional: pick a folder through SAF instead. |
| `POST_NOTIFICATIONS` | Media notification; asked once, at first playback. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Background playback. |
| `BLUETOOTH_CONNECT` (API 31+), `BLUETOOTH` (<=30) | Read the connected audio output and capability status. Never required to play. |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `WAKE_LOCK` | Room Session local TCP connections, detect Wi-Fi/hotspot, hold a Wi-Fi lock and keep the CPU awake while a room is open. `INTERNET` is also used for update checks and downloads (see Updates). Room traffic never leaves the local network. |
| `REQUEST_INSTALL_PACKAGES` | Hand a verified update to Android's installer, which always asks the user. Not allowed for Play Store builds. |

| `CAMERA` | Only the Join Room QR scanner, asked when you tap Scan QR code. Not required: the 6-digit code works without it. |
| `CHANGE_WIFI_STATE`, `NEARBY_WIFI_DEVICES` (API 33+, flagged `neverForLocation`), `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION` (<=32) | Only for the optional "Create TUNIVO hotspot" button (`WifiManager.startLocalOnlyHotspot`). Asked when that button is tapped, never at start. TUNIVO does not read or store location; Android 12 and older simply group hotspot control under Location and also need the Location setting on. Not needed for Personal Hotspot or Wi-Fi rooms. |

No contacts or broad storage permission, and no location use. The in-app QR scanner reads the camera live (CameraX + ZXing, no Google Play services); nothing is recorded, saved or sent. No Bluetooth scanning; the app never uploads anything.

## Bluetooth

Bluetooth is for **single-device** playback only: list connected outputs and optionally prefer one through `AudioManager` / ExoPlayer. Each participant in a Room Session uses their own headphones normally.

**Multi-device Bluetooth output (LE Audio broadcast / Auracast / dual A2DP) is discontinued.** Group listening is Wi-Fi Room Session: the host transfers a local file and each phone plays it. There is no Listening Room screen and no claim that one phone can drive several Bluetooth receivers at once.

`BluetoothCapabilityDetector` reports hardware, permission and LE Audio support for the output chip. Observation is event-driven (`AudioDeviceCallback`), registered only while the UI collects it.

## Measurements (honest scope)

No emulator or physical device was available in the build environment, so there are **no on-device measurements** of startup time, scrolling, memory, battery, or Bluetooth. The numbers below are from the JVM/Robolectric test suite (in-memory Room, desktop CPU) and show query design, not phone speed:

| Songs | Insert (ms) | Search (ms) |
| --- | --- | --- |
| 100 | 2 | 0 |
| 1,000 | 19 | 1 |
| 5,000 | 99 | 7 |
| 10,000 | 171 | 8 |

`ScanPlanner` classifies 10k files in about 4 ms. The Settings > Diagnostics screen records real timings (first frame, search, scan) on the device, so run it on a phone to get actual figures.

**Rust/JNI is not used.** The measured hot paths (scan planning, search) are already in single-digit milliseconds on the JVM; the cost of an NDK toolchain, JNI boundary and larger APK is not justified by any benchmark. The `rust-core/` directory from the spec was therefore not created.

## Logo and themes

`logo_dark` (white wordmark) is shown on the dark theme and `logo_light` (black wordmark) on the light theme, chosen from the resolved theme (`LocalIsDark`). The launcher icon is the icon mark cut from the logo on a dark `#0F1214` background (adaptive icon). Settings > Theme switches Light / Dark / System; the status and navigation bar icons follow the choice, not just the system setting.

## Room Session (local Wi-Fi group listening)

A host creates a room and picks songs. Friends join by QR code or 6-digit code, receive the host's current song over the local network, and play it through their own speaker or Bluetooth headphones, scheduled against a shared clock. No internet, cloud, or LE Audio is involved. Every phone needs TUNIVO.

**Network.** Same Wi-Fi, or **My hotspot** mode (below). Wi-Fi Direct support is detected and mentioned in guidance, but **not implemented**. Mobile data is never used. A host with no Wi-Fi/hotspot address cannot create a room.

**Hotspot mode (no router, no internet).** On Create Room, choose Connection > My hotspot. Two ways to get a hotspot, and neither uses hidden APIs, root or reflection:

1. *Your phone's own Personal Hotspot.* Android has no public API to switch it on or to ask whether it is on, so TUNIVO offers a Hotspot settings button (tries the system tethering page, falls back to Wireless settings, then Settings), and treats the hotspot as on only when it finds an address on the phone's own access-point interface (`ap*`, `swlan*`, `softap*`, `wlan1`, or `wlan0` when the phone is not joined to any Wi-Fi). It re-checks on resume and has a Check again button. Interface naming is vendor-specific, so some phones may not be recognised; then use the second option or the Wi-Fi mode on the host's own Wi-Fi.
2. *A TUNIVO hotspot* via `WifiManager.startLocalOnlyHotspot` (API 26+). Shown as on only after Android calls `onStarted` and an address for this phone is visible on it; otherwise the failure reason (no channel, incompatible mode, tethering disallowed, missing permission, Location off on Android 12 and older) is shown. It displays the network name, password and a standard Wi-Fi QR (phone camera or Google Lens). It has no internet, it is closed when the room ends, and some phones switch off their own Wi-Fi connection while it runs.

Friends join the hotspot in Wi-Fi settings first, then scan the room QR or type the 6-digit code. In hotspot mode the host listens on fixed port 47821 (falls back to a free port if taken), so a code alone is enough: with no nearby room selected the joiner connects to the hotspot's gateway address on that port. Receivers open their sockets through the Wi-Fi `Network` that contains the host's address, because Android otherwise may send connections for a no-internet Wi-Fi over mobile data. Audio transfer, sync and approval are unchanged. Hotspots often drop multicast, so room discovery (NSD) may find nothing there; the QR, the code and the manual address do not depend on it.

**Code layout** (`room/`): `GroupHostManager` (server, auth, roster, commands), `GroupReceiverManager` (join, reconnect, data link), `RoomSessionManager` (ties it to the player, library and UI state), `RoomInvitationManager` (token, code, expiry), `AudioTransferManager`, `PlaybackSyncManager` + `DriftController`, `ClockSyncManager`, `LocalNetworkManager`, `NetworkDiscoveryManager` (NSD `_tunivo._tcp.`), `QrCode`. There is no separate `BufferManager`: buffering is the Media3 player's, and the receiver reports it as "Buffering" and never as in sync.

**Protocol (version 1).** TCP frames `[type:1][len:4][payload]`; control frames are JSON with `v` and `t` (`ROOM_JOIN_REQUEST`, `ROOM_JOIN_ACCEPTED`, `ROOM_JOIN_REJECTED`, `MEMBER_CONNECTED`, `MEMBER_DISCONNECTED`, `TRACK_SELECTED`, `TRACK_READY`, `PLAY`, `PAUSE`, `SEEK`, `NEXT`, `PREVIOUS`, `SYNC_UPDATE`, `HEARTBEAT`, `LEAVE_ROOM`, plus clock ping/pong and transfer messages). A receiver opens two connections to the host's one port: control, and audio data. Control frames are capped at 64 KB and chunks at 256 KB; malformed frames close that connection only.

**Security.** Room ids are random. The QR carries a 16-byte random token and the host's address; the 6-digit code is not in the QR. Joining is a mutual HMAC-SHA256 challenge/response, so the secret is never sent and the receiver also verifies the host. QR joins are admitted automatically; code joins need the host to approve, and 5 failures per address in 60 s or 12 wrong codes lock code entry until the host makes a new code. Invitations expire after 30 minutes, sessions after 6 hours, the room size is limited, and only the track currently shared is served. The audio data connection must prove knowledge of a per-session key. **Limitation: traffic is not encrypted**; anyone on the same network who can capture packets can hear the shared song. Do not use it on networks you do not trust. The room name is visible to the LAN while "show room to nearby phones" is on.

**Transfer.** Whole file, chunked, resumable (`.part`), SHA-256 verified before playback, 5 attempts with backoff, free-space check, 250 MB limit. The receiver stores it in `cacheDir/room/` and deletes it when the room ends or the app next starts. The host's file is read in place via its content URI and never copied or re-encoded.

**Sync.** NTP-style clock offset using the monotonic clock (minimum-RTT sample of the last 8). The host schedules PLAY about 1.2 s ahead; receivers seek to the expected position and start at that instant. Drift is then corrected gradually: ignored below 25 ms, speed nudged up to +/-3% between 25 and 300 ms, seek above 300 ms (Relaxed mode: 60 ms tolerance, 500 ms seek). A phone is shown as "In sync" only while a drift measured against a synchronised clock is within 60 ms and the player is not buffering; the host's screen never claims sync on a receiver's behalf. Drift is estimated from the receiver's player position, so it does not include Bluetooth output latency; Settings > Audio delay compensation lets a listener correct that by ear.

### Implemented, tested, hardware-dependent

| Item | Implemented | Tested here |
| --- | --- | --- |
| Frame codec, auth, join by token/code, approval, lockout, room full, expiry, malformed input | Yes | Yes, JVM tests over real loopback sockets |
| File transfer: byte-exact, resume after a cut connection, corrupted file rejected, unauthorised data connection refused | Yes | Yes, same suite |
| Clock sync, drift controller, command broadcast, leave, kick, host close | Yes | Yes, same suite |
| Room screens, QR rendering, deep link `tunivo://join`, NSD discovery, Wi-Fi lock | Yes | Compiles and lints; On one emulator (API 29): the home card, Create Room, a real room with QR, code and listening socket, Join screen, Light/Dark switch and launcher icon were exercised. No second device joined |
| Hotspot mode: Create Room panel, hotspot-off state and settings button, `startLocalOnlyHotspot` through Android's confirmation, SSID/password/Wi-Fi QR, address found on the hotspot interface, room created on it and listening on the fixed port | Yes | One emulator (API 29): all of that worked and the server was listening on port 47821 at the hotspot address. JVM tests cover subnet matching, interface-name rules, Wi-Fi QR escaping and port fallback |
| Another phone joining the host's hotspot and receiving audio over it; joining with only the code; the Personal Hotspot path on real vendors' phones; Android 12/13+ permission prompts | Yes | **No.** Needs two real phones |
| In-app QR scanner (CameraX + ZXing, no Play services): frame decoding, permission allow/deny, camera-error screen | Yes | JVM tests decode generated codes (clean, padded rows, small, noisy, rotated, inverted). Emulator: permission flow and the camera-disabled screen worked; its camera is disabled by policy, so **no live camera scan of a real QR has been done** |
| Two or three real phones playing in sync, measured drift and latency | Yes | **No.** Needs physical devices |
| Bluetooth headphones on receivers, headphone disconnect, battery, CPU, RAM during a room | Yes | **No** |
| Screen off / background / Wi-Fi drop on real hardware | Handled by reconnect (30 s window) and a Wi-Fi lock | **No**; Android may kill an idle background process |
| Wi-Fi Direct | No | n/a |

Not measured, so no figures are given: sync accuracy, transfer speed on real Wi-Fi, battery drain.

Other limitations: the QR scanner is TUNIVO's own (CameraX + ZXing) and needs a camera and the Camera permission, with the code, the nearby list and a manual address as fallbacks; making a new code invalidates the old secret, so phones already in the room cannot auto-reconnect with it; there is a gap between songs while the next one transfers.

## Developer support, About and Privacy

- A one-time "Enjoying TUNIVO?" card (never compulsory, never blocks playback) appears once setup is done, at most once per session, and again only after the 7-day reminder you chose with "Remind Me Later" or the close button. Using "Support the Developer" or a social button stops it for good. TUNIVO cannot tell whether anyone followed anything and does not pretend to. Logic: `about/SupportPrompt.kt`; UI: `ui/about/SupportPromptDialog.kt`; the due time is stored in the app's preferences.
- Settings > About TUNIVO has Support the Developer with social links, Privacy Policy, Send Feedback, Report a Bug, App Version, Open Source Licences, the website and the credits "Made with love by @AmpHitter" / "Developed with love under AYNAM". Feedback and bug reports open the phone's own share sheet or mail app with a prepared message (app version, Android version, phone model and your text). There is no feedback server and no built-in address; build with `-Ptunivo.feedbackEmail=...` (or `TUNIVO_FEEDBACK_EMAIL`) only if you have a real one.
- The privacy policy has one source, `app/src/main/assets/legal/privacy_policy.md`, shown in the app and exported to `website/privacy/index.html` for https://tunivo.aynam.in/privacy. Tests check it against the manifest permissions and the dependency list.
- Closing TUNIVO from Recent Apps stops playback, the room, sockets, discovery, the TUNIVO hotspot, locks and notifications while leaving the library, playlists and settings alone. How it works and what Android does not guarantee: [docs/APP_EXIT.md](docs/APP_EXIT.md).
- Website data, direct APK download guidance and the iOS plan: [docs/WEBSITE.md](docs/WEBSITE.md), [docs/IOS_ROADMAP.md](docs/IOS_ROADMAP.md).

## Known limitations

- Untested on real hardware (UI, playback, notification, Bluetooth, battery).
- Play Store listing assets (screenshots, feature graphic, store copy) are not produced.
- Queue and reorder UX uses up/down controls rather than drag handles.

## Updates

TUNIVO checks `https://tunivo.aynam.in/api/v1/android/update-check` on launch, when it returns to the foreground, from Settings and in the background. An optional update is a dismissable dialog. A mandatory update (as decided by the backend under `TUNIVO_API_CONTRACT.md` v1.0.0) locks the whole app, stops playback and room activity, and survives restart and offline use until the updated version is installed and verified. Downloads are checked by SHA-256, package id, version and signing certificate before Android's installer is opened. Full details, integration requirements, Firebase setup and manual test steps: [docs/TUNIVO_ANDROID_UPDATE_SYSTEM.md](docs/TUNIVO_ANDROID_UPDATE_SYSTEM.md); package id and signing-fingerprint handoff for the backend: [docs/BACKEND_HANDOFF.md](docs/BACKEND_HANDOFF.md). `tools/mock_update_server.py` is a development-only stand-in backend.
