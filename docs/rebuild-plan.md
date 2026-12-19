# Bizflix rebuild — contract & plan (v1, 2026-12-19)

Goals: light TV app, no patch-on-patch, no root/adb/XML/accessibility scraping between
launcher and Bizflix, keep the launcher PiP mirror, keep package identity `app.bizflix.tv`.

## Contract v1

### Launcher → Bizflix (explicit intents)

Exported `app.bizflix.tv.ui.RouterActivity` (action `app.bizflix.tv.OPEN`, `contractVersion=1`):

| type | routes to | extras |
|---|---|---|
| `home` | MainActivity | — |
| `details` | DetailsActivity | `tmdbId`, `isSeries`, `title`, `year`, `poster`, `backdrop`, `overview` |
| `player` | PlayerActivity | all existing PlayerActivity extras + `positionMs` |
| `search` | SearchActivity | `query` (optional) |
| `catalog` | CatalogActivity | `tab` (`movies`/`series`/`kids`) |
| `sports` | SportsActivity | — |
| `live` | LiveChannelsActivity | `tab` (`247`/`live`), `folder` |
| `channels247` | Channels247Activity | `tab`, `folder` |
| `continue` | MainActivity continue row | — |
| `mylist` | MainActivity my-list row | — |
| `settings` | SettingsActivity | — |

`PlayerActivity` stays exported and accepts the same extras as today.

### Bizflix → launcher (PiP, unchanged)

- `app.bizflix.tv.PLAY_INFO` (explicit package `app.tvhome.launcher`) — every second while
  playing + on state change. Extras unchanged: `url`, `mime`, `ua`, `referer`, `origin`,
  `cookie`, `title`, `isLive`, `state`, `positionMs`, `durationMs`, `ts`.
- Keep `Channels247Activity` preview `PLAY_INFO`.

### Launcher → Bizflix (PiP, unchanged)

- `app.bizflix.tv.SET_POSITION` (`positionMs`) when leaving the PiP card back to Bizflix.
- `app.bizflix.tv.ENTER_PIP` is dead on the Vitron TV (no system PiP) — remove.

### Read-only library provider (Bizflix → launcher)

`content://app.bizflix.tv.library/<name>`, exported, read-only, allows
`callingPackage == app.tvhome.launcher`:

| name | JSON |
|---|---|
| `continue` | `[{id,isSeries,title,season,episode,positionMs,durationMs,poster,backdrop,ts}]` |
| `mylist` | `[{id,isSeries,title,poster,backdrop,ts}]` |
| `trending` | `[{id,isSeries,title,year,poster,backdrop}]` (cached) |
| `recent_channels` | `[{id,name,logo,group,tab,folder}]` |
| `favorite_channels` | same shape |

Replaces `su 0 cat bizflix_library.xml` and the `bf_progress` scan.

## Playback provider layer

```kotlin
data class ResolveRequest(val tmdbId: Int, val imdbId: String?, val isSeries: Boolean,
                          val season: Int, val episode: Int, val title: String, val year: Int)
data class StreamCandidate(val url: String, val mime: String, val headers: Map<String,String>,
                           val source: String, val quality: String, val isLive: Boolean,
                           val subtitles: List<Subtitle>, val audio: List<String>)
interface PlaybackProvider {
    val id: String
    val native: Boolean           // true = plain HTTP, false = hidden WebView sniff
    suspend fun resolve(req: ResolveRequest): List<StreamCandidate>
}
```

Order (stop at first verified candidate):

1. `VixSrcProvider` (native, wraps existing `VixSrcSource`, ~2.5 s, prefer English audio)
2. `VidLinkProvider` (native via `enc-dec.app`, optional hedge with VixSrc)
3. `CineSrcProvider` (embed; `/embed/movie/{id}`, `/embed/tv/{id}?season=&episode=`)
4. `VidFastProvider` (embed; `/movie/{id}/`, `/tv/{id}/{s}/{e}/`)
5. `VidUpProvider` (embed; `/movie/{id}`, `/tv/{id}/{s}/{e}`; 22 s timeout, 1 retry)
6. `VidRockProvider` (embed; `/movie/{id}`, `/tv/{id}/{s}/{e}`)

Dropped: VidCore (same upstream as VidFast/VidUp), Vidzee/Flicky (ad hijack), BingeAPI
(redirects to google.com), Videasy/VidKing (shut down), Hexa/Nexa/2Embed/VidSrc
(404/rate-limit/blank), MultiEmbed (captcha), Mapple (never ready), and all remaining
`SourceRegistry` entries.

Resolver rules: native timeout 8 s, embed timeout 20 s; cancel on Back; VOD cache 20 min;
live/EPG unchanged; consecutive failures demote a provider for 10 min (`source_health`).
WebView hardened: one instance, mutex, muted, popup blocked, navigation restricted to the
provider host, real Chrome UA (Cloudflare blocked the default headless UA in tests),
no JS bridge, destroyed on completion/timeout.

## Portability (must work on any Android TV, not just the Vitron)

- Standalone launch stays: `MAIN` / `LAUNCHER` + `LEANBACK_LAUNCHER` on `MainActivity`.
  Router, library provider and `PLAY_INFO` are optional; if the launcher is absent the
  broadcasts are simply dropped and system PiP handles Home on TVs that support it.
- No root, no `su`, no self-adb (`dadb`), no `/data/data` reads, no device-specific paths
  or Hisilicon-only APIs. Player recovery uses generic MediaCodec error handling.
- ABIs: ship `armeabi-v7a` + `arm64-v8a` (FFmpeg AAR contains both).
- Network: providers are public HTTPS; no dependency on the owner's LAN. Sports addon
  `http://192.168.3.13:7000` becomes a configurable URL (default kept) with a clear
  "addon unreachable" state instead of a crash/empty board.
- Live TV assets (M3U/EPG) are bundled in the APK; user playlist URL setting unchanged.
- UI uses dp/sp + leanback focus, works at 720p and 1080p on other TV densities.
- TMDB key is baked at build time (CI secret) so the same APK works on any TV.

## Rebuild order

- **P0** this doc.
- **P1** Bizflix: provider layer (additive, old code untouched) + compile. — done
- **P2** Bizflix: `RouterActivity` + `LibraryProvider` (additive). — done
- **P3** Launcher: `BizflixContent` -> contract intents + provider queries; delete `su 0`
  and XML reads from the Bizflix path; PiP untouched. - done (compiles, local TV smoke test)
- **P4** Launcher: delete scraping (`AppCatalog`, `Tapper`, `MovieBoxApi`,
  `MovieBoxHistory`, `BrodyContent`, `ChannelsActivity`, `LiveScores`, `Pins`,
  `Reminders`), strip node-tree scanning from `InputSwitchService`; keep the minimal
  accessibility service for Home/overlays; keep `StreamRelay` + PiP card. - done
- **P5** Launcher: Orbit-only (owner confirmed: drop Aurora and Classic). - done
  (5 dial items + Trending strip / Launcher updates / More rows; verified on TV)
- **P6** Bizflix: provider layer (VixSrc + VidLink native; CineSrc, VidFast, VidUp,
  VidRock embed) wired into `PlayerActivity`; `SourceRegistry`/Movix/Vidly removed;
  health demotion after 2 consecutive failures (10 min). Light home/detail/search UI
  pass still incremental. - provider + player done
- **P7** Bizflix: Live TV/Sports cleanup: configurable sports addon URL in Settings
  (`nuvio_sports_url`, default kept) with explicit "addon unreachable" / "not set"
  states in the Sports board and play notices; dead sources/glue removed; keep all M3U
  assets, folders, favourites, EPG, Nuvio sports probing. - done
- **P8** TV verification (Vitron + second TV) + releases. - launcher smoke-tested on
  Vitron; full Bizflix/PiP integration needs the CI-signed Bizflix build (`KEYSTORE_BASE64`
  secret, local debug cert differs); second TV not tested yet.