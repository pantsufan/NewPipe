# Warm Colors (Blue-Light Filter) (`fork`)

This document describes the **Warm colors (less blue light)** video player feature on `fork`, inspired by Morphe's Video Effects warm filter and adapted to NewPipe for zero-lag playback.

---

## 1. What Was Built

- **Lightweight Warm Tint Overlay (`player.xml`)**:
  - Uses a non-interactive `View` (`warmColorsOverlay`, background `#1EFF8C00`, ~12% warm amber) aligned to `surfaceView`'s bounds (`layout_alignStart`/`Top`/`End`/`Bottom` to `@+id/surfaceView`) and placed beneath `surfaceForeground`.
  - Because it is aligned to `surfaceView` (which sizes itself to the video's aspect ratio), letterbox black bars stay pure black (`#000000`) while the video frame receives a warm blue-light-reducing tint.
- **Always-On `SurfaceView` (`VideoPlayerUi.java`)**:
  - ExoPlayer always renders to `ExpandableSurfaceView` (`SurfaceView`) regardless of whether **Warm colors** is ON or OFF.
  - `refreshVideoSurfaceMode()`, `setVideoSurfaceVisibility()`, and `setupVideoSurfaceIfNeeded()` simply call `updateWarmColorsOverlay()` to toggle `warmColorsOverlay`'s visibility without tearing down or recreating the video surface.
- **Ambient Mode Compatibility (`AmbientModeHelper.java`)**:
  - Since playback always uses `ExpandableSurfaceView`, Ambient Mode consistently uses `PixelCopy` on `SurfaceView`.
- **Settings Toggle**:
  - Added **Warm colors (less blue light)** (`warm_colors_key`, default `false`) under **Settings > Video and Audio**.

---

## 2. Why This Changed (From `TextureView` + `ColorMatrix` to `SurfaceView` Overlay)

The initial implementation switched ExoPlayer from `ExpandableSurfaceView` to `ExpandableTextureView` and applied a `ColorMatrixColorFilter` (`R = 1.0`, `G = 0.90`, `B = 0.68`) via `setLayerType(View.LAYER_TYPE_HARDWARE, paint)` when **Warm colors** was enabled.

During real-world video playback, that approach caused noticeable **performance drops / frame stutter**, especially at 1080p60 / 1440p / 4K and when combined with real-time Ambient Mode:
1. **`TextureView` loses hardware overlays:** `SurfaceView` passes decoded frames directly to Android's SurfaceFlinger hardware overlay (zero-copy). `TextureView` forces every frame through the app's UI/GPU rendering pipeline.
2. **Extra offscreen GPU pass:** `setLayerType(View.LAYER_TYPE_HARDWARE, paint)` with `ColorMatrixColorFilter` allocated an extra offscreen GPU layer and ran a per-pixel color matrix shader pass on every video frame.
3. **Surface teardown on toggle:** Switching between `SurfaceView` and `TextureView` required clearing and rebinding ExoPlayer's video surface when changing the setting.

Replacing it with a static translucent `warmColorsOverlay` `View` over `SurfaceView` lets Android's Hardware Composer blend a single-color quad in hardware at virtually **zero CPU/GPU cost**, keeping high-resolution and 60fps playback smooth. (The minor trade-off is that pure black pixels inside the video frame take on a slight warm tint instead of staying `#000000`.)

---

## 3. Architecture & Flow

```mermaid
flowchart TD
    A["Settings > Video and Audio: warm_colors_key"] --> B{"Enabled?"}
    C["ExoPlayer always renders to ExpandableSurfaceView (hardware overlay)"]
    B -- No --> D["warmColorsOverlay = GONE"]
    B -- Yes --> E["warmColorsOverlay = VISIBLE (#1EFF8C00 aligned to surfaceView)"]
    C --> F["AmbientModeHelper: PixelCopy.request(SurfaceView)"]
```

---

## 4. Files Modified

- **`app/src/main/res/layout/player.xml`** — Replaced `textureView` (`ExpandableTextureView`) with `warmColorsOverlay` (`#1EFF8C00`, aligned to `surfaceView`, `visibility="gone"` by default).
- **`app/src/main/java/org/schabi/newpipe/player/ui/VideoPlayerUi.java`** — Removed `TextureView` switching (`usingTextureView`, `setVideoTextureView`, `clearVideoTextureView`); added `updateWarmColorsOverlay()` and kept `getActiveVideoView()` returning `binding.surfaceView`.
- **`app/src/main/java/org/schabi/newpipe/player/ui/PopupPlayerUi.java`** & **`VideoDetailFragment.java`** — Removed `textureView.setHeights(...)` calls; kept `refreshVideoSurfaceMode()` on `onResume()` to toggle the overlay live.
- **`app/src/main/res/xml/video_audio_settings.xml`**, **`settings_keys.xml`**, **`strings.xml`** — `warm_colors_key` (`Warm colors (less blue light)`).

*(Note: `ExpandableTextureView.java` remains unused in the tree and `AmbientModeHelper.java` retains its `TextureView` branch as fallback.)*

---

## 5. Verification

- **Release Build & Install**: Built release APK (`.\gradlew.bat assembleRelease -x lintVitalRelease` -> `BUILD SUCCESSFUL in 3m 17s`), signed with `apksigner`, verified, and installed via `adb install -r` (`Success`).
