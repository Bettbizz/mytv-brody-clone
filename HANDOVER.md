# Bizflix handover — Live TV hub row not rendering (2026-12-10 15:10 Nairobi)

**How to use this document:** it is fully self-contained. All relevant source code is
embedded below, so you can diagnose without repo or PC access. The owner has a PC that
runs the build ONLY via GitHub Actions and an Android TV reachable over adb.

- Repo: `Bettbizz/mytv-brody-clone` · package `app.bizflix.tv` · branch `master` · CI on push to master.
- App label "Bizflix" · targetSdk 34 · minSdk 26 · Jetpack Compose + ExoPlayer + OkHttp + Gson.
- Latest pushes: `0df643d` (diagnostic logging) → `afb287d` (this doc). CI run #64 built the diagnostic APK (v64).

---

## TL;DR
The Live TV section should show a new **hub row** (title "Live TV", 3 tiles: **Live Channels** /
**Sports Board** / **Live Sports**) as its FIRST row. It does **not** render — only the provider
rows (AYNA_2, DANGAL_TV, …) show. Code is committed, the strings ARE in the installed APK,
there is NO crash. The bug is a runtime/render issue, not a build issue.

---

## The expected feature
- **Live Channels** → opens `LiveChannelsActivity` (new): all providers' channels grouped by genre.
- **Sports Board** → opens `SportsActivity(mode=SPORTS_BOARD)` (new): sports headlines from Google News RSS.
- **Live Sports** → opens `SportsActivity(mode=LIVE_SPORTS)` (new): live/upcoming matches from ESPN scoreboards.
- Backing data layer: `SportsApi.kt` (new). Both activities registered in the manifest as exported=false, landscape.

The in-player **episode selector** from the same push **works** (shipped v63, verified on TV): Episodes panel +
Next episode button, episode list flows from DetailsActivity via `episodeList` extra (`Episode` is `Serializable`).

---

## Evidence (all verified on-device, TV at 192.168.3.9:5555)
1. **Code is committed and looks correct** (embedded below).
2. **Hub code IS in the installed v63 APK**: byte-searched DEX string pools —
   "Live Channels" found in `classes11.dex` and `classes5.dex`. So the build contains it.
3. **No crash**: `adb logcat -d` shows only normal `LiveTvRepo` loading (providers parsed, channels loaded)
   + GC lines; no `AndroidRuntime`/FATAL/Exception for `app.bizflix.tv`.
4. **Section switch works**: LIVE section renders (provider rows + a live-channel billboard hero are visible).
5. **What the uiautomator dump shows in the LIVE section** (text nodes with bounds):
   - Billboard: `Bangla TV @ [183,205]`, `Live TV • Bnagla @ [183,296]`, Play/More Info buttons
   - Row titles: `AYNA_2 @ [183,617]`, `DANGAL_TV @ [183,1049]` (these are provider rows)
   - Channel tile names under AYNA_2 row: Bangla TV, BTV CTG, Bangla Vision, ATN News, Asian TV, Desh TV
   - Sidebar: B / Search / Home / Series / Movies / Live TV / My List / Exit
   - **NO** "Live TV" hub row title, NO "Live Channels"/"Sports Board"/"Live Sports" tiles anywhere.
   - Full text list extracted from the dump: HD, FILM, Bangla TV, Live TV•Bnagla, Play, More Info,
     AYNA_2, BTV CTG, Bangla Vision, ATN News, Asian TV, Desh TV, DANGAL_TV, B, Search, Home,
     Series, Movies, Live TV, My List, Exit.

---

## Embedded source (key files)

### `app/src/main/java/app/bizflix/tv/ui/MainActivity.kt` — BizflixApp + rows
```kotlin
@Composable
private fun BizflixApp(tmdb: TmdbApi, actions: Actions, onExit: () -> Unit) {
    var section by remember { mutableStateOf(Section.HOME) }
    var remoteRows by remember { mutableStateOf<List<RowSpec>>(emptyList()) }
    var liveRows by remember { mutableStateOf<List<RowSpec>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var liveLoading by remember { mutableStateOf(false) }
    var liveStarted by remember { mutableStateOf(false) }
    val appScope = rememberCoroutineScope()

    BackHandler { if (section != Section.HOME) section = Section.HOME }

    val libVersion = Library.version
    val localRows = remember(libVersion, actions) { buildLocalRows(actions) }

    LaunchedEffect(Unit) { /* builds remoteRows from TMDB; sets loading=false */ }

    // Live TV parses only when its section is opened, provider by provider.
    LaunchedEffect(section) {
        if (section == Section.LIVE && !liveStarted) {
            liveStarted = true
            appScope.launch {
                liveLoading = true
                val accumulated = mutableListOf(buildLiveHubRow(actions))
                Log.i("Bizflix", "liveRows set to ${accumulated.size} row(s), first=${accumulated.first().id}, tiles=${accumulated.first().tiles.size}")
                liveRows = accumulated.toList()
                val providers = withContext(Dispatchers.IO) {
                    runCatching { LiveTvRepository.getProviders() }.getOrDefault(emptyList())
                }
                for (provider in providers) {
                    val row = withContext(Dispatchers.IO) {
                        runCatching { buildLiveRow(provider, actions) }.getOrNull()
                    } ?: continue
                    if (row.tiles.isEmpty()) continue
                    accumulated += row
                    liveRows = accumulated.toList()
                }
                Log.i("Bizflix", "liveRows final size=${liveRows.size}, ids=${liveRows.map { it.id }}")
                liveLoading = false
            }
        }
    }

    val rows = remember(localRows, remoteRows, liveRows) { localRows + remoteRows + liveRows }

    if (loading && rows.isEmpty()) {
        Box(Modifier.fillMaxSize().background(BX.Bg), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = BX.Red)
        }
    } else {
        ImmersiveBrowseScreen(
            section = section,
            rows = rows,
            loading = loading || liveLoading,
            actions = actions,
            onSection = { section = it },
            onExit = onExit
        )
    }
}

/** The three Live TV entry points: genre channels, sports board, live sports. */
private fun buildLiveHubRow(actions: Actions): RowSpec {
    fun hubTile(key: String, label: String, sub: String, onClick: () -> Unit): Tile {
        val hero = Hero(
            key = key, title = label, overview = sub, meta = listOf("Live TV"),
            badge = "LIVE", onPlay = onClick, onInfo = onClick
        )
        return Tile(key = key, kind = TileKind.LANDSCAPE, imageUrl = null, title = label, hero = hero, onClick = onClick)
    }
    return RowSpec(
        id = "live_hub",
        title = "Live TV",
        tiles = listOf(
            hubTile("hub_channels", "Live Channels", "Every channel, sorted by genre", actions.openLiveChannels),
            hubTile("hub_sports", "Sports Board", "Scores, news and updates", actions.openSportsBoard),
            hubTile("hub_livesports", "Live Sports", "Live & upcoming matches", actions.openLiveSports)
        ),
        sections = setOf(Section.LIVE)
    )
}

private fun buildLiveRow(provider: String, actions: Actions): RowSpec? {
    val channels = runCatching { LiveTvRepository.getChannels(provider) }.getOrDefault(emptyList())
    if (channels.isEmpty()) return null
    val tiles = channels.mapIndexed { index, channel ->
        val key = "live_${provider}_$index"
        val logo = channel.logo?.takeIf { it.isNotBlank() }
        Tile(
            key = key, kind = TileKind.CHANNEL, imageUrl = logo, title = channel.name,
            hero = Hero(key = key, title = channel.name,
                overview = "Live TV • ${channel.group ?: provider}",
                meta = listOfNotNull(channel.group, "Live"),
                artUrl = logo, badge = "LIVE",
                onPlay = { actions.playLive(provider, index, channel.name) }),
            onClick = { actions.playLive(provider, index, channel.name) }
        )
    }
    return RowSpec("live_$provider", provider, tiles, setOf(Section.LIVE))
}
```

### `app/src/main/java/app/bizflix/tv/ui/browse/Models.kt` — core types
```kotlin
enum class TileKind { LANDSCAPE, POSTER, TOP10, CHANNEL }
enum class Section { HOME, MOVIES, SERIES, LIVE, LIST }

data class RowSpec(
    val id: String,
    val title: String,
    val tiles: List<Tile>,
    val sections: Set<Section> = setOf(Section.HOME)
)

class Actions(
    val openDetails: (Title) -> Unit,
    val play: (title: Title, season: Int, episode: Int) -> Unit,
    val playLive: (provider: String, index: Int, name: String) -> Unit,
    val search: () -> Unit = {},
    val openLiveChannels: () -> Unit = {},
    val openSportsBoard: () -> Unit = {},
    val openLiveSports: () -> Unit = {}
)
```

### `app/src/main/java/app/bizflix/tv/ui/browse/ImmersiveBrowse.kt` — rendering (excerpt)
```kotlin
fun ImmersiveBrowseScreen(section, rows, loading, actions, onSection, onExit, modifier) {
    val visibleRows = remember(rows, section) { rows.filter { section in it.sections } }

    var focusedHero by remember { mutableStateOf<Hero?>(null) }
    var pendingHero by remember { mutableStateOf<Hero?>(null) }
    val listState = rememberLazyListState()
    val firstTileRequester = remember { FocusRequester() }

    LaunchedEffect(pendingHero?.key) { /* swap billboard after focus settles */ }

    val firstRowId = visibleRows.firstOrNull()?.id
    LaunchedEffect(section, firstRowId) {
        runCatching { listState.scrollToItem(0) }
        focusedHero = null; pendingHero = null
        val first = visibleRows.firstOrNull()?.tiles?.firstOrNull()
        if (first != null) {
            focusedHero = first.hero; pendingHero = first.hero
            delay(60)
            runCatching { firstTileRequester.requestFocus() }
        }
    }

    BoxWithConstraints(...) {
        // backdrop + scrims + Billboard(focusedHero) + Sidebar(...)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(top = rowsTop).clipToBounds(),
            contentPadding = PaddingValues(top = 8.dp, bottom = maxHeight),
            verticalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 24.dp)
        ) {
            itemsIndexed(visibleRows, key = { _, row -> row.id }) { rowIndex, row ->
                BrowseRow(row, edge, compact,
                    firstTileRequester = if (rowIndex == 0) firstTileRequester else null,
                    onFocusHero = { pendingHero = it },
                    onRowFocused = { scope.launch { listState.animateScrollToItem(rowIndex) } })
            }
            if (visibleRows.isEmpty()) { item { Text(/* empty-state */) } }
        }
        Sidebar(section, compact, topPad, rail, onSection, actions.search, onExit)
    }
}

// TileView: for LANDSCAPE, base = 300.dp x 169.dp; expandable = (POSTER || TOP10) so landscape
// never expands; if imageUrl is null/blank -> SkeletonBox fills the tile.
```

---

## Diagnosis added (commit `0df643d`, run #64 → v64 APK)
Two log lines (already in code above):
- After hub build: `liveRows set to 1 row(s), first=live_hub, tiles=3`
- After provider loop: `liveRows final size=N, ids=[live_hub, live_AYNA_2, ...]`

**How to read them (next step):**
1. Install v64 from CI release once green.
2. Open Live TV, then `adb -s 192.168.3.9:5555 shell logcat -d | grep Bizflix`.
3. If `live_hub` is in the ids list → the row IS in `liveRows`; the bug is in
   `ImmersiveBrowseScreen` (`visibleRows` filter, LazyColumn materialization, or the
   focus/scroll logic). If `live_hub` is absent → the LIVE effect never ran, or
   `buildLiveHubRow` returned something with no tiles (impossible given the code).

## Root-cause hypotheses (unconfirmed)
- **(H1)** The row is built but `TileKind.LANDSCAPE` + `imageUrl=null` renders an invisible
  skeleton, so the hub row appears as a blank strip; uiautomator then shows nothing for it.
  The billboard should still say "Live Channels" when its first tile is focused — it says
  "Bangla TV" instead, which argues against this (focus is on a channel tile, not a hub tile).
- **(H2)** The hub row never enters `liveRows` (effect timing: `liveRows` is set inside
  `appScope.launch`; on first entry `section` becomes LIVE but recomposition happens before
  the coroutine runs, so `firstRowId`/focus logic may run against an empty list — but the row
  should still appear once `liveRows` updates and Compose recomposes).
- **(H3)** `visibleRows` filter drops it (would require `sections` mismatch — code shows
  `setOf(Section.LIVE)` on both the hub and the filter).
- **(H4)** The sidebar "Live TV" label and the hub row title are identical strings ("Live TV"),
  so a dump-based search cannot distinguish them — the hub row may exist but the dump collapses
  it with the sidebar. (But the expected third tile names would still appear if rendered.)

## Suggested fixes (pick after logs confirm)
1. Give hub tiles real artwork so they always paint: e.g. use `DrawIcon(Ic.Live, ...)` on a
   `BX.Panel` background instead of `imageUrl = null` (add a `hubTile`-specific render path in
   `TileView`, or set `imageUrl` to a TMDB-style placeholder).
2. Or add a new `TileKind.HUB` and render a filled card with icon + label.
3. Or render the hub as a fixed header ABOVE the LazyColumn (not a scrollable row), so it
   cannot be scrolled/filtered away.
4. If the logs show `live_hub` absent: move the hub build OUT of the coroutine (build it
   synchronously in `BizflixApp` and include it in `rows` for the LIVE section), or use
   `LaunchedEffect(section)` without the `appScope.launch` indirection.

## Files touched in this feature (all committed to master)
- `app/src/main/java/app/bizflix/tv/sources/SportsApi.kt` (NEW) — ESPN scoreboards + Google News RSS
- `app/src/main/java/app/bizflix/tv/ui/live/LiveChannelsActivity.kt` (NEW) — channels grouped by genre
- `app/src/main/java/app/bizflix/tv/ui/live/SportsActivity.kt` (NEW) — Sports Board / Live Sports
- `app/src/main/java/app/bizflix/tv/ui/browse/Models.kt` — Actions +3 hooks
- `app/src/main/java/app/bizflix/tv/ui/MainActivity.kt` — hub row builder + LIVE effect + diagnostics
- `app/src/main/AndroidManifest.xml` — +2 activities
- `app/src/main/java/app/bizflix/tv/ui/player/PlayerActivity.kt` — episode selector (WORKING)
- `app/src/main/java/app/bizflix/tv/tmdb/TmdbApi.kt` — `Episode : Serializable`

## Commands (for whoever has the TV/adb)
```
# install CI release APK
adb -s 192.168.3.9:5555 install -r bizflix-debug-vNN.apk
# launch + open Live TV sidebar (item bounds [9,650][126,768], center ~67,709)
adb -s 192.168.3.9:5555 shell am start -n app.bizflix.tv/.ui.MainActivity
adb -s 192.168.3.9:5555 shell input tap 67 709
# dump UI + read logs
adb -s 192.168.3.9:5555 shell uiautomator dump /sdcard/ui.xml
adb -s 192.168.3.9:5555 shell cat /sdcard/ui.xml        # grep 'Live Channels' / 'Sports Board'
adb -s 192.168.3.9:5555 shell logcat -d | grep Bizflix
```
Release APK URL pattern: `https://github.com/Bettbizz/mytv-brody-clone/releases/download/vNN/bizflix-debug.apk`
