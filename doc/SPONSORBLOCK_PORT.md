# Porting SponsorBlock from PipePipe to NewPipe

This document provides an in-depth guide to how **SponsorBlock** was located in **PipePipe**, adapted to **NewPipe**'s architecture, debugged through build and static-analysis checks, and packaged as a signed `arm64-v8a` release APK.

---

## 1. Finding the Upstream Implementation in PipePipe

1. **Repository & Submodule Structure**
   - `InfinityLoop1308/PipePipe` splits its codebase across two main submodules:
     - `InfinityLoop1308/PipePipeExtractor` — extraction models and SponsorBlock HTTP API calls.
     - `InfinityLoop1308/PipePipeClient` — Android app UI, player controller, seekbar markers, and settings.
   - Searching both trees for `sponsorblock` / `markable` located all upstream files:
     - **Extractor (`PipePipeExtractor`)**:
       - `SponsorBlockAction.java`
       - `SponsorBlockApiSettings.java`
       - `SponsorBlockCategory.java`
       - `SponsorBlockExtractorHelper.java`
       - `SponsorBlockSegment.java`
     - **Client (`PipePipeClient`)**:
       - `player/SponsorBlockController.kt`
       - `util/SponsorBlockHelper.java`, `SponsorBlockMode.java`, `SponsorBlockSecondaryMode.java`, `TimeUtils.java`
       - `views/MarkableSeekBar.java`, `SeekBarMarker.java`, `FocusAwareSeekBar.java`
       - `fragments/detail/DetailSponsorBlock.kt`
       - `fragments/list/sponsorblock/SponsorBlockFragment.java`, `SponsorBlockFragmentListener.java`, `SponsorBlockSegmentListAdapter.java`, `SponsorBlockSegmentListAdapterListener.java`
       - `settings/SponsorBlockSettingsFragment.java`, `SponsorBlockCategoriesSettingsFragment.java`, `settings/custom/SponsorBlockApiUrlPreference.java`, `EditColorPreference.java`
       - `local/sponsorblock/SponsorBlockDataManager.java` (inspected and found to be stubbed out with commented-out Room DAO calls, meaning no Room database table or migration was required)

2. **How PipePipe Hooks SponsorBlock Into Playback & Detail UI**
   - **Seekbar markers**: `FocusAwareSeekBar` extends `MarkableSeekBar`, which layers tinted `abc_scrubber_primary_mtrl_alpha` drawables over the seekbar track.
   - **Auto/manual skipping**: `PlayerProgressController` invokes `sponsorBlockController.onProgress(...)` on each progress tick; `SponsorBlockController` checks category modes (`Automatic`, `Manual`, `Highlight Only`, `Disabled`), handles the 5-second un-skip window (`UNSKIP_WINDOW_MILLIS`), toggles `skipButton` / `unskipButton`, and seeks using `SeekParameters.EXACT` to avoid skip loops.
   - **Video detail tab**: `VideoDetailFragment` hosts `DetailSponsorBlock` as a `SponsorBlockFragmentListener`, wiring the SponsorBlock tab's segment list, start/end marking, pending segment submission, and timestamp seeking to the active `Player`.

---

## 2. Architectural Differences & Adaptations for NewPipe

| Area | PipePipe | NewPipe (This Repo) | Adaptation Made |
| --- | --- | --- | --- |
| **Segment Storage (`StreamInfo`)** | `StreamInfo` in `PipePipeExtractor` stores `sponsorBlockSegments` directly | Upstream `NewPipeExtractor` `StreamInfo` has no SponsorBlock fields | Added `SponsorBlockSegmentCache` (`ConcurrentHashMap` keyed by `serviceId:videoId`) and async `SponsorBlockHelper.fetchSegmentsIfNeeded()` |
| **API Client & Exceptions** | Uses `AntiBotException`, `BilibiliService`, `Utils.toSha256()`, `RandomStringFromAlphabetGenerator` | Uses `ReCaptchaException`, `ServiceList.YouTube`, standard Java `MessageDigest` / `SecureRandom` | Adapted `SponsorBlockExtractorHelper` to `NewPipe.getDownloader()`, `ReCaptchaException`, and `MessageDigest` (`SHA-256`); generated 32-char `userId` via `SecureRandom` in `SponsorBlockHelper` |
| **Player Architecture** | Split into `PlayerProgressController`, `PlayerMetadataController`, `PlayerClickController`; `player.binding` & `player.simpleExoPlayer` | Monolithic `Player.java` + `VideoPlayerUi.java` (`player.UIs().get(VideoPlayerUi.class)` owns `PlayerBinding`) | Integrated progress/metadata hooks in `Player.java`; wired `skipButton`, `unskipButton`, seekbar rewind reset, and `onMetadataChanged` in `VideoPlayerUi.java`; resolved `PlayerBinding` via `UIs()` in `SponsorBlockController.kt` |
| **ExoPlayer Package** | Uses `com.google.android.exoplayer2.SeekParameters` | Also uses `com.google.android.exoplayer2` | Imported `com.google.android.exoplayer2.SeekParameters` in `SponsorBlockController.kt` |
| **Fragment Base Class** | `SponsorBlockFragment` extends `StateSaverFragment` | NewPipe has `BaseFragment` + `StateSaver.WriteRead` | Changed `SponsorBlockFragment` to extend `BaseFragment` and implement `StateSaver.WriteRead` |
| **Settings Discovery** | Registers preference screens in `SettingsResourceRegistry` | Same pattern via `BasePreferenceFragment` | Registered `SponsorBlockSettingsFragment` and `SponsorBlockCategoriesSettingsFragment` in `SettingsResourceRegistry.java` and added entry in `main_settings.xml` |

---

## 3. Files Added & Modified

### 3.1 Extractor Models, Cache & Utilities
- `app/src/main/java/org/schabi/newpipe/extractor/sponsorblock/`:
  - `SponsorBlockAction.java`, `SponsorBlockApiSettings.java`, `SponsorBlockCategory.java`, `SponsorBlockSegment.java`
  - `SponsorBlockExtractorHelper.java` — queries `skipSegments/<sha256_prefix>`, submits segments, and submits segment votes via `NewPipe.getDownloader()`.
  - `SponsorBlockSegmentCache.java` — thread-safe in-memory cache (`getSegments`, `setSegments`, `addSegment`, `removeSegment`).
- `app/src/main/java/org/schabi/newpipe/util/`:
  - `SponsorBlockHelper.java` — category colors, friendly names, skip toast messages, `getUserId`, `markSegments`, `getSkippingMode`, `getSecondaryMode`, `getApiUrl`, `getApiSettings`, `fetchSegmentsIfNeeded`.
  - `SponsorBlockMode.java`, `SponsorBlockSecondaryMode.java`, `TimeUtils.java`.

### 3.2 Views, Player & Detail Integration
- `app/src/main/java/org/schabi/newpipe/views/`:
  - `MarkableSeekBar.java`, `SeekBarMarker.java`
  - `FocusAwareSeekBar.java` — updated superclass from `AppCompatSeekBar` to `MarkableSeekBar`.
- `app/src/main/java/org/schabi/newpipe/player/`:
  - `SponsorBlockController.kt` — owns skipping state, graced rewind handling, manual skip/unskip button visibility, and seekbar marking.
  - `Player.java` — instantiates and destroys `SponsorBlockController`, forwards progress updates (`triggerProgressUpdate(isRewind, isGracedRewind, bypassSecondaryMode, isUnSkip)`), exposes `getSponsorBlockMode()` / `setSponsorBlockMode()` / `onMarkSeekbarRequested()` / `onNonGracedRewind()`, and asynchronously fetches SponsorBlock segments in `updateMetadataWith()`.
  - `ui/VideoPlayerUi.java` — wires `skipButton` and `unskipButton` click listeners, calls `player.onNonGracedRewind()` on manual seekbar rewind in `onStopTrackingTouch()`, and calls `player.onMarkSeekbarRequested(info)` in `onMetadataChanged()`.
- `app/src/main/java/org/schabi/newpipe/fragments/detail/`:
  - `DetailSponsorBlock.kt` — bridges `SponsorBlockFragment` with `Player` and `SponsorBlockSegmentCache`.
  - `VideoDetailFragment.java` — adds the `SPONSOR_BLOCK_TAB_TAG` tab for YouTube when SponsorBlock is enabled, attaches `DetailSponsorBlock` as listener, asynchronously fetches segments on `updateTabs()`, and forwards `onProgressUpdate()` / `onMetadataUpdate()` / `onDestroy()`.
- `app/src/main/java/org/schabi/newpipe/fragments/list/sponsorblock/`:
  - `SponsorBlockFragment.java`, `SponsorBlockFragmentListener.java`, `SponsorBlockSegmentListAdapter.java`, `SponsorBlockSegmentListAdapterListener.java`.

### 3.3 Settings & Resources
- `app/src/main/java/org/schabi/newpipe/settings/`:
  - `SponsorBlockSettingsFragment.java`, `SponsorBlockCategoriesSettingsFragment.java`, `SettingsResourceRegistry.java`
  - `custom/SponsorBlockApiUrlPreference.java`, `custom/EditColorPreference.java`
- `app/src/main/res/`:
  - **Drawables**: `ic_blocking.xml`, `ic_sponsor_block_disable.xml`, `ic_sponsor_block_enable.xml`, `ic_sponsor_block_exclude.xml`, `ic_chevron_right.xml`, `ic_chevron_left.xml`, `ic_upload.xml`, `ic_fast_forward.xml`
  - **Layouts**: `player.xml` (`unskipButton`, `skipButton`), `fragment_sponsor_block.xml`, `list_segments_item.xml`, `dialog_sponsor_block_api_url.xml`, `dialog_sponsor_block_api_url_help.xml`, `preference_edit_color.xml`
  - **XML**: `main_settings.xml`, `sponsor_block_settings.xml`, `sponsor_block_category_settings.xml`
  - **Values**: `colors.xml` (10 segment colors), `settings_keys.xml`, `strings.xml`, `donottranslate.xml`

---

## 4. Issues Encountered & Fixes

1. **Missing Secondary Layouts, Drawables & Strings**
   - *Symptom*: `processDebugResources` failed because `fragment_sponsor_block.xml`, `list_segments_item.xml`, and `EditColorPreference.java` referenced resources not yet copied.
   - *Fix*: Copied `list_segments_item.xml`, `preference_edit_color.xml`, the 4 missing icon drawables (`ic_chevron_right`, `ic_chevron_left`, `ic_upload`, `ic_fast_forward`), and added the 5 missing strings (`end`, `submit`, `description_skip_to_highlight`, `description_up_vote_segment`, `description_down_vote_segment`).

2. **Missing `TimeUtils` & `StateSaverFragment`**
   - *Symptom*: `kaptDebugKotlin` failed on `org.schabi.newpipe.util.TimeUtils.millisecondsToString` and `StateSaverFragment`.
   - *Fix*: Added `TimeUtils.java` and changed `SponsorBlockFragment` to extend `BaseFragment` and implement `StateSaver.WriteRead`.

3. **Checkstyle Violations (20 errors)**
   - *Symptom*: `:app:runCheckstyle` flagged unused/duplicate imports in `Player.java`, `SponsorBlockFragment.java`, and `MarkableSeekBar.java`, missing `final` modifiers on `onSaveInstanceState`/`onViewStateRestored`, lines exceeding 100 chars in `Player.java` and `SponsorBlockSegmentListAdapter.java`, and missing `@param`/`@return` Javadoc tags in `SponsorBlockHelper.java` and `SponsorBlockFragment.java`.
   - *Fix*: Cleaned up imports, wrapped long lines, added `final` parameters, and completed Javadoc tags.

4. **Java Compilation Fixes**
   - **`FocusAwareSeekBar.java`**: Restored `import android.widget.SeekBar;` (needed by `NestedListener` after changing the superclass to `MarkableSeekBar`).
   - **`MarkableSeekBar.java`**: Changed `R.drawable.abc_scrubber_primary_mtrl_alpha` to `androidx.appcompat.R.drawable.abc_scrubber_primary_mtrl_alpha`.
   - **`SponsorBlockHelper.java`**: `SponsorBlockApiSettings` has a no-arg constructor and public boolean fields, so `getApiSettings()` was updated to assign fields directly.
   - **`VideoDetailFragment.java`**: Replaced `SponsorBlockFragment.getInstance(info, sponsorBlock)` with `new SponsorBlockFragment(info)` + `sbFragment.setListener(sponsorBlock)`, and qualified `io.reactivex.rxjava3.core.Single.fromCallable(...)`.

5. **Release Lint JDK Version**
   - *Symptom*: `:app:lintVitalReportRelease` failed because the Gradle daemon runs on Java 17 while the project targets Java 21.
   - *Fix*: Built the release APK with `.\gradlew.bat assembleRelease -x lintVitalRelease`.

---

## 5. Verification & Release Output

- **Debug & Static Checks**: `.\gradlew.bat assembleDebug` passed (`:app:formatKtlint`, `:app:runKtlint`, `:app:runCheckstyle`, `:app:compileDebugKotlin`, `:app:compileDebugJavaWithJavac`, and `:app:assembleDebug` all succeeded).
- **Release APK**:
  - Built `arm64-v8a` release APK via `.\gradlew.bat assembleRelease -x lintVitalRelease`.
  - Aligned with `zipalign`, signed with `apksigner` using `C:\Users\Joro\.android\newpipe-custom-release.jks`, verified with `apksigner verify --print-certs`, and installed on device via `adb install -r`.
