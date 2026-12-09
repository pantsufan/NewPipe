# Porting Fullscreen Screen Lock from PipePipe to NewPipe

This document explains how the fullscreen player screen lock feature was located in **PipePipe**, adapted to **NewPipe**'s player architecture, and verified.

---

## 1. Finding the Upstream Implementation in PipePipe

1. **Repository & Submodule Discovery**
   - The main `InfinityLoop1308/PipePipe` repository hosts the Android client code in a Git submodule: `InfinityLoop1308/PipePipeClient`.
   - Inspecting the commit history of `app/src/main/java/org/schabi/newpipe/player/PlayerControlsVisibilityController.kt` in `PipePipeClient` revealed two commits that implemented the feature:
     - `06c4164d54` — *feat: add lock button to fullscreen player that disables controls and gestures*
     - `bd9c3574ad` — *feat: lock screen button can be toggled in gesture settings*

2. **What PipePipe's Commits Changed**
   - Added `ic_lock.xml`, `ic_lock_open.xml`, and `background_rectangle_black_transparent.xml` drawables.
   - Added `lockButton` and `unlockButton` `AppCompatImageButton` views to `player.xml` outside `playbackControlRoot`.
   - Managed `isLocked` state, `hideUnlockButtonRunnable` (3-second auto-hide), and `lockButton` alpha animation in `PlayerControlsVisibilityController.kt`.
   - Wired button clicks in `PlayerClickController.kt` (returning early so `manageControlsAfterOnClick` would not re-show controls).
   - Reset lock state when exiting fullscreen and hid `lockButton` when not in fullscreen video mode in `PlayerUiModeController.kt`.
   - Intercepted touch events in `BasePlayerGestureListener.onTouch()` when `player.isScreenLocked` is `true`, showing the unlock button temporarily on `MotionEvent.ACTION_UP`.
   - Added a `lock_screen_button` preference (`SwitchPreferenceCompat`, default `true`) in `gesture_settings.xml`, `settings_keys.xml`, `strings.xml`, and `PlayerHelper.isLockScreenButtonEnabled()`.

---

## 2. Architectural Differences Between PipePipeClient and NewPipe

| Area | PipePipeClient | NewPipe (This Repo) | Adaptation Made |
| --- | --- | --- | --- |
| **Player UI & Visibility** | Split into `PlayerControlsVisibilityController`, `PlayerClickController`, `PlayerUiModeController` | Combined in `VideoPlayerUi` and `MainPlayerUi` | Added lock state, timers, and click handlers directly to `VideoPlayerUi`; fullscreen exit/visibility checks in `MainPlayerUi` |
| **Gesture Touch Dispatch** | `BasePlayerGestureListener.onTouch()` handles touch routing | `MainPlayerGestureListener.onTouch()` calls `super.onTouch()` but ignores its return value and handles `ACTION_DOWN`/`MOVE`/`UP` itself | Guarded **both** `BasePlayerGestureListener.onTouch()` and the top of `MainPlayerGestureListener.onTouch()` |
| **Gesture Settings XML** | Dedicated `res/xml/gesture_settings.xml` | Gesture preferences live under `Settings > Video and audio > Player behavior` (`res/xml/video_audio_settings.xml`) | Placed `SwitchPreferenceCompat` for `lock_screen_button_key` in `video_audio_settings.xml` |
| **Unlock Auto-Hide Timer** | Uses `controlsVisibilityHandler` | `VideoPlayerUi.hideControls()` calls `controlsVisibilityHandler.removeCallbacksAndMessages(null)` | Posted/removed `hideUnlockButtonRunnable` directly on `binding.unlockButton` so `hideControls()` cannot cancel the unlock auto-hide timer |

---

## 3. Detailed Implementation Guide

### 3.1 Drawables & Layout

1. **Drawables**
   - `app/src/main/res/drawable/ic_lock.xml` — Material lock vector icon tinted with `@color/defaultIconTint`.
   - `app/src/main/res/drawable/ic_lock_open.xml` — Material open-lock vector icon tinted with `@color/defaultIconTint`.
   - `app/src/main/res/drawable/background_rectangle_black_transparent.xml` — Rounded rectangle (`5dp` corner radius) with `#64000000` fill.

2. **Player Layout (`app/src/main/res/layout/player.xml`)**
   - Added `lockButton` and `unlockButton` (`48dp × 48dp`, `layout_alignParentStart="true"`, `layout_centerVertical="true"`, `layout_marginStart="32dp"`, `visibility="gone"`) at the end of the root `RelativeLayout`, outside `playbackControlRoot`.
   - Keeping them outside `playbackControlRoot` ensures `unlockButton` can be shown independently while `playbackControlRoot` and its shadows remain hidden.

### 3.2 Player UI State & Lifecycle

1. **`VideoPlayerUi.java` (`app/src/main/java/org/schabi/newpipe/player/ui/VideoPlayerUi.java`)**
   - **Fields**:
     - `UNLOCK_BUTTON_HIDE_MS = 3000` (3 seconds).
     - `isLocked` boolean tracking the active screen-lock state.
     - `hideUnlockButtonRunnable` setting `binding.unlockButton.setVisibility(View.GONE)`.
   - **Methods**:
     - `isScreenLocked()` — returns `isLocked`.
     - `setLocked(final boolean locked)` — updates `isLocked`, cancels pending `hideUnlockButtonRunnable` callbacks on `binding.unlockButton`, and either hides all controls immediately (`hideControls(0L, 0L)`) + calls `showUnlockButtonTemporarily()` when locking, or hides `unlockButton` + calls `showControlsThenHide()` when unlocking.
     - `showUnlockButtonTemporarily()` — makes `binding.unlockButton` visible and posts `hideUnlockButtonRunnable` with a `3000ms` delay.
   - **Click & Touch Listeners (`initListeners` / `destroyListeners`)**:
     - `binding.lockButton.setOnClickListener(v -> setLocked(true))`
     - `binding.unlockButton.setOnClickListener(v -> setLocked(false))`
     - Attached a shared `OnTouchListener` on both `lockButton` and `unlockButton` that calls `v.getParent().requestDisallowInterceptTouchEvent(isFullscreen())` on `ACTION_DOWN`/`ACTION_MOVE` (and resets it to `false` on `ACTION_UP`/`ACTION_CANCEL`) while returning `false`, preventing vertical swipes on the lock/unlock icons from being intercepted by the ancestor `BottomSheetBehavior` in fullscreen.
     - Both click/touch listeners and `binding.unlockButton.removeCallbacks(hideUnlockButtonRunnable)` are cleared in `destroyListeners()`.
     - **Important**: `lockButton` and `unlockButton` do **not** use `makeOnClickListener(...)`, because `makeOnClickListener` animates `playbackControlRoot` back to visible after running its `Runnable`.
   - **Guards**:
     - `showControlsThenHide()`, `showControls(final long duration)`, and `makeOnClickListener(...)` return early if `isLocked` is `true`.
   - **Lock Button Visibility (`showHideShadow`)**:
     - Animates `binding.lockButton` alpha alongside the control shadows only when:
       `show && !isLocked && isFullscreen() && player.videoPlayerSelected() && PlayerHelper.isLockScreenButtonEnabled(context)`

2. **`MainPlayerUi.java` (`app/src/main/java/org/schabi/newpipe/player/ui/MainPlayerUi.java`)**
   - In `toggleFullscreen()`: when exiting fullscreen (`!isFullscreen`), calls `setLocked(false)` so the player never remains locked in portrait/non-fullscreen mode.
   - In `setupScreenRotationButton()`: hides `binding.lockButton` (`View.GONE`) whenever `!player.videoPlayerSelected() || !isFullscreen`.

### 3.3 Touch & Gesture Interception

1. **`BasePlayerGestureListener.kt` (`app/src/main/java/org/schabi/newpipe/player/gesture/BasePlayerGestureListener.kt`)**
   - At the start of `onTouch(v: View, event: MotionEvent)`:
     ```kotlin
     if (playerUi.isScreenLocked) {
         if (event.actionMasked == MotionEvent.ACTION_UP) {
             playerUi.showUnlockButtonTemporarily()
         }
         return true
     }
     ```
   - Returning `true` consumes `ACTION_DOWN`, `ACTION_MOVE`, and `ACTION_UP` without forwarding events to `playerUi.gestureDetector`, disabling single-tap controls, double-tap seek/play-pause, swipe-seek, brightness, and volume gestures.

2. **`MainPlayerGestureListener.kt` (`app/src/main/java/org/schabi/newpipe/player/gesture/MainPlayerGestureListener.kt`)**
   - Added an early guard at the top of `onTouch(v: View, event: MotionEvent)` that still prevents `CustomBottomSheetBehavior` in `CoordinatorLayout` from intercepting vertical swipes in fullscreen:
     ```kotlin
     if (playerUi.isScreenLocked) {
         when (event.actionMasked) {
             MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                 v.parent?.requestDisallowInterceptTouchEvent(playerUi.isFullscreen)

             MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                 v.parent?.requestDisallowInterceptTouchEvent(false)
         }
         return super.onTouch(v, event)
     }
     ```
   - Without `requestDisallowInterceptTouchEvent(playerUi.isFullscreen)` on `ACTION_DOWN` and `ACTION_MOVE`, swiping up/down while locked allowed `CustomBottomSheetBehavior` to drag the `VideoDetailFragment` bottom sheet down and reveal the toolbar/mini-player overlay.
   - Without the early return, `MainPlayerGestureListener.onTouch()` would continue to `onScrollEnd()` and return `false` on `ACTION_UP`.

### 3.4 Settings & Preferences

- **`app/src/main/res/values/settings_keys.xml`**: Added `lock_screen_button_key` (`"lock_screen_button"`).
- **`app/src/main/res/values/strings.xml`**: Added `player_lock`, `player_unlock`, `lock_screen_button_title`, and `lock_screen_button_summary`.
- **`app/src/main/res/xml/video_audio_settings.xml`**: Added a `SwitchPreferenceCompat` for `lock_screen_button_key` (default `true`) under the Player Behavior category.
- **`app/src/main/java/org/schabi/newpipe/player/helper/PlayerHelper.java`**: Added `isLockScreenButtonEnabled(@NonNull final Context context)`.

---

## 4. Verification

- **Code style & static checks**: `:app:formatKtlint`, `:app:runKtlint`, and `:app:runCheckstyle` all passed during `.\gradlew.bat assembleDebug`.
- **Release build & signing**:
  - `.\gradlew.bat assembleRelease -x lintVitalRelease` built the `arm64-v8a` release APK (`abiFilters += "arm64-v8a"` in `app/build.gradle.kts`, `applicationId = "org.schabi.newpipe.custom"`).
  - Aligned with `zipalign`, signed with `apksigner`, verified with `apksigner verify --print-certs`, and installed on device via `adb install -r`.
