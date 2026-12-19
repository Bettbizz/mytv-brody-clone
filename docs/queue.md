# Queue — all open items (newest at top)

## Added this turn
- [ ] **Low-internet player hardening** (see below for candidates)
- [ ] **PiP close/dismiss** — a key (e.g. Back when the PiP card has focus, or a long-press on the card) that stops the mirrored stream and hides the card completely, without returning to the streaming app.

## Previously queued / in flight
- [ ] **hold-OK on PiP → back to playing channel** — code complete; cannot be simulated over adb (the `input --longpress` doesn't hold long enough). Needs your remote to confirm.
- [ ] **Player → PiP "no stop"** — impossible on this firmware (no `android.software.picture_in_picture`). The mirror is the best available; the two-audio-stream bug is fixed.

## Shipped & verified on TV
| Item | Evidence |
|---|---|
| Two audio streams | Fixed — after Home only the launcher PiP has an active track. |
| Fullscreen button → rich player | Now opens `PlayerActivity` (was in-place expand). |
| Sports chips | Football default; focus selects/filters; Up from feature/grid returns to chips. |
| Recent apps + closing | Lists running apps; Close all force-stops them (`am force-stop` verified). |
| Panel scrolling | `smoothScrollTo` → instant `scrollTo` (one press = one row). |
| Launcher `main` = Orbit | CI green; TV updater now pulls Orbit builds. Glow work on `origin/glow-*`. |
| PiP → playing channel (not home) | `Channels247Activity` resumed (singleTask) instead of `moveTaskToFront`. |
| LIVE tag fade in fullscreen | Shows ~3 s on enter/zap, then fades; preview keeps it. |
| Channels247 pause on onPause | No second audio stream. |

---

## Low-internet player hardening — candidate checklist

### 1. Adaptive bitrate / quality control
- [ ] **Start low, switch up** — configure ExoPlayer's `AdaptiveTrackSelection` with `minBitrate`/`maxBitrate` so it starts at a safe low rendition and steps up when bandwidth permits.
- [ ] **Manual quality selector in the rich player** — a "Quality" menu (Auto / 360p / 480p / 720p / 1080p) that sets `maxBitrate` on the fly. (Rich player already exists; just needs the track list exposed.)

### 2. More conservative buffering
- [ ] **Longer initial buffer on poor connections** — detect low estimated bandwidth (ExoPlayer's `BandwidthMeter`) and wait for more seconds before `playWhenReady = true`. Current: 6 s; could go to 10–15 s on first play.
- [ ] **Longer rebuffer wait** — `bufferForPlaybackAfterRebufferMs` from 4 s → 6–8 s so it doesn't resume into an immediate second stall.

### 3. Live-specific
- [ ] **Configurable live offset** — UI slider (8 / 12 / 15 / 20 s behind live) that sets `targetOffsetMs`. More delay = bigger cushion on live; user chooses delay vs. safety.

### 4. Failure recovery
- [ ] **Auto quality step-down on repeated rebuffers** — if `rebuffers > N` in the last minute, cap `maxBitrate` one rung lower until stable.
- [ ] **Fallback to next source URL** — our M3Us already have multi-source per channel; iterate the list on persistent failure.

### 5. Bandwidth estimation UI
- [ ] **Show estimated bandwidth / chosen bitrate** in the buffer badge (`ahead Xs @ Y Mbps`) so the user sees what the TV thinks it has.

---

## PiP close / dismiss

Current PiP keys (when card has focus):
- OK → expand to fullscreen
- hold-OK → return to streaming app
- Up → back to dial
- Left/Right → no-op
- Back → ? (currently swallowed by the key handler; should dismiss)

**Proposed**: **Back** when the PiP card has focus = stop the PiP player and hide the card (same as the user manually swiping it away). Hold-OK still returns to the app; OK still expands. This mirrors the common TV pattern where Back dismisses an overlay/PiP.

---

## Notes / blocked
- Player → PiP "no stop" — blocked (no system PiP).
- Opening logo — not built (LaunchLogoView.kt exists in tree, status unclear).
- Orbit long-press recents vs stock recents — low priority.

---

Add/remove/reorder as you like; I'll work through in order unless you redirect.