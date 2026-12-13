package app.bizflix.tv.ui.catalog

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.bizflix.tv.data.Library
import app.bizflix.tv.tmdb.Title
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.details.DetailsActivity
import app.bizflix.tv.ui.putTitle
import app.bizflix.tv.ui.search.TvKeyboard
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic
import app.bizflix.tv.ui.theme.SkeletonBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One catalogue for movies and series: a big browsable grid plus a type switcher (All / Movies /
 * Series) so the same filters apply wherever you are. The sidebar's Movies/Series entries both
 * open this screen, preselected to that type.
 */
class CatalogActivity : app.bizflix.tv.ui.common.TvActivity() {

    private val tmdb = TmdbApi()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Library.init(this)
        val initialType = intent.getStringExtra("type") ?: "movie"
        setContent {
            MaterialTheme {
                CatalogScreen(
                    tmdb = tmdb,
                    initialType = initialType,
                    onOpen = { title ->
                        startActivity(
                            Intent(this, DetailsActivity::class.java).apply {
                                putTitle(this, title)
                            }
                        )
                    },
                    onBack = {
                        if (isTaskRoot) startActivity(Intent(this, app.bizflix.tv.ui.MainActivity::class.java))
                        finish()
                    }
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------- filter model

enum class CatalogType(val label: String) { ALL("All"), MOVIES("Movies"), SERIES("Series") }

private data class GenreOpt(val name: String, val movieId: Int?, val tvId: Int?)
private data class DecadeOpt(val label: String, val from: Int, val to: Int)
private data class RatingOpt(val label: String, val min: Double)
private data class SortMode(val label: String, val movie: String, val tv: String)
private data class LangOpt(val label: String, val code: String)
private data class CountryOpt(val label: String, val code: String)

private enum class FilterKind(val title: String) {
    GENRE("Genre"), YEAR("Year"), RATING("Rating"), COUNTRY("Country"), LANGUAGE("Language"), SORT("Sort")
}

private val MOVIE_GENRES = listOf(
    GenreOpt("Action", 28, null), GenreOpt("Adventure", 12, null), GenreOpt("Animation", 16, null),
    GenreOpt("Comedy", 35, null), GenreOpt("Crime", 80, null), GenreOpt("Documentary", 99, null),
    GenreOpt("Drama", 18, null), GenreOpt("Family", 10751, null), GenreOpt("Fantasy", 14, null),
    GenreOpt("History", 36, null), GenreOpt("Horror", 27, null), GenreOpt("Music", 10402, null),
    GenreOpt("Mystery", 9648, null), GenreOpt("Romance", 10749, null), GenreOpt("Sci-Fi", 878, null),
    GenreOpt("Thriller", 53, null), GenreOpt("War", 10752, null), GenreOpt("Western", 37, null)
)

private val TV_GENRES = listOf(
    GenreOpt("Action & Adventure", null, 10759), GenreOpt("Animation", null, 16),
    GenreOpt("Comedy", null, 35), GenreOpt("Crime", null, 80), GenreOpt("Documentary", null, 99),
    GenreOpt("Drama", null, 18), GenreOpt("Family", null, 10751), GenreOpt("Kids", null, 10762),
    GenreOpt("Mystery", null, 9648), GenreOpt("News", null, 10763), GenreOpt("Reality", null, 10764),
    GenreOpt("Sci-Fi & Fantasy", null, 10765), GenreOpt("Soap", null, 10766),
    GenreOpt("Talk", null, 10767), GenreOpt("War & Politics", null, 10768),
    GenreOpt("Western", null, 37)
)

private val ALL_GENRES = listOf(
    GenreOpt("Action & Adventure", 28, 10759), GenreOpt("Animation", 16, 16),
    GenreOpt("Comedy", 35, 35), GenreOpt("Crime", 80, 80), GenreOpt("Documentary", 99, 99),
    GenreOpt("Drama", 18, 18), GenreOpt("Family", 10751, 10751), GenreOpt("Fantasy", 14, 10765),
    GenreOpt("History", 36, null), GenreOpt("Horror", 27, null), GenreOpt("Kids", null, 10762),
    GenreOpt("Music", 10402, null), GenreOpt("Mystery", 9648, 9648), GenreOpt("News", null, 10763),
    GenreOpt("Reality", null, 10764), GenreOpt("Romance", 10749, null),
    GenreOpt("Sci-Fi & Fantasy", 878, 10765), GenreOpt("Soap", null, 10766),
    GenreOpt("Talk", null, 10767), GenreOpt("Thriller", 53, null),
    GenreOpt("War & Politics", 10752, 10768), GenreOpt("Western", 37, 37)
)

private val DECADES = listOf(
    DecadeOpt("2020s", 2020, 2029), DecadeOpt("2010s", 2010, 2019),
    DecadeOpt("2000s", 2000, 2009), DecadeOpt("1990s", 1990, 1999),
    DecadeOpt("1980s", 1980, 1989), DecadeOpt("1970s", 1970, 1979),
    DecadeOpt("1960s", 1960, 1969), DecadeOpt("Classic (pre-1960)", 1900, 1959)
)

private val RATINGS = listOf(
    RatingOpt("9+", 9.0), RatingOpt("8+", 8.0), RatingOpt("7+", 7.0),
    RatingOpt("6+", 6.0), RatingOpt("5+", 5.0)
)

private val SORTS = listOf(
    SortMode("Trending", "popularity.desc", "popularity.desc"),
    SortMode("Top rated", "vote_average.desc", "vote_average.desc"),
    SortMode("Newest", "primary_release_date.desc", "first_air_date.desc"),
    SortMode("Oldest", "primary_release_date.asc", "first_air_date.asc"),
    SortMode("A–Z", "original_title.asc", "name.asc")
)

private val LANGUAGES = listOf(
    LangOpt("English", "en"), LangOpt("Spanish", "es"), LangOpt("French", "fr"),
    LangOpt("German", "de"), LangOpt("Italian", "it"), LangOpt("Portuguese", "pt"),
    LangOpt("Hindi", "hi"), LangOpt("Japanese", "ja"), LangOpt("Korean", "ko"),
    LangOpt("Chinese", "zh"), LangOpt("Turkish", "tr"), LangOpt("Arabic", "ar"),
    LangOpt("Russian", "ru"), LangOpt("Thai", "th"), LangOpt("Indonesian", "id"),
    LangOpt("Polish", "pl"), LangOpt("Dutch", "nl"), LangOpt("Swedish", "sv"),
    LangOpt("Danish", "da"), LangOpt("Norwegian", "no")
)

/**
 * Origin countries. African markets first (South Africa, Nigeria and Kenya especially), then the
 * big film/TV countries so the same filter is useful for everything else.
 */
private val COUNTRIES = listOf(
    CountryOpt("South Africa", "ZA"), CountryOpt("Nigeria", "NG"), CountryOpt("Kenya", "KE"),
    CountryOpt("Ghana", "GH"), CountryOpt("Egypt", "EG"), CountryOpt("Morocco", "MA"),
    CountryOpt("Tunisia", "TN"), CountryOpt("Algeria", "DZ"), CountryOpt("Ethiopia", "ET"),
    CountryOpt("Tanzania", "TZ"), CountryOpt("Uganda", "UG"), CountryOpt("Zimbabwe", "ZW"),
    CountryOpt("Namibia", "NA"), CountryOpt("Botswana", "BW"), CountryOpt("Zambia", "ZM"),
    CountryOpt("Senegal", "SN"), CountryOpt("Ivory Coast", "CI"), CountryOpt("Cameroon", "CM"),
    CountryOpt("Mozambique", "MZ"), CountryOpt("Angola", "AO"),
    CountryOpt("United States", "US"), CountryOpt("United Kingdom", "GB"),
    CountryOpt("Canada", "CA"), CountryOpt("Australia", "AU"), CountryOpt("France", "FR"),
    CountryOpt("Germany", "DE"), CountryOpt("Spain", "ES"), CountryOpt("Italy", "IT"),
    CountryOpt("India", "IN"), CountryOpt("Japan", "JP"), CountryOpt("South Korea", "KR"),
    CountryOpt("China", "CN"), CountryOpt("Brazil", "BR"), CountryOpt("Mexico", "MX")
)

private fun genresFor(type: CatalogType): List<GenreOpt> = when (type) {
    CatalogType.ALL -> ALL_GENRES
    CatalogType.MOVIES -> MOVIE_GENRES
    CatalogType.SERIES -> TV_GENRES
}

private fun typeLabelFor(type: CatalogType): String = when (type) {
    CatalogType.ALL -> "Movies & Series"
    CatalogType.MOVIES -> "Movies"
    CatalogType.SERIES -> "Series"
}

// ---------------------------------------------------------------------------- screen

@Composable
private fun CatalogScreen(
    tmdb: TmdbApi,
    initialType: String,
    onOpen: (Title) -> Unit,
    onBack: () -> Unit
) {
    var type by remember {
        mutableStateOf(
            when (initialType) {
                "tv" -> CatalogType.SERIES
                "all" -> CatalogType.ALL
                else -> CatalogType.MOVIES
            }
        )
    }
    val isTv = type == CatalogType.SERIES
    val genres = remember(type) { genresFor(type) }

    var searchMode by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf<GenreOpt?>(null) }
    var decade by remember { mutableStateOf<DecadeOpt?>(null) }
    var rating by remember { mutableStateOf<RatingOpt?>(null) }
    var sort by remember { mutableStateOf(SORTS.first()) }
    var language by remember { mutableStateOf<LangOpt?>(null) }
    var country by remember { mutableStateOf<CountryOpt?>(null) }
    var picker by remember { mutableStateOf<FilterKind?>(null) }

    var items by remember { mutableStateOf<List<Title>>(emptyList()) }
    var page by remember { mutableStateOf(0) }
    var totalPages by remember { mutableStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var generation by remember { mutableStateOf(0) }

    val scope = rememberCoroutineScope()
    val chipReqs = remember { FilterKind.entries.associateWith { FocusRequester() } }
    val firstCard = remember { FocusRequester() }
    val keyboardFirst = remember { FocusRequester() }
    val searchBoxReq = remember { FocusRequester() }

    val trimmed = query.trim()
    val searching = trimmed.length >= 2
    val listKey = if (searching) "q:${type.name}:$trimmed"
    else "d:${type.name}:${genre?.name}:${decade?.from}:${rating?.min}:${country?.code}:${language?.code}:${sort.label}"

    fun discoverFor(isTvType: Boolean, p: Int, genreId: Int?): TmdbApi.Page =
        tmdb.discoverPage(
            isTv = isTvType,
            page = p,
            genreId = genreId,
            fromYear = decade?.from,
            toYear = decade?.to,
            minRating = rating?.min,
            language = language?.code,
            country = country?.code,
            sortBy = if (isTvType) sort.tv else sort.movie
        )

    fun mixedPage(p: Int): TmdbApi.Page {
        val wantMovies = genre == null || genre?.movieId != null
        val wantTv = genre == null || genre?.tvId != null
        val movies = if (wantMovies) runCatching { discoverFor(false, p, genre?.movieId) }.getOrNull() else null
        val shows = if (wantTv) runCatching { discoverFor(true, p, genre?.tvId) }.getOrNull() else null
        val merged = (movies?.items.orEmpty() + shows?.items.orEmpty())
        val movieItems = movies?.items.orEmpty()
        val showItems = shows?.items.orEmpty()
        fun alternate(a: List<Title>, b: List<Title>): List<Title> {
            val out = ArrayList<Title>(a.size + b.size)
            val n = maxOf(a.size, b.size)
            for (i in 0 until n) {
                a.getOrNull(i)?.let { out.add(it) }
                b.getOrNull(i)?.let { out.add(it) }
            }
            return out
        }
        val sorted = when (sort.label) {
            "Trending" -> alternate(movieItems, showItems)
            "Top rated" -> merged.sortedByDescending { it.voteAverage ?: 0.0 }
            "Newest" -> merged.sortedByDescending { it.year ?: 0 }
            "Oldest" -> merged.sortedBy { it.year ?: 9999 }
            "A–Z" -> merged.sortedBy { it.name.lowercase() }
            else -> merged.sortedByDescending { it.popularity ?: 0.0 }
        }.distinctBy { it.id to it.isTv }
        val total = listOfNotNull(movies?.totalPages, shows?.totalPages).minOrNull() ?: 1
        return TmdbApi.Page(sorted, p, total)
    }

    fun fetch(p: Int): TmdbApi.Page = when {
        searching && type == CatalogType.ALL -> tmdb.searchPageAll(trimmed, p)
        searching -> tmdb.searchPage(isTv, trimmed, p)
        type == CatalogType.ALL -> mixedPage(p)
        else -> discoverFor(isTv, p, if (isTv) genre?.tvId else genre?.movieId)
    }

    fun restoreChip(kind: FilterKind) {
        scope.launch {
            delay(50)
            runCatching { chipReqs[kind]?.requestFocus() }
        }
    }

    fun loadMore() {
        val gen = generation
        if (loading || loadingMore || page < 1 || page >= totalPages) return
        loadingMore = true
        val nextPage = page + 1
        scope.launch {
            val next = withContext(Dispatchers.IO) { runCatching { fetch(nextPage) }.getOrNull() }
            if (gen != generation) return@launch
            if (next != null) {
                val seen = items.map { it.id to it.isTv }.toHashSet()
                items = items + next.items.filter { (it.id to it.isTv) !in seen }
                page = next.page
                totalPages = next.totalPages
            }
            loadingMore = false
        }
    }

    LaunchedEffect(listKey) {
        generation += 1
        val gen = generation
        items = emptyList()
        page = 0
        totalPages = 1
        failed = false
        loading = true
        loadingMore = false
        if (searching) delay(250)
        val first = withContext(Dispatchers.IO) { runCatching { fetch(1) }.getOrNull() }
        if (gen != generation) return@LaunchedEffect
        loading = false
        if (first == null) {
            failed = true
            return@LaunchedEffect
        }
        items = first.items
        page = first.page
        totalPages = first.totalPages
    }

    // Start on the first filter chip; the grid is deliberately not auto-focused so a late image
    // load can never steal focus while the user is choosing a filter.
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { chipReqs.getValue(FilterKind.GENRE).requestFocus() }
    }

    BackHandler {
        val kind = picker
        when {
            kind != null -> {
                picker = null
                restoreChip(kind)
            }
            searchMode -> {
                searchMode = false
                scope.launch { delay(50); runCatching { searchBoxReq.requestFocus() } }
            }
            else -> onBack()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(BX.Bg)
                .padding(start = 32.dp, end = 32.dp, top = 20.dp)
        ) {
            // ---------- top bar ----------
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    DrawIcon(Ic.Back, 24.dp, BX.Ink)
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    text = typeLabelFor(type),
                    color = BX.Ink,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1
                )
                Spacer(Modifier.width(18.dp))
                TypeSwitcher(type) { picked ->
                    if (picked != type) {
                        type = picked
                        genre = null
                    }
                }
                Spacer(Modifier.width(18.dp))
                SearchBox(
                    query = query,
                    searching = searching,
                    searchMode = searchMode,
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (searching) Modifier
                            else Modifier.focusProperties { down = chipReqs.getValue(FilterKind.GENRE) }
                        )
                        .focusRequester(searchBoxReq),
                    onClick = {
                        searchMode = true
                        scope.launch { delay(60); runCatching { keyboardFirst.requestFocus() } }
                    }
                )
                if (query.isNotEmpty()) {
                    Spacer(Modifier.width(10.dp))
                    SimpleChip("Clear") {
                        query = ""
                        searchMode = false
                        scope.launch { delay(50); runCatching { searchBoxReq.requestFocus() } }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // ---------- filters ----------
            if (!searching) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FilterChip("Genre: ${genre?.name ?: "All"}", chipReqs.getValue(FilterKind.GENRE)) {
                        picker = FilterKind.GENRE
                    }
                    FilterChip("Year: ${decade?.label ?: "All"}", chipReqs.getValue(FilterKind.YEAR)) {
                        picker = FilterKind.YEAR
                    }
                    FilterChip("Rating: ${rating?.label ?: "Any"}", chipReqs.getValue(FilterKind.RATING)) {
                        picker = FilterKind.RATING
                    }
                    FilterChip("Country: ${country?.label ?: "All"}", chipReqs.getValue(FilterKind.COUNTRY)) {
                        picker = FilterKind.COUNTRY
                    }
                    FilterChip("Sort: ${sort.label}", chipReqs.getValue(FilterKind.SORT)) {
                        picker = FilterKind.SORT
                    }
                    FilterChip("Language: ${language?.label ?: "All"}", chipReqs.getValue(FilterKind.LANGUAGE)) {
                        picker = FilterKind.LANGUAGE
                    }
                }
                Spacer(Modifier.height(10.dp))
            } else {
                Text(
                    text = "Results for “$trimmed”",
                    color = BX.Ink2,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(8.dp))
            }

            // ---------- results ----------
            if (searchMode) {
                Row(Modifier.weight(1f)) {
                    Column(Modifier.width(470.dp)) {
                        TvKeyboard(
                            firstKey = keyboardFirst,
                            onKey = { query += it },
                            onDel = { query = query.dropLast(1) },
                            onClear = { query = "" }
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = when {
                                !searching -> "Type at least 2 letters"
                                loading -> "Searching…"
                                else -> "${items.size} result(s)"
                            },
                            color = BX.Muted,
                            fontSize = 13.sp
                        )
                    }
                    Spacer(Modifier.width(18.dp))
                    ResultsGrid(
                        items = items,
                        loading = loading,
                        failed = failed,
                        loadingMore = loadingMore,
                        listKey = listKey,
                        firstCard = firstCard,
                        upTarget = null,
                        onOpen = onOpen,
                        onLoadMore = { loadMore() },
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                ResultsGrid(
                    items = items,
                    loading = loading,
                    failed = failed,
                    loadingMore = loadingMore,
                    listKey = listKey,
                    firstCard = firstCard,
                    upTarget = chipReqs.getValue(FilterKind.GENRE),
                    onOpen = onOpen,
                    onLoadMore = { loadMore() },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // ---------- filter picker ----------
        val kind = picker
        if (kind != null) {
            when (kind) {
                FilterKind.GENRE -> {
                    val labels = listOf("All genres") + genres.map { it.name }
                    FilterSheet(
                        title = kind.title,
                        options = labels,
                        selected = genre?.name ?: "All genres"
                    ) { i ->
                        genre = if (i == 0) null else genres[i - 1]
                        picker = null
                        restoreChip(kind)
                    }
                }
                FilterKind.YEAR -> {
                    val labels = listOf("All years") + DECADES.map { it.label }
                    FilterSheet(
                        title = kind.title,
                        options = labels,
                        selected = decade?.label ?: "All years"
                    ) { i ->
                        decade = if (i == 0) null else DECADES[i - 1]
                        picker = null
                        restoreChip(kind)
                    }
                }
                FilterKind.RATING -> {
                    val labels = listOf("Any rating") + RATINGS.map { it.label }
                    FilterSheet(
                        title = kind.title,
                        options = labels,
                        selected = rating?.label ?: "Any rating"
                    ) { i ->
                        rating = if (i == 0) null else RATINGS[i - 1]
                        picker = null
                        restoreChip(kind)
                    }
                }
                FilterKind.COUNTRY -> {
                    val labels = listOf("Any country") + COUNTRIES.map { it.label }
                    FilterSheet(
                        title = kind.title,
                        options = labels,
                        selected = country?.label ?: "Any country"
                    ) { i ->
                        country = if (i == 0) null else COUNTRIES[i - 1]
                        picker = null
                        restoreChip(kind)
                    }
                }
                FilterKind.SORT -> {
                    FilterSheet(
                        title = kind.title,
                        options = SORTS.map { it.label },
                        selected = sort.label
                    ) { i ->
                        sort = SORTS[i]
                        picker = null
                        restoreChip(kind)
                    }
                }
                FilterKind.LANGUAGE -> {
                    val labels = listOf("Any language") + LANGUAGES.map { it.label }
                    FilterSheet(
                        title = kind.title,
                        options = labels,
                        selected = language?.label ?: "Any language"
                    ) { i ->
                        language = if (i == 0) null else LANGUAGES[i - 1]
                        picker = null
                        restoreChip(kind)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------- pieces

@Composable
private fun TypeSwitcher(current: CatalogType, onPick: (CatalogType) -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        CatalogType.entries.forEach { option ->
            var focused by remember(option) { mutableStateOf(false) }
            Box(
                Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (option == current) BX.Ink else Color.Transparent)
                    .border(
                        width = if (focused) 2.dp else 0.dp,
                        color = if (focused) BX.Red else Color.Transparent,
                        shape = RoundedCornerShape(20.dp)
                    )
                    .onFocusChanged { focused = it.isFocused }
                    .clickable { onPick(option) }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    option.label,
                    color = if (option == current) BX.Black else BX.Ink2,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SearchBox(
    query: String,
    searching: Boolean,
    searchMode: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .height(50.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(BX.Panel)
            .border(if (focused) 2.dp else 0.dp, BX.Ink, RoundedCornerShape(8.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DrawIcon(Ic.Search, 20.dp, if (focused) BX.Ink else BX.Muted)
        Spacer(Modifier.width(10.dp))
        Text(
            text = when {
                query.isNotEmpty() -> query
                searchMode -> "Type a title…"
                else -> "Search the catalogue…"
            },
            color = if (query.isEmpty()) BX.Muted else BX.Ink,
            fontSize = 17.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FilterChip(label: String, requester: FocusRequester, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .height(44.dp)
            .focusRequester(requester)
            .clip(RoundedCornerShape(22.dp))
            .background(if (focused) BX.Ink else BX.PanelHi)
            .border(2.dp, if (focused) BX.Red else Color.Transparent, RoundedCornerShape(22.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (focused) BX.Black else BX.Ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun SimpleChip(label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (focused) BX.Ink else BX.PanelHi)
            .border(2.dp, if (focused) BX.Red else Color.Transparent, RoundedCornerShape(22.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (focused) BX.Black else BX.Ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ResultsGrid(
    items: List<Title>,
    loading: Boolean,
    failed: Boolean,
    loadingMore: Boolean,
    listKey: String,
    firstCard: FocusRequester,
    upTarget: FocusRequester?,
    onOpen: (Title) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier
) {
    val state = rememberLazyGridState()
    LaunchedEffect(listKey) { runCatching { state.scrollToItem(0) } }

    // Column count, derived from the laid-out first row. Only the grid's first row gets an explicit
    // UP target so navigation to the filter chips is deterministic.
    val columns by remember {
        derivedStateOf {
            val info = state.layoutInfo.visibleItemsInfo
            val firstY = info.minOfOrNull { it.offset.y } ?: 0
            info.count { it.offset.y == firstY }.coerceAtLeast(1)
        }
    }

    LazyVerticalGrid(
        state = state,
        columns = GridCells.Adaptive(150.dp),
        modifier = modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 48.dp)
    ) {
        itemsIndexed(items, key = { _, t -> "${t.id}_${t.isTv}" }) { index, title ->
            if (index >= items.size - 8) {
                LaunchedEffect(index, items.size) { onLoadMore() }
            }
            var cardMod: Modifier = Modifier
            if (index == 0) cardMod = cardMod.focusRequester(firstCard)
            if (upTarget != null && index < columns) {
                cardMod = cardMod.focusProperties { up = upTarget }
            }
            CatalogCard(title = title, modifier = cardMod) { onOpen(title) }
        }
        if (loading && items.isEmpty()) {
            items(12) { SkeletonCard() }
        }
        if (!loading && items.isEmpty() && !failed) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "No titles match these filters.",
                    color = BX.Muted,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(top = 30.dp)
                )
            }
        }
        if (failed && items.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "Couldn't load the catalogue. Check the connection and try again.",
                    color = BX.Muted,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(top = 30.dp)
                )
            }
        }
        if (loadingMore) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "Loading more…",
                    color = BX.Muted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun CatalogCard(title: Title, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .border(
                    width = if (focused) 4.dp else 0.dp,
                    color = if (focused) BX.Red else Color.Transparent,
                    shape = RoundedCornerShape(9.dp)
                )
                .border(
                    width = if (focused) 2.dp else 0.dp,
                    color = if (focused) BX.Ink else Color.Transparent,
                    shape = RoundedCornerShape(7.dp)
                )
                .clip(RoundedCornerShape(8.dp))
                .background(BX.Panel)
        ) {
            val art = TmdbApi.image(title.posterPath ?: title.backdropPath, "w342")
            if (art != null) {
                AsyncImage(
                    model = art,
                    contentDescription = title.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                SkeletonBox(Modifier.fillMaxSize())
            }
        }
        Text(
            text = title.name,
            color = if (focused) BX.Ink else BX.Ink2,
            fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        val meta = listOfNotNull(
            title.year?.toString(),
            title.matchPercent?.let { "$it%" }
        ).joinToString(" · ")
        if (meta.isNotEmpty()) {
            Text(meta, color = BX.Muted, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun SkeletonCard() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(BX.Panel)
        ) {
            SkeletonBox(Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun FilterSheet(
    title: String,
    options: List<String>,
    selected: String,
    onPick: (Int) -> Unit
) {
    val first = remember { FocusRequester() }
    val selectedIndex = remember(options, selected) {
        options.indexOf(selected).let { if (it >= 0) it else 0 }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        delay(40)
        runCatching { listState.scrollToItem(selectedIndex) }
        delay(120)
        repeat(8) {
            if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(100)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.58f)),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = true,
            enter = fadeIn(tween(130)) + scaleIn(initialScale = 0.97f, animationSpec = tween(150))
        ) {
            Column(
                Modifier
                    .width(560.dp)
                    .heightIn(max = 620.dp)
                    .shadow(28.dp, RoundedCornerShape(22.dp), clip = false)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF1E1E22), Color(0xFF0B0B0D))))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(22.dp))
                    .padding(vertical = 20.dp)
            ) {
                Row(
                    Modifier.padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.width(4.dp).height(24.dp).background(BX.Red, RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "FILTER",
                            color = BX.Red,
                            fontSize = 10.sp,
                            letterSpacing = 1.6.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(title, color = BX.Ink, fontSize = 22.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            "BACK CLOSES",
                            color = BX.Muted,
                            fontSize = 9.sp,
                            letterSpacing = 1.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .height(1.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .background(Color.White.copy(alpha = 0.07f))
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    state = listState,
                    modifier = Modifier.heightIn(max = 460.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    listItemsIndexed(options) { index, label ->
                        val isSelected = label == selected
                        var focused by remember(label) { mutableStateOf(isSelected) }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .then(if (index == selectedIndex) Modifier.focusRequester(first) else Modifier)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    when {
                                        focused -> BX.Ink
                                        isSelected -> Color.White.copy(alpha = 0.06f)
                                        else -> Color.Transparent
                                    }
                                )
                                .onFocusChanged { focused = it.isFocused }
                                .clickable { onPick(index) }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSelected) {
                                Box(
                                    Modifier
                                        .width(3.dp)
                                        .height(18.dp)
                                        .background(BX.Red, RoundedCornerShape(2.dp))
                                )
                                Spacer(Modifier.width(12.dp))
                            } else {
                                Spacer(Modifier.width(15.dp))
                            }
                            Text(
                                label,
                                color = if (focused) BX.Black else if (isSelected) BX.Ink else BX.Ink2,
                                fontSize = 16.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                            if (isSelected) {
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "✓",
                                    color = if (focused) BX.Black else BX.Red,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "D-pad to browse  ·  CENTER applies",
                    color = BX.Muted,
                    fontSize = 10.sp,
                    letterSpacing = 0.7.sp,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
        }
    }
}
