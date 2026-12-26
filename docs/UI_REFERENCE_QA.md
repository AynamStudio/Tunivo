# TUNIVO UI reference — visual QA

Compared against the attached glassmorphism mockup on an API 29 emulator (1080×2340).

| Screen | Match notes | Remaining deviations |
| --- | --- | --- |
| Splash | Centered official mark, midnight navy, animated lower waves | Wave stroke style is Canvas-drawn, not identical to the raster mock |
| Home | Logo, greeting, Continue Listening, Recently Added/Played, Favorites/Playlists tiles, mini-player, 5-tab bar | Room Session card removed from Home (Room is its own tab, per reference hierarchy) |
| Library | Pill tabs, Shuffle All card, track rows with heart + overflow | Genres moved out of the primary pill row; open via Search filters |
| Now Playing | Large artwork, white play control, shuffle/repeat, volume, lyrics entry | Artwork ambient blur is subtle when no embedded art |
| Room entry | Gradient Create / Join cards, Wi-Fi status | Matches reference closely |
| Create Room | Name, capacity, connection mode, songs, sync | Host live QR screen unchanged from prior Room Session work |
| Themes | Themes / Customize / Effects tabs, 2-column preview grid | Custom color-wheel picker not shipped; Custom uses intensity/radius knobs |
| Settings | Icon category rows (Appearance, Playback, Lyrics, Room, Library, General) | Sub-settings remain inline rather than nested detail pages |

## Build / test

- `./gradlew assembleDebug` — pass
- `./gradlew testDebugUnitTest` — pass
- Emulator install + MediaStore library + Media3 playback + mini-player verified

## Known limitations

- Emulator sample tracks lack album artwork (placeholder note icon).
- Online lyrics need network and a matching lrclib entry; empty/missing lyrics states are handled.
- Live multi-phone Room Session still requires two physical devices on the same Wi-Fi.
