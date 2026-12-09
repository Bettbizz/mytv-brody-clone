# MyTV — Android TV catalogue + stream resolver

Target: Android TV (leanback launcher), Android 7+ (API 24+), Kotlin + Compose + Media3/ExoPlayer.

**Legal note:** this app is a *catalogue + resolver*. TMDB provides the metadata and third-party
sites provide the streams. You need your own free TMDB API key
(themoviedb.org → settings → API). No DRM is bypassed; every source it uses yields plain HLS/MP4.

## What it does

1. Loads Trending / Popular / Top Rated rows from TMDB (with an on-disk HTTP cache).
2. Opens a title in `PlayerActivity`, which asks each configured source for a stream.
3. Plays the first stream that reaches `STATE_READY` on the TV, trying the next candidate on
   error or timeout. The WebView sniffer is the fallback for sources that only expose a player page.

## Sources

| Source | Kind | Status | Notes |
|---|---|---|---|
| **Vidly** (`vidly.pro`) | direct HLS | **working** | Server-rendered page already contains the playlist; one GET + regex. Needs `Referer: https://vidly.pro/`. Movies `movie/{tmdbId}`, series `tv/{tmdbId}/{season}/{episode}`. |
| VidFast, Mapple, VidNest, VsEmbed, VidUp, Watched, Dexter | embed page | fallback only | Loaded in a hidden WebView; the page's own player is expected to request the playlist. These pages currently need per-site work (parent-frame handshake / server selection) before they resolve. |

`SourceRegistry` orders direct sources first, then embed sources. Every resolver is best-effort:
a failure just moves on to the next one.

Other endpoints from Brody's config (`vidy` via `api.wecollege.net`, `pressplay` via
`cdn.vidspark.to`) were probed: `cdn.vidspark.to` no longer resolves, its replacement host moved
the API, and Vidy encrypts its `sources` response with an app-native decryptor. They are not
wired in until that is reverse-engineered.

## How playback works

- `PlayerActivity` collects `StreamUrl` candidates from `SourceRegistry`.
- Direct candidates are played in order. Each attempt waits up to 20 s for `STATE_READY`; a
  `PlaybackException` or timeout advances to the next candidate.
- The player sets `Referer`, `Origin`, `User-Agent` and cookies per stream via
  `DefaultHttpDataSource`, and forces the HLS MIME type when the URL carries `.m3u8` (some hosts
  put it in the query string).
- If no direct stream plays, embed pages are sniffed sequentially (12 s each, 45 s total) by
  `SnifferWebView`, which hooks Hls.js / jwplayer / fetch / XHR / `<video>` and intercepts
  network requests.

## Build

Requirements: JDK 17 and Android SDK Platform 34.

1. Create `local.properties` with:
   ```
   sdk.dir=/path/to/Android/Sdk
   TMDB_API_KEY=your_key
   ```
2. Build: `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`).
3. APK: `app/build/outputs/apk/debug/app-debug.apk`.
4. Install on the TV (enable USB/Wireless debugging in Developer Options):
   `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

`local.properties`, Gradle downloads and build outputs are ignored by git. The debug APK embeds
the TMDB key — rotate it before distributing builds.

## Project layout

| Layer | File |
|---|---|
| Catalogue (TMDB + disk cache) | `data/tmdb/TmdbApi.kt` |
| Source registry | `sources/SourceRegistry.kt`, `sources/Source.kt` |
| Direct resolver (Vidly) | `sources/VidlySource.kt` |
| Stream model | `sources/StreamUrl.kt` |
| Playability checks | `resolve/DirectResolver.kt` |
| Hidden WebView sniffer | `sniff/SnifferWebView.kt` |
| Player | `ui/player/PlayerActivity.kt` |
| Home screen | `ui/MainActivity.kt` |
