# LiveTV / 24-7 / Fullscreen — working queue

Running list of the Live TV + fullscreen issues being worked on. Newest status at the top of each
item. TV runs the CI release (`vNN` = run number); the owner's TV auto-updates from GitHub.

## Done in this push

- [x] **Channel list never finished loading ("Loading..." forever).**
      Root cause found with a paused-thread dump: `LiveTvRepository.parseM3u` used
      `text.lineSequence()`, and the Kotlin stdlib sequence splitter
      (`splitToSequence` → `findAnyOf`/`rangesDelimitedBy`) is effectively **quadratic** on this
      device. On the 954 KB `PLUTO_TV.m3u` (3050 channels) the parse thread was `Runnable` burning
      **21.7 s of CPU** and still going after 90 s — so the "N channels" count and the grid never
      appeared. Replaced with a plain index scan (`parseM3u`), which does the same work in a few
      milliseconds. Added `LiveTvRepository.warmUp()` (background pre-parse at app start) so the
      24/7 grid paints with channels straight away.
- [x] **Clipped "PLUTO TV" subtitle in the channel list.**
      `CompactChannelRow` was 56 dp tall with 8 dp vertical padding, which did not fit the 13 sp
      name + 10 sp source. Row is now 64 dp, 6 dp padding, explicit `lineHeight` on both lines, so
      the source line can never be clipped at any TV font scale.
- [x] **"Fullscreen selected doesn't go to fullscreen".**
      The `expanded` state was dead: `previewH`/`restAlpha` were computed and never used, so
      pressing Fullscreen changed nothing visually. Now the whole screen animates around the
      **same** preview player (no second activity, no re-prepare): the title/tabs collapse, the
      channel column animates to zero width, the outer padding and panel radius go to 0, and the
      preview grows to fill the screen.
- [x] **Fullscreen should look like the preview expanding, not a reload.**
      Both the Fullscreen button and a double-click on a channel now set `expanded = true` (grow
      the existing ExoPlayer) instead of starting `PlayerActivity`. Same player, same stream, no
      black frame, no audio gap. (`PlayerActivity` with the rich player is still reachable with
      MENU.)
- [x] Removed a per-row `channels.indexOfFirst{}` in `ChannelList` (O(n²) during composition);
      now uses `itemsIndexed`.

## Verified on device (v261, before this push)

- [x] Channel list D-pad nav: **Right** → Muted focused → **Right** → Fullscreen focused;
      **Left** reverses back to the list (measured by the focused pill turning solid white).

## Open

- [ ] **Fullscreen should "expose all player settings".** After the animated expansion the picture
      is full screen but there is no settings surface yet — MENU still jumps to the rich
      `PlayerActivity`. Decide: an in-place overlay/settings sheet on the expanded preview, or keep
      the rich player as the settings screen. **Needs owner's choice.**
- [ ] **Switchers.** 24/7 / LiveTV / Sports tabs and the Sports chips (Live Now / Live Others /
      Today / Football, default Football) still need a clean device pass: selectable, Football
      default, Left/Right moves chips. (Tab focus works; Sports chips not yet confirmed on v261.)
- [ ] **Launcher PiP expansion.** In Bizzfy TV's Orbit home the PiP card mirrors the stream Bizflix
      is playing; OK currently hands back to Bizflix (`returnToPip()`) which reloads the player.
      It should expand in place the same way (animate the PiP rectangle to full screen on its own
      ExoPlayer), then collapse on Back. **Requested by the owner.** (Launcher repo.)
- [ ] **Two audio streams at once.** `dumpsys media.audio_flinger` showed two active tracks:
      Bizflix (`app.bizflix.tv`) and the **launcher** (`app.tvhome.launcher`). The launcher's is the
      Orbit PiP player (`OrbitHomeView.showPipVideo`) still running when Bizflix is in front.
      Ensure the PiP player is released/paused whenever the launcher is not the visible app.
- [ ] **~10 s cold start.** CI builds `assembleDebug` and `release { isMinifyEnabled = false }`, so
      the TV runs an unoptimized *debuggable* APK: `Displayed ... +9s812ms` and a single
      **7.16 s** frame at startup. The in-app fixes above remove the *wait* for channels, but the
      launch itself stays slow until CI ships a release build (R8 + baseline profile). Needs owner
      sign-off because it changes signing/minify.
- [ ] **Orbit home long-press** lists fewer running apps than the stock TV launcher's horizontal
      recents. (Lower priority.)

## Source quality (cannot be fixed in-app)

- [ ] Some provider streams are genuinely bad/flaky (e.g. Sky Sports Football via LiveTV ~48 %
      freeze / 8 rebuffers; one NCAA match via Nuvio). The Nuvio Darts id `dami_tsdb-2635234`
      returns `{"streams":[]}` (silent no-op). Nothing the app can do — these are source problems.
