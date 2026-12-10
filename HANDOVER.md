# Bizflix handover — Live TV hub FIXED & verified (2026-12-10 15:35 Nairobi)

**Status:** ✅ All three Live TV hub cards render and work on the TV. In-player episode selector also works.
This document is self-contained (embedded code + evidence) for any AI/Claude to pick up without PC access.

- Repo: `Bettbizz/mytv-brody-clone` · package `app.bizflix.tv` · branch `master` · CI on push to master.
- App label "Bizflix" · targetSdk 34 · minSdk 26 · Jetpack Compose + ExoPlayer + OkHttp + Gson.

---

## What was fixed (Claude's fix, commit `7332f98`, merged to master, released as v65)

**Bug:** The Live TV hub row rendered but its 3 tiles drew as BLANK boxes. They had `imageUrl = null`
and the tile renderer only draws a title for focused-expanded posters / channel tiles — so a plain
LANDSCAPE tile with no image was invisible. The row title "Live TV" also exactly matched the sidebar
label, so the UI dump couldn't distinguish the row from the sidebar entry.

**Fix (3 files):**
1. `Models.kt` — added `TileKind.HUB` to the enum.
2. `ImmersiveBrowse.kt` (`TileView`) — HUB tiles now draw an **always-visible dark-red gradient card**
   (icon + bold name + one-line description); added the HUB case to `tileSize()` (280×150).
3. `MainActivity.kt` — hub tiles use `kind = TileKind.HUB`; row title renamed **"Live & Sports"**.

## Verification on the TV (v65, 192.168.3.9:5555) — ALL PASSED

1. **Diagnostics (commit `0df643d` log lines, still in build):**
   - `liveRows set to 1 row(s), first=live_hub, tiles=3` ✅ hub built
   - `liveRows final size=33, ids=[live_hub, live_AYNA_2, live_DANGAL_TV, ...]` ✅ hub first in list
2. **UI dump in Live TV section now shows:**
   - Row title "Live & Sports"
   - Card 1: **Live Channels** / "Every channel, sorted by genre"
   - Card 2: **Sports Board** / "Scores, news and updates"
   - Card 3: **Live Sports** / "Live & upcoming matches"
   - Provider rows (AYNA_2, DANGAL_TV, …) below the hub row
3. **Each card opens its screen (verified via `mResumedActivity`):**
   - Live Channels → `app.bizflix.tv/.ui.live.LiveChannelsActivity` — shows genre-grouped channels
     (French, Afghan, … channels visible)
   - Sports Board → `app.bizflix.tv/.ui.live.SportsActivity` — live headlines from Google News RSS
     (espn.com, sports.yahoo.com, cbssports.com, triblive.com …)
   - Live Sports → `app.bizflix.tv/.ui.live.SportsActivity` — real ESPN scores:
     World Football "Spain 1-0 Argentina FINAL", NHL "New Jersey Devils 7-1 Detroit Red Wings FINAL",
     Dallas Stars vs Toronto Maple Leafs, Los Angeles Kings vs San Jose Sharks …
4. Screenshots saved: `05-live-hub-fixed.png`, `06-live-channels.png`, `07-sports-board.png`, `08-live-sports.png`
   (in `%LOCALAPPDATA%\Temp\opencode\bizflix-shots\`).

---

## Current feature state on master
- **In-player episode selector** (v63): Episodes panel + Next episode button, episode list flows from
  DetailsActivity via `episodeList` extra (`TmdbApi.Episode : Serializable`). Works.
- **Live TV hub** (v65): 3 cards (Live Channels / Sports Board / Live Sports) above provider rows. Works.
- **SportsApi.kt**: ESPN scoreboards (parallel fetch across PL/La Liga/NFL/NBA/NHL/MLB/UFC/Tennis) +
  Google News RSS headlines. Both defensive (empty list on failure).

## Key files
- `app/src/main/java/app/bizflix/tv/sources/SportsApi.kt` (NEW)
- `app/src/main/java/app/bizflix/tv/ui/live/LiveChannelsActivity.kt` (NEW)
- `app/src/main/java/app/bizflix/tv/ui/live/SportsActivity.kt` (NEW)
- `app/src/main/java/app/bizflix/tv/ui/browse/Models.kt` (`TileKind.HUB`, `Actions` +3 hooks)
- `app/src/main/java/app/bizflix/tv/ui/browse/ImmersiveBrowse.kt` (HUB card render + tileSize)
- `app/src/main/java/app/bizflix/tv/ui/MainActivity.kt` (`buildLiveHubRow`, LIVE effect, diagnostics)
- `app/src/main/AndroidManifest.xml` (+2 activities)
- `app/src/main/java/app/bizflix/tv/ui/player/PlayerActivity.kt` (episode selector)
- `app/src/main/java/app/bizflix/tv/tmdb/TmdbApi.kt` (`Episode : Serializable`)

## Commands (TV adb)
```
adb -s 192.168.3.9:5555 install -r <apk>
adb -s 192.168.3.9:5555 shell am start -n app.bizflix.tv/.ui.MainActivity
adb -s 192.168.3.9:5555 shell input tap 67 709        # open Live TV sidebar item
adb -s 192.168.3.9:5555 shell uiautomator dump /sdcard/ui.xml
adb -s 192.168.3.9:5555 shell cat /sdcard/ui.xml      # grep 'Live Channels' / 'Sports Board'
adb -s 192.168.3.9:5555 shell logcat -d | grep Bizflix
```
Release APK URL pattern: `https://github.com/Bettbizz/mytv-brody-clone/releases/download/vNN/bizflix-debug.apk`

## Next steps (when wanted)
- External apps row (YouCine, Moviebox, …) — deferred: old `app/bizzflix` tree has no launcher hooks for them.
- Live TV source finding (some M3U streams may need headers/cookies; several providers already load).
- Trailer autoplay (Ken Burns zoom only) — TMDB only exposes YouTube keys.
