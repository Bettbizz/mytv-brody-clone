# Bizflix handover (2026-12-10 07:20 Nairobi)

Repo: Bettbizz/mytv-brody-clone, package app.bizflix.tv. Builds ONLY via GitHub Actions on push to master
(this sandbox cannot compile). CI publishes a debug APK release; the in-app UpdateChecker offers it.
Dead duplicate package app/bizzflix is unused (manifest only references app.bizflix.tv).

## Done and on master (built green, e49d3ff)
- Player rewritten (ui/player/PlayerActivity.kt): resolves on start, status screen, retry, overlay
  (red progress, +/-10s, next episode, audio and subtitles panel, quality panel).
- Home scrolling fix, launch splash, red "b" icon + TV banner, top bar (being replaced by sidebar).

## User feedback to address (07:15)
1. No search -> add SearchActivity (on-screen keyboard + TMDB searchMulti results grid).
2. More Info / clicking a title must open a DETAILS page first (not play). Netflix style.
3. Player status screen shows too much (source log). Simplify: logo, title, spinner, one line. Overlay: drop info text.
4. Replace top bar with Netflix LEFT SIDEBAR (search, home, series, movies, live, my list), functional sections.
5. Focused tile expands to landscape (backdrop) like Netflix hover. True trailer autoplay not done:
   needs a trailer source (TMDB gives YouTube keys only). Use Ken Burns zoom for now; ask user about YouTube WebView.
6. Billboard info Netflix style: match % green, year, HD chip, genres, FILM/SERIES label.

## State of branch bizflix-details (WIP, not built)
Done: TmdbApi (series/genre/similar lists forced mediaType, extra(), seasonEpisodes(), real genreNames and
matchPercent), Theme.kt icons Home/Series/Movies/Live, Models.kt Section enum + RowSpec.sections.
TODO: rewrite ui/browse/ImmersiveBrowse.kt (sidebar, section filter, tile expand, new billboard),
MainActivity (tag rows with sections, series rows, openDetails -> DetailsActivity, onSearch, markWatched),
new ui/details/DetailsActivity.kt, new ui/search/SearchActivity.kt, register both in AndroidManifest,
simplify PlayerActivity status screen. Then push to master, watch CI, fix errors.

## Known gaps
No signing key; build.gradle.kts needs local.properties (CI only); Continue Watching refresh needs restart;
some titles (e.g. Between 2 Families) found no stream: source issue, needs logcat via adb.
