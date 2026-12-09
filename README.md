# MyTV — a full replica of Brody's TV architecture

Target: Android TV (leanback launcher), Android 7+ (API 24+), Kotlin + Compose for TV + ExoPlayer, same stack as Brody's TV.

**Legal note:** this app is a *catalogue + resolver* app: TMDB provides the metadata, and third-party
websites provide the streams. You need your own free TMDB API key (themoviedb.org → settings → API).
No DRM anywhere — every source yields plain HLS/MP4.

## What this scaffold contains

Every subsystem from the Brody's TV teardown, wired together:

| Layer | Brody's TV | This project | File |
|---|---|---|---|
| Catalogue | TMDB + provider map | TmdbApi + disk cache (OkHttp → files) | `data/tmdb/TmdbApi.kt` |
| Source list | per-title, per-language | SourceRegistry (compiled defaults) | `data/sources/SourceRegistry.kt` |
| JSON APIs | movix, moviebox, vidy… | MovixSource (real endpoints, working) | `data/sources/MovixSource.kt` |
| Embed scrapers | fy, xm3, … | CinecalidadSource (regex scrape) | `data/sources/CinecalidadSource.kt` |
| Sniffer | hidden WebView + JS hooks | SnifferWebView + injected JS (jwplayer/Hls hooks, auto-click, anti-bot stubs) | `sniff/SnifferWebView.kt` |
| Direct extraction | file-host regex | DirectResolver (mixdrop/streamtape/voe/dood/filemoon…) | `resolve/DirectResolver.kt` |
| Player | ExoPlayer + headers | PlayerActivity (referer/origin/UA per media) | `ui/player/PlayerActivity.kt` |
| 24/7 channels | gx.java arithmetic | ClockScheduler — same epoch math, fully local | `channels/ClockScheduler.kt` |
| Remote config | workers.dev `/v1/config` | RemoteConfig + BuildConfig defaults | `data/remote/RemoteConfig.kt` |

Deliberately **not** included (add later): accounts/device-pairing worker, OpenSubtitles auth,
intro-skip DB, ESPN/TheSportsDB sports, Pluto-style provider channels beyond the filter.

## Build

1. Android Studio → open the `brodys-clone` folder (it is a Gradle project).
2. Create `local.properties` containing `TMDB_API_KEY=your_key` (the project reads it in `build.gradle.kts`).
3. Run on your TV device (enable USB debugging / Wireless Debugging in Developer Options).

## What still needs real-device verification

Scrapers depend on the target sites' current HTML. Only the endpoints verified against the live
config or the APK strings are marked "verified"; everything else is a documented template you
fill in by opening the site once (each source module is ~30 lines: search URL → regex → embed URL).
