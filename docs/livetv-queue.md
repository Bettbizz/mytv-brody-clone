# Request queue (all asks, open + done)

Living list of every request, newest context at the top of each section. TV runs CI builds:
Bizflix `vNN` (auto-updates) and launcher `1.0.NNN` (updater pulls `branch=main`).

## Open

- [ ] **Favorites folder on every LiveTV screen** — a "★ Favorites" folder at the top of the 24/7
      folder list and the LiveTV folder list; long-press OK on a channel toggles favorite (persisted),
      favorites show in that folder across both tabs.
- [ ] **Channel list presentation** — improve the look of the channel rows (logos, typography,
      favorite star, accent on the currently tuned channel, spacing).
- [ ] **EPG (programme guide)** — owner asked (priority after sports streams). Feasible: every M3U channel carries a `tvg-id`
      (PLUTO_TV 3050/3050 = Pluto channel ids like `64b585f84ea480000838e446`; LiveTV ids are
      iptv-org style like `AathavanTV.uk@SD`). **Where to put the files:** XMLTV files in
      `app/src/main/assets/epg/<PROVIDER>.xml` (provider = the M3U name, e.g. `PLUTO_TV.xml`,
      `UK_TV.xml`), or one `epg.xml` for everything; a remote URL setting can be added later for big
      feeds. Needs an XMLTV parser (match on `tvg-id`) + Now/Next in the channel list and player.
- [ ] **Low-internet friendliness** (owner asked "what more can we implement"). Candidates, best first:
  1. **Quality cap / Data saver**: constrain HLS renditions on slow links
     (`TrackSelectionParameters.setMaxVideoBitrate` / `setMaxVideoSize`) with a visible Quality menu:
     Auto / 720p / 480p / Data saver. The player already has a quality control to hang this on.
  2. **Adaptive live offset**: when `LiveBufferMeter` records a rebuffer, raise the live offset
     (8 s → 12–15 s) for that session; relax it back when stable. This is the real lever for live
     resilience (see the buffer discussion — `maxBufferMs` alone is capped by the live edge).
  3. **Stall-aware resume**: after a rebuffer, wait for more than 4 s before resuming
     (`bufferForPlaybackAfterRebufferMs`) so it does not immediately stall again.
  4. **Automatic source failover**: on error or a stall longer than N seconds, try the channel's next
     source automatically (the M3U lists are multi-source per channel) instead of showing an error.
  5. **Faster failover timeouts**: shorter `DefaultHttpDataSource` connect/read timeouts so a dead
     CDN is abandoned in a few seconds rather than tens.
  6. **Fast start on slow links**: lower `bufferForPlaybackMs` (6 s → 3 s) in a low-bandwidth mode,
     then grow the buffer; today a 6 s fill makes a slow link feel like a hang.
  7. **Prefer a lower rendition** for the 24/7 channels on weak links (720p cap by default there).
  8. **Retry with backoff + rejoin live edge** (BehindLiveWindow is already handled).
  9. **Weak-connection indicator**: surface the buffer badge/health as a small "weak connection" hint.
  10. **Trim background data**: skip/limit thumbnails and trending artwork while a stream is playing.

- [ ] **Verify the hold gestures on the real remote** (adb cannot inject them):
      PiP hold-OK → back to the playing channel; and PiP Back → close.
- [ ] **Remove the temporary diagnostic logs** on the PiP path if not wanted
      (`longPress pip=…`, `returnToPip …`, `startPrivate …`).
- [ ] Optional: make the 4 one-off `smoothScrollTo` menu jumps instant too (Home/Apps menu items).
- [ ] "Expose all player settings" — decided: use the **rich `PlayerActivity`**; done (v264 / v268).
- [ ] Player → PiP "no stopping the player" — **impossible on this firmware**
      (`android.software.picture_in_picture` absent); the mirror is the best available.
- [ ] Crest colours are initials placeholders (no licensed logo feed).
- [ ] Some sources are genuinely bad/flaky (Sky Sports Football ~48 % freeze, Nuvio 502s, Darts
      stream `{"streams":[]}`) — source-side, not fixable in-app.

## Done (this stretch), with version

- [x] **Live TV folders** — `3cbced0`. The left pane lists folders: **24/7 → genre folders**
      (All, Kids, Action, …), **LiveTV → country/source folders** (Kenya, South Africa, UK, US,
      World News, Sports, …). Picking one shows its channels, the **last folder per tab is
      remembered**, and Back inside a folder returns to the folder list.
- [x] **Sports: only matches with a stream + auto-refresh** — `59273c1`. The list filters to matches
      that have sources (cached and fresh), re-checks the Nuvio feed every 60 s while the tab is open,
      and **Back dismisses the "No streams" card** (it still auto-fades).
- [x] **Decoder crash recovery** — `7a6922b`. First Blood: `ERROR_CODE_DECODING_FAILED` from
      `OMX.hisi.video.decoder.avc` (MediaCodec `-110`) on an avc1.640028 854×480 stream that was
      supported. The player now `stop()`+`prepare()`s to rebuild the codec (twice) before re-resolving
      and only then shows the error.
- [x] **"N apps open" counted background processes** — launcher `ad02dd6`. Tailscale and the Play
      Store keep a service process, so the note claimed 4 apps with nothing open and "Close all" killed
      the VPN (restarted by the keeper). The note and the Recent apps panel now count **apps with an
      open task** — the same set the TV's recents row shows. (The native recents row itself is history,
      so it can list apps that are not running.)
- [x] **Live TV crash on entry** — `ccad5b1`. `IllegalStateException` reading `ChannelFilter.version`
      (global Compose state created on the background `warmUp()` thread's snapshot). Created on the main
      thread in `BizflixApp.onCreate`, and the screen reads it defensively.
- [x] **Sports match feedback** — v270. Blocking **"Finding a stream…"** card + spinner while resolving,
      then the player or a red **"No streams"** card with the match title (~4.5 s). It used to be a
      silent no-op.
- [x] **Fullscreen button → normal (rich) player** — `1f6261f`, CI **v268**. The button and a
      double-click now call `openFullScreen()` (`PlayerActivity`, Pause/seek/subtitles/quality),
      starting from the already-resolved `directUrl`.
- [x] **LIVE / channel-name tag fades away in fullscreen** — `3b48365`, CI **v267**. Shows ~3 s then
      fades (420 ms); reappears on zap and when leaving fullscreen.
- [x] **Sports league chips reachable again** — v265/v266. Up from the grid row and from the feature
      card returns to the chips; Football is the default; moving focus selects and filters.
- [x] **Two audio streams** — `100485f`, CI **v263**. Bizflix only paused in `onStop`, but the
      launcher's `moveTaskToFront` leaves it PAUSED (never STOPPED), so it kept playing under the
      PiP. Now both screens pause in `onPause` (PlayerActivity also auto-resumes if it paused for
      leaving). Verified: after Home only the launcher PiP holds an active audio track.
- [x] **24/7 list never loading** — `2b9cf22`, CI **v262**. `text.lineSequence()` →
      `splitToSequence`/`findAnyOf` is quadratic on this TV (21.7 s CPU on the 954 KB Pluto
      playlist, never finished). Replaced with an index scan + `warmUp()`.
- [x] **Clipped "PLUTO TV" subtitle** — v262 (64 dp row, explicit line height).
- [x] **Fullscreen didn't work** — v262 (dead `previewH`/`restAlpha`).
- [x] **Launcher: Recent apps lists what is actually open and closes it** — `da87a6a`.
      Same set as the "N apps open" note; Close all force-stops them.
- [x] **Launcher: panel scroll overshoot** — `da87a6a`. One clamped instant `scrollTo` per press
      instead of `smoothScrollTo` on every focus change.
- [x] **Launcher `main` = Orbit** — force-push with the Glow work preserved on
      `origin/glow-home`, `origin/glow-overlay-fix`, `origin/auto-update`, plus an `orbit` branch.
- [x] **PiP expand / collapse on the same player** — OK grows the card to full screen, OK/Back
      shrinks it; no re-prepare.
- [x] **PiP Back closes it** — `dcdba3c` (launcher). Releases the mirrored player, hides the card,
      remembers the URL so it does not pop back up; re-armed when you leave Home.
- [x] **PiP live-window slip** — `BehindLiveWindowException` now rejoins the live edge instead of
      releasing the player (which left a black card).
- [x] **PiP return resumes the playing screen** — `returnToPip` starts `Channels247Activity`
      (singleTask ⇒ resumes the paused instance), and `startPrivate` treats
      "…brought to the front" as success instead of falling back to Bizflix's home.