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

---

## Screen redesign options: Sports and 24/7 (logged 2026-12-12, awaiting user's pick)

User request: "better screen options for Sports and 24/7, 10 premium options each". Visual canvas (private, owner only):
https://claude.ai/artifact/5kT85RtujXbXMvwCt1wNXz — boards S1-S10 (Sports) and T1-T10 (24/7), 1280x720 each, shared sidebar.
**No app code changed for this. Nothing built yet. Wait for the user to pick one option per screen, then build it.**

Current state of the two screens (for whoever builds): sidebar "Sports" opens `LiveTvHubActivity` in sports mode (sports-only channels,
"Live sports" fixtures from `SportsApi.fetchMatches()`), sidebar "24/7" opens `Channels247Activity` (tabs Genres / Pluto / Countries, genre chips,
`ChannelGrid`, `CountryCard`, TV/Movies toggle). Data available: `SportsApi.Match` (league, sport, home, away, scores, state LIVE|SCHEDULED|FINAL|POSTPONED,
clock, startTime, logos), 24/7 providers PLUTO_TV, US_TV, UK_TV, WORLD_MOVIES, DOCUMENTARY, country lists (KE/ZA/NG/GH/EG/TZ/UG + AFRICA_ALL), Marathon and Rewatch screens.
All options keep the focus-ring convention (3px white outline) and the muted-by-default preview with sound toggle.

### Sports options
1. **S1 Match Day Window.** Huge live window on top with a TV-style score bug (crest, score, minute). Sport chips (All, Football, Cricket, Basketball, Tennis, Rugby), one row of sports channel tiles (number badge, now playing), fixtures strip at the bottom. Safest evolution of today's page.
2. **S2 Scoreboard Wall.** 3x3 wall of match cards (teams, score, minute, channel); live cards have a red edge. Small picture-in-picture window top-right plays the focused live match. League chips filter the wall. Scores first, channels second.
3. **S3 League Lanes.** Netflix-style rows, one per league (Premier League, Champions Cup, basketball and cricket), each a row of match cards. A billboard of the top live match above the lanes.
4. **S4 Stadium Billboard.** Match fills the top edge to edge with giant score and clock over a left scrim, Watch live and All fixtures buttons. Below: "Live now" row (red edge) and "Up next" row with countdown labels. Most cinematic.
5. **S5 Match Centre Split.** Big preview on the left (about 60%) with info cards below (venue, possession, next up). Right: vertical live-scores list with score and minute. Channel row along the bottom. For people who check scores constantly.
6. **S6 Day Planner.** Small preview top-left; below it a time ruler (Now, +1h, +2h, Tonight, Late) and one lane per sport with match blocks placed by kick-off time, a red "now" line. Needs `startTime`.
7. **S7 Sport Selector.** Left column of six big sport tiles with live-count badges. Choosing one fills the preview, channels and fixtures for that sport only.
8. **S8 Multi-Match Mosaic.** 2x2 mosaic of four live matches, each with score and minute; the focused one has sound. OK goes full screen. "Starting soon" row below.
9. **S9 Channel Dial and Fixtures.** Preview on top; bottom-left a centred zapper dial of channels (CH+/CH- friendly); bottom-right fixtures list that says which channel carries each match. Choosing a match jumps the dial to its channel.
10. **S10 Dock and Drawer.** Full-bleed live picture with a score bug. Frosted channel dock along the bottom, frosted fixtures drawer on the right grouped by league. Least chrome, most picture.

### 24/7 options
1. **T1 Always-On Window.** Huge live window, Genres / Pluto / Countries pill switcher, genre chips, one row of channel tiles with a 24/7 badge and current show. Direct evolution of today's screen.
2. **T2 Genre Shelves.** Billboard of what is playing now, then Netflix-style shelves per genre (Comedy, Documentary, etc.) of landscape cards with a 24/7 badge and the current episode.
3. **T3 Country Passport.** Big flag cards (Kenya, South Africa, Nigeria, Ghana, Egypt, Tanzania, Uganda, All Africa) with channel counts, plus a "Resume last watched" bar (uses `lastWatchedChannel`).
4. **T4 Poster Channel Wall.** Genre rail on the left, five-column wall of tall poster tiles, each with LIVE 24/7 badge and the current show.
5. **T5 Marathon Shelf.** Large landscape marathon cards with "Now playing S2 E6" and a progress bar; TV/Movies toggle; links to Rewatch and a build-your-own marathon.
6. **T6 Now and Next Guide.** Left channel list with logo, now line and progress bar; right a large preview that follows focus, with Now and Next cards under it.
7. **T7 Mood Picker.** Six mood tiles (Laugh, Thrill, Family, Chill, Learn, Wild) mapped to genres, then a channel row for the chosen mood.
8. **T8 Spotlight Carousel.** Centre carousel: the focused channel is large with its preview inside the card, neighbours dimmed, genre pills above, position dots below. Like flipping a TV dial.
9. **T9 Split Collections.** Slim preview on top. Left list of collections (Pluto, Movies, Kids, Documentary, Africa) with counts; right a two-column grid of channel cards for the selected collection.
10. **T10 World Strip.** Row of country chips with flags (Africa first), large preview, channel tiles for the chosen country; resumes the last watched channel automatically.

### Next steps
1. User picks one Sports option and one 24/7 option (and any tweaks, e.g. sound on or off by default).
2. Build only the chosen ones in `LiveTvHubActivity.kt` (sports mode) and `Channels247Activity.kt`; keep the existing data loading.
3. Untested: the designs are layout mockups only. Boards were checked by arithmetic, not rendered on a TV.
