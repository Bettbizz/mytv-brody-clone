# Bizflix handover (2026-12-10 08:45 Nairobi)

Repo: Bettbizz/mytv-brody-clone, branch `bizflix-details`, package `app.bizflix.tv`.
Builds ONLY via GitHub Actions on push to master; CI publishes `bizflix-debug.apk` (asset name `bizflix-debug.apk`, tag `vNN`) and the in-app UpdateChecker offers it.

Signing: CI now signs every build with the stable release keystore from repo secrets (`KEYSTORE_BASE64`, `KEYSTORE_ALIAS`, `KEYSTORE_STOREPASS`, `KEYSTORE_KEYPASS`).
Cert: `CN=Bizflix, O=Bizflix`. First release-signed build = v53 (installed on the TV).
Everything after v53 installs over the top; no uninstall needed.

## Install status (08:45)
- v58 (build #58, commit `f7ff86f`) pushed to master and CI-green.
- Installed on the TV (192.168.3.9:5555) via `adb install -r` from `https://github.com/Bettbizz/mytv-brody-clone/releases/download/v58/bizflix-debug.apk`.
- Confirmed `versionName=58, versionCode=58` on the device; app launched (`am start` → pid running).

Dead duplicate package `app/bizzflix` is unused (manifest only references `app.bizflix.tv`).

## User feedback (07:15) — all six now implemented on this branch

1. Search — `ui/search/SearchActivity.kt`: D-pad on-screen keyboard (A-Z, SPACE/DEL/CLEAR), live TMDB `searchMulti` results after 2+ letters, posters open the details page.
2. Details before play — `ui/details/DetailsActivity.kt`: backdrop, facts line, Play/Resume, My List toggle, season pills + episode rows (still + overview), "More Like This". Every tile click and every "More Info" now goes here, not straight to the player.
3. Player status — `PlayerActivity`: only the BIZFLIX wordmark, title, spinner and one status line. The per-source step log is gone. The overlay shows only the resolution, not the source name.
4. Left sidebar — `ui/browse/ImmersiveBrowse.kt`: icon rail (Search, Home, Series, Movies, Live TV, My List, Exit), selected item highlighted; rows carry `Section` tags so each switch filters the row set. Live TV parses only when its section is opened and keeps going if you leave.
5. Focused tile expands — poster tiles animate to a 16:9 backdrop card with a title strip on focus. Billboard backdrop has a slow Ken Burns zoom instead of a real trailer. Real trailers still need a YouTube WebView: TMDB only exposes YouTube keys.
6. Netflix info line — green match %, year, HD chip, genres, FILM/SERIES chip, on both the billboard and the details page.

Continue Watching now fills: `PlayerActivity` calls `Library.markWatched` when playback starts, and posters/backdrop/year/vote are passed through the intents so the saved entry has artwork.

## Data layer added earlier on this branch
`TmdbApi`: series/genre lists with forced mediaType, `similar()`, `extra()` (runtime, genres, seasons, tagline), `seasonEpisodes()`, real `genreNames` + `matchPercent`.
`Models.kt`: `Section`, `RowSpec.sections`, `Hero.year/genres`, `Actions.search`.
`Theme.kt`: Home / Series / Movies / Live icons.

## Known gaps
- No trailer autoplay (Ken Burns zoom only) — ask the user about a YouTube WebView.
- `matchPercent` = `vote_average * 10`, not Netflix's synthetic score; it can read low for mediocre titles.
- Some titles find no stream (e.g. "Between 2 Families"): source issue, needs logcat via adb.
- Local sandbox still cannot build with the repo wrapper (8.3 not cached); use the cached Gradle 8.5 + the JDK 17 under `%LOCALAPPDATA%\Temp\opencode\jdk17` if a local check is needed.

## NEXT ACTION
1. Implement the Netflix-style in-player season/episode selector in `PlayerActivity.kt`. (Completed)
2. Check integration of external sources (YouCine, Moviebox, etc.) and Live TV.
3. Commit, push master, and watch CI. (Completed — pushed `4471716`, CI green, release v58)
4. Install CI APK and refresh `HANDOVER.md`. (Completed — v58 installed on TV, app launched)