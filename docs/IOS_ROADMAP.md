# TUNIVO for iOS: roadmap

Status: planning only. No iOS code exists in this repository and none is promised by this document.

## Direction

A native iPhone app written in Swift with SwiftUI, sharing the brand and the product idea with the Android app but not its code. No cross-platform layer is planned: the Android app depends on Media3, Room, Android's media store and its local-network and hotspot APIs, and a shared abstraction would cost more than it saves.

## Playback and library

- AVFoundation (`AVPlayer`, `AVAudioSession` with the playback category, `MPNowPlayingInfoCenter`, `MPRemoteCommandCenter`) for playback, lock screen controls and headset buttons.
- Background audio through the Audio background mode. iOS suspends an app that is not playing audio, so the Android-style behaviour of keeping other work alive in the background will not carry over.
- Local library from the user's own files. iOS apps cannot scan the whole phone the way Android's media store allows. The realistic options are the music library (`MediaPlayer`/`MPMediaQuery`, DRM-free items only, with a Media Library permission string) and files imported through the document picker or the Files app (security-scoped bookmarks). Plan for both and treat them as separate sources.
- Persistence: SwiftData or Core Data for playlists, favourites and play counts, kept on the device. Keep an equivalent of the offline-first guarantee: nothing is uploaded.

## Room Session on iOS

A separate networking layer, designed after the Android wire protocol is stable, not a port of the Android classes.

- Transport: Network.framework (`NWListener`, `NWConnection`) over TCP, Bonjour (`NWBrowser`, `NWListener` service advertisement) for discovery, replacing Android's NSD.
- Local network privacy: iOS shows a permission prompt the first time an app uses the local network, and requires `NSLocalNetworkUsageDescription` and the Bonjour service list (`NSBonjourServices`) in `Info.plist`. If the person declines, rooms cannot work, so the screen must explain that clearly.
- Clock sync and scheduled starts: reuse the Android protocol design, but measure and tune against `AVAudioEngine` / `AVPlayer` latency on real devices. Do not assume Android's numbers.
- Android-to-iPhone rooms would need a frozen, versioned protocol and cross-platform tests. Decide this before building, because it affects how strict the Android protocol needs to stay.
- Hotspot and Bluetooth: iOS does not let an app create a local-only hotspot or read connected Bluetooth outputs the way the Android app does. A room on iOS would use the same Wi-Fi network or a Personal Hotspot that the person turns on in Settings. TUNIVO for iOS will not behave identically to Android here, and no parity should be promised.
- QR join: `AVCaptureSession` with a metadata output, or `DataScannerViewController`, plus a `Camera` usage description.

## Distribution

- Apple Developer Program membership, bundle identifier, signing through Xcode-managed or manual profiles.
- TestFlight for internal and external testing before App Store review.
- App Store Connect privacy nutrition labels and the privacy policy URL (https://tunivo.aynam.in/privacy), which must be updated first to describe iOS data handling.
- App Review: background audio use, local network use and any export of Room Session audio between devices need clear review notes.

## Suggested order

1. Local playback and library from Files and the music library, with lock screen controls.
2. Playlists, favourites, queue persistence.
3. Settings, About, Privacy Policy, Support the Developer (same copy and links as Android).
4. Room Session receiver, then host, after the protocol is documented as a standalone spec.
5. TestFlight beta, then App Store submission.

## Out of scope for now

A shared Kotlin Multiplatform or Flutter layer, identical hotspot behaviour, Bluetooth output reporting parity, and any promise of dates.
