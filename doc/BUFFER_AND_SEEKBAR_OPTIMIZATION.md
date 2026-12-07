# Seekbar Buffer Visibility & 2K/4K Buffer Optimization (`fork`)

This document is a detailed technical write-up of the **Seekbar Buffer Line** fixes, **SponsorBlock `MarkableSeekBar` rendering** fix, and **Slow-Connection 2K/4K Buffer Tuning** implemented on `fork`.

---

## 1. Problems Solved

1. **Buffer Line Disappearing / Barely Visible**:
   - `VideoPlayerUi` only updated `secondaryProgress` when `player.isLoading() || bufferPercent > 90`, causing the buffer indicator to freeze once initial buffering paused.
   - Tinting the entire `LayerDrawable` with `Color.RED` + `PorterDuff.Mode.MULTIPLY` turned `secondaryProgress` into a dim dark maroon line barely distinguishable from the track background.
   - Most critically, once SponsorBlock loaded segments 1–2 seconds into playback, `MarkableSeekBar.drawMarkers()` replaced `progressDrawable` with a wrapper `LayerDrawable` that lacked `android.R.id.secondaryProgress`, causing Android's `ProgressBar` to stop updating/drawing the buffer bar completely.
2. **Thick / Distorted Seekbar on SponsorBlock Videos**:
   - Wrapping AppCompat's `abc_seekbar_track_material` inside a new `LayerDrawable` alongside `abc_scrubber_primary_mtrl_alpha` stretched the entire seekbar track to `32dp` tall on videos with SponsorBlock markers.
3. **Stuttering on 2K/4K Streams Over Slow Connections**:
   - Stock `LoadController` used `DefaultLoadControl()` defaults (`50s` max buffer, `2.5s` playback start, `5s` rebuffer, size-capped behavior), which drained quickly on variable 4G/Wi-Fi and didn't build a large cushion during pauses or bandwidth bursts.

---

## 2. Root-Cause & Rendering Architecture

```mermaid
flowchart TD
    A["Player.onUpdateProgress(progress, duration, bufferPercent)"] --> B["VideoPlayerUi: Always set secondaryProgress (0..max)"]
    B --> C["Native LayerDrawable (IDs & 2dp track preserved)"]
    C --> D["android.R.id.background (#55FFFFFF)"]
    C --> E["android.R.id.secondaryProgress (#B3FFFFFF buffer bar)"]
    C --> F["android.R.id.progress (RED played bar)"]
    C --> G["MarkableSeekBar.onDraw(): draw 3dp SponsorBlock rects + thumb"]
    G --> H["ChaptersSeekBar.onDraw(): punch 2dp transparent chapter gaps + redraw thumb"]
```

---

## 3. Implementation Details

### 3.1 Always-Visible High-Contrast Buffer Line (`VideoPlayerUi.java`)
- **Per-layer tinting (`initViews`)**: Replaced the whole-drawable `MULTIPLY` filter with per-layer `SRC_IN` color filters on `LayerDrawable`:
  - `android.R.id.background`: `0x55FFFFFF` (subtle track)
  - `android.R.id.secondaryProgress`: `0xB3FFFFFF` (crisp translucent white buffer bar)
  - `android.R.id.progress`: `Color.RED` (played progress)
- **Unconditional updates (`onUpdateProgress`)**: Removed `if (player.isLoading() || bufferPercent > 90)` so `binding.playbackSeekBar.setSecondaryProgress(...)` updates on every progress tick.

### 3.2 Clean SponsorBlock Marker Drawing (`MarkableSeekBar.java`)
- Removed `LayerDrawable` replacement (`setProgressDrawable` / `originalProgressDrawable`) completely.
- `drawMarkers()` and `clearMarkers()` simply call `invalidate()`.
- `onDraw(Canvas)` calls `super.onDraw(canvas)` (rendering the native thin track, white buffer bar, and red progress bar), then draws each `SeekBarMarker` directly on the canvas centered vertically on the track (`MARKER_HALF_HEIGHT_DP = 1.5f` → `3dp` tall) and redraws the thumb on top.
- `ChaptersSeekBar` (which extends `MarkableSeekBar`) continues to wrap `super.onDraw(canvas)` in `canvas.saveLayer(...)` and punch `2dp` chapter gaps cleanly through both the track and SponsorBlock markers.

### 3.3 Slow-Connection 2K/4K Buffer Tuning (`LoadController.java`)
Configured `LoadController` (`extends DefaultLoadControl`) via `DefaultLoadControl`'s protected constructor:

| Parameter | Stock Default | MewPipe (`LoadController`) | Why |
| --- | --- | --- | --- |
| `minBufferMs` | `50,000 ms` (50s) | `90,000 ms` (90s) | Keeps a larger safety margin buffered ahead |
| `maxBufferMs` | `50,000 ms` (50s) | `180,000 ms` (3 min) | Lets pauses & bandwidth bursts buffer up to 3 min ahead |
| `bufferForPlaybackMs` | `2,500 ms` (2.5s) | `3,500 ms` (3.5s) | Slightly stronger initial cushion without slow startup |
| `bufferForPlaybackAfterRebufferMs` | `5,000 ms` (5s) | `8,000 ms` (8s) | Prevents repeated play-stall-play micro-stutters after a stall |
| `targetBufferBytes` | Byte-limited | `C.LENGTH_UNSET` | Avoids cutting off high-bitrate 2K/4K streams early |
| `prioritizeTimeOverSizeThresholds` | `false` | `true` | Honors the `90s–180s` time target for 1440p/4K video |
| `backBufferDurationMs` | `0 ms` | `30,000 ms` (30s) | Keeps 30s behind playhead (`retainBackBufferFromKeyframe = true`) for instant rewinds |

---

## 4. Files Modified

- **`app/src/main/java/org/schabi/newpipe/player/ui/VideoPlayerUi.java`** — Per-layer seekbar tinting + unconditional `secondaryProgress` updates.
- **`app/src/main/java/org/schabi/newpipe/views/MarkableSeekBar.java`** — Canvas-based SponsorBlock marker drawing in `onDraw()` preserving native track height and buffer bar.
- **`app/src/main/java/org/schabi/newpipe/player/helper/LoadController.java`** — `90s–180s` forward buffer + `30s` back buffer + time-prioritized 2K/4K tuning.

---

## 5. Verification

- **Style & Compile Checks**: `.\gradlew.bat runCheckstyle compileDebugJavaWithJavac` passed.
- **Release Build & Device Test**: Built `arm64-v8a` release APK (`.\gradlew.bat runCheckstyle assembleRelease -x lintVitalRelease`), signed with `apksigner`, verified, installed on device via `adb install -r` (`Success`), and visually verified on both non-SponsorBlock and SponsorBlock videos.
