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
| Remote head | `bcf5b89` (tags up to **v204**) |
| Installed on TV | **v185 = `0e80794`**. Owner confirmed **audio works**. Newer work (PiP/ticker/resume/scroll) is on `master` but **not confirmed installed**. |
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

### 2.1 Scroll smoothness regressed - ROOT CAUSE FOUND
Owner: "the issue we had with scrolling is back."

**Cause:** commit `12165ce` ("TvActivity: ignore D-pad auto-repeat bursts so one press is one
step") changed `ui/common/TvActivity.kt` to **drop every auto-repeat**:

```kotlin
if (event.action != KeyEvent.ACTION_DOWN) return true
if (event.repeatCount > 0) return true          // <-- kills hold-to-scroll
```

That means holding a direction no longer scrolls at all - one press = one step. The owner wants
**hold = continuous/fast scroll** (the earlier approved behaviour). The `110 ms` throttle that
the owner explicitly approved ("The scroll feels much better") allowed repeats at a capped rate.

**Fix:** in `TvActivity.dispatchKeyEvent`, keep the 110 ms debounce but **remove the
`repeatCount > 0` early return** (and the `action != ACTION_DOWN` early return) so held keys
continue to step at `MIN_INTERVAL_MS`. Verify on Home: hold DOWN - it should glide through
tiles, no stall, no overshoot, and stop where released.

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

### 2.3 Home rows: Trending first, Continue Watching second - STILL OPEN
Owner wants Trending to be the first row and the app to open focused on it.
`MainActivity.kt` still assembles (~line 227):

```kotlin
continueRow + remoteRows + liveRows + mine
```

`buildTmdbRows()` already returns `trending` first inside `remoteRows`, but the whole continue
row is prepended. **Change the assembly** so order is:
**Trending -> Continue Watching -> rest of remote -> live -> My List.**
Then ensure initial focus lands on the first tile of the first row (hero/billboard focus and the
"DOWN from Play -> first tile" `focusRequester`).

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

## 4. Queue (ordered)

| # | Item | Status |
|---|---|---|
| 1 | Audio: E-AC3 via bundled FFmpeg decoder (no PC) | **DONE** - owner confirmed sound on v185 |
| 2 | Seamless preview -> fullscreen (same player, animated expand) | **NEXT / HIGH** |
| 3 | Live-scores strip -> matchday fallback | **DONE** (`f345a61`, `5848616`) - verify on TV |
| 4 | "Switching to ..." feedback in live player | queued |
| 5 | Movie player -> Recommended panel with match % | queued (only an end-card `similar()` exists today) |
| 6 | BeIN to top + Settings -> Channel groups personalisation | queued (no `enabled_groups` yet) |
| 7 | Kenyan mainstreams at top of Local Live | queued (KENYA.m3u lacks NTV/KTN/TV47/KassTV/Citizen) |
| 8 | Adaptive quality (multi-variant sourcing, PC ladder fallback) | queued |
| 9 | Channel hunt: Sky Sports Main Event, Sky Sports News, SuperSport ZA | queued |
| A | Home rows swap (2.3) | **open** |
| B | Continue Watching resume position (2.4) | **done** - verify |
| C | Scroll regression (2.1) | **open - cause known** |
| D | Buffering investigation (2.2) | **open** |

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

### #5 Movie player -> Recommended panel with match %
When `!isSeries && tmdbId > 0`, replace the Episodes panel with a **Recommended** panel:
- `tmdbApi.similar(tmdbId, false)`;
- poster strip with `Name - Year - NN% Match` (reuse existing match function);
- selecting one swaps it in place without reloading the player.
Note: `PlayerActivity` already calls `similar(tmdbId, false)` (~line 334) but only to build a
single end-of-playback "because you watched" card - not the panel.

### #6 BeIN to top + Settings -> Channel groups personalisation
- Order sports folders explicitly: **SKY SPORTS -> TNT SPORTS -> BEIN SPORTS -> ...**.
- Settings: "Channel groups" - read playlists, list groups with ticks plus ungrouped channels
  individually, All/None/Reset, persist `enabled_groups` / `enabled_channels` in
  `Library.Settings`, default all-on. Consumed by the LiveTV screen and player folders.
  (Nothing named `enabled_groups` exists in the code yet.)

### #7 Kenyan mainstreams at top of Local Live
`assets/livetv/KENYA.m3u` currently has only Inooro and K24 from the mainstream set. Probe and
add at the top: NTV, KTN News, KTN Home, TV47, KassTV, Citizen TV, K24, Inooro. Drop dead ones.

### #8 Adaptive quality
Provider playlists are single-rendition, so ExoPlayer ABR has nothing to switch between.
Order of attack:
1. **Prefer multi-bitrate sources** during the hunt (master playlist with 720p/1080p) - ABR then
   works with zero code. Clean answer.
2. If a channel only has one high bitrate, a **PC ladder**: ffmpeg publishes 720p/480p/360p + a
   master playlist; the app plays the master. Costs CPU (video re-encode), PC-dependent.
3. Belt-and-braces regardless: keep adaptive track selection on, hold a larger live offset so a
   dip does not fall off the live window.

### #9 Channel hunt
Targets: **Sky Sports Main Event** (corrupt audio: AAC with `channels=0`, CDN 5xx),
**Sky Sports News** (CDN 5xx), **SuperSport ZA** (DaddyLive relay 403, obfuscated token).
Criteria before adding: **decodable audio** (AAC/MP2/AC-3; 5.1 fine now that FFmpeg decodes),
**multi-variant if possible**, bitrate this TV can hold. Probe with ffprobe first; never add a
silent or corrupt feed.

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

1. Fix the scroll regression (2.1) - one-line change in `TvActivity`, owner-facing.
2. Home row swap + Trending-first focus (2.3).
3. Verify resume-at-minute on the TV (2.4) - already coded.
4. Capture logcat for the buffering report (2.2) before assuming bandwidth.
5. Then resume the queue at **#2 seamless fullscreen**.
