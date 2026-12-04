# Porting Pin Video to Top from PipePipe to NewPipe

This document provides an in-depth guide to how **Pin video to top** was located in **PipePipe**, adapted to **NewPipe**'s `VideoDetailFragment`, debugged through Checkstyle and Java compilation, and verified on device.

---

## 1. Finding the Upstream Implementation in PipePipe

1. **Settings & Source Discovery in `InfinityLoop1308/PipePipeClient`**
   - Searching `settings_keys.xml` and `strings.xml` located `pin_video_to_top_key`, `pin_video_to_top_title`, and `pin_video_to_top_summary` in `app/src/main/res/xml/appearance_settings.xml` (default `true`).
   - Searching the codebase and commit history for `fragment_video_detail.xml` revealed:
     - Commit `7626baf3a9` (*migrate comment inner scroll to pin player to top*)
     - `DetailPlayerViewHost.kt` (`updateStickyPlayerMode()`, `moveThumbnailTo()`, `updateStickyPlayerLayout()`)
     - `res/layout/fragment_video_detail.xml` and `res/layout-large-land/fragment_video_detail.xml` (`detail_thumbnail_container` and `sticky_player_container`)

2. **How PipePipe Implements Sticky/Pinned Video**
   - In portrait mode on phones, `detail_thumbnail_root_layout` is moved out of the scrolling `AppBarLayout` (`detail_thumbnail_container`) into a fixed `sticky_player_container` at the top of the root `FrameLayout` (`video_item_detail`).
   - `detail_main_content`'s `topMargin` is set to the player/thumbnail height so the scrollable content (title, channel, description/comments/related tabs) starts cleanly below the pinned player.
   - In landscape or on tablets (where `detail_main_content` uses `LinearLayout` rather than `FrameLayout.LayoutParams`), `detail_thumbnail_root_layout` stays inside `detail_thumbnail_container` and `topMargin` is `0`.

---

## 2. Adaptation to NewPipe

| Area | PipePipeClient | NewPipe (This Repo) | Adaptation Made |
| --- | --- | --- | --- |
| **Detail Host** | Extracted into `DetailPlayerViewHost.kt` | Managed directly in `VideoDetailFragment.java` | Added `stickyPlayerEnabled`, `updateStickyPlayerMode()`, `moveThumbnailTo()`, and `updateStickyPlayerLayout()` to `VideoDetailFragment.java` |
| **Thumbnail Layout** | Separate `video_detail_thumbnail.xml` `<include>` | `detail_thumbnail_root_layout` inline in `fragment_video_detail.xml` and `layout-large-land/fragment_video_detail.xml` | Wrapped the inline `detail_thumbnail_root_layout` with `detail_thumbnail_container` in both layouts |
| **Portrait Fullscreen Guard** | Checks `pin_video_to_top_key && !DeviceUtils.isLandscape(context)` | Vertical videos can enter fullscreen in portrait | Added `&& !isFullscreen()` to `stickyPlayerEnabled` so fullscreen video in portrait is never pushed down by `topMargin` |

---

## 3. Files Added & Modified

- **Layouts**:
  - `app/src/main/res/layout/fragment_video_detail.xml`:
    - Wrapped `detail_thumbnail_root_layout` in `detail_thumbnail_container` (moving `app:layout_collapseMode="parallax"` to `detail_thumbnail_container`).
    - Added `sticky_player_container` (`FrameLayout`, `visibility="gone"`) inside `video_item_detail` above `overlay_layout`.
  - `app/src/main/res/layout-large-land/fragment_video_detail.xml`:
    - Applied the same `detail_thumbnail_container` wrapper and `sticky_player_container` view so `VideoDetailBinding` exposes both fields uniformly across configurations.
- **Settings & Resources**:
  - `app/src/main/res/values/settings_keys.xml`: Added `pin_video_to_top_key`.
  - `app/src/main/res/values/strings.xml`: Added `pin_video_to_top_title` and `pin_video_to_top_summary`.
  - `app/src/main/res/xml/appearance_settings.xml`: Added `SwitchPreferenceCompat` (`defaultValue="true"`) for `pin_video_to_top_key`.
- **Logic (`app/src/main/java/org/schabi/newpipe/fragments/detail/VideoDetailFragment.java`)**:
  - `updateStickyPlayerMode()`: Evaluates `pin_video_to_top_key && !DeviceUtils.isLandscape(activity) && !isFullscreen()`, moves `detailThumbnailRootLayout` between `stickyPlayerContainer` and `detailThumbnailContainer`, toggles `stickyPlayerContainer` visibility, and calls `updateStickyPlayerLayout()`.
  - `moveThumbnailTo(ViewGroup)`: Detaches `detailThumbnailRootLayout` from its current parent and attaches it to the target container if needed.
  - `updateStickyPlayerLayout(int)`: Sets `stickyPlayerContainer` height and updates `detailMainContent`'s `topMargin` when `detailMainContent.getLayoutParams() instanceof FrameLayout.LayoutParams`.
  - Hooked into `initViews()`, `onResume()`, `onFullscreenStateChanged()`, `setHeightThumbnail()`, and `preferenceChangeListener`.

---

## 4. Issues Encountered & Fixes

1. **Missing `@param` Javadoc Tag**
   - *Symptom*: `:app:runCheckstyle` failed on `VideoDetailFragment.java` (`Expected @param tag for 'playerHeight'`).
   - *Fix*: Added `@param playerHeight the current height of the player/thumbnail view in pixels` to `updateStickyPlayerLayout(final int playerHeight)`.

2. **Java Illegal Forward Reference in `preferenceChangeListener`**
   - *Symptom*: `compileDebugJavaWithJavac` failed with `error: illegal forward reference` for `binding != null` inside `preferenceChangeListener`, because `binding` is declared later in `VideoDetailFragment.java`.
   - *Fix*: Removed `&& binding != null` from the `preferenceChangeListener` lambda, relying on the `if (binding == null) { return; }` guard already inside `updateStickyPlayerMode()`.

---

## 5. Verification & Release Output

- **Debug & Static Checks**: `.\gradlew.bat assembleDebug` passed (`:app:formatKtlint`, `:app:runKtlint`, `:app:runCheckstyle`, `:app:compileDebugKotlin`, `:app:compileDebugJavaWithJavac`, and `:app:assembleDebug`).
- **Release APK**:
  - Built `arm64-v8a` release APK via `.\gradlew.bat assembleRelease -x lintVitalRelease`.
  - Aligned with `zipalign`, signed with `apksigner` using `C:\Users\Joro\.android\newpipe-custom-release.jks`, verified with `apksigner verify --print-certs`, and installed on device via `adb install -r` (`Success`).
