# BizFlix - Queue Handover (2026-12-15)

Self-contained handover for whoever picks this up next (human or agent). No prior chat needed.

> **Read section 2 first.** It reflects the code actually on `master` today, including work that
> landed while this session was paused (PiP, ticker, resume position, a scroll change that
> regressed). Some earlier queue items are already done - do not redo them.

---

## 1. Snapshot

| Item | Value |
|---|---|
| Repo | `Bettbizz/mytv-brody-clone`, branch `master` |
| Package / label | `app.bizflix.tv` / "Bizflix" |
| Stack | Android TV, Jetpack Compose, Media3 ExoPlayer **1.3.1**, OkHttp, Gson, Compose BOM **2024.02.01**, Kotlin 1.9.22 |
| Build | **GitHub Actions only**, on push to `master` (`.github/workflows/build.yml`). Produces `bizflix-debug.apk`. |
| Remote head | `dd08b86` (v216 backdrop race fix + ARMv7 APK slimming), with newer local unpushed fixes for frozen billboard state and D-pad gating. |
| Installed on TV | **v216** (`dd08b86`, installed and verified). v216 starts normally and the ARMv7-only APK runs on the target TV. v215 carried the Dossier; v216 includes it. |
| TV | `adb -s 192.168.3.9:5555`, 1920x1080, **1 GB RAM**, armv7, Android 11 |
| PC ffmpeg | `D:\Users\Administrator\AppData\Local\Microsoft\WinGet\Packages\Gyan.FFmpeg_...\ffmpeg-9.1-full_build\bin` (needs `-extension_picky 0` for extensionless segments) |

**House rules**
- Never edit `app/bizzflix/**` (double-z legacy package). Only `app/bizflix/**`.
- New UI only; do not rewrite resolvers. Orchestration inside `PlayerActivity` is allowed.
- Live TV: no Indian / South-Asian / South-East-Asian channels.
- **After every channel test, force-stop the app** - the owner is often out of the house:
  `adb -s 192.168.3.9:5555 shell "am force-stop app.bizflix.tv"`

---

## 2. Open right now (owner report, 2026-12-15)

### 2.1 Scroll smoothness regressed - FIXED in `025253d`
`TvActivity.dispatchKeyEvent` now throttles auto-repeat at 110 ms instead of dropping it, so hold still
glides and one tap is still one step. **Verify on TV: hold DOWN on Home and in the Apps grid.**

The owner's original report for the record: "the issue we had with scrolling is back" - caused by
`12165ce` dropping every repeat (`if (event.repeatCount > 0) return true`).

### 2.2 Sources buffering
Owner: "my sources are buffering at all." Structural cause: cdnlivetv playlists are
**single-rendition ~9.7 Mbps** media playlists (no `#EXT-X-STREAM-INF`), and the TV Wi-Fi
sustains ~10 Mbps. Already shipped mitigations:
- 96 MB buffer, 30 s startup timeout, 6 s live offset,
- `ERROR_CODE_BEHIND_LIVE_WINDOW` auto-recovery to live edge,
- disk cache disabled for live (`PlaylistStuckException` fix),
- **stall recovery** added in `bcf5b89`,
- 4 h minted tokens (in-app, `CdnLiveTv.kt`).

If it buffers *completely* (not just occasionally), capture logcat first - it may be a
resolver/token failure or decode issue, not bandwidth. Tied to queue item **#8**.

**#8 follow-up (this session):** the live offset is now 12 s behind the edge (floor 6 s, ceiling
30 s) instead of a flat 6 s, and video adaptiveness is set explicitly on the track selector
(see 5.8). Multi-variant sources now exist on K24 / PPP TV / BTL TV; the cdnlivetv sports feeds are
still single-rendition ~9.7 Mbps, which is the remaining structural cause on this Wi-Fi.

### 2.2b Sky Sports Premier League *freezes* (owner report, 2026-12-16) - FIXED in `48fb8ee`
Owner: "sky sports premier league has frozen. This is the problem we are trying to solve."

**Diagnosed, not guessed.** The freeze is upstream, not our network or resolver. Re-created the
app's own resolve path for `cdnlv://Sky Sports Premier League FHD UK` on the PC
(`E:\tvhome-build\probe-cdnlv.ps1`) and hammered the segments:

- playlist: **200**, sliding normally (`#EXT-X-MEDIA-SEQUENCE` 2657 -> 2685 -> 2702),
- segments: **6 ok / 6 fail over 12 samples** - intermittent **HTTP 503**.
- same test, Main Event: 200 `video/mp2t` 11 MB. Sky Sports F1: 503 throughout.

So cdnlivetv keeps the playlist moving while refusing about half the media. Addon log agrees:
`[Filter] Dropped dead stream (503): https://cdnlivetv.tv/secure/api/v1/...` and the source stopped
on *both* the pasted-m3u path **and** the addon's cdnlivetv provider - it is the CDN, not our code.

**Why it froze instead of stuttering** (that part was ours):
- media3 stock policy retries **3x**: at p(fail)=0.5, ~12.5% of segments hard-fail -> constant
  `onPlayerError` / rebuffer.
- `stallRecoveries` was only reset in `start()`, so **2 recoveries for the whole session**; after
  that the player sat in `STATE_BUFFERING` forever with no spinner and no error.
- each recovery did `stop()/prepare()` on the **same signed URL**, useless once the token is stale.

**Fix (`48fb8ee`, CI v212):**
- `ui/player/TolerantLoadErrorPolicy.kt` - 6 retries, backoff 1.2 / 2.4 / 3.6 s capped; retries
  408/425/429/500/502/503/504, fails at once on 401/403/404/410/451 so an expired link fails over
  fast. Hard-failure probability 12.5% -> **0.2%**.
- `PlaybackTuning.mediaSourceFactory(...)` - single place all players build their media source
  through (main + prefetch + preflight + `MarathonActivity`), so the policy cannot be half-applied.
- Watchdog **escalates and refills**: 2x in place -> fresh resolve (new cdnlv token) -> honest
  retryable error; the budget refills once the picture moves again.

This makes the freeze survivable; it does **not** remove the dead source. For that the channel needs
a second source to fail over to (see #10 - the addon has 5 entries for Sky Sports Premier League,
3 probed good: 1080p DE, 720p DE, 720p RAW). Also note: **no 144p/240p tier exists anywhere** in
the aggregated sources; the best floor is Ak47live's true ABR ladder starting at 360p. Everything
else is a single fixed rendition, so "drop quality" means "pick a different source entry".

### 2.3 Home rows: Trending first, Continue Watching second - FIXED in `025253d`
`MainActivity` now assembles **Trending -> Continue Watching -> rest of remote -> live -> My List**
and initial focus lands on the first tile of the first row. **Verify on TV: Home opens on Trending,
Continue is the second row.**

### 2.7 The launcher's PiP card never appeared (PLAY_INFO heartbeat died) - FIXED (owner report, 2026-12-15)
Owner had asked that the clock screensaver never cover the Orbit PiP card. While verifying that
guard, the launcher log showed **zero** `app.bizflix.tv.PLAY_INFO` broadcasts even with live video
running full screen (TNT Sports), so the card had nothing to mirror and the guard could never fire.

Root cause in both players: the heartbeat runnable re-posted itself *from inside* the
`isPlaying` branch. `onIsPlayingChanged(true)` posts the first tick immediately, and that tick can
land while the player is still buffering, a moment before `phase` reaches PLAYING - the branch is
false, no `postDelayed`, and the heartbeat is dead for the rest of the session. Only the
`sendPlayInfo("paused")` on pause, or the single send in `Channels247Activity.onStop`, ever fired.
- `PlayerActivity.playInfoTick`: re-post moved out of the branch and gated on
  `phase == PLAYING || playbackState == STATE_BUFFERING`.
- `Channels247Activity.previewInfoTick`: same shape (`isPlaying || STATE_BUFFERING`), so the
  24/7 preview keeps reporting while the channel is still spinning up.
**Verify on TV: play any title (or tune a 24/7 channel), press Home - the Orbit card shows the
same stream, and the screensaver never covers it.**

### 2.5 Continue Watching dropped a title opened from the launcher - FIXED in `5f85195`
Khumba was saved but had no artwork, and the Continue row filtered art-less entries out, so it
vanished. The filter is gone (a plain tile is drawn instead) and `markWatched` now keeps the
existing poster/backdrop/overview/year/vote when an opener passes only `tmdb_id` + `name`
(the launcher does exactly that). **Verify on TV: open a title from the launcher, Back to Home -
it is first in Continue Watching with its artwork.**

### 2.6 Backdrop re-loaded while scrolling - FIXED (owner report, 2026-12-15)
Owner: "whenever I scroll everywhere ... the backdrop changes with the scrolling, which makes it
heavy. The backdrop should only be for Trending and Continue Watching, and should only change if
the cursor stops on a movie, not as soon as it touches it."

`ImmersiveBrowse.kt` now keeps two pieces of state:
- `focusedHero` - the billboard (match line, title logo, overview, buttons). Still follows every
  row, swapped only after `FOCUS_SETTLE_MS` (700 ms) of rest.
- `backdropUrl` - the full-screen `Crossfade` bitmap. Only re-pointed when the settled hero is one
  of `BACKDROP_ROWS = setOf("trending", "continue")`. Every other row leaves the picture alone,
  so scrolling Top Rated / Popular / Live rows no longer fetches a w1280 image per tile.

The 700 ms settle already existed; the win is that the bitmap now only ever moves on those two
rows. **Verify on TV: scroll Popular Movies - the billboard text changes, the picture does not;
scroll Trending - the picture follows once you stop.** Open question for the owner: on the
Movies / Series tabs (no Trending, no Continue row) the backdrop now stays on the landing row's
title - extend `BACKDROP_ROWS` per section if that reads as frozen.

### 2.4 Continue Watching resumes at the exact minute - ALREADY IMPLEMENTED
Landed in `9f1a728` + `bcf5b89`. Do **not** rebuild it. What exists:
- `Library.positionKey(tmdbId, isSeries, season, episode)`, `savedPosition`, `savePosition`,
  `clearPosition` (`data/Library.kt` ~line 55). One position per movie, one per episode.
- `PlayerActivity.resumeTarget()` reads `Library.savedPosition(resumeKey)`.
- On `STATE_READY`, once per session, it seeks: `if (saved > 5_000L) player?.seekTo(saved)`.
- Progress is saved on the play tick and on pause (`savePosition` at ~lines 1650, 1731).
- Finished titles (>= duration - 20 s) are cleared, so they don't resume at the credits.

**Action:** verify on the TV. Play a movie to ~10 min, Back, re-open from Continue Watching -
it should jump to ~10 min. If not, check `resumeApplied` gating, the `> 5_000L` threshold, and
that the tile passes the same `season`/`episode` used when the position was saved.

---

### 2.8 Player: skip buttons + subtitles "Off" (owner report, 2026-12-16) - FIXED in code

Two separate player defects, both in `PlayerActivity.kt`.

**Skip Recap / Intro / Credits were never focused.** The buttons sit outside the animated
`Controls` overlay, so on arrival nothing held focus: the button was visible, but OK toggled
play/pause and opened the controls, and you had to D-pad onto it first.
- `SkipButton` now takes an `autoFocus` flag (on for Skip Recap, Skip Intro and Skip Credits),
  owns a `FocusRequester`, and claims focus when it appears - and again when the controls close,
  so backing out of the controls lands on the skip rather than on nothing.
- `skipAction` / `skipHasFocus` expose the live skip to `dispatchKeyEvent`: while the skip offer
  has focus and no overlay/panel is open, OK runs the skip instead of toggling playback.

**Subtitles would not stay off.** Three causes, confirmed from a live capture of the owner's own
session (`BizflixPlayer: subs: tracks=4 selected=true default=false` at 11:19:44, i.e. a subtitle
track was already selected before any app setting applied):
- Some sources ship their **own default text track** (seen on the vixsrc feed for "Stuart Fails to
  Save the Universe"). Every fresh player - retry, episode change, stall re-resolve - selects it
  again, whatever the app setting says. `readTracks` now re-applies an explicit Off
  (`subsUserChoice == false`) instead of trusting the stream.
- `chooseSubs(null)` set `setTrackTypeDisabled(TEXT, true)` but left the previously-set
  `TrackSelectionOverride` for the text type in place, so a chosen subtitle could keep rendering.
  It now calls `clearOverridesOfType(C.TRACK_TYPE_TEXT)` first (and on the way on, so the override
  cannot stack), and sets `subsOn` immediately for instant UI feedback.
- `start()` resets `subsDefaultApplied`, so after a retry, an episode change or a stall re-resolve
  the "subtitles on by default" setting was applied again and turned them back on. A new
  `subsUserChoice` (null = not chosen yet) now records the viewer's own decision and outranks the
  setting for the rest of the session; `readTracks` never re-enables after an explicit Off.

**Verify on the TV:** start a movie with subtitles, open Audio & Subtitles -> Off (subtitles must
vanish at once, the "Off" row must stay selected), then force a retry / switch episode and confirm
they stay off. `adb logcat -s BizflixPlayer | Select-String "subs:"` must print
`choice=false` after the Off press. For the skip buttons, at an intro the button must be highlighted
on arrival and a single OK must skip without opening the controls.

### 2.9 Remote-press trace (owner session, 2026-12-16 11:19:34-11:24:05) - CAPTURED

Captured live with `E:\tvhome-build\remote-capture.ps1` (`getevent -lt` on every input device plus a
server-side-filtered `logcat`). 27 key-downs over 271 s, **all on `event0 "Hi keyboard"`**; the
"Hi Keypad" device the remote is nominally bound to saw nothing.

| # | t (s) | gap | key |
|---|---|---|---|
| 1 | 0.00 | - | RIGHT |
| 2 | 2.29 | 2.29 | UP |
| 3 | 3.06 | 0.77 | UP |
| 4 | 5.62 | 2.56 | ENTER |
| 5 | 193.06 | **187.4 idle** | VOLUMEDOWN |
| 6 | 194.03 | 0.98 | VOLUMEDOWN |
| 7 | 197.63 | 3.60 | UP |
| 8 | 202.19 | 4.56 | DOWN |
| 9-15 | 203.75-206.58 | 1.56, 0.69, 0.26, 0.29, 0.27, 0.50, 0.83 | RIGHT x7 |
| 16 | 207.25 | 0.66 | LEFT |
| 17 | 207.77 | 0.52 | ENTER |
| 18-20 | 209.46-210.51 | 1.69, 0.29, 0.76 | DOWN x3 |
| 21 | 211.14 | 0.63 | UP |
| 22 | 212.20 | 1.06 | ENTER |
| 23 | 221.96 | 9.76 | VOLUMEUP |
| 24 | 226.38 | 4.42 | VOLUMEUP |
| 25 | 228.17 | 1.79 | VOLUMEDOWN |
| 26 | 266.76 | 38.60 | VOLUMEUP |
| 27 | 270.59 | 3.83 | VOLUMEUP |

**What was on screen:** Bizflix, not the launcher. `TvScreen: maybeSS` reported `top=app.bizflix.tv`
throughout, and `BizflixPlayer` shows the movie **"Stuart Fails to Save the Universe"** (tmdbId
287620) being resolved and starting to play at 11:19:42-11:19:48 (VidFast scanned, VixSrc tried,
Movix/LiveTV "no direct link"), then the `PLAY_INFO` heartbeat every second.

**Read of the session:** the owner spent roughly four and a half minutes in the player for one movie
and issued only 27 presses, with a 187 s gap in the middle (watching) and a 39 s gap before the end.
The bursts are the interesting part: presses 9-15 are **seven RIGHTs in 2.8 s** to move along a row,
and 18-22 is a DOWN x3 / UP / ENTER sequence to reach and open something - the "one press must equal
one step" complaint, restated as data.

**Firmware noise:** every volume press makes `ActivityManager` emit a 20-line
`Sending non-protected broadcast AdjustStreamVolume` / `com.android.server.audio.AudioService`
stack trace. Harmless, but it is what filled the capture - always exclude `ActivityManager` when
looking at this TV's log, alongside the `CompositionEngine` spam.

#### 2.9b Second capture, two minutes (2026-12-16 12:28:00-12:30:01)

Harness `E:\tvhome-build\remote-2min.ps1` (self-terminating, writes `keys2.log` / `tv2.log` so it
does not clobber the long-running trace). 95 presses, all on `/dev/input/event0`, over 113 s:

| key | count | | key | count |
|---|---|---|---|---|
| RIGHT | 29 | | BACK | 6 |
| LEFT | 23 | | ENTER | 4 |
| DOWN | 16 | | HOME | 1 |
| UP | 16 | | | |

**What happened, from `tv2.log`:** opened in Bizflix `PlayerActivity`, then **six BACKs in the first
seven seconds**, then UP x3 + ENTER at t=21 s which started `app.bizflix.tv/.ui.UpdateActivity`
(Bizflix's own updater) at 12:28:19. ENTER + RIGHT + ENTER at t=26-29 s opened
`SearchActivity` at 12:28:29. From 12:28:29 to 12:30:00 - **91 seconds and 80 presses of pure
LEFT/RIGHT/UP/DOWN inside the search screen with no ENTER and no letters**, i.e. moving through a grid
without ever landing. HOME at 12:30:00 returned to the launcher.

**Read:** the same pattern as 2.9 - high press count, low progress; the search screen is where it
shows worst. Worth watching the next time the owner hunts for a title.

### 2.10 Addon unblocked, and the Sky pack actually probed (2026-12-16, ~11:40)

**Why the addon's catalogs never answered.** Two causes, both real:
- A **second `node src/index.js`** (pid 17016, started 10:27) had died with
  `EADDRINUSE: address already in use 0.0.0.0:7000` but **did not exit** - it kept running its own
  3-minute prewarm cron, doubling upstream load and contending for RAM. Killed.
- `CronService.prewarmPopular()` fires every 3 minutes and walks up to 12 live matches
  **sequentially**, minting up to 3 upstream sources each, on a single-process box. One tick occupies
  the event loop for minutes, so every catalog request queued behind it and hit its own timeout.
  `runSync()` has **no overall timeout**, so a single hung provider leaves `syncing = true` forever
  (it was stuck from 10:49 local), but that is not what blocked reads - the prewarm tick was.

**Fix:** `prewarm off` in `.env` (`PREWARM_MAX_MATCHES=0`, the master switch read by both
`CronService.prewarmPopular` and `catalog.js`; plus `CATALOG_MEMO_PREWARM=false`), then a clean
restart. Measured:

| endpoint | before | after |
|---|---|---|
| `/status` | 37 s | **1 s** |
| `/catalog/tv/nuvio_sports_live/skip=0.json` | timeout at 180 s / 300 s | **instant, 85,546 B** |

`/catalog/tv/nuvio_sports_catalog/skip=0.json` returns the same body. Resolve-on-click (and the
client's own re-validation) still works; only background prewarming is off.

**The addon adds nothing to the Sky pack.** All 35 `sky` metas in the catalog are
`nuvio_sport_cdn_ch_xx_sky-sports-*` - i.e. the addon's **cdnlivetv** provider, the same feeds the app
already mints itself in `CdnLiveTv.kt`. There is no `vavoo_*` / `daddy_*` Sky entry to fail over to,
and the addon has **no Sky Sports News either**. Consume it for fixtures / 24-7 networks, not for Sky
alternates.

**Correction: the Sky pack is NOT mostly down.** The earlier "most cdnlivetv Sky/TNT/Eurosport names
probed are DOWN" conclusion was drawn from probing the **player page**, not the minted playlist. The
page hides the real URL in base64 fragments behind a rotating decoder name (see `CdnLiveTv.kt`); the
minted URL is live. Probed all 16 channels of `UK_SPORTS.m3u` (mint, then `ffprobe`, 20 s hard kill):

| # | channel | result |
|---|---|---|
| 0 | Sky Sports Main Event | h264 1920x1080 |
| 1 | Sky Sports Premier League | h264 1920x1080 |
| 2 | Sky Sports Football | **h264 1024x576** (real feed quality, not FHD) |
| 3 | Sky Sports Cricket | h264 1920x1080 |
| 4 | Sky Sports F1 | h264 1920x1080 |
| 5 | Sky Sports Golf | h264 1920x1080 |
| 6 | Sky Sports Arena | h264 1920x1080 (first pass 5XX, transient) |
| 7 | **Sky Sports News** | **does not exist in cdnlivetv's catalogue at all** - permanently dead |
| 8 | Sky Sports Mix | h264 1920x1080 |
| 9 | Sky Sports Racing | h264 1920x1080 |
| 10 | Sky Sports Tennis | h264 1920x1080 (first pass 5XX, transient) |
| 11-14 | TNT Sports 1-4 | h264 1920x1080 |
| 15 | TNT Sports 5 | **hevc 1920x1080** |

Two things to decide, not silently change (the playlist is index-addressed via
`queryOverride = "UK_SPORTS:<index>"`):
- **index 7 is a permanently dead feed.** cdnlivetv has no "Sky Sports News" (checked the full 405-name
  catalogue: only FOX News / ESPN News / Polsat News / Nova News). The only unused Sky UK name is
  **Sky Sports Action**, which is **HEVC** - so replacing News with Action trades a dead feed for one
  this TV may not decode. Deleting it shifts indexes 8-15 and would mis-point any stored recent/favourite.
  Owner's call.
- **HEVC:** TNT Sports 5 (and Sky Sports Action) are h265. The TV has no hardware HEVC decoder; the
  software FFmpeg decoder is in place but untested for 1080p h265 live. Needs a TV check.

**No failover map for the Sky pack is worth building.** Genuine alternates would have to be the same
channel on another provider; the bundled playlists carry Sky/TNT **only** as `cdnlv` (Eurosport is the
one with real cross-source variants: `SPORTS_WORLD.m3u` / `UK_TV.m3u` hold several direct
`r.eu.cdn-redge.media` URLs). For Sky, the effective failover is what `48fb8ee` already ships:
re-mint on expiry + tolerant retry + escalating stall watchdog.

### 2.11 The paused screen: the Dossier (2026-12-16, `c6d2445`)

The owner picked the **Dossier** from the design handover
(`tvhome` branch `design-handover`, `docs/designs/player-dossier.html`) and asked that the paused
player be a screen of its own rather than the usual controls bar. Built in `PlayerActivity.kt`.

**When it shows.** `PlayingLayer` already polls position/duration/playing/buffering every 400 ms.
The pause screen replaces `Controls` while `overlay && !playing && !buffering && !ended && position > 0`:
paused on a real frame, not at start-up, not on a rebuffer, not at the end card.

**Layout.** Left half is one idea: kicker (`PAUSED` / `LIVE · PAUSED`), the title, a facts line,
a two-to-three line synopsis, cast initials with the director, then a hairline progress line and the
time, over a horizontal scrim that fades out to the right. Right half is the paused frame itself,
framed with punched film edges and stamped with a diagonal `PAUSED` in the accent colour, with a
scene caption. Accent is amber `#FFB547` for film, red `#FF5C5C` for live, so the paused screen does
not read as Netflix red like the rest of the app.

**Live variant.** Same layout, red: the progress line becomes the behind-live window (head at the
live edge), the time line becomes `Behind live −mm:ss` from `player.currentLiveOffset`, and the first
action becomes **Back to live** (`seekToDefaultPosition()` + `play()`).

**Nothing was lost.** The action row at the bottom keeps every control that used to be reachable
while paused: `-10s/+10s`, next episode, episodes, recommended, channels, scores, audio & subtitles,
quality. `Resume` / `Back to live` is first and requests focus when the screen appears and again when
a side panel closes.

**Facts source.** One extra cached TMDB hop per title (`TmdbApi.extra` for runtime + genre) plus a new
`TmdbApi.credits` for the top three cast names and the director; a series with no credited director
falls back to `TmdbApi.creators` (`created_by`). All of it runs in `lifecycleScope` off the main
thread and is optional - the screen renders with whatever has arrived.

**Not verified yet.** Nothing has been seen on the TV. Worth checking: legibility of the stamp over a
bright frame, that the facts line doesn't overflow at TV width, focus landing on `Resume` every time,
and that pausing a live channel (media play/pause key) shows the live variant.

### 2.12 Backdrop and billboard focus contract (v216 verified; follow-up local fix)

The intended behavior is stricter than “freeze only the backdrop.” The billboard title, synopsis,
metadata, and backdrop are one frozen selection:

- While focus is in **Trending** or **Continue Watching**, the focused tile may replace all three.
- When focus moves to any other row, only the tile focus ring moves. The billboard selection and its
  backdrop do not change at all.
- OK on a non-eligible tile still opens that tile's details/player.
- Returning to Trending or Continue Watching resumes selection updates.

v216 was installed and tested on the TV. It confirmed the backdrop stayed frozen when focus moved
into `My List`, but the billboard still followed `Wildwood`; that was not the requested behavior.
The local follow-up changes separate `focusedHero` from row focus and only submit a new billboard
candidate for `trending` / `continue`. This follow-up is not yet pushed or installed.

### 2.13 D-pad overshoot / extra navigation steps (local follow-up, not shipped)

The owner reports that three fast steps can sometimes produce an extra step or more. The existing
110 ms throttle was still admitting roughly nine directional events per second, faster than this
1 GB TV can keep Compose focus and LazyRow layout in sync.

Local fix in `ui/common/TvActivity.kt`:

- first DOWN for a direction is admitted immediately as one step;
- duplicate DOWN repeats from the same held press are blocked for 360 ms;
- sustained hold repeats are admitted at most every 190 ms;
- matching UP clears that direction's press state.

The local source compiles successfully, but this has not yet been pushed, built as a release, or
tested on the TV. The next TV test must cover three quick RIGHT/DOWN presses and a one-second hold.

---

## 3. What landed while the session was paused (do not redo)

- **PiP on Home** (`ec5750f`..`a43e79c`): video keeps playing in a picture-in-picture window;
  `PlayerActivity` broadcasts play info (url/headers/title/position) and accepts `SET_POSITION`
  on return; late-starting streams and cdnlv/24-7 links are reported.
- **Continuous conveyor ticker with league badges** (`9f1a728`, `8996729`, `b0e45a4`):
  ESPN league logos, monogram fallback for leagues without a badge.
- **Livescore data fallbacks** (`8ce60c4`, `a6b02b2`, `9f00ed9`, `64d80ab`, `867aea6`):
  ESPN first, Livescore fallback, reader-endpoint fallback when the ISP drops the direct feeds,
  batched requests, blocked-feed memory, cache-busting.
- **Matchday fallback** (`f345a61`, `5848616`): when nothing is live, show finished matches and
  scheduled fixtures with kickoff time. (This was queue #3 - **done**, verify on TV.)
- **Resume positions** (`9f1a728`, `bcf5b89`) - see 2.4.
- **Subtitles** (`bcf5b89`): default applied once per playback; scores switch per session in all
  players; stall recovery; resume survives source switches.

---

## 4. Queue (ordered) - trimmed 2026-12-15

Done and removed from this list: audio/E-AC3 (v185), scroll regression (`025253d`), Home rows
Trending-first (`025253d`), resume-at-minute (`9f1a728` + `bcf5b89`), matchday fallback (`f345a61`,
`5848616`), subtitles-once + per-session scores switch + stall recovery (`bcf5b89`), Continue
Watching visibility/artwork (`5f85195`), PiP screensaver guard (launcher side, `InputSwitchService`),
PLAY_INFO heartbeat (`2553c7b`, v208), seamless 24/7 fullscreen + zap hint (`2553c7b`),
backdrop row gate (`67cc35b`), Recommended panel (`67cc35b`), channel groups + BeIN-first (#6),
Kenyan mainstreams (#7), adaptive quality items 1+3 (#8), live-sports retry + escalating stall
recovery (`48fb8ee`, see 2.2b).

| # | Item | Status |
|---|---|---|
| 2 | Seamless preview -> fullscreen (same player, animated expand, no pause) | **DONE in `Channels247Activity`** - verify on TV |
| 4 | "Switching to ..." feedback in the live player | **DONE** (LEFT/RIGHT zap in fullscreen) - verify |
| 5 | Movie player -> Recommended panel with match % | **DONE in `67cc35b`** - verify on TV |
| 6 | BeIN to top + Settings -> Channel groups personalisation | **DONE** - verify on TV |
| 7 | Kenyan mainstreams at top of Local Live | **DONE (partial)** - Citizen / Inooro / K24 / Kameme verified live and put on top; NTV, KTN News, KTN Home, TV47, KassTV have no direct HLS (see 5.7) |
| 8 | Adaptive quality (multi-variant sourcing, PC ladder fallback) | **DONE for items 1 + 3** - PC ladder (item 2) deliberately not built (see 5.8) |
| 9 | Channel hunt: Sky Sports Main Event, Sky Sports News, SuperSport ZA | **PARTIAL** - Main Event + Arena/Mix/Racing/Tennis/Premier 2 probed OK and in `UK_SPORTS.m3u`; News/Action down at probe time; SuperSport ZA not carried by cdnlivetv (see "### #9") |
| 10 | **Nuvio Live Sports addon** - self-host and consume (see "### #10") | **RUNNING and serving** - single instance on `192.168.3.13:7000`. Two bugs fixed: a **duplicate `node src/index.js`** died with `EADDRINUSE` but kept its own prewarm cron, and `PREWARM_MAX_MATCHES=0` now stops the 3-minute prewarm tick starving the event loop. `/status` 37 s -> **1 s**, catalog 300 s timeout -> **instant (85 KB)**. See 2.10 |
| 11 | Live-sports failover (dead/flaky source -> next source) | **NEXT** - retry+escalation shipped in `48fb8ee` (see 2.2b). Investigated: the **Sky pack has no cross-provider alternates** (see 2.10) - the real failover is re-mint + retry, which already ships |
| 12 | Player: Skip Recap / Intro / Credits should be highlighted when they appear | **DONE (code)** - the skip offer takes focus on arrival and OK runs it instead of opening the controls (see 2.8) |
| 13 | Subtitles: switching them off "still malfunctions" (owner report, 2026-12-16) | **FIXED (code)** - a stale text override was left behind and "on by default" re-applied it on every retry/re-resolve (see 2.8) |
| 14 | **Paused screen: the Dossier** (owner picked the design, 2026-12-16) | **DONE (code, `c6d2445`)** - pausing now swaps in a different screen: info on the left, the paused frame framed and stamped on the right; live gets the red behind-live window and "Back to live". See 2.11; TV visual verification still pending because the tested title did not resolve to a frame |
| 15 | **Backdrop + billboard freeze outside Trending/Continue** | **LOCAL FIX READY** - v216 proved backdrop-only freezing but billboard still changed on My List; local candidate gating now freezes both until focus returns to Trending/Continue. Not pushed/installed. See 2.12 |
| 16 | **D-pad extra-step / overshoot** | **LOCAL FIX READY** - replace 110 ms throttle with per-press gating and slower hold-repeat (360 ms initial delay, 190 ms interval). Compile passes; TV test pending. See 2.13 |
| T | **Remote-press trace** - owner asked to be reminded | **CAPTURED** - see 2.9; 27 presses in the player for one movie. Captures still live in case the owner wants another session |
| C | Buffering investigation (2.2) | open - capture logcat first |

---

## 5. Queue detail

### #2 Seamless preview -> fullscreen  (HIGH PRIORITY)
**Problem:** tapping Fullscreen starts `PlayerActivity`; even though it now pauses the preview
(`ebd2de0`), the pause + activity switch + surface creation is a visible hitch.

**Target:** the preview must never stop. Fullscreen should feel like the same video growing to
fill the screen - same ExoPlayer instance, same surface, no `prepare()`, no pause, no reload.

**Approach (single-screen):** in `ui/live/Channels247Activity.kt`
- add an `expanded` state; animate preview height 400 dp -> full screen (`animateDpAsState`,
  ~250 ms tween);
- fade out header/switcher/grid (don't remove abruptly);
- Fullscreen button becomes Back; hardware Back collapses;
- no second activity, no second player.
Then remove the pause/resume added in `ebd2de0` (no longer needed for this path).

**Done when:** tapping Fullscreen produces no black frame, no spinner, no audio gap; Back
returns to the grid with the same picture still playing.

### #4 "Switching to ..." feedback
When the user changes channel in the live player: show "Switching to X...", keep the old picture
until the new stream is ready, name failures ("X isn't playing - still on Y"), clear on success.
Lives in `PlayerActivity` (channel-switch folder / zap path).

### #5 Movie player -> Recommended panel with match % - DONE (`67cc35b`)
A movie session (`!isSeries && tmdbId > 0`) gets a **Recommended** panel where the Episodes panel
used to be: `Panel.RECOMMENDED`, `tmdbApi.similar(tmdbId, false)` into `recommended` /
`recommendedLoading`, poster + `Name - Year - NN% Match`. Picking one calls `playRecommended(t)`,
which swaps the media item on the **same** `ExoPlayer` (`resumeKey` had to go from `by lazy` to a
getter, otherwise the second title reused the first one's resume key). The panel button only shows
for non-series, non-replay sessions with a real `tmdbId`.

### #6 BeIN to top + Settings -> Channel groups personalisation - DONE
- Sports folders are ordered explicitly: **SKY SPORTS -> TNT SPORTS -> BEIN SPORTS -> rest**
  (`ChannelFilter.groupRank`, used by the `PlayerActivity` folder list and
  `LiveChannelsActivity.loadGrouped()`).
- Settings -> *Channel groups* lists **folders** first (one tick hides the whole folder) and then
  the channels that arrived without a `group-title`, with **All on / All off / Reset**.
- Storage is an **OFF set**, not an enabled set (`data/ChannelFilter.kt`): `channels_off_groups`
  and `channels_off_items` in the `tvhome`-style prefs. New groups and new channels therefore
  appear by default without anyone revisiting Settings. Keys: group = `provider|group`,
  channel = `provider|name`.
- `LiveTvRepository` keeps two caches: `allChannels()` (raw) and `getChannels()` (filtered), with
  `refreshFilter()` / `refreshRemote()`. `ChannelFilter.version` is a `LaunchedEffect` key on the
  LiveTV screen, so unticking a folder updates a screen that is already open.

### #7 Kenyan mainstreams at top of Local Live - DONE (partial)
`assets/livetv/KENYA.m3u` rebuilt, mainstreams first, every URL probed with ffprobe (browser UA)
before being kept:

| Channel | Result |
|---|---|
| **Citizen TV** (1080p, h264/aac) | added, `live-onesignal.royalmedia.co.ke` (needs a browser UA) |
| **Inooro TV** (1080p) | added (was already there, moved up, same host) |
| **K24** (576p/720p/1080p **multi-variant**) | added - switched to the Akamai master, so K24 now has real ABR |
| **Kameme TV** (720p) | added |
| Akili Kids (720p) / Morning Cloud (720p) / PPP TV (multi-variant) / BTL TV NL (multi-variant) | kept, all alive |

**Not added, with evidence:** NTV Kenya, KTN News, KTN Home, TV47 and Kass TV have **no direct
HLS** to point at.
- NTV: `nation.africa/kenya/tv/live` 403s from this ISP; NTV's own live simulcast is its YouTube
  channel. TV47 live is a YouTube embed (`youtube.com/embed/1Pqw_7uSIUs`). KTN News/Home are
  Dacast embeds whose playlist is assembled in JavaScript (no `m3u8` in the page or the iframe).
- iptv-org's `ke.m3u` carries none of these five either, for the same reason.
- Kass TV: its `goliveafrica.media:9998` id (in iptv-org) now 404s and the site's stream key is
  produced by its JS player, so there is nothing stable to paste in.
Adding a YouTube/HLS extractor for those is a separate project, not a playlist edit - say the word
before anyone builds one.

### #8 Adaptive quality - DONE for 1 + 3
1. **Multi-variant sourcing:** K24 now points at the Akamai master (576/720/1080), and PPP TV /
   BTL TV were already multi-variant. Provider playlists (`cdnlivetv`, most M3U lists) are
   single-rendition, which is a sourcing problem, not a code one.
2. **PC ladder: not built.** It needs ffmpeg re-encoding on the PC plus the app pointing at a
   LAN host, i.e. the TV stops being standalone for live. Report before building it.
3. **Track selection / live offset:** `PlayerActivity` now builds its selector with video
   adaptiveness explicitly on (`setAllowVideoMixedMimeTypeAdaptiveness`,
   `setAllowVideoNonSeamlessAdaptiveness`), and both the main player and the channel-switch
   preflight use one `liveConfig()`: **target 12 s** behind the edge, floor 6 s, ceiling 30 s
   (was a flat 6 s). A Wi-Fi dip is now absorbed instead of falling off the live window and
   rejoining at the edge.

### #9 Channel hunt - PARTIAL (probed 2026-12-15 ~12:00Z, PC ffprobe)
Targets: **Sky Sports Main Event** (corrupt audio: AAC with `channels=0`, CDN 5xx),
**Sky Sports News** (CDN 5xx), **SuperSport ZA** (DaddyLive relay 403, obfuscated token).
Criteria before adding: **decodable audio** (AAC/MP2/AC-3; 5.1 fine now that FFmpeg decodes),
**multi-variant if possible**, bitrate this TV can hold. Probe with ffprobe first; never add a
silent or corrupt feed.

Probe method: `cdnlv://` names are resolved by `sources/CdnLiveTv.kt`; the PC probe re-implements that
resolve (`E:\tvhome-build\probe-cdnlv.ps1`) then copies 5 s with `ffmpeg -extension_picky 0`
(the playlist uses extension-less `/stream-segment/...` URLs, which ffmpeg >= 7 rejects unless that
flag is off - **ExoPlayer is unaffected**, it fetched the same playlist fine).

| Channel | Result |
|---|---|
| Sky Sports Main Event FHD UK | **OK** - 1080p h264 + AAC stereo (was the reported "corrupt audio") |
| Sky Sports Arena FHD UK | **OK** - 1080p h264 |
| Sky Sports Mix FHD UK | **OK** - 1080p h264 + E-AC3 (added) |
| Sky Sports Racing FHD UK | **OK** - 720p h264 + AAC (added) |
| Sky Sports Tennis FHD UK | **OK** - 1080p h264 + AAC (added) |
| Premier Sports 2 FHD UK | OK - 1080p h264 |
| Sky Sports News FHD UK | **DOWN** - playlist URL 503 |
| Sky Sports Action FHD UK | DOWN - segments fail |
| TNT Sports 6 / 8 UK, Eurosport 1 / 2 UK, Premier Sports 1, Viaplay Sports 1 / 2 | DOWN - not in the cdnlivetv catalogue under those names (404) or segments fail |
| SuperSport ZA | **not carried** - `cdnlivetv.tv/api/v1/channels/` (405 channels, free plan) has **no** SuperSport entry; `/channels/list|search` need an API key (401) |

`UK_SPORTS.m3u` now carries the three newly verified channels (Mix / Racing / Tennis), sorted inside
their `SKY SPORTS` group. Sky News / Action stay in the list as they were - they failed this probe but
are long-standing entries and can come back; **not** silently kept, this note is the record.
The catalogue endpoint `https://cdnlivetv.tv/api/v1/channels/?user=cdnlivetv&plan=free` returns the
full 405-channel list (name + status) and is the place to look for future additions.

### #10 Nuvio Live Sports addon (`rajhodedara/live-sport-plugin`, MIT, 335★) - NEW lead
A self-hosted **Node.js/Express** service that speaks the Stremio/Nuvio addon protocol and aggregates
live sports from 13+ scrapers into one catalogue, with full-match replays, 24/7 channels and its own
resolvers. Its provider list is *the same set Bizflix already fights*:

| Their file | = what we know it as |
|---|---|
| `src/providers/CdnLiveProvider.js` | **cdnlivetv.tv** - exactly what `sources/CdnLiveTv.kt` mints (`cdnlv://`) |
| `src/providers/DaddyLiveProvider.js`, `DaddyLivePlayerRef.js` | **DaddyLive** - the "SuperSport ZA relay 403, obfuscated token" in #9 |
| `src/providers/MovieBoxTVProvider.js`, `MovieBoxSportsProvider.js` | **MovieBox** (`com.community.mbox.tv`, the launcher's current Trending) |
| `src/providers/VavooProvider.js` | **Vavoo** - a big free-channel aggregator (unexplored) |
| `src/providers/SportzXProvider.js` + `docs/spec-sportzx-v3-cipher.md` | SportzX cipher |
| `stream-lock.wasm`, `gasm.wasm`, `gasm_india.wasm`, `lock.js`, `deanEdwardsUnpack.js` | the same class of obfuscated-token unlock we hand-rolled in Kotlin |
| `docs/research_24_7_and_4k_channels.md`, `mainstream_247_comparison.json`, `npm run test:247` | 24/7 channel sourcing (Pluto returns 0 upstream for us) |
| `docs/DASH_CLEARKEY_HLS_IMPLEMENTATION_PLAN.md` | ClearKey DASH -> HLS handling (DRM class) |

Also useful infrastructure it already solves: an HLS **manifest proxy** (`/api/manifest`, in-flight
coalescing, segment rewriting) which sidesteps ISP/CORS blocks and the "no direct HLS" cases in #7; an
**image proxy** (`/img`, LRU + inline-SVG fallback) which is exactly the fix for the unreachable
Livescore image CDN; Opossum circuit breakers + negative caching; and a declarative YAML provider
engine (`src/providers/yaml`, `docs/PROVIDER_GUIDE.md`) for adding new scrapers without code.

Two ways to use it (owner to pick):
- **A. Run it and consume it (recommended first step).** Docker on the owner's PC/NAS
  (`docker compose up -d` -> `http://<pc-ip>:7000`, `/configure`, `/status`, `/collections.json`,
  Stremio manifest). Bizflix/launcher then talk to it over HTTP; the PC does the heavy resolution, which
  suits the 1 GB TV. Test: on the TV open Bizflix and point a new "Nuvio" source at the LAN URL, or open
  `http://<pc-ip>:7000/` in the launcher's WebView first.
- **B. Port the scrapers** we need (DaddyLive, Vavoo, WASM unlock) into `sources/` so the TV stays
  standalone. More work and more code to keep alive; the WASM blobs would have to be bundled.

Caveats: **do not** host on free PaaS (Render/Vercel/Railway ban scrapers - their own README says so);
the public instance `nuviosports.xyz` exists but depending on someone else's server is fragile; it is a
scraper of third-party streams, so it stays personal/experimental; it needs Node 22 + ICU timezone data
(`npm run timezone:prepare`). Nothing is committed from it - it is a reference/optional service only.

---

## 6. Done and verified earlier

- **In-app channel minting** (`sources/CdnLiveTv.kt`, `cdnlv://` scheme). TV is standalone.
- **Audio on E-AC3** via `org.jellyfin.media3:media3-ffmpeg-decoder:1.3.1+2` +
  `EXTENSION_RENDERER_MODE_ON` + core-library desugaring. Owner confirmed working (v185).
- **LiveTV restructure**: old Sports hub deleted; the 24/7 screen is now the single **LiveTV**
  screen with tabs `24/7` (Pluto + genre chips) and `LiveTV` (Sports / International Live / Local Live).
- **Broadcaster folders** in the player (Sky 1-8, TNT 1-5) with real tv-logos artwork.
- **Settings first-row focus** on "Check for updates" (`a583473`).
- **Preview pauses during fullscreen** so the same channel is not played twice (`ebd2de0`).
- **Bug fixes**: cleartext HTTP (`network_security_config.xml`), live disk cache disabled, live
  startup 30 s + 6 s offset, `BEHIND_LIVE_WINDOW` auto-recovery.
- **Soak test**: TNT Sports 1 ran 5+ min with live-edge rejoin.

---

## 7. Key files

| File | Role |
|---|---|
| `ui/common/TvActivity.kt` | D-pad throttle - scroll fix lives here (see 2.1) |
| `ui/MainActivity.kt` | Home rows (`buildLocalRows`, `buildTmdbRows`, assembly ~line 227) |
| `ui/browse/ImmersiveBrowse.kt` | Sidebar + home rows/tiles, focus behaviour |
| `ui/live/Channels247Activity.kt` | LiveTV screen (24/7 + LiveTV tabs, preview, handoff) |
| `ui/player/PlayerActivity.kt` | Playback, resume, live switch folders, ticker, PiP |
| `ui/player/PlaybackTuning.kt` | Renderers + FFmpeg extension registration |
| `sources/CdnLiveTv.kt` | cdnlivetv token minting, `cdnlv://` resolve |
| `sources/LiveTvRepository.kt` | M3U parsing, providers, `getChannels()` |
| `sources/SportsApi.kt` | ESPN/Livescore scoreboards, LIVE/SCHEDULED/FINAL |
| `data/Library.kt` | Prefs `bizflix_library`, `Saved`, positions, `Settings`, lists |
| `ui/SettingsActivity.kt` | Settings rows, first-row focus, playlist settings |
| `assets/livetv/UK_SPORTS.m3u` | Sky 8 + TNT 1-5 with tv-logos URLs |
| `assets/livetv/KENYA.m3u` | Kenyan channels (mainstreams to be added on top) |
| `AndroidManifest.xml` | Activities + `networkSecurityConfig` |

---

## 8. Build / test loop

```powershell
# Build status
gh run list --workflow=build.yml --limit 3

# Download latest artifact
gh run download <runId> -D D:\Users\Administrator\AppData\Local\Temp\opencode\ci

# Install
adb connect 192.168.3.9:5555
adb -s 192.168.3.9:5555 install -r <path>\app-debug.apk
adb -s 192.168.3.9:5555 shell "dumpsys package app.bizflix.tv | grep versionName"

# Direct live test
adb -s 192.168.3.9:5555 shell "am start -n app.bizflix.tv/.ui.player.PlayerActivity --es directUrl 'cdnlv://TNT%20Sports%201%20FHD%20UK' --es q tnt --es name 'TNT Sports 1'"

# Evidence, then ALWAYS stop
adb -s 192.168.3.9:5555 logcat -d | Select-String -Pattern 'CdnLiveTv|BizflixPlayer|PlaybackTuning|Ffmpeg|ERROR_CODE'
adb -s 192.168.3.9:5555 shell "am force-stop app.bizflix.tv"
```

**Gotchas**
- `PlayerActivity` needs `q` (queryOverride) for live sessions; without it live goes through disk
  cache and throws a fake `PlaylistStuckException`.
- Inline `powershell -Command` mangles `$`/quotes - write a `.ps1` and run with `-File`.
- `$pid` / `$HOME` are read-only in PowerShell.
- Device shell quoting: push a `.sh` script instead of inlining.
- Docs-only commits (`*.md`) do **not** trigger the build (workflow watches `app/**` etc.).
- GitHub Actions sometimes dies in *Install dependencies* with `429 Too Many Requests` from
  `repo.maven.apache.org` (seen on the `67cc35b` run). That is Maven rate-limiting, **not** a code
  error - re-run the job (`gh run rerun <id> --failed`) or push a trivial follow-up commit.

---

## 9. Known constraints (banked, do not re-litigate)

- **No E-AC3 hardware decoder** on this TV. Sound only via the bundled FFmpeg decoder (done).
- Keep the FFmpeg renderer as fallback only (`EXTENSION_RENDERER_MODE_ON`), never default.
- **Single-quality streams** - no ABR until multi-variant sources or a PC ladder exist (#8).
- **Compose 1.7 `LocalBringIntoViewSpec` unavailable** (BOM 2024.02.01); media3 is 1.3.1.
- **cdnlivetv tokens last ~4 h**; `CdnLiveTv.invalidate()` forces a re-mint.
- **Sky Sports Arena / News / TNT 4** intermittently 5xx; **TNT 6** does not exist (404).
- **SuperSport ZA** via DaddyLive relay is 403 (obfuscated token) - needs different sourcing.

---

## 10. Suggested first moves

1. **#2 seamless preview -> fullscreen** - the next real item.
2. Verify on the TV: hold-to-scroll, Trending-first Home, Continue Watching artwork after a
   launcher open, resume-at-minute.
3. Capture logcat for the buffering report (2.2) before assuming bandwidth.
4. Then #4 "Switching to ...", #5 Recommended panel, #6 channel groups, #7 Kenyan mainstreams,
   #8 adaptive quality, #9 channel hunt.
