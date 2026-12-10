# Bizflix handover — current state (2026-12-10 16:05 Nairobi)

**Self-contained:** all context below, no PC or repo access needed. Repo: `Bettbizz/mytv-brody-clone`,
branch `master`, package `app.bizflix.tv`, Android TV (Jetpack Compose + Media3 ExoPlayer + OkHttp + Gson).
Builds ONLY via GitHub Actions on push to master; CI publishes `bizflix-debug.apk` as release `vNN`.
Latest green build: **v68** (commit `3da0d81`). TV reachable at `192.168.3.9:5555` via adb.

---

## What works (verified on TV)
- **In-player episode selector** (v63): Episodes panel + Next episode button.
- **Live TV hub — Option 1 "Cinema Window"** (v68): a new full-screen Live TV page with:
  - A huge live **preview window** at the top (single ExoPlayer, **muted by default** with a
    "🔇 Muted / 🔊 Sound on" toggle button bottom-right).
  - **Category chips** (All, News, Sports, Movies, Kids, Music, Bangla, Hindi).
  - A horizontal **channel tile row**; focusing a tile re-tunes the preview after ~600 ms.
    Clicking a tile opens it full screen via `PlayerActivity` (`queryOverride="PROVIDER:index"`).
  - A **"Live sports now"** strip of ESPN match pills on the page (live + upcoming).
  - **Favourite star** per tile (stored locally in `Library.favouriteChannels`).
  - Sidebar "Live TV" opens this page (`LiveTvHubActivity`).
- **In-player live switcher** (`PlayerActivity`): when a live channel plays, LEFT opens a side panel
  with **Channels / Live sports / Favourites** tabs; UP/DOWN and CH+/CH- zap channels without leaving
  the player; selecting a match plays a sports channel or opens the Live Sports list.
- **Home UI fixes** (v68):
  - Continue Watching no longer shows blank/skeleton tiles for entries missing artwork
    (filtered out; a missing image now draws a labelled card, not a shimmer).
  - Continue Watching row only appears when there is something to resume.
  - DOWN from the billboard "Play" button now goes to the first row's first tile (was jumping to the
    sidebar "Series" item) via `Modifier.focusProperties { down = firstTileRequester }`.

## Key files
- `ui/live/LiveTvHubActivity.kt` (NEW) — Cinema Window page (preview, chips, tiles, match pills, favourites).
- `ui/live/LiveChannelsActivity.kt` (NEW) — all channels grouped by genre.
- `ui/live/SportsActivity.kt` (NEW) — Sports Board (Google News RSS) + Live Sports (ESPN).
- `sources/SportsApi.kt` (NEW) — ESPN scoreboards (parallel) + Google News RSS, both defensive.
- `ui/player/PlayerActivity.kt` — episode selector + live switcher panel + zap.
- `ui/browse/ImmersiveBrowse.kt` — HUB tile render, focus down fix, missing-art fallback card.
- `ui/browse/Models.kt` — `TileKind.HUB`, `Actions` hooks (`openLiveHub`, `openLiveChannels`, …).
- `ui/MainActivity.kt` — hub actions, Continue Watching artwork filter, live-row builder.
- `data/Library.kt` — `ChannelFav`, `favouriteChannels`, `lastWatchedChannel`.
- `AndroidManifest.xml` — the 3 live activities.

## Live TV sources — research findings (IMPORTANT)
The user wants **premium/international channels** (ESPN, CNN, BBC, Sky, TNT…), NOT Indian/Bangla.
Current Live TV = 35 bundled M3U playlists in `app/src/main/assets/livetv/` (mostly India/Bangla/Sun).
I pulled and reverse-engineered the apps the user has installed on the TV:

| App | Package | Where its live sources live | Extractable? |
|-----|---------|------------------------------|--------------|
| YouCine | `com.world.youcinetv` | Fully obfuscated native `.so` (`libjgcwy*`), no plain URLs in DEX | **No** |
| Moviebox | `com.community.mbox.tv` | Live tab is an H5 page → `https://moviebox.ng/live/list`; data from their web backend | Only via runtime traffic |
| Playfy TV | `com.playfy.tv` | Firebase **Remote Config** + backend; DEX has no playlist URLs | Only via runtime traffic |
| Flixquest | `dev.beamlak.flixquest_v2` | Flutter (`libapp.so`); API base inside compiled Dart | Hard |
| Sporty TV | `com.sporty.android.tv` | Not yet mined (44 MB APK pulled) | Unknown |
| Brody's TV | `tv.brodys.free` | Already replicated for movies/series (MovixSource etc.) | Done |

**Conclusion:** these apps do not bundle their live channel lists in the APK — the lists are fetched
from their servers at runtime (Remote Config / H5 / obfuscated API). To replicate them exactly you need
to capture the runtime traffic (MITM proxy on the TV, or `adb logcat` while the app plays) and copy the
API host + JSON schema.

**Practical recommendation (ready to build):** replace the Indian/Bangla M3Us with curated **free
international** playlists that are publicly reachable — e.g. iptv-org category playlists
(`https://iptv-org.github.io/iptv/categories/news.m3u`, `/sports.m3u`, `/movies.m3u`, plus country
lists like `us.m3u`, `uk.m3u`). These include CNN, BBC World, Sky News, Bloomberg, CNBC, Al Jazeera,
France 24, DW, NHK, etc. Drop them into `assets/livetv/` (the loader auto-discovers every `*.m3u`) and
delete the Indian/Bangla files. This is the next source task unless the user prefers runtime capture.

## Known gaps / next steps
1. **Sources:** do the iptv-org swap above (or capture Moviebox/Playfy runtime traffic if exact parity
   is required). SportsApi (ESPN) already works for Live Sports on the page.
2. **Home focus polish:** row-to-row UP/DOWN and title visibility are improved but worth a visual pass.
3. **External-app launcher row** (YouCine/Moviebox/Playfy deep links) — deferred; not started.
4. **Trailer autoplay** — Ken Burns only (TMDB exposes YouTube keys only).

## adb / verify commands
```
adb -s 192.168.3.9:5555 install -r bizflix-debug-vNN.apk
adb -s 192.168.3.9:5555 shell am start -n app.bizflix.tv/.ui.MainActivity
adb -s 192.168.3.9:5555 shell input tap 67 709        # sidebar Live TV -> Cinema Window
adb -s 192.168.3.9:5555 shell uiautomator dump /sdcard/ui.xml && adb -s 192.168.3.9:5555 shell cat /sdcard/ui.xml
adb -s 192.168.3.9:5555 shell logcat -d | grep -E "Bizflix|LiveTvRepo"
```
Release APK URL: `https://github.com/Bettbizz/mytv-brody-clone/releases/download/vNN/bizflix-debug.apk`

## Pulled APKs (reference, on the build PC only)
`%LOCALAPPDATA%\Temp\opencode\tvapps\` — youcine.apk, moviebox.apk, flixquest.apk, playfy.apk, sporty.apk.
