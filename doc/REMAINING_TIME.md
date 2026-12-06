# Remaining Time Timestamp (`fork`)

This document describes the **Remaining Time** player timestamp feature on `fork`.

---

## 1. What Was Built

1. **Clickable Remaining Time Timestamp (`playbackEndTime`)**
   - The right-side player timestamp displays remaining playback time (`-MM:SS` or `-H:MM:SS`) by default, **adjusted in real time for the active playback speed** (`(duration - progress) / speed`).
   - Changing playback speed (`onPlaybackParametersChanged`) updates the remaining timestamp immediately.
   - Tapping the timestamp directly in the player toggles between **remaining time** (`-MM:SS`) and **total duration** (`MM:SS`).
   - Seeking or scrubbing the seekbar updates the remaining time live.
2. **Settings Toggle (`show_remaining_time_key`)**
   - Added **Show remaining time** (default `true`) under **Settings > Video and Audio**.
   - Tapping the timestamp in the player and toggling the preference in Settings both read/write the same `SharedPreferences` key (`show_remaining_time_key`), keeping them synchronized automatically.

---

## 2. Architecture & Flow

```mermaid
flowchart TD
    A["VideoPlayerUi: progress / seekbar / speed change / click"] --> B{"show_remaining_time_key enabled?"}
    B -- Yes --> C["remainingMs = round(max(0, lastDurationMs - lastProgressMs) / playbackSpeed)"]
    C --> D["playbackEndTime.setText('-' + getTimeString(remainingMs))"]
    B -- No --> E["playbackEndTime.setText(getTimeString(lastDurationMs))"]
    F["Tap playbackEndTime"] --> G["Flip show_remaining_time_key in SharedPreferences"]
    G --> H["updateEndTimeText() + showControlsThenHide()"]
```

---

## 3. Files Added & Modified

- **`app/src/main/res/layout/player.xml`** — Made `playbackEndTime` clickable/focusable with `?attr/selectableItemBackgroundBorderless` and `4dp` horizontal padding.
- **`app/src/main/java/org/schabi/newpipe/player/ui/VideoPlayerUi.java`** — Tracked `lastDurationMs` / `lastProgressMs`, added `isShowRemainingTimeEnabled()`, `toggleRemainingTime()`, and `updateEndTimeText()` (with `player.getPlaybackSpeed()` scaling), and hooked them into `initListeners()`, `updatePlayBackElementsCurrentDuration()`, `setVideoDurationToControls()`, `onProgressChanged()`, `onStopTrackingTouch()`, and `onPlaybackParametersChanged()`.
- **`app/src/main/res/xml/video_audio_settings.xml`**, **`settings_keys.xml`**, **`strings.xml`** — Added `show_remaining_time_key` (`Show remaining time`, default `true`).

---

## 4. Verification

- **Style & Compile Checks**: `.\gradlew.bat runKtlint runCheckstyle compileDebugKotlin compileDebugJavaWithJavac` passed.
- **Release Build & Install**: Built `arm64-v8a` release APK (`.\gradlew.bat assembleRelease -x lintVitalRelease`), signed with `apksigner`, verified, and installed on device via `adb install -r` (`Success`).
