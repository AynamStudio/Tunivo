# TUNIVO Privacy Policy

Last updated: 20 December 2026

TUNIVO is an offline-first music player for Android. It plays the music that is already on your phone and lets nearby phones listen together over a local Wi-Fi network. This page explains what TUNIVO does with your information. It describes what the app's code does, and we update it whenever the app changes.

In short: TUNIVO has no accounts, no advertising and no crash-reporting service. Your music library, playlists and settings are stored on your phone. Over the internet, TUNIVO may send app update checks and update-related events, and — only if you keep online lyrics enabled — a search for lyrics for the song you are playing (section C). The one time audio leaves your phone is when you start or join a Room Session, and then it goes directly to the other phones in that room.

## A. Local Music Library

- TUNIVO reads the audio files on your phone through Android's media library and through any folders you choose to add. It needs that access to list and play your songs.
- Song details such as title, artist, album, duration and artwork are read from your files and kept in a database on your phone so the library opens quickly. Your own data, such as playlists, favourites, play counts and recently played songs, is kept in the same database.
- TUNIVO also keeps your settings on your phone: theme, added folders, your last playback queue and position, the room name you choose, and a random device identifier used only so a host can recognise your phone if its connection drops and reconnects.
- TUNIVO does not upload your music files, your library, your playlists or your listening history anywhere.
- TUNIVO never deletes, moves or edits your music files.

## B. Room Session and Local Network

- A Room Session lets one phone (the host) play a song list in sync with other phones (receivers) on the same Wi-Fi network or on a hotspot. You start or join a room only when you choose to.
- When you are in a room, the phones exchange data directly with each other over the local network: the room name, the names of the phones, a random device identifier, the host's song list (title, artist and duration), playback commands and timing, and the audio of the songs that are played. Receivers keep a temporary copy of each song in the app's private cache so they can play it. Those temporary copies are removed when the room ends, when TUNIVO is closed from the recent apps list, and when TUNIVO next starts.
- The host's phone shares its local network address and a 6-digit room code so others can join. If you turn on "Show room to nearby phones", the room name and host name are also announced on your local network using standard network service discovery, where any device on the same network can see them. Turn this off to keep the room hidden; people can then join only with the invitation link, QR code or the 6-digit room code, and the host approves each person who uses the code.
- Anyone who has the invitation and is on the same network can ask to join the room. Room traffic is checked with a shared secret so only phones that know the code can join, but the audio and messages are not encrypted while they travel across the local network. Use rooms on networks you trust.
- If you use "Host with a hotspot", TUNIVO either helps you open Android's own hotspot settings or asks Android to start a temporary local-only hotspot. A local-only hotspot has no internet access. TUNIVO shows its name and password only on your screen and in the QR code you display for others to scan. TUNIVO stops the hotspot it created when the room ends or the app is closed from the recent apps list.
- Room Session data is not sent to the developer or to any server operated by the developer.

## C. Internet and External Services

Optional lyrics lookup: when online lyrics are enabled in Settings, TUNIVO may ask [lrclib.net](https://lrclib.net) for lyrics matching the title, artist, album and duration of the song currently playing. The response is cached on your phone for offline use. No account is required. You can turn this off; local and imported lyrics keep working.

- TUNIVO contains no advertising, crash-reporting or tracking code. Its only third-party service component is Firebase Cloud Messaging, which can deliver an update notification to your phone. If the build of TUNIVO you installed was not configured with a Firebase project, that component is inactive.
- TUNIVO contacts the TUNIVO update service at https://tunivo.aynam.in to find out whether a newer version exists. Each update check sends the installed version name and number, the release channel and the random installation identifier described below. The service answers with the newest version, its release notes and where to download it.
- TUNIVO registers a random installation identifier with the update service, together with the installed version, the release channel, whether Android currently allows TUNIVO to show notifications, and, only if update notifications are turned on in TUNIVO and allowed by Android, the Firebase push token for this installation, so the update service can notify this phone. The registration is repeated when the version or these settings change and otherwise about once a day. The identifier is not linked to your name, your music, your contacts or your advertising ID.
- TUNIVO sends a small set of update events, such as "update check", "download started", "download failed" or "installer cancelled". Each event contains a random event identifier, its name, a time, the installed and target version numbers, how many bytes were downloaded, and a short failure category when something failed. It never contains your music, library, playlists, file names or location. Events are queued on your phone and sent when the network is available, and a failure to send them never affects the app.
- Some releases are marked as required by the update service. A required update stops playback, closes any room and shows an update screen until the update is installed. TUNIVO remembers that requirement on your phone, so it also applies when you are offline or restart the app. Your music, playlists, settings and other data are never deleted by this.
- When you choose to update, TUNIVO downloads the update file from TUNIVO's own download addresses, checks its checksum, its package name and its signing certificate, and then hands it to Android's installer, which asks for your confirmation. TUNIVO never installs anything silently.
- When you tap a link in TUNIVO, such as the developer's social profiles, the website or the privacy policy page, TUNIVO asks Android to open it in your browser or another app you have installed. That app and the website then handle your visit under their own privacy policies. TUNIVO does not see what you do there, and it does not know whether you followed or liked anything.
- Optional developer support links point to Instagram, YouTube, X and GitHub. Following them is entirely your choice.
- Apart from the update service, the Firebase push notification and the update download, the only network connections TUNIVO makes are the local connections of a Room Session described above. Android requires the "Internet" permission for any network socket, including local ones.
- Firebase Cloud Messaging is operated by Google and handles the push token under Google's own privacy policy.
- If you turned on Android's backup, Android may back up TUNIVO's settings (but not the library database or the update state) to your Google account. This is handled by Android under your device settings, not by TUNIVO.

## D. Permissions

TUNIVO asks for these Android permissions, and only for the reasons given.

- Music and audio (READ_MEDIA_AUDIO, or READ_EXTERNAL_STORAGE on Android 12 and older): to find and play the songs on your phone.
- Notifications (POST_NOTIFICATIONS): to show the playback controls while music plays, and, if you allow it, to tell you that a new version is available. TUNIVO works without it.
- Foreground service and media playback (FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK): to keep music playing when the screen is off.
- Wake lock (WAKE_LOCK): to keep playback running while the screen is off, and to keep Wi-Fi awake during a Room Session.
- Internet (INTERNET): to check for app updates, to download an update you choose to install, to receive update notifications, and for the local network connections of a Room Session.
- Install packages (REQUEST_INSTALL_PACKAGES): so TUNIVO can hand an update that you chose to install to Android's installer. Android still asks you to confirm, and TUNIVO does not install anything on its own.
- Receive push messages and run at device startup: these are added by Firebase Cloud Messaging and by Android's background work library. They let TUNIVO receive an update notification and re-schedule its occasional update check after the phone restarts.
- Network and Wi-Fi state (ACCESS_NETWORK_STATE, ACCESS_WIFI_STATE): to find out which Wi-Fi network you are on and whether you are connected.
- Change Wi-Fi state (CHANGE_WIFI_STATE): to start the temporary local-only hotspot and to keep Wi-Fi responsive during a Room Session.
- Nearby Wi-Fi devices (NEARBY_WIFI_DEVICES) and location (ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, Android 12 and older only): Android requires these to let an app start a local-only hotspot. TUNIVO does not read or store your location.
- Camera (CAMERA): to scan a room's QR code inside the app. Camera images are processed on the phone, are not saved and are not sent anywhere.
- Nearby Bluetooth devices (BLUETOOTH_CONNECT, and BLUETOOTH on Android 8 to 11): to show which Bluetooth audio devices are connected. TUNIVO does not connect to or pair with devices on its own.

You can withdraw any of these in Android's app settings at any time. TUNIVO keeps working for the features that do not need the permission.

## E. User Control

- You choose which folders TUNIVO reads, and you can remove folders at any time.
- You can leave or close a room whenever you like. Closing the app from the recent apps list also ends the room and stops playback.
- You can turn update notifications off in Settings under Updates. Required updates are still enforced when notifications are off.
- Clear the cache and app data in Android's app settings to remove everything TUNIVO stores, or uninstall TUNIVO to remove it completely. Your music files are never touched.
- Withdrawing a permission in Android's settings stops the related feature.

## F. Feedback and Bug Reports

- TUNIVO has no feedback server. "Send Feedback" and "Report a Bug" prepare a message on your phone and hand it to the email or messaging app that you choose. Nothing is sent until you press send in that app.
- The prepared message contains only: the TUNIVO version, your Android version and your phone's manufacturer and model, plus the text you type. It does not contain your music library, file names, playlists, logs or any identifier.
- Where the message goes is decided by the app and the recipient you pick. If a build of TUNIVO has a developer contact address configured, it is pre-filled as the recipient; otherwise you choose the recipient.

## G. Children's Privacy

TUNIVO does not collect personal information from anyone, including children, and has no accounts, advertising or chat features. Room names and phone names are visible to other phones in the same room, so parents may want to help younger users choose a name that does not identify them.

## H. Policy Updates

When TUNIVO changes in a way that affects this policy, we update this page and its "Last updated" date. The in-app policy and the page at https://tunivo.aynam.in/privacy are generated from the same text. The latest version of the policy is always shown in the app's Settings, under About TUNIVO.
