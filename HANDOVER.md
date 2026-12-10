# Bizflix handover — Live TV hub row not rendering (2026-12-10 15:10 Nairobi)

Repo: Bettbizz/mytv-brody-clone · package `app.bizflix.tv` · branch `master`.
Builds ONLY via GitHub Actions on push to master. Latest pushed commit: `0df643d` (diagnostic logging), CI run #64.

## Task in progress
In-player episode selector (DONE, shipped in v63) + Live TV hub (BROKEN, being diagnosed).

## The bug
The Live TV section does NOT show the new hub row. Expected (implemented in `MainActivity.buildLiveHubRow`):
a **first row** titled "Live TV" with 3 tiles — **Live Channels** / **Sports Board** / **Live Sports** —
each opening `LiveChannelsActivity` / `SportsActivity(mode=SPORTS_BOARD)` / `SportsActivity(mode=LIVE_SPORTS)`.

What actually renders in the LIVE section (verified via `uiautomator dump` on the TV at 192.168.3.9:5555):
- Billboard: "Bangla TV / Live TV • Bnagla" (a real channel hero)
- Row titles visible: only `AYNA_2` (y=617) then `DANGAL_TV` (y=1049) — the provider rows
- NO "Live TV" hub row title, no "Live Channels"/"Sports Board"/"Live Sports" tiles anywhere in the dump.

## What has been verified
1. **Code is committed and correct** in `app/src/main/java/app/bizflix/tv/ui/MainActivity.kt`:
   - `LaunchedEffect(section)` → when `section == Section.LIVE && !liveStarted`:
     `val accumulated = mutableListOf(buildLiveHubRow(actions)); liveRows = accumulated.toList()`
     then appends each provider row (AYNA_2, DANGAL_TV, ...) with `accumulated += row; liveRows = accumulated.toList()`.
   - `buildLiveHubRow(actions)` returns `RowSpec(id="live_hub", title="Live TV",
     tiles=[3 LANDSCAPE tiles with imageUrl=null], sections=setOf(Section.LIVE))`.
   - `Actions` (Models.kt) has `openLiveChannels` / `openSportsBoard` / `openLiveSports` with defaults.
2. **The hub code IS in the installed v63 APK** — byte-searched the DEX string pools:
   "Live Channels" found in `classes11.dex` and `classes5.dex`.
3. **No crash** — logcat (pid filter) shows only normal `LiveTvRepo` loading (providers parsed, channels loaded),
   GC messages; no `AndroidRuntime`/FATAL/Exception for app.bizflix.tv.
4. **Section switch works** — the LIVE section definitely renders (provider rows + live billboard are shown).

## Root-cause hypothesis (not yet confirmed)
The hub row is either (a) never entering `liveRows`, or (b) entering but filtered out of `visibleRows`,
or (c) rendered but off-screen/not in the uiautomator tree. The `LaunchedEffect(section)` fires with `section == LIVE`,
sets `liveRows = [hub]` inside `appScope.launch { ... }`, then the provider loop appends. The hub SHOULD stay at index 0.
No obvious code path removes it. Note the LazyColumn uses `key = row.id` (`live_hub` is valid).

## What I just added (commit 0df643d, run #64)
Diagnostic logging to pin down (a) vs (b):
- After `accumulated = mutableListOf(buildLiveHubRow(actions))`:
  `Log.i("Bizflix", "liveRows set to ${accumulated.size} row(s), first=${accumulated.first().id}, tiles=${accumulated.first().tiles.size}")`
- After the provider loop:
  `Log.i("Bizflix", "liveRows final size=${liveRows.size}, ids=${liveRows.map { it.id }}")`

## Next steps for Claude (whoever picks this up)
1. Wait for CI run #64 → install the v64 APK on the TV (`adb -s 192.168.3.9:5555 install -r`),
   open Live TV, then `adb -s 192.168.3.9:5555 shell logcat -d | grep Bizflix` and read the two log lines.
2. If `liveRows` shows `live_hub` first → the row is built; the problem is in `ImmersiveBrowseScreen`
   (`visibleRows` filter or LazyColumn materialization/focus). If `live_hub` is absent → the effect never ran
   or `buildLiveHubRow` returned empty.
3. If the row exists but doesn't paint: suspect `TileKind.LANDSCAPE` + `imageUrl=null` rendering as an
   invisible skeleton, or the row title colliding with the sidebar's "Live TV" label in the dump.
   Fix options: give hub tiles real artwork (use a gradient/icon drawable), or switch the row to a
   dedicated "hub" tile kind, or place the hub as a fixed header above the LazyColumn.

## Files touched in this feature
- `app/src/main/java/app/bizflix/tv/sources/SportsApi.kt` (new — ESPN scoreboards + Google News RSS)
- `app/src/main/java/app/bizflix/tv/ui/live/LiveChannelsActivity.kt` (new — channels grouped by genre)
- `app/src/main/java/app/bizflix/tv/ui/live/SportsActivity.kt` (new — Sports Board / Live Sports)
- `app/src/main/java/app/bizflix/tv/ui/browse/Models.kt` (Actions +3 hooks)
- `app/src/main/java/app/bizflix/tv/ui/MainActivity.kt` (hub row builder + LIVE effect wiring + diagnostics)
- `app/src/main/AndroidManifest.xml` (+2 activities)
- `app/src/main/java/app/bizflix/tv/ui/player/PlayerActivity.kt` (episode selector — WORKING)
- `app/src/main/java/app/bizflix/tv/tmdb/TmdbApi.kt` (Episode : Serializable)

## Install/verify commands
```
adb -s 192.168.3.9:5555 install -r <apk>
adb -s 192.168.3.9:5555 shell am start -n app.bizflix.tv/.ui.MainActivity
adb -s 192.168.3.9:5555 shell input tap 67 709      # opens Live TV sidebar item
adb -s 192.168.3.9:5555 shell uiautomator dump /sdcard/ui.xml
adb -s 192.168.3.9:5555 shell cat /sdcard/ui.xml    # grep for 'Live Channels' / 'Sports Board'
adb -s 192.168.3.9:5555 shell logcat -d | grep Bizflix
```
Release APK URL pattern: `https://github.com/Bettbizz/mytv-brody-clone/releases/download/vNN/bizflix-debug.apk`
