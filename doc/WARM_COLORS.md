# Warm Colors (Blue-Light Filter) (`fork`)

This document describes the **Warm colors (less blue light)** video player feature on `fork`, inspired by Morphe's Video Effects warm filter and adapted cleanly to NewPipe without heavy OpenGL shader overhead.

---

## 1. What Was Built

- **Warm Colors Video Filter (`ExpandableTextureView.java`)**:
  - Applies a hardware-accelerated `ColorMatrixColorFilter` (`R = 1.0`, `G = 0.90`, `B = 0.68`) on a `TextureView` (`ExpandableTextureView`), reducing blue light while keeping pure blacks pure black (no washed-out orange haze).
  - Mirrors `ExpandableSurfaceView`'s aspect-ratio and `FIT`/`FILL`/`ZOOM` resize behavior.
- **Zero-Overhead Default (`VideoPlayerUi.java`)**:
  - Keeps ExoPlayer on `ExpandableSurfaceView` (`SurfaceView`) when **Warm colors** is OFF.
  - Dynamically switches to `ExpandableTextureView` when **Warm colors** is ON (and supports live switching when returning from Settings).
- **Ambient Mode Support (`AmbientModeHelper.java`)**:
  - Samples frames via `TextureView.getBitmap(sampleBitmap)` when `ExpandableTextureView` is active, and via `PixelCopy` when `ExpandableSurfaceView` is active.
- **Settings Toggle**:
  - Added **Warm colors (less blue light)** (`warm_colors_key`, default `false`) under **Settings > Video and Audio**.

---

## 2. Architecture & Flow

```mermaid
flowchart TD
    A["Settings > Video and Audio: warm_colors_key"] --> B{"Enabled?"}
    B -- No --> C["Use ExpandableSurfaceView (zero overhead)"]
    B -- Yes --> D["Switch to ExpandableTextureView + ColorMatrix (R=1.0, G=0.90, B=0.68)"]
    C --> E["AmbientModeHelper: PixelCopy.request(SurfaceView)"]
    D --> F["AmbientModeHelper: TextureView.getBitmap(16x9)"]
```

---

## 3. Files Added & Modified

- **`app/src/main/java/org/schabi/newpipe/views/ExpandableTextureView.java`** — `TextureView` with aspect-ratio resize modes and `setWarmColorsEnabled(boolean)` `ColorMatrixColorFilter`.
- **`app/src/main/res/layout/player.xml`** — Added `textureView` (`ExpandableTextureView`, `visibility="gone"` by default).
- **`app/src/main/java/org/schabi/newpipe/player/ui/VideoPlayerUi.java`** — Added `isWarmColorsEnabled()`, `setVideoSurfaceVisibility()`, `getActiveVideoView()`, `refreshVideoSurfaceMode()`, and `TextureView` binding in `setupVideoSurfaceIfNeeded()` / `clearVideoSurface()`.
- **`app/src/main/java/org/schabi/newpipe/player/ui/PopupPlayerUi.java`** & **`VideoDetailFragment.java`** — Synced `setHeights()`, active video view supplier for Ambient Mode, and live refresh on `onResume()`.
- **`app/src/main/java/org/schabi/newpipe/player/ui/AmbientModeHelper.java`** — Added `TextureView.getBitmap()` sampling path alongside `SurfaceView` `PixelCopy`.
- **`app/src/main/res/xml/video_audio_settings.xml`**, **`settings_keys.xml`**, **`strings.xml`** — Added `warm_colors_key` (`Warm colors (less blue light)`).

---

## 4. Verification

- **Style & Compile Checks**: `.\gradlew.bat runKtlint runCheckstyle compileDebugKotlin compileDebugJavaWithJavac` passed (`BUILD SUCCESSFUL in 1m 4s`).
- **Release Build & Install**: Built `arm64-v8a` release APK (`.\gradlew.bat assembleRelease -x lintVitalRelease`), signed with `apksigner`, verified, and installed via `adb install -r` (`Success`).
