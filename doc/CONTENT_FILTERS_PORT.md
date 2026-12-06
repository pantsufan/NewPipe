# Porting Content Filters (Short Videos, Paid Content, Upcoming Items, Channel Blocking) from PipePipe to NewPipe

This document explains how the **Filter short videos**, **Filter paid content**, **Filter upcoming items**, and **Global Channel Blocking** features were located in **PipePipe**, adapted to **NewPipe**'s architecture, and verified.

---

## 1. Finding the Upstream Implementation in PipePipe

1. **Commits Located in `InfinityLoop1308/PipePipeClient`**
   - Inspecting the commit history of `app/src/main/res/xml/filter_settings.xml` in `InfinityLoop1308/PipePipeClient` identified the three commits introducing these filters:
     - `fb86a1a778` — *feat: support filter out short videos (YouTube)* (`filter_shorts_key`, default `false`)
     - `a441eee726` — *feat: support filter out paid videos* (`filter_paid_contents_key`, default `false`)
     - `97cd4ceb77` — *migrate show future items to filter* (`filter_future_items_key`, default `true`)

2. **How PipePipe Implemented Them**
   - In PipePipe, `filter_shorts_key` and `filter_paid_contents_key` are passed via `FilterConfig` into `PipePipeExtractor` (`ServiceHelper.initServices()`), while `filter_future_items_key` is applied client-side in `BaseListInfoFragment.java` and `FeedLoadManager.kt` by checking `StreamInfoItem.getUploadDate()`.

---

## 2. Adaptation to NewPipe

1. **Client-Side Filtering Using Existing `NewPipeExtractor` Metadata**
   - Inspecting `org.schabi.newpipe.extractor.stream.StreamInfoItem` and `ContentAvailability` in NewPipe's `NewPipeExtractor` dependency showed that all required metadata is already present without modifying `NewPipeExtractor`:
     - **Short videos**: `streamItem.isShortFormContent()`
     - **Paid / members-only content**: `streamItem.getContentAvailability() == ContentAvailability.PAID || streamItem.getContentAvailability() == ContentAvailability.MEMBERSHIP`
     - **Upcoming items**: `streamItem.getContentAvailability() == ContentAvailability.UPCOMING` or `streamItem.getUploadDate().offsetDateTime().isAfter(OffsetDateTime.now())`

2. **Settings Placement**
   - NewPipe does not have a separate `filter_settings.xml` screen, so the three `SwitchPreferenceCompat` toggles were placed under a new **Content Filter** (`settings_category_filter_title`) `PreferenceCategory` in **Settings > Content** (`app/src/main/res/xml/content_settings.xml`).

---

## 3. Files Added & Modified

- **`app/src/main/java/org/schabi/newpipe/util/StreamItemFilterHelper.java`**
  - `shouldKeepItem(Context, InfoItem)`: Evaluates `StreamInfoItem`s against `filter_shorts_key`, `filter_paid_contents_key`, `filter_future_items_key`, and blocked channels (`blocked_channels_json`). Also filters `ChannelInfoItem`s against the blocked channels list. Records known short (`known_short_stream_keys`) and paid/members-only (`known_paid_stream_keys`) stream keys in `SharedPreferences`.
  - `shouldKeepStreamEntity(Context, StreamEntity)`: Filters stored Room `StreamEntity` items for **What's New** using remembered short/paid keys, `uploadDate`, and blocked channels (`getUploaderUrl()`).
  - `blockChannel()`, `unblockChannel()`, `clearBlockedChannels()`, `getBlockedChannels()`, `isChannelBlocked()`: Persist blocked channels (`serviceId:uploaderUrl` → display name) in `SharedPreferences` (`blocked_channels_json`) via `com.grack.nanojson` with an in-memory map cache.
  - `filterItems(Context, List<I>)`: Filters lists of `InfoItem`s cleanly via Java streams.
- **Long-Press "Block channel" & Instant Removal**:
  - `app/src/main/java/org/schabi/newpipe/info_list/dialog/StreamDialogDefaultEntry.java` & `InfoItemDialog.java`: Added `BLOCK_CHANNEL` to `addDefaultEndEntries()` with a confirmation dialog and `fetchUploaderUrlIfSparse()` fallback.
  - `app/src/main/java/org/schabi/newpipe/fragments/list/BaseListFragment.java`: Added `removeBlockedChannelItems()` so blocking a channel immediately removes its items from the active list adapter (Recommended, Search, Related, Kiosk, etc.).
- **Stream List & Feed Hooks**:
  - `app/src/main/java/org/schabi/newpipe/fragments/list/BaseListInfoFragment.java`: Filters `result.getRelatedItems()` in `handleResult()` and `result.getItems()` in `handleNextItems()` (covers channel tabs, playlists, kiosks, and related items).
  - `app/src/main/java/org/schabi/newpipe/fragments/list/search/SearchFragment.java`: Filters `result.getRelatedItems()` in `handleResult()` and `result.getItems()` in `handleNextItems()`.
  - `app/src/main/java/org/schabi/newpipe/local/feed/service/FeedLoadManager.kt`: Partitions fetched `streams` using `StreamItemFilterHelper.shouldKeepItem(context, it)` and calls `feedDatabaseManager.unlinkStreams(...)` to remove previously stored filtered items from the feed table on refresh.
  - `app/src/main/java/org/schabi/newpipe/local/feed/FeedDatabaseManager.kt` & `app/src/main/java/org/schabi/newpipe/database/feed/dao/FeedDAO.kt`: Added `unlinkStreams()` / `unlinkStreamsByUrl()` to remove filtered items from `feed` and clean up orphan streams.
  - `app/src/main/java/org/schabi/newpipe/local/feed/FeedViewModel.kt`: Filters `listFromDB` with `StreamItemFilterHelper.shouldKeepStreamEntity(application, it.stream)` so **What's New** hides known paid/short/upcoming items immediately even before a refresh.
- **Settings & Resources**:
  - `app/src/main/res/xml/content_settings.xml` & `ContentSettingsFragment.java` — Added **Content Filter** category with `filter_shorts_key`, `filter_paid_contents_key`, `filter_future_items_key`, and `blocked_channels_key` (showing blocked count and opening a dialog to unblock individual channels or all).
  - `app/src/main/res/values/settings_keys.xml` — Added preference keys.
  - `app/src/main/res/values/strings.xml` — Added category title, preference titles/summaries, block confirmation prompts, and blocked-channels dialog strings.

---

## 4. Verification

- **Checkstyle & Debug Build**: Fixed a 101-character Javadoc line in `StreamItemFilterHelper.java`, after which `.\gradlew.bat assembleDebug` passed (`:app:formatKtlint`, `:app:runKtlint`, `:app:runCheckstyle`, `:app:compileDebugKotlin`, `:app:compileDebugJavaWithJavac`, and `:app:assembleDebug`).
- **Release Build & Install**: Built `arm64-v8a` release APK (`.\gradlew.bat assembleRelease -x lintVitalRelease`), aligned with `zipalign`, signed with `apksigner`, verified, and installed on device via `adb install -r`.

---

## 5. Issues Encountered & Fixes

1. **Paid Content Still Appearing in Subscriptions "What's New" Feed**
   - *Symptom*: Paid/members-only videos were filtered on channel pages, but remained visible in **What's New**.
   - *Cause*: **What's New** (`FeedViewModel`) reads `StreamEntity` rows from the local Room `feeds`/`streams` tables, which do not store `ContentAvailability` or `isShortFormContent`, and `FeedDatabaseManager.upsertAll()` only inserted new items without removing previously cached items that now matched a filter.
   - *Fix*: Added `FeedDAO.unlinkStreamsByUrl()` / `FeedDatabaseManager.unlinkStreams()` and updated `FeedLoadManager` to unlink filtered-out items on feed refresh. Also updated `StreamItemFilterHelper` to remember known short/paid `(serviceId:url)` keys and added `shouldKeepStreamEntity()` filtering in `FeedViewModel`. *(Note: When using YouTube's dedicated RSS fetch method, YouTube's RSS XML does not include paid/members-only metadata, so channel-tab fetching—the default—is required for YouTube to report paid status.)*
2. **Members-Only Videos Remaining Hidden After Becoming Public**
   - *Symptom*: Videos initially published as `ContentAvailability.MEMBERSHIP` / `PAID` stayed hidden in **What's New** even after creators made them free/public for everyone.
   - *Cause*: `known_paid_stream_keys` remembered keys permanently when first seen as `MEMBERSHIP`/`PAID` and never removed them later.
   - *Fix*: Added `forgetStreamKey()` in `StreamItemFilterHelper` so `shouldKeepItem()` removes keys from `known_paid_stream_keys` whenever `ContentAvailability.AVAILABLE` is observed (while ignoring `UNKNOWN` so RSS fetches do not clear them), and similarly clears `known_short_stream_keys` when `!isShortFormContent()`.
