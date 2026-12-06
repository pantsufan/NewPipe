# Real-Time Ambient Mode (`fork`)

This document is a detailed technical write-up of the **Real-Time Ambient Mode** feature built for this NewPipe fork: **what** it does, **why** it was inspired by YouTube's Ambient Mode, **how** the real-time frame sampling and gradient rendering pipeline works, **performance** characteristics, **issues fixed** during development, and **verification**.

---

## 1. What Was Built

A real-time, YouTube-style **Ambient Mode** for dark themes (Android 8.0+ / API 26+) that dynamically samples colors from the playing video and casts a smooth, living glow in two places:

- **Portrait Video Detail Header**: A soft top-to-bottom color gradient rendered behind the video title, channel info, and action buttons (`detail_content_root_layout`), scrolling away cleanly as `view_pager` (Next/Related/Comments) slides up over it.
- **Fullscreen Letterbox Sidebars**: A 3-band vertical gradient (top, middle, bottom of the video frame) rendered on the player root container (`playerBinding.getRoot()`) behind `ExpandableSurfaceView`, so wide-screen letterbox edges seamlessly extend the video's lighting.
- **Settings Toggle**: Added **Ambient mode** (`ambient_mode_key`, enabled by default) under **Settings > Appearance**.

---

## 2. Inspiration & Why Real-Time Sampling

YouTube's dark-mode **Ambient Mode** reduces harsh contrast between bright video frames and pure black/dark UI surfaces by bleeding the video's colors into the surrounding chrome.

Two approaches were considered:
1. **Static Thumbnail Glow**: Extracting colors once from `StreamInfo.getThumbnails()`. While cheap, it stays frozen even when scenes change dramatically.
2. **Real-Time `PixelCopy` Sampling (Chosen)**: Sampling a tiny downscaled frame directly from ExoPlayer's `SurfaceView` every `900ms` and smoothly crossfading between updates (`800ms`). This reacts naturally to scene cuts, dark intros, warm/cool lighting shifts, and landscape letterbox gradients—without touching `NewPipeExtractor` or switching `SurfaceView` to a heavier `TextureView`.

---

## 3. Architecture & Flowchart

```mermaid
flowchart TD
    A["VideoDetailFragment (Resumed + Playing + Dark Theme + Setting ON)"] --> B{"API >= 26 AND SurfaceView valid?"}
    B -- No --> Z["Stop sampling / keep black or fade out"]
    B -- Yes --> C["Every 900ms: PixelCopy.request(surfaceView, 16x9 Bitmap)"]
    C --> D{"PixelCopy.SUCCESS?"}
    D -- No --> C
    D -- Yes --> E["extractZoneColors(16x9 Bitmap)"]
    E --> F["Portrait color: bottom-weighted average + HSV clamp [0.25, 0.85]"]
    E --> G["Fullscreen colors: 3 vertical bands (Top, Mid, Bot) + HSV clamp [0.08, 0.92]"]
    F --> H["ValueAnimator (800ms) lerpColor -> applyGradientColor()"]
    G --> H
    H --> I{"isFullscreen()?"}
    I -- No --> J["Update GradientDrawable on detail_content_root_layout"]
    I -- Yes --> K["Update 3-stop GradientDrawable on playerBinding.getRoot()"]
```

---

## 4. How It Works

### 4.1 `AmbientModeHelper` (`app/src/main/java/org/schabi/newpipe/player/ui/AmbientModeHelper.java`)
- **Theme & API Guards (`isEnabled`)**:
  - Requires `Build.VERSION.SDK_INT >= Build.VERSION_CODES.O` (`PixelCopy` on `SurfaceView`).
  - Only activates in dark/black themes (`!ThemeHelper.isLightThemeSelected(context)`), matching YouTube's behavior.
  - Respects `ambient_mode_key` in `SharedPreferences` (default `true`).
- **Frame Capture (`captureNextFrame` / `requestPixelCopy`)**:
  - Uses a single reused `16×9` `ARGB_8888` `Bitmap` (`144` pixels total).
  - Guarded by `isCopyPending` so overlapping `PixelCopy` requests are never queued.
  - Wraps `PixelCopy.request` in a `try/catch (IllegalArgumentException)` in case the surface is torn down mid-frame.
- **Color Extraction (`extractZoneColors` / `sampleBandColor`)**:
  - **Portrait (`detail_content_root_layout`)**: Weights the bottom half of the frame `2×` higher than the top half so the glow directly below the player matches the bottom edge of the video. Boosts saturation by `1.45×` (when `S > 0.06`) and clamps brightness (`V`) to `[0.25, 0.85]` so white text remains crisp and dark scenes keep a subtle glow.
  - **Fullscreen (`playerBinding.getRoot()`)**: Splits the `16×9` frame into **3 horizontal bands** (top, middle, bottom), boosts saturation by `1.55×`, clamps `V` to `[0.08, 0.92]`, and scales over black at `FULLSCREEN_BAR_INTENSITY = 0.65f` so dark ceilings stay dark while bright desks/skies glow naturally into the sidebars.
- **Smooth Crossfading (`transitionToColor` / `lerpColor`)**:
  - Interpolates `currentBaseColor` and all 3 fullscreen band colors over `800ms` with `DecelerateInterpolator`, preventing jarring flashes on rapid scene cuts.
- **Lifecycle Integration (`VideoDetailFragment.java`)**:
  - Attached in `initViews(...)` and updated on `onResume()`, `onPause()`, `onPlayerConnected()`, `onPlaybackUpdate()`, and `onFullscreenStateChanged()`.
  - `resetGlow()` fades the gradient back to transparent on `onPlayerDisconnected()` and `onServiceStopped()`.
  - `release()` cancels animators, removes handler callbacks, and recycles the `16×9` bitmap in `onDestroyView()`.

---

## 5. Performance & Battery Considerations

- **Tiny Readback**: `16×9` (`576` bytes) is read once every `900ms` (~1.1 Hz), avoiding heavy GPU readbacks or per-frame blur shaders.
- **Zero Per-Frame Allocations**: Reuses a single `Bitmap`, `int[]` color arrays, `float[]` HSV scratch array, and two `GradientDrawable` instances.
- **Automatic Pause**: Stops polling immediately when paused, backgrounded, in popup/audio mode, in light theme, or when the view is destroyed.
- **No `TextureView` Penalty**: Keeps ExoPlayer on hardware-friendly `SurfaceView` (`ExpandableSurfaceView`).

---

## 6. Issues Encountered & Fixes

1. **Glow Hidden Behind Sticky Player (`Pin video to top`)**
   - *Symptom*: Initially placing a backdrop view behind `CoordinatorLayout` caused the opaque `stickyPlayerContainer` to cover the brightest top half of the gradient.
   - *Fix*: Applied the portrait `GradientDrawable` directly to `detail_content_root_layout` (which starts immediately below the player) and gave `view_pager` `android:background="?attr/windowBackground"` so scrolling comments/related lists slide cleanly over it.
2. **Missing Glow in Fullscreen Mode**
   - *Symptom*: Ambient glow only appeared in portrait and left fullscreen sidebars pure black.
   - *Fix*: Removed the `!isFullscreen()` sampling restriction and added `fullscreenBackdropSupplier` targeting `playerBinding.getRoot()` behind `ExpandableSurfaceView`.
3. **Dull / Flat Fullscreen Sidebars**
   - *Symptom*: Averaging the entire frame into one dim color (`0.38f` intensity) made letterbox bars look muddy when the top and bottom of a scene had different brightness/colors.
   - *Fix*: Replaced the single flat color with a **3-stop vertical gradient** (top, middle, bottom bands) at `0.65f` intensity.
4. **Checkstyle Spacing Violation**
   - *Fix*: Removed spaces inside array initializer braces in `extractZoneColors()` (`NoWhitespaceAfter`).

---

## 7. Files Added & Modified

- **`app/src/main/java/org/schabi/newpipe/player/ui/AmbientModeHelper.java`** — Real-time `PixelCopy` sampler, 3-band HSV color extractor, smooth `ValueAnimator` crossfader, and portrait + fullscreen gradient renderer.
- **`app/src/main/java/org/schabi/newpipe/fragments/detail/VideoDetailFragment.java`** — Lifecycle hooks (`attach`, `updateState`, `resetGlow`, `release`).
- **`app/src/main/res/layout/fragment_video_detail.xml`** — Added `android:background="?attr/windowBackground"` to `view_pager`.
- **`app/src/main/res/xml/appearance_settings.xml`**, **`settings_keys.xml`**, **`strings.xml`** — Added **Ambient mode** (`ambient_mode_key`) toggle under **Settings > Appearance**.

---

## 8. Verification

- **Style & Compile Checks**: `.\gradlew.bat runKtlint runCheckstyle compileDebugKotlin compileDebugJavaWithJavac` passed.
- **Release Build & Device Test**: Built `arm64-v8a` release APK (`.\gradlew.bat runCheckstyle assembleRelease -x lintVitalRelease`), signed with `apksigner`, verified, installed on device via `adb install -r` (`Success`), and visually verified in both portrait and fullscreen modes.
