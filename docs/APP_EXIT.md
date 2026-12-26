# What happens when TUNIVO is removed from Recent Apps

When the user swipes TUNIVO away from the Recent Apps screen, Android calls `onTaskRemoved()` on the app's running services. TUNIVO uses the playback service for this because it is the one component that is alive whenever music is playing, a room is open, or a TUNIVO hotspot is running.

## Design

| Piece | File | Behaviour |
|---|---|---|
| Entry point | `playback/MusicPlaybackService.onTaskRemoved` | Cancels the pending play count, saves the queue and position, calls `AppContainer.shutdownForTaskRemoval()`, stops and empties the player, then `pauseAllPlayersAndStopSelf()` |
| App-wide shutdown | `AppContainer.shutdownForTaskRemoval()` | Shuts down the room, hotspot, discovery, Wi-Fi lock and network watcher, drops the player controller, cancels `appScope` children, cancels notifications. Idempotent, each step isolated, never throws |
| Room | `RoomSessionManager.shutdown()` | Ends host or receiver sessions (sends the goodbye frame), closes all TCP sockets and heartbeat/sync/transfer jobs, stops NSD advertising and browsing, stops the app-created hotspot, releases the Wi-Fi lock, clears draft songs and pending invites, and deletes the temporary audio cache |
| Controller | `PlayerController.shutdown()` | Clears every retain hold, stops and clears the player, disconnects from the service |
| Manifest | `android:stopWithTask="false"` on `MusicPlaybackService` | Keeps the callback delivered. With `true`, Android would stop the service without calling `onTaskRemoved`, and the room cleanup would not run |
| Hotspot hold | `AppContainer.keepPlaybackServiceWhileHotspotRuns` | While a TUNIVO hotspot is starting or on, the playback service is kept bound so a swipe-away before any room exists still reaches `onTaskRemoved` |

What is kept: music files (never touched), the library database, playlists, favourites, play counts, settings, the saved queue and position, and the developer-prompt timestamp. A relaunch shows the last queue paused; it does not resume by itself.

What is reset: playback (stopped, queue cleared in the player), any room (host or receiver), hotspot, discovery, locks, notifications, in-memory room state, and the temporary room audio cache.

The process-wide coroutine scope is not cancelled, only its children, because Android may reuse the same process when the user opens TUNIVO again. The relaunch then starts from a clean, working state.

No `System.exit`, no `killProcess`, no hidden API and no foreground service of its own is used. `ReleaseSecurityTest` fails the build if `System.exit` or `killProcess` appears in the app sources.

## What Android does and does not tell us

| Situation | Is `onTaskRemoved` called? | What happens |
|---|---|---|
| Swipe from Recent Apps (most phones) | Yes | The cleanup above |
| "Close all" in Recent Apps | Normally yes, per task | Same |
| Back out of the app with music playing | No, the task is still there | Playback continues, as a music player should |
| Force stop in system settings | No | Android kills the process. Sockets, locks and the hotspot reservation die with it. The temporary room cache is deleted the next time TUNIVO starts |
| Out-of-memory kill by the system | No | Same as force stop |
| Device shutdown or reboot | No guarantee | Same as force stop |
| Some phone makers' task cleaners | Varies | Some "clear memory" features kill the process without the callback. The next start cleans the cache. Nothing can be promised for those |

Because of this, correctness does not rely on a single callback. The cleanup that matters for data integrity (the temporary audio cache, saved queue) is also safe if the callback never runs: the cache is deleted on the next launch, and the queue is saved every time the track changes.

Rooms that were open when the process died are not resumed. After a restart the app starts with no room.

A Bluetooth headset play button or Android's media-resumption surface can ask the playback service to resume the saved queue after it has been stopped. That is a user action and is the normal Android media behaviour; it is not TUNIVO restarting itself.

## Real-device test checklist

These need physical phones. The emulator used during development has no second device, no real Wi-Fi hotspot and a software-only audio path, so none of the room items below were verified end to end on hardware.

1. Start local playback, swipe TUNIVO away from Recent Apps. Music stops within a second or two and the media notification disappears. Reopen: the app opens normally, the mini player shows the last song paused.
2. Host a room on phone A with two phones joined and music playing. Swipe A away. Both receivers stop playing and show that the host closed the room.
3. Join a room on phone B as a receiver while music plays. Swipe B away. B stops; the host sees B leave; the host keeps playing.
4. Host a room over TUNIVO's own hotspot ("Create TUNIVO hotspot") and swipe the app away. Check Android's hotspot indicator goes off and that the phone's Wi-Fi reconnects to the normal network.
5. While the hotspot is on but before any room exists (Create Room screen), swipe the app away. The hotspot goes off.
6. After swiping away during a transfer, check Settings, Apps, TUNIVO, Storage: the cache should be small, not hundreds of MB.
7. Reopen after each case. No stale room, no stuck notification, no crash, playlists and library intact.
8. Check Android's battery usage screen after 10 minutes: no TUNIVO background activity after the swipe.
9. Force stop TUNIVO from App info while a room is open. Other phones notice the loss of the host. Reopen: no room, no error.
10. Repeat 1 to 5 on at least one phone from a manufacturer with an aggressive task cleaner and record which cases do not call the callback.
11. With Bluetooth headphones connected and music playing, swipe away. Music stops on the headphones too. Press the headset play button: Android may offer to resume the saved queue; that is expected and the app must not crash.
