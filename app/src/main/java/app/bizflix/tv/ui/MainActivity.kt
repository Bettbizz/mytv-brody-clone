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

/** Bizflix home screen: left rail + immersive billboard + section rows. */
class MainActivity : app.bizflix.tv.ui.common.TvActivity() {

    private val tmdb = TmdbApi()
    private var kidsDebugReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Init on-device library and the bundled Live TV playlists.
        Library.init(this)
        LiveTvRepository.init(this)
        KidsBedtime.init(this)
        KidsLock.init(this)
        registerKidsDebugReceiver()

        // Trim stale playback cache on entry; the currently playing title is never open here.
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { MediaCache.enforceLimit(this@MainActivity) }
        }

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
        }, 4000)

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
                BizflixApp(
                    tmdb = tmdb,
                    actions = actions,
                    onExit = { finish() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Home is on screen again (fresh launch, or the user backed out of a section). Live TV
        // and its player set their own marker when they resume.
        Library.lastScreen = "home"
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
private fun BizflixApp(tmdb: TmdbApi, actions: Actions, onExit: () -> Unit) {
    val kidsLocked by KidsLock.locked.collectAsState()
    var section by remember { mutableStateOf(if (KidsLock.locked.value) Section.KIDS else Section.HOME) }
    var remoteRows by remember { mutableStateOf<List<RowSpec>>(emptyList()) }
    var liveRows by remember { mutableStateOf<List<RowSpec>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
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

    LaunchedEffect(Unit) {
        val base = withContext(Dispatchers.IO) {
            runCatching { buildTmdbRows(tmdb, actions) }
                .onFailure { Log.e("Bizflix", "Failed to build TMDB rows", it) }
                .getOrDefault(emptyList())
        }
        remoteRows = base
        loading = false
    }

    // Live TV is parsed only when its section is opened, provider by provider. It runs in the
    // screen scope (not the section-keyed effect) so switching away and back does not cancel it.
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
                liveLoading = false
            }
        }
    }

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

private suspend fun buildTmdbRows(tmdb: TmdbApi, actions: Actions): List<RowSpec> = coroutineScope {
    suspend fun fetch(block: () -> List<Title>): List<Title> =
        withContext(Dispatchers.IO) { runCatching(block).getOrDefault(emptyList()) }

    val trending = async { fetch { tmdb.trending() } }
    val nowPlaying = async { fetch { tmdb.nowPlaying() } }
    val upcoming = async { fetch { tmdb.upcoming() } }
    val popularMovies = async { fetch { tmdb.popularMovies() } }
    val topMovies = async { fetch { tmdb.topRated() } }
    val popularSeries = async { fetch { tmdb.popularSeries() } }
    val topSeries = async { fetch { tmdb.topRatedSeries() } }
    val airingSeries = async { fetch { tmdb.airingSeries() } }
    val animationMovies = async { fetch { tmdb.moviesByGenre(16) } }
    val animationSeries = async { fetch { tmdb.seriesByGenre(16) } }
    val rawKidsMovies = async { fetch { tmdb.kidsMovies() } }
    val rawKidsSeries = async { fetch { tmdb.kidsSeries() } }

    val safeKidsMovies = kidsSafe(rawKidsMovies.await())
    val safeKidsSeries = kidsSafe(rawKidsSeries.await())
    val allKids = (safeKidsMovies + safeKidsSeries).distinctBy { "${it.isTv}:${it.id}" }
    fun kidsWith(vararg genres: String): List<Title> = allKids.filter { title ->
        title.genreNames.any { genre -> genres.any { it.equals(genre, ignoreCase = true) } }
    }
    val kidsAnimation = kidsWith("Animation")
    val kidsComedy = kidsWith("Comedy")
    val kidsAdventure = kidsWith("Adventure", "Fantasy")
    // Calm picks for winding down: animation-first, no peril/adventure/crime tones.
    // (Bedtime mode itself no longer shows picks, but the day-time trail stays calm.)
    val calmBlocked = setOf(
        "action", "adventure", "action & adventure", "crime", "thriller", "horror",
        "war", "war & politics", "romance", "mystery", "drama"
    )
    val bedtime = allKids.filter { title ->
        val genres = title.genreNames.map { it.lowercase() }.toSet()
        "animation" in genres && genres.none { it in calmBlocked }
    }.ifEmpty { kidsAnimation }.take(12)

    listOfNotNull(
        sectionRow("trending", "Trending Now", trending.await(), TileKind.POSTER,
            setOf(Section.HOME), actions),
        sectionRow("new_releases", "New Releases", nowPlaying.await(), TileKind.POSTER,
            setOf(Section.HOME, Section.MOVIES), actions),
        sectionRow("popular_series", "Popular Series", popularSeries.await(), TileKind.POSTER,
            setOf(Section.HOME, Section.SERIES), actions),
        sectionRow("top_movies", "Top Rated Movies", topMovies.await(), TileKind.POSTER,
            setOf(Section.HOME, Section.MOVIES), actions),
        sectionRow("upcoming", "Coming Soon", upcoming.await(), TileKind.POSTER,
            setOf(Section.MOVIES), actions),
        sectionRow("popular_movies", "Popular Movies", popularMovies.await(), TileKind.POSTER,
            setOf(Section.MOVIES), actions),
        sectionRow("top_series", "Top Rated Series", topSeries.await(), TileKind.POSTER,
            setOf(Section.SERIES), actions),
        sectionRow("airing", "Currently Airing", airingSeries.await(), TileKind.POSTER,
            setOf(Section.SERIES), actions),
        sectionRow("animation_movies", "Animation Films", animationMovies.await(), TileKind.POSTER,
            setOf(Section.ANIMATION), actions),
        sectionRow("animation_series", "Animated Series", animationSeries.await(), TileKind.POSTER,
            setOf(Section.ANIMATION), actions),
        sectionRow("kids_movies", "Kids Movies", safeKidsMovies, TileKind.POSTER,
            setOf(Section.KIDS), actions),
        sectionRow("kids_series", "Kids Series", safeKidsSeries, TileKind.POSTER,
            setOf(Section.KIDS), actions),
        sectionRow("kids_animation", "Animation for Kids", kidsAnimation, TileKind.POSTER,
            setOf(Section.KIDS), actions),
        sectionRow("kids_comedy", "Family Comedies", kidsComedy, TileKind.POSTER,
            setOf(Section.KIDS), actions),
        sectionRow("kids_adventure", "Adventures", kidsAdventure, TileKind.POSTER,
            setOf(Section.KIDS), actions),
        sectionRow("kids_bedtime", "Bedtime Picks", bedtime, TileKind.POSTER,
            setOf(Section.KIDS), actions)
    )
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

private fun sectionRow(
    id: String,
    title: String,
    titles: List<Title>,
    kind: TileKind,
    sections: Set<Section>,
    actions: Actions
): RowSpec? {
    if (titles.isEmpty()) return null
    return RowSpec(
        id = id,
        title = title,
        tiles = titles.map { it.toTile(kind, actions) },
        sections = sections
    )
}

private fun buildLiveRow(provider: String, actions: Actions): RowSpec? {
    val channels = runCatching { LiveTvRepository.getChannels(provider) }.getOrDefault(emptyList())
    if (channels.isEmpty()) return null

    val tiles = channels.mapIndexed { index, channel ->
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
