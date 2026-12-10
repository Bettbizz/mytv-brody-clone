# Bizflix Live TV screen: options and requirements (2026-12-10 14:45 Nairobi)

Status: DESIGN PHASE. The owner will pick one of the 10 options below. Nothing in this file is built yet.
When the owner chooses, update the "Chosen option" section and then build.

Visual mock-ups (Design canvas, private to the owner): https://claude.ai/artifact/EUeNMSzUsMLheBGLKKfbBp
Every option is described in words below so an agent without image access can build from this file alone.

Repo: Bettbizz/mytv-brody-clone, package app.bizflix.tv, Jetpack Compose TV + Media3 ExoPlayer. The owner's PC builds only via
GitHub Actions on push to master. Target screen is 1280x720 dp-ish landscape on an Android TV (D-pad remote only).

## Chosen option
NOT CHOSEN YET. (Fill in: option number, and any changes the owner asks for.)

## Requirements from the owner (this message only)
1. Give the best visual options for the Live TV screen so the owner can choose, then build. Premium and practical.
2. For each option provide the visual AND a text description for agents without image capability.
3. The TOP of the Live TV page must have a channel playing by default, in a HUGE rectangle (a live preview window).
4. The user must be able to scroll through channels while that rectangle keeps playing; the preview retunes as focus moves.
   Choosing a channel (OK on the remote) takes it full screen.
5. Inside the full screen player the user must be able to switch channels, and move from channels to live sports matches,
   WITHOUT leaving the player.
6. Deliver the visuals plus these handover notes (with the 10 options) first; the notes get updated after the owner chooses.

## Shared design tokens (all options)
- Background #0b0b0d, panels #141518 / #17181b, text #ffffff, muted #b3b3b3, accent red #E50914, LIVE badge red with white
  letter-spaced bold caps, "hot" text #ff6b73, focus = 3px white outline with 2px offset (never colour-only).
- Font: Inter (800/900 for titles). Left sidebar rail (64dp) with Search, Home, Series, Movies, Live (active, red underline), My List.
- The live preview window is real video (one ExoPlayer instance). Mock-ups use gradients only as stand-ins.
- Scene stand-ins in mock-ups: green pitch for sports, blue for news, rust for movies, purple for music.

## Behaviour common to ALL options (build once, reuse)
- Default channel: last watched live channel, else the first channel of the first provider. Starts muted-off? Decision: start
  WITH sound at a low level only after the user presses OK; preview starts MUTED by default (owner to confirm).
- Preview follows focus after a short debounce (about 600 ms) so fast D-pad travel does not thrash the player.
- Use ONE ExoPlayer for preview and full screen so going full screen does not restart the stream (move the PlayerView / surface).
- OK on a tile or on the preview = full screen. Back from full screen = back to the page with the same channel still playing.
- Channel source: LiveTvRepository providers and channels (34 playlists). Matches: SportsApi (ESPN scoreboards) already exists.
- Resolver path for live playback exists in PlayerActivity (queryOverride "PROVIDER:index", tmdb_id=-1).
- Preview must show a spinner and a one line status when buffering or failing, and fall back to the next channel after a timeout.

## Shared screen: switching inside the player (applies to every option)
Mock-up board: "Shared: switch inside the player".
- Full screen live video. Pressing LEFT opens a switcher panel on the left (about 420 px wide) over a dark left-to-clear scrim.
- Panel has three tabs: Channels, Live sports, Favourites. Rows are 58 px high: channel number, name, now-playing line, a small
  NOW or LIVE tag. The current item is highlighted with the white outline. OK plays the focused item immediately and keeps
  the panel open until Back or a 4 second idle.
- Live sports tab lists live matches (league, teams, score, minute). Choosing a match plays the channel that carries it.
- CH+ / CH- (or UP/DOWN when the panel is closed) zaps to the next or previous channel and shows a bottom-right banner:
  big channel number, LIVE badge, channel name, now playing and next.
- Key hints appear top-right for the first few seconds: CH+/CH- Zap, Left Open list, OK Play, Back Close.

## The 10 options (all share the left sidebar rail, a huge preview window at the top, and the shared in-player switcher)

### 1. Cinema Window
Preview window spans the full content width (1168 x 392, rounded 12 px) with LIVE badge and channel name top-left, channel number
top-right, big title bottom-left (e.g. a match name) with a one line sub-title, and two buttons bottom-right: "Full screen"
(white) and "Add to Favourites" (grey). Under it a row of category chips (All, News, Sports, Movies, Kids, Music, Bangla, Hindi;
selected chip is white with black text). Under that ONE horizontal row of channel tiles (152 x 86 thumbnail, number badge top-left,
thin red progress bar at the bottom, channel name and now-playing text under each); the first tile has the white focus outline.
At the bottom a small "Live sports now" label with four pill cards (teams on the left, red state text such as "LIVE 14.3 ov" on the right).
Why pick it: simplest, closest to Netflix. Trade-off: shows only about seven channels at once.

### 2. Guide (EPG)
Preview window top-left (700 x 394). Right of it a 444 x 394 info panel: NOW label, programme title in 30 px bold, time range,
short description, a red progress bar, NEXT label with the next programme, and buttons "Full screen" and "Remind me".
Below, a TV guide grid: a time header (Now, 20:30, 21:00, 21:30), a red vertical NOW line, and four channel rows. Each row has a
190 px channel cell (number and name) and programme blocks sized by duration; the focused block has the white outline.
Why pick it: best if people think in programmes. Trade-off: needs programme data (EPG) which many M3U playlists lack.
If no EPG exists, fall back to "Now playing" text only.

### 3. Favourites and Recent
Preview window on top (1168 x 320) with a left-to-clear dark gradient, title and genre/time line bottom-left, buttons Full screen
and Remove from Favourites. Below, two personal rows: "Your favourites" (six 182 x 102 tiles, gold star top-right, LIVE badge
top-left, first tile focused) and "Recently watched" (six tiles with a small day label such as Yesterday or Mon).
Why pick it: fastest for households with a few regular channels. Needs local storage of favourites and history (Library).

### 4. Channel Wall
Preview window on top (1168 x 340) with LIVE badge, title bottom-left and a white Full screen button bottom-right. Under it a chip
row of categories plus the text "142 channels from 34 providers". Then a dense 8 x 3 grid of logo tiles (80 px high, abbreviation
mark in bold, channel name small), first tile focused.
Why pick it: best for very large channel lists; logos are scanned faster than rows are scrolled. Needs good logo artwork or
generated monogram marks for channels without logos.

### 5. Sports Centre
Preview window (1168 x 344) over a pitch scene with a floating scoreboard centre-top: team A crest, score "2 - 1", team B crest,
minute in red. Title bottom-left, Full screen button bottom-right. Under it tabs "Live now | Upcoming | Channels | Highlights"
(active tab white with red underline). Under that four match cards (277 x 236): league and state line, two crests with team names,
a large score in the middle, and "On <channel>" at the bottom. The first card is focused.
Why pick it: sports first. Trade-off: the Channels tab is one click deeper.

### 6. Billboard Bleed
The live picture fills the top 470 px edge to edge (behind the sidebar), with a dark left scrim and a bottom fade into the page.
Over it, left side: red "b" mark with letter-spaced "LIVE TV", a 52 px title, a meta line (LIVE badge, channel, HD box, time),
a short description, and buttons "Watch full screen" (white) and "Channel guide" (grey). Below, a row "On now" of 252 x 142
landscape thumbnails with LIVE badge and progress bar; the fifth tile is cut off by the screen edge to hint at scrolling.
Why pick it: most cinematic and closest to Netflix's billboard. Trade-off: text sits over video, so scrims must stay strong.

### 7. Multi-view
Preview window left (760 x 428). To its right a column of four 392 x 88 live thumbnails headed "ALSO ON NOW", each with channel
name, now-playing line and a LIVE badge over a left-to-clear scrim; the first is focused. Below: category chips and a row of
six 182 x 102 channel tiles with name and now-playing text.
Why pick it: channel hoppers see what else is on. Trade-off: four extra live thumbnails cost decoding; use still frames or
low-rate previews refreshed every few seconds instead of four live streams.

### 8. Zapper Carousel
Preview window on top (1168 x 384) with a large channel number top-right ("07"), title bottom-left and a "Next:" line.
Under it a centred label such as "MOVIES - 18 CHANNELS", then a centred carousel of seven tiles where the focused one is large
(250 x 140, number inside, white outline) and neighbours shrink and fade with distance (170, 140, 116 px). A hint line at the
bottom: Left/Right change channel, Up/Down change category, OK full screen.
Why pick it: feels like a TV remote; minimal text. Trade-off: shows few channels at once and hides provider structure.

### 9. Dock and Drawer
The live picture fills the whole screen (behind the sidebar). Top-left: LIVE badge, match title, channel and minute. A frosted
glass dock floats bottom-left (900 x 104, rounded 20 px) holding eight channel tiles; the focused one is larger (132 x 76) with the
white outline. A "LIVE SPORTS" drawer is open on the right (360 x 600, translucent dark) with four match cards (league, state,
teams, score).
Why pick it: most picture, least chrome, very premium. Trade-off: needs strong scrims for readability and careful focus rules
(Down to the dock, Right to the drawer).

### 10. Finder
Preview window on top (1168 x 300) with a Full screen button. Below three columns: "GENRES" (240 px, rows with counts, selected
row lighter), "NEWS CHANNELS" (464 px, rows with number, name, now playing; focused row outlined), and "LIVE SPORTS" (432 px,
match cards with league, state, teams, score). Left/Right moves between columns and the preview follows the focused channel.
Why pick it: most powerful browsing. Trade-off: busiest screen; needs clear column focus states.

## Open questions for the owner
- Which option (1 to 10), or a mix (for example option 1 layout plus option 5 style sports row)?
- Preview sound: muted by default (recommended) or audible?
- Should Live Sports matches appear inside the page itself (options 1, 5, 9, 10) or only in the in-player switcher?
- Favourites: stored on this TV only, or synced later?

## Suggested build order once an option is chosen
1. Shared LivePreview composable (one ExoPlayer, surface that can move between page and full screen, buffering and error states).
2. Channel model plus last-watched and favourites storage in Library.
3. The chosen page layout, wired to LiveTvRepository and SportsApi.
4. In-player switcher panel and zap banner (changes in PlayerActivity for live items).
5. CI build, install on the TV (192.168.3.9:5555), test with several providers.
