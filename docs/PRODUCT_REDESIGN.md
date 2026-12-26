# TUNIVO product redesign status

Final product direction: **group listening is Wi-Fi Room Session only**. Simultaneous Bluetooth multi-device output (LE Audio broadcast / Auracast / dual A2DP) is discontinued. Normal single-device Bluetooth headphones continue to work for personal playback and for each Room Session participant on their own phone.

## Fully implemented (code + unit tests where noted)

- Bluetooth multi-device UI and LE broadcast claims removed; Room tab in bottom navigation
- Official wordmark + launcher icon assets refreshed
- Theme engine: Midnight Glass, Aurora Blue, Pure AMOLED, Minimal Light, Frosted White, Custom knobs, performance mode (DataStore)
- Lyrics: LRC parser, local/sidecar/embedded sources, LRCLIB online provider with local cache, Lyrics screen with sync/seek
- Now Playing artwork ambient background (Palette)
- Update-management and mandatory lock policy unchanged

## Partially implemented

- Home / Library / Search / Room screens use the new palette via the theme engine; not every surface is a full visual redesign yet
- Custom theme color pickers (primary/secondary/background) — intensity/radius/blur/performance exist; full color-picker UI is minimal
- Glassmorphism is lightweight translucent panels (no heavy RenderEffect blur by default)

## Requires configuration / device testing

- Online lyrics need network; LRCLIB availability and matching quality vary by track
- Room Session host↔receiver on two physical phones (loopback tests pass)
- Full UI acceptance on small/large screens and accessibility font scaling
- Production-signed APK and real update backend (separate track)

## Not supported

- Simultaneous Bluetooth output from one phone to many devices
- Perfect cross-device audio sync guarantees
