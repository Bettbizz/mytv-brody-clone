package app.bizflix.tv.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import app.bizflix.tv.data.Library
import app.bizflix.tv.player.MediaCache
import app.bizflix.tv.sources.LiveTvRepository
import app.bizflix.tv.tmdb.Title
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.browse.Actions
import app.bizflix.tv.ui.browse.Hero
import app.bizflix.tv.ui.browse.ImmersiveBrowseScreen
import app.bizflix.tv.ui.browse.KidsBedtime
import app.bizflix.tv.ui.browse.KidsLock
import app.bizflix.tv.ui.browse.RowSpec
import app.bizflix.tv.ui.browse.Section
import app.bizflix.tv.ui.browse.Tile
import app.bizflix.tv.ui.browse.TileKind
import app.bizflix.tv.ui.browse.toTile
import app.bizflix.tv.ui.details.DetailsActivity
import app.bizflix.tv.ui.catalog.CatalogActivity
import app.bizflix.tv.ui.live.LiveChannelsActivity
import app.bizflix.tv.ui.live.Channels247Activity
import app.bizflix.tv.ui.live.SportsActivity
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.search.SearchActivity
import app.bizflix.tv.ui.theme.BX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private var launchLogoShown = false

/** Bizflix home screen: left rail + immersive billboard + section rows. */
class MainActivity : app.bizflix.tv.ui.common.TvActivity() {

    private val tmdb = TmdbApi()
    private var kidsDebugReceiver: BroadcastReceiver? = null
    private val guideVisible = mutableStateOf(false)
    private val launchVisible = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Init on-device library and the bundled Live TV playlists.
        Library.init(this)
        LiveTvRepository.init(this)
        KidsBedtime.init(this)
        KidsLock.init(this)
        registerKidsDebugReceiver()

        // First-run guide: show once after install, or when reopened from Settings.
        val prefs = Library.prefsRef()
        val guideRequested = prefs.getBoolean("guide_requested", false)
        if (guideRequested) prefs.edit().putBoolean("guide_requested", false).apply()
        guideVisible.value = guideRequested || !prefs.getBoolean("guide_seen", false)

        // Branded launch mark once per process (cold start); never on resumes or recreations.
        if (savedInstanceState == null && !launchLogoShown) {
            launchLogoShown = true
            launchVisible.value = true
        }

        // Cached rows are tiny (a few dozen titles per section); reading them before the first
        // frame lets Home paint fully populated instead of filling in row by row.
        val cachedHome = runCatching { HomeCache.load(this) }.getOrDefault(emptyList())

        // Resume Live TV, but never straight into full-screen: the hub reopens with the last
        // channel playing in the preview tile. Every other screen still starts on Home.
        val launchScreen = Library.lastScreen
        if (savedInstanceState == null && launchScreen != "home") {
            Handler(Looper.getMainLooper()).postDelayed({
                startActivity(Intent(this, Channels247Activity::class.java))
            }, 450)
        }

        // Check for updates once the UI has settled.
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching { UpdateChecker.checkForUpdates(this) }
        }, 12_000)

        val actions = Actions(
            openDetails = { title -> openDetails(title) },
            play = { title, season, episode -> playTitle(title, season, episode) },
            playLive = { provider, index, name -> playLive(provider, index, name) },
            search = {
                if (!KidsLock.isLocked(this)) startActivity(Intent(this, SearchActivity::class.java))
            },
            openLiveHub = {
                if (!KidsLock.isLocked(this)) startActivity(Intent(this, Channels247Activity::class.java))
            },
            openLiveChannels = {
                if (!KidsLock.isLocked(this)) startActivity(Intent(this, LiveChannelsActivity::class.java))
            },
            openSportsBoard = {
                if (!KidsLock.isLocked(this)) startActivity(Intent(this, SportsActivity::class.java).putExtra("mode", "SPORTS_BOARD"))
            },
            openLiveSports = {
                if (!KidsLock.isLocked(this)) startActivity(Intent(this, SportsActivity::class.java).putExtra("mode", "LIVE_SPORTS"))
            },
            openSettings = {
                if (!KidsLock.isLocked(this)) startActivity(Intent(this, SettingsActivity::class.java))
            },
            openCatalog = { isTv ->
                if (!KidsLock.isLocked(this)) {
                    startActivity(
                        Intent(this, CatalogActivity::class.java)
                            .putExtra("type", if (isTv) "tv" else "movie")
                    )
                }
            },
            openChannels247 = {
                if (!KidsLock.isLocked(this)) startActivity(Intent(this, Channels247Activity::class.java))
            },
            openKids247 = {
                startActivity(
                    Intent(this, Channels247Activity::class.java)
                        .putExtra("genre", "Kids")
                        .putExtra("kidsOnly", true)
                )
            }
        )

        setContent {
            MaterialTheme {
                when {
                    launchVisible.value -> LaunchLogoScreen(
                        onDone = { launchVisible.value = false }
                    )
                    guideVisible.value -> SetupGuideScreen(
                        onDone = {
                            Library.prefsRef().edit().putBoolean("guide_seen", true).apply()
                            guideVisible.value = false
                        }
                    )
                    else -> BizflixApp(
                        tmdb = tmdb,
                        actions = actions,
                        initialCached = cachedHome,
                        onExit = { finish() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Home is on screen again (fresh launch, or the user backed out of a section). Live TV
        // and its player set their own marker when they resume.
        Library.lastScreen = "home"
        val prefs = Library.prefsRef()
        if (prefs.getBoolean("guide_requested", false)) {
            prefs.edit().putBoolean("guide_requested", false).apply()
            guideVisible.value = true
        }
    }

    override fun onDestroy() {
        kidsDebugReceiver?.let { runCatching { unregisterReceiver(it) } }
        kidsDebugReceiver = null
        super.onDestroy()
    }

    /** Receives `am broadcast -a app.bizflix.tv.DEBUG_KIDS_BEDTIME ...` for bedtime testing. */
    private fun registerKidsDebugReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    KidsBedtime.ACTION_DEBUG -> KidsBedtime.onDebugBroadcast(this@MainActivity, intent)
                    KidsLock.ACTION_DEBUG -> KidsLock.onDebugBroadcast(this@MainActivity, intent)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(KidsBedtime.ACTION_DEBUG)
            addAction(KidsLock.ACTION_DEBUG)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        }.onSuccess { kidsDebugReceiver = receiver }
            .onFailure { Log.w("BizflixKids", "kids debug receiver NOT registered", it) }
    }

    private fun openDetails(title: Title) {
        startActivity(
            Intent(this, DetailsActivity::class.java).apply {
                putTitle(this, title)
            }
        )
    }

    private fun playTitle(title: Title, season: Int, episode: Int) {
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putTitle(this, title)
                putExtra("season", season)
                putExtra("episode", episode)
            }
        )
    }

    private fun playLive(provider: String, index: Int, name: String) {
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra("tmdb_id", -1)
                putExtra("name", name)
                putExtra("is_series", false)
                putExtra("queryOverride", "$provider:$index")
            }
        )
    }
}

/** Shared intent extras so the details and player screens can rebuild the title. */
internal fun putTitle(intent: Intent, title: Title) {
    intent.putExtra("tmdb_id", title.id)
    intent.putExtra("name", title.name)
    intent.putExtra("is_series", title.isTv)
    intent.putExtra("poster", title.posterPath)
    intent.putExtra("backdrop", title.backdropPath)
    intent.putExtra("overview", title.overview)
    intent.putExtra("year", title.year ?: 0)
    intent.putExtra("vote", title.voteAverage ?: 0.0)
}

@Composable
private fun BizflixApp(
    tmdb: TmdbApi,
    actions: Actions,
    initialCached: List<CachedRow>,
    onExit: () -> Unit
) {
    val kidsLocked by KidsLock.locked.collectAsState()
    val context = LocalContext.current.applicationContext
    var section by remember { mutableStateOf(if (KidsLock.locked.value) Section.KIDS else Section.HOME) }
    var cachedRows by remember { mutableStateOf(initialCached) }
    var homeReady by remember { mutableStateOf(HomeCache.hasSection(initialCached, Section.HOME)) }
    var sectionLoading by remember { mutableStateOf(false) }
    var liveRows by remember { mutableStateOf<List<RowSpec>>(emptyList()) }
    var liveLoading by remember { mutableStateOf(false) }
    var liveStarted by remember { mutableStateOf(false) }
    val appScope = rememberCoroutineScope()

    // BACK belongs to the app, never to the launcher: inside a section it returns Home, and
    // at Home it does nothing. The sidebar's Exit item is the only way to close the app.
    LaunchedEffect(kidsLocked) {
        if (kidsLocked) section = Section.KIDS
    }

    BackHandler {
        if (kidsLocked) {
            section = Section.KIDS
        } else if (section != Section.HOME) {
            section = Section.HOME
        }
    }

    // Any library change (mark watched, add to list) rebuilds the local rows.
    val libVersion = Library.version
    val localRows = remember(libVersion, actions) { buildLocalRows(actions) }

    // Home is painted from the cached snapshot immediately; refresh it quietly in the background.
    LaunchedEffect(Unit) {
        val fresh = withContext(Dispatchers.IO) {
            runCatching { fetchSectionRows(tmdb, Section.HOME) }
                .onFailure { Log.e("Bizflix", "Failed to refresh HOME rows", it) }
                .getOrDefault(emptyList())
        }
        if (fresh.isNotEmpty()) {
            val merged = HomeCache.merge(cachedRows, fresh)
            cachedRows = merged
            withContext(Dispatchers.IO) { HomeCache.save(context, merged) }
        }
        homeReady = true
    }

    // Other sections load only when opened. A cached section shows at once; a cold section waits
    // for its full row set so rows never appear one by one.
    LaunchedEffect(section) {
        if (section != Section.MOVIES && section != Section.SERIES &&
            section != Section.ANIMATION && section != Section.KIDS
        ) return@LaunchedEffect
        val hasCache = HomeCache.hasSection(cachedRows, section)
        if (!hasCache) sectionLoading = true
        val fresh = withContext(Dispatchers.IO) {
            runCatching { fetchSectionRows(tmdb, section) }
                .onFailure { Log.e("Bizflix", "Failed to load ${section.name} rows", it) }
                .getOrDefault(emptyList())
        }
        if (fresh.isNotEmpty()) {
            val merged = HomeCache.merge(cachedRows, fresh)
            cachedRows = merged
            withContext(Dispatchers.IO) { HomeCache.save(context, merged) }
        }
        sectionLoading = false
    }

    // Live TV is parsed only when its section is opened, provider by provider. It runs in the
    // screen scope (not the section-keyed effect) so switching away and back does not cancel it.
    LaunchedEffect(section) {
        if (section == Section.LIVE && !liveStarted) {
            liveStarted = true
            appScope.launch {
                liveLoading = true
                val accumulated = mutableListOf(buildLiveHubRow(actions))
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
                liveLoading = false
            }
        }
    }

    val remoteRows = remember(cachedRows, actions) { HomeCache.toRowSpecs(cachedRows, actions) }
    // My List lives at the very bottom of Home (and keeps its place on the My List screen).
    val rows = remember(localRows, remoteRows, liveRows) {
        val continueRow = localRows.filter { it.id == "continue" }
        val mine = localRows.filter { it.id == "mylist" }
        val trending = remoteRows.filter { it.id == "trending" }
        val rest = remoteRows.filter { it.id != "trending" }
        // Trending is the landing row (the app opens focused on its first tile and the billboard
        // rotates through it). Continue Watching sits directly beneath so resuming is one press away.
        trending + continueRow + rest + liveRows + mine
    }
    // A cold section waits for its complete row set; never paint half a section and add rows later.
    val shownRows = remember(rows, sectionLoading, section) {
        if (sectionLoading) rows.filterNot { section in it.sections } else rows
    }

    if (!homeReady && shownRows.isEmpty()) {
        Box(Modifier.fillMaxSize().background(BX.Bg), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = BX.Red)
        }
    } else {
        ImmersiveBrowseScreen(
            section = section,
            rows = shownRows,
            loading = sectionLoading || liveLoading || !homeReady,
            actions = actions,
            kidsLocked = kidsLocked,
            onSection = { sec ->
                if (!kidsLocked || sec == Section.KIDS) {
                    when (sec) {
                        Section.MOVIES -> actions.openCatalog(false)
                        Section.SERIES -> actions.openCatalog(true)
                        else -> section = sec
                    }
                }
            },
            onExit = onExit
        )
    }
}

// ---------------------------------------------------------------------------- rows

private fun buildLocalRows(actions: Actions): List<RowSpec> {
    val rows = mutableListOf<RowSpec>()

    val resume = Library.continueWatching
        // Keep entries even when the opener gave us no artwork: hiding them made a title the viewer had
        // just watched disappear from Continue Watching (it is still playable, with a plain tile).
        .map { saved ->
            saved.toTitle().toTile(
                kind = TileKind.LANDSCAPE,
                actions = actions,
                season = saved.season,
                episode = saved.episode,
                playOnClick = true
            )
        }
    if (resume.isNotEmpty()) {
        rows += RowSpec("continue", "Continue Watching", resume, setOf(Section.HOME, Section.LIST))
    }

    val mine = Library.myList.map { saved ->
        saved.toTitle().toTile(
            kind = TileKind.POSTER,
            actions = actions,
            season = saved.season,
            episode = saved.episode
        )
    }
    if (mine.isNotEmpty()) {
        rows += RowSpec("mylist", "My List", mine, setOf(Section.HOME, Section.LIST))
    }

    return rows
}

private suspend fun fetchSectionRows(tmdb: TmdbApi, section: Section): List<CachedRow> = coroutineScope {
    suspend fun fetch(block: () -> List<Title>): List<Title> =
        withContext(Dispatchers.IO) { runCatching(block).getOrDefault(emptyList()) }

    fun row(id: String, title: String, titles: List<Title>, sections: Set<Section>): CachedRow? =
        if (titles.isEmpty()) null
        else CachedRow(id, title, TileKind.POSTER.name, sections.map { it.name }, titles)

    when (section) {
        Section.HOME -> {
            val trending = async { fetch { tmdb.trending() } }
            val nowPlaying = async { fetch { tmdb.nowPlaying() } }
            val popularSeries = async { fetch { tmdb.popularSeries() } }
            val topMovies = async { fetch { tmdb.topRated() } }
            listOfNotNull(
                row("trending", "Trending Now", trending.await(), setOf(Section.HOME)),
                row("new_releases", "New Releases", nowPlaying.await(), setOf(Section.HOME, Section.MOVIES)),
                row("popular_series", "Popular Series", popularSeries.await(), setOf(Section.HOME, Section.SERIES)),
                row("top_movies", "Top Rated Movies", topMovies.await(), setOf(Section.HOME, Section.MOVIES))
            )
        }
        Section.MOVIES -> {
            val nowPlaying = async { fetch { tmdb.nowPlaying() } }
            val topMovies = async { fetch { tmdb.topRated() } }
            val upcoming = async { fetch { tmdb.upcoming() } }
            val popularMovies = async { fetch { tmdb.popularMovies() } }
            listOfNotNull(
                row("new_releases", "New Releases", nowPlaying.await(), setOf(Section.HOME, Section.MOVIES)),
                row("top_movies", "Top Rated Movies", topMovies.await(), setOf(Section.HOME, Section.MOVIES)),
                row("upcoming", "Coming Soon", upcoming.await(), setOf(Section.MOVIES)),
                row("popular_movies", "Popular Movies", popularMovies.await(), setOf(Section.MOVIES))
            )
        }
        Section.SERIES -> {
            val popularSeries = async { fetch { tmdb.popularSeries() } }
            val topSeries = async { fetch { tmdb.topRatedSeries() } }
            val airing = async { fetch { tmdb.airingSeries() } }
            listOfNotNull(
                row("popular_series", "Popular Series", popularSeries.await(), setOf(Section.HOME, Section.SERIES)),
                row("top_series", "Top Rated Series", topSeries.await(), setOf(Section.SERIES)),
                row("airing", "Currently Airing", airing.await(), setOf(Section.SERIES))
            )
        }
        Section.ANIMATION -> {
            val movies = async { fetch { tmdb.moviesByGenre(16) } }
            val series = async { fetch { tmdb.seriesByGenre(16) } }
            listOfNotNull(
                row("animation_movies", "Animation Films", movies.await(), setOf(Section.ANIMATION)),
                row("animation_series", "Animated Series", series.await(), setOf(Section.ANIMATION))
            )
        }
        Section.KIDS -> {
            val rawMovies = async { fetch { tmdb.kidsMovies() } }
            val rawSeries = async { fetch { tmdb.kidsSeries() } }
            val safeKidsMovies = kidsSafe(rawMovies.await())
            val safeKidsSeries = kidsSafe(rawSeries.await())
            val allKids = (safeKidsMovies + safeKidsSeries).distinctBy { "${it.isTv}:${it.id}" }
            fun kidsWith(vararg genres: String): List<Title> = allKids.filter { title ->
                title.genreNames.any { genre -> genres.any { it.equals(genre, ignoreCase = true) } }
            }
            val kidsAnimation = kidsWith("Animation")
            val kidsComedy = kidsWith("Comedy")
            val kidsAdventure = kidsWith("Adventure", "Fantasy")
            // Calm picks for winding down: animation-first, no peril/adventure/crime tones.
            val calmBlocked = setOf(
                "action", "adventure", "action & adventure", "crime", "thriller", "horror",
                "war", "war & politics", "romance", "mystery", "drama"
            )
            val bedtime = allKids.filter { title ->
                val genres = title.genreNames.map { it.lowercase() }.toSet()
                "animation" in genres && genres.none { it in calmBlocked }
            }.ifEmpty { kidsAnimation }.take(12)
            listOfNotNull(
                row("kids_movies", "Kids Movies", safeKidsMovies, setOf(Section.KIDS)),
                row("kids_series", "Kids Series", safeKidsSeries, setOf(Section.KIDS)),
                row("kids_animation", "Animation for Kids", kidsAnimation, setOf(Section.KIDS)),
                row("kids_comedy", "Family Comedies", kidsComedy, setOf(Section.KIDS)),
                row("kids_adventure", "Adventures", kidsAdventure, setOf(Section.KIDS)),
                row("kids_bedtime", "Bedtime Picks", bedtime, setOf(Section.KIDS))
            )
        }
        else -> emptyList()
    }
}

private fun kidsSafe(titles: List<Title>): List<Title> = titles.filter(::isKidsSafe)

/**
 * TMDB's Family genre is not a sufficient safety boundary by itself: live-action
 * family dramas such as "Paper Tiger" are not children's content. Animation with a
 * kids genre is safe unless it carries a mature genre; live-action must be explicitly
 * Family/Kids and must not be Drama.
 */
private fun isKidsSafe(title: Title): Boolean {
    val genres = title.genreNames.map { it.lowercase() }.toSet()
    if (genres.isEmpty()) return false
    val blocked = setOf(
        "crime", "thriller", "horror", "war", "war & politics",
        "action", "action & adventure", "romance", "mystery"
    )
    if (genres.any { it in blocked }) return false
    val animation = "animation" in genres
    if (!animation && "drama" in genres) return false
    if (!animation && "family" !in genres && "kids" !in genres) return false
    return genres.any { it in setOf("family", "kids", "animation", "comedy", "fantasy", "adventure") }
}


private fun buildLiveRow(provider: String, actions: Actions): RowSpec? {
    val channels = runCatching { LiveTvRepository.getChannels(provider) }.getOrDefault(emptyList())
    if (channels.isEmpty()) return null

    // Home rows only show a handful of tiles on screen; building every channel in a
    // provider (Pluto alone has hundreds) wasted memory and slowed the Live section down.
    val tiles = channels.take(20).mapIndexed { index, channel ->
        val key = "live_${provider}_$index"
        val logo = channel.logo?.takeIf { it.isNotBlank() }
        Tile(
            key = key,
            kind = TileKind.CHANNEL,
            imageUrl = logo,
            title = channel.name,
            hero = Hero(
                key = key,
                title = channel.name,
                overview = "Live TV • ${channel.group ?: provider}",
                meta = listOfNotNull(channel.group, "Live"),
                artUrl = logo,
                badge = "LIVE",
                onPlay = { actions.playLive(provider, index, channel.name) }
            ),
            onClick = { actions.playLive(provider, index, channel.name) }
        )
    }
    return RowSpec("live_$provider", provider, tiles, setOf(Section.LIVE))
}

/** The three Live TV entry points: genre channels, sports board, live sports. */
private fun buildLiveHubRow(actions: Actions): RowSpec {
    fun hubTile(key: String, label: String, sub: String, onClick: () -> Unit): Tile {
        val hero = Hero(
            key = key,
            title = label,
            overview = sub,
            meta = listOf("Live TV"),
            badge = "LIVE",
            onPlay = onClick,
            onInfo = onClick
        )
        return Tile(
            key = key,
            kind = TileKind.HUB,
            imageUrl = null,
            title = label,
            hero = hero,
            onClick = onClick
        )
    }
    return RowSpec(
        id = "live_hub",
        title = "Live & Sports",
        tiles = listOf(
            hubTile("hub_channels", "Live Channels", "Every channel, sorted by genre", actions.openLiveChannels),
            hubTile("hub_sports", "Sports Board", "Scores, news and updates", actions.openSportsBoard),
            hubTile("hub_livesports", "Live Sports", "Live & upcoming matches", actions.openLiveSports)
        ),
        sections = setOf(Section.LIVE)
    )
}
