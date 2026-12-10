# Source Wiring — Deep Analysis (Brody's TV + other apps)

Status: Brody section complete from decompiled sources/config; APK comparison sections filled as analyses finish.

Legacy note: this file is a working document. The final recommendation is at the end.

---

## 1. Brody's TV — the actual configuration

Brody's app is config-driven. The remote config (`worker-config.json` found in the decompiled
tree) is the single source of truth for every backend:

| Key | Value |
|---|---|
| vidy | api `https://api.wecollege.net`, default provider `miami`, providers `boise,atlanta,phoenix`, origin `https://www.vidy.st` |
| server1 | site `https://ridomovie.to`, embedReferer `https://ridomovies.su/`, playReferer `https://closeload.top/` |
| moviebox | api `https://h5-api.aoneroom.com/wefeed-h5api-bff`, site `https://movieboxhd.net`, tv `https://tv.aoneroom.com` |
| pressplay | api `https://cdn.vidspark.to/api/vidora/v1`, referer `https://cdn.vidspark.to/`, watch `https://pressplayx.to`, embedded key `f3b7...b5a` |
| cinejoy | api `https://api.wing.st`, enc `https://enc-dec.app/api`, site `https://cinejoy.pk` |
| extras | dexter `dexter.pw`, mapple `mapple.fun`, vidrock `vidrock.net` (+key), nxsha `nxsha.space` (+key), vidout `api.eclq-404.workers.dev`, filmu `embed.filmu.in`, frembed `frembed.uno`, moviesdrive `new4.moviesdrive.beer`, vidly `vidly.pro`, watched `watched.cx` |
| fourk | site `https://4khdhub.one`, player `hbplay.pages.dev` |
| sports | site `https://livelive24.com`, hora `https://matchora.to`, embedApi `https://api.embdlol.st`, embedSite `https://realembeds.xyz` |

The worker itself is `https://brodys-tv-free.trixsfwjn.workers.dev` and exposes `/v1/config`,
`/v1/login`, `/v1/signup`, `/v1/pair/*`, `/v1/ratings`, `/v1/salt`, `/v1/sync`, `/v1/requests`,
`/v1/health`. It is not just config: it also **signs** requests for several backends.

Feature flags (`hx1`): the config carries `flags` (on/off per feature), `home` layout, `off`
(disabled source names), notices and maintenance. `hx1.c(name, default)` is used everywhere, so
Brody can remotely disable a dead source without an app update.

---

## 2. Brody's source lineup (exact order)

From `tr2.java`, the per-title source list is built in this order:

1. **Vidy**
2. **4KHDHub**
3. **Server 1** (ridomovie)
4. **Cinejoy**
5. **Extras** (dynamic list from `ow0.a()`: dexter, mapple, vidrock, nxsha, vidout, filmu,
   frembed, moviesdrive, vidly, watched)
6. **StreamingUnity**
7. **MovieBox**
8. **PressPlayX**
9. **Streamex**
10. **Movix**

There is also a static priority set `{"Vidy","4KHDHub","StreamingUnity","Server 1","MovieBox",
"PressPlayX","Streamex","Movix","Embeds","Cinejoy"}` used to append any missing source at the end.
Sources listed in the remote `off` array are removed (`hx1.e`).

Resolution classes (from `sr2`/`rr2`):
- Vidy → `w74`
- 4KHDHub → `b31`
- Server 1 → `pc3`
- StreamingUnity → `xm3`
- MovieBox → `m62`
- PressPlayX → `sr2` case 5
- Streamex → `sr2` case 6
- Extras → `hw0` subclasses (`n62`/`ky` MoviesDrive, `l31` Frembed, `od2` Nxsha, …)
- Movix → `q62`/`iy`
- Cinejoy → `ly`

---

## 3. Per-source mechanism

### Vidy (`w74`)
- API base from config (`api.wecollege.net`).
- Endpoints: `/sources?` and `/seed?mediaId=`; provider `miami` plus `boise/atlanta/phoenix`.
- Uses the worker (`n5.f`, `n5.w`) for a signed token/salt, then requests sources and decrypts
  the payload. Direct HLS.
- **Portability: low** — depends on Brody's worker for signing.

### 4KHDHub (`b31`)
- Search page `/?s=<title>`; parses result links.
- Follows hubcloud-style pages and extracts an R2/Cloudflare Storage `.m3u8`.
- No worker, no auth.
- **Portability: high**, but mostly Hindi/English movie releases.

### Server 1 / ridomovie (`pc3`)
- `/api/search?q=`, `/season-`, `/episode-` paths.
- Builds the embed `ridomovies.su` link with play referer `closeload.top`.
- Uses the worker (`n5.w`) for a token.
- **Portability: medium** (worker dependency).

### Cinejoy (`ly`)
- API `api.wing.st`, encryption helper `enc-dec.app/api`.
- `/?title=movie&type=&year=&imdb=&tmdb=`, then `/enc-cinejoy?url=`.
- AES/GCM/NoPadding response decryption; reads `playlist`, `qualities`, `RESOLUTION=`.
- No worker.
- **Portability: high** (public encryption helper), but response keys must be derived per request.

### StreamingUnity (`xm3`)
- `https://streamingunity.fun/it/search?q=`, `/it/titles/...`, `/it/iframe/...`.
- Extracts a `vixcloud.*/embed/...` link and resolves it (same family as VixSrc).
- No worker.
- **Portability: high** (plain HTML).

### MovieBox (`m62`)
- Full app API: `h5-api.aoneroom.com/wefeed-h5api-bff`.
- `/subject/search`, `/detail?subjectId=`, `/subject/trending`,
  `/wefeed-tv-bff/subject/play-info/v2`, `/wefeed-tv-bff/user/visitor-login`.
- Signed with `x-tr-signature` (`HmacMD5`) over a canonical `{method,target,hasBody,bodyLength,bodyMd5}`,
  plus `X-Client-Info/Status/Build/Token`, `Authorization: Bearer`, device id, locale, package
  `com.moviebox.tv`, version `1.1.9`.
- The **signature is generated by Brody's worker** (`n5.w.I("moviebox", payload)`), so the secret
  is not in the APK.
- **Portability: low without a signing service.**

### PressPlayX (`sr2` case 5)
- `cdn.vidspark.to/api/vidora/v1`, watch site `pressplayx.to`.
- The config ships a signing key (`pressplay.key`), so this is implementable client-side.
- **Portability: high** (key is in config).

### Streamex (`sr2` case 6)
- Not fully mapped yet; same family as the embed hosts (sniffed).

### Movix (`q62`/`iy`)
- Our `MovixSource` already mirrors this: `api.movix.dog` FStream + link pages.
- Recursively extracts video hosts from JSON (`voe`, `dood`, `mixdrop`, `streamtape`, `filemoon`,
  `streamwish`, `vidhide`, `vidmoly`, `upstream`, `lulustream`, `vsembed`, `vidara`, `vidzy`, …).
- **Portability: high** (already implemented).

### Extras
- **MoviesDrive** (`n62`/`ky`): search `/search.html?q=` / `/search.php?q=`, hubcloud extraction.
- **Frembed** (`l31`): `/api/films?id=` / `/api/series?id=`; French dubs.
- **Nxsha** (`od2`): config extra + `nxshaKey`; signed host set `nitro/streamflix/watchout/mhbox`.
- **VidRock**: config extra + `vidrockKey`.
- **VidOut**: `api.eclq-404.workers.dev`.
- **Filmu**: `embed.filmu.in`.
- **Watched**: `watched.cx`.
- **Dexter**: `dexter.pw`.
- **Mapple**: `mapple.fun`.
- **Vidly**: `vidly.pro` (we already have a port).

---

## 4. Brody's orchestration

- Every network source is asked **at the same time**.
- Embed pages are loaded one at a time in a **hidden WebView sniffer** while the network requests
  run; three detection layers:
  1. `shouldInterceptRequest` (network),
  2. injected JS hooks (`Hls.js`, `jwplayer`, `fetch`/XHR, `<video>`),
  3. auto-click of play buttons + synthetic touch at the largest video surface.
- Direct links are **probed** before playback (HTTP Range; accepts `#EXTM3U` or `<MPD`), so dead
  links fail in ~1s instead of an ExoPlayer timeout.
- First playable wins; the rest are cancelled.
- Timeouts in our port: resolve 12s, sniff 12s, sniff budget 20s, probe budget 5s, attempt 10s.
- Source preference: remembered per title, then session source, then Movix, then the rest.
- Series is keyed by series id so the winning source is reused for every episode.
- Worker also supplies **ratings** (`/v1/ratings?imdb=`) used for the Match % (we replaced this
  with a local personalised score).

---

## 5. What Bizflix has today vs Brody

Bizflix currently has:
- Direct: Vidly, VixSrc, Movix, LiveTV.
- Embeds: VidFast, Mapple, VidNest, VsEmbed, VidUp, Watched, Dexter (generic templates).
- Orchestration: concurrent resolve + hidden-WebView sniffing + probe + first-playable, which is
  already close to Brody's model.

Missing (relative to Brody):
- 4KHDHub, StreamingUnity, Cinejoy, Frembed, MoviesDrive, PressPlayX, Nxsha, VidRock, VidOut,
  Filmu, Streamex, Server 1, Vidy, MovieBox.

The big reliability gap is that the current set is dominated by hosts that need the slow WebView
sniffer. Brody's fastest wins come from **direct API resolvers** (Vidy, MovieBox, PressPlayX,
4KHDHub), which return HLS in one or two HTTP calls.

---

## 6. Recommended wiring (best first)

### Phase 1 — high-portability direct sources (no hidden secrets)
1. **StreamingUnity** — plain HTML → vixcloud embed → HLS.
2. **Cinejoy** — API + `enc-dec` AES-GCM.
3. **4KHDHub** — search + hubcloud/R2 extractor.
4. **MoviesDrive** — search + hubcloud extractor.
5. **Frembed** — JSON API (French content).
6. Keep **Movix** first for movies (fast direct Vidzy), then these.

### Phase 2 — keyed but self-contained
7. **PressPlayX** — key is in the config.
8. **VidRock**, **Nxsha** — keys are in the config.

### Phase 3 — worker-dependent (decide deliberately)
9. **Vidy**, **Server 1**, **MovieBox** require Brody's worker signature. Options:
   - Skip them (simplest, keeps us independent).
   - Stand up our own tiny signer if the HMAC secret can be obtained (not in the APK).
   - Try MovieBox's H5 endpoints unsigned (experimental; likely rejected).

### Orchestration upgrades
- **Health-based ranking**: persist per-source success rate + median latency; sort by health.
  Static order is why a dead source can still delay a session.
- **Parallel probing of every candidate** (already done) with a 3s cap; accept only real video.
- **Cache the winning source + resolved URL** per episode for a short TTL (we cache the source
  name; add the URL too).
- **Pre-resolve next episode** (already done) and pre-open the next HLS master.
- **Global budget**: show the first playable within ~8s; keep slower embeds as fallback.
- **Remote kill-switch**: an `off` list in our own config so a dead source can be disabled
  without a release.
- **Direct-first**: never start the WebView sniffer while a direct source is still resolving;
  give direct sources a ~4s head start.

---

## 7. Buffer / 24-7 notes

- 24/7 channels can be built with Brody's `ClockScheduler` epoch math (decompiled, now in our
  tree): nominal runtimes + `nowIndex = elapsed % totalRuntime`. Everyone lands at the same point
  without a server.
- Playback buffer: 5-minute read-ahead, capped at **96 MB RAM** (hard cap, time-priority off),
  plus a persistent 2 GB disk cache (implemented). The cap is the guard against a 1080p stream
  exhausting the TV; 180 MB caused GC thrash on the 1 GB box.

---

## 8. APK verification and wiring status (2026-12-11)

### MovieBox — verified against the live API

- Gateway `https://tv.aoneroom.com`; working routes: `tab/list`, `home/operating`,
  `subject/play-info/v2`, `user/visitor-login` (POST `{}`). `subject/search`, `search/result`,
  `search/suggest` all return 200 with **empty items**.
- Signature confirmed: HMAC-**MD5** over
  `METHOD\nAccept\nContent-Type\nContent-Length\nts\nmd5(body)\npath?sorted-query`,
  key = Base64-decode(`gateway_secret_online`), header `<ts>|2|<Base64(mac)>`.
  For GET, Accept is `application/json` and Content-Type / Content-Length / body-MD5 are empty.
- `X-Client-Info` **must** include `country_iso_code`; without it catalog routes return empty.
  Adding it made `home/operating` return real subjects.
- Search was tested with visitor and anonymous tokens, `Authorization`, `X-User-Id`, `host`,
  every `subjectType`, and regions US/NG/KE/PH/IN/GB/ZA: always empty. Public title search is
  effectively closed, so no MovieBox resolver was shipped (subject IDs would have to come from
  catalog pages, which is not a reliable title lookup).
- Brody's worker `/v1/requests` needs a logged-in Brody account (`401 Signed out`); device
  registration alone is insufficient. Not a viable signing proxy for us.

### Implemented in Bizflix

- **Health-based ordering** (`SourceHealth` + `SourceRegistry.ordered`): persisted success,
  failure and EWMA latency per source; order is remembered-title source → session source →
  Movix → healthy direct resolvers → embeds → sources in failure cool-down.
- **Sporty-style recovery**: when a live or replay stream errors, the current URL is re-resolved
  (up to twice) and playback continues; replays seek back to the saved position.

### Still open

- Title→subject mapping for MovieBox (needs an ungated search or account).
- Playfy-style multi-link chooser when a title resolves to more than one source.

