# Local Recommendations System (`feat/local-recommendations`)

This document is a full technical write-up of the **Local Recommendations** feature built for this NewPipe fork: **what** it does, **why** it was designed client-side instead of using YouTube's anonymous Home feed, **how** every stage of the pipeline works (with flowcharts), and **how** it was verified.

---

## 1. What Was Built

A **Recommended** main-page tab (`Tab.Type.RECOMMENDED`) that generates a personalized video feed **100% locally** on your device from your NewPipe watch history:

- **Tab Integration**: Added `RecommendedTab` (`ID = 10`, icon `ic_stars`) in `Tab.java`, configurable under **Settings > Content > Main page content**.
- **Recommendation Engine**: `LocalRecommendationsEngine.kt` selects diverse recent watch seeds, fetches their related videos in parallel, filters out watched/unwanted content, scores and diversifies results, and caches them in memory and on disk (`local_recommendations_cache.json`).
- **UI**: `RecommendedFragment.kt` (`fragment_recommended.xml`) supports pull-to-refresh (`SwipeRefreshLayout`), automatic refresh when cache is stale or new videos are watched, NewPipe's list/grid/card view modes, and normal stream click/long-press actions.

---

## 2. Why Local Recommendations (Instead of YouTube Anonymous Home)

YouTube's server-side anonymous Home feed (`FEwhat_to_watch`) requires persisting and sending tracking cookies (`VISITOR_INFO1_LIVE`, `PREF`), `visitorData`, and playback/watchtime telemetry pings (`stats/playback`, `stats/watchtime`) to Google. Even with those, anonymous Home feeds are frequently empty, volatile, or gated behind anti-bot checks—and require modifying `NewPipeExtractor`.

Building recommendations **locally** solves all of these:

| Aspect | Anonymous YouTube Home | Local Recommendations |
| --- | --- | --- |
| **Privacy** | Sends watch telemetry & cookies to Google | 100% on-device; zero watch history sent |
| **Reliability** | Often empty or blocked by anti-bot checks | Works whenever normal video pages load |
| **Extractor Changes** | Requires `NewPipeExtractor` modifications | Zero `NewPipeExtractor` or Room DB changes |
| **Content Filters** | Server-controlled | Automatically obeys `StreamItemFilterHelper` (Shorts, Paid, Upcoming) |

---

## 3. End-to-End Architecture & Flowchart

```mermaid
flowchart TD
    A["Open / Resume Recommended Tab or Pull-to-Refresh"] --> B["Query HistoryRecordManager.getStreamStatistics()"]
    B --> C["Sort by latestAccessDate descending"]
    C --> D{"History empty?"}
    D -- Yes --> E["Clear memory & disk cache, show empty state"]
    D -- No --> D2{"Memory cache empty?"}
    D2 -- Yes --> D3["loadDiskCache() from cacheDir/local_recommendations_cache.json"]
    D2 -- No --> F{"!forceRefresh AND cache < 2h old AND latestUrl == lastTopSeedUrl?"}
    D3 --> F
    F -- Yes --> G["Re-filter cachedItems via StreamItemFilterHelper"]
    G --> Z["Render in RecommendedFragment (InfoListAdapter)"]
    F -- No --> H["selectDiverseSeeds(): up to 8 seeds, max 2 per channel"]
    H --> I["Fetch StreamInfo per seed (ExtractorHelper.getStreamInfo, maxConcurrency=3)"]
    I --> J["Collect streamInfo.relatedItems (StreamInfoItem)"]
    J --> K{"Already in watchedUrls OR filtered by StreamItemFilterHelper?"}
    K -- Yes --> L["Drop candidate"]
    K -- No --> M["Accumulate score: recencyWeight + co-occurrence boost"]
    M --> N["Sort descending by final score"]
    N --> O["Enforce MAX_PER_CHANNEL = 2, cap at 60 items"]
    O --> P["Update memory cache & saveDiskCache() to JSON"]
    P --> Z
```

---

## 4. How Each Stage Works

### 4.1 Seed Selection & Binge Protection (`selectDiverseSeeds`)
- Reads `HistoryRecordManager(appContext).getStreamStatistics()` and sorts entries by `latestAccessDate` descending.
- Collects all watched URLs into `watchedUrls` (`HashSet<String>`) so already-watched videos are never recommended.
- Selects up to `MAX_SEEDS = 8` seeds while limiting each channel (`uploaderUrl` / `uploader`) to `MAX_SEEDS_PER_CHANNEL = 2`:
  - **Why**: If you binge-watch 8 videos from a single creator in a row, only their 2 most recent videos occupy seed slots 1–2, while slots 3–8 reach back into your earlier watch history so other interests remain represented.
  - **Fallback pass**: If your history has fewer distinct channels than needed to reach 8 seeds, a second pass fills the remaining slots from `sortedStats`.

### 4.2 Bounded Parallel Fetching
- Uses RxJava `Observable.fromIterable(seeds.withIndex().toList()).flatMap(..., MAX_CONCURRENCY = 3)`.
- Calls `ExtractorHelper.getStreamInfo(serviceId, url, /* forceReload = */ false)`:
  - `false` checks NewPipe's built-in `InfoCache` first, so recently watched videos resolve from memory with zero extra network calls.
  - `.onErrorComplete()` ensures a deleted/unavailable seed video does not fail the entire feed.

### 4.3 Filtering
- Drops any candidate already present in `watchedUrls`.
- Runs every candidate through `StreamItemFilterHelper.shouldKeepItem(context, related)` so your **Filter short videos**, **Filter paid content**, and **Filter upcoming items** preferences apply automatically.

### 4.4 Scoring & Output Diversity
- **Recency weight**: Each seed at `seedIndex` (`0..7`) adds `1.0 / (1.0 + seedIndex * 0.35)` to its related candidates, so newer watches weigh more.
- **Co-occurrence boost**: Candidates recommended by multiple seeds receive `(coOccurrence - 1) * 1.2` added to their total score:
  $$\text{finalScore} = \sum \frac{1.0}{1.0 + 0.35 \cdot \text{seedIndex}} + 1.2 \cdot (\text{coOccurrence} - 1)$$
- **Channel diversity cap**: Iterates sorted candidates and keeps at most `MAX_PER_CHANNEL = 2` items per channel (`uploaderUrl` / `uploaderName`), stopping at `MAX_RESULTS = 60`.

### 4.5 Smart Caching, Cold-Start Disk Persistence & Refresh
- **Two-tier cache (Memory + Disk)**:
  - In-memory cache holds `cachedItems`, `lastUpdatedMillis`, and `lastTopSeedUrl`.
  - After every rebuild, `saveDiskCache(context)` writes `updatedAt`, `topSeedUrl`, and the serialized `StreamInfoItem` list (including thumbnails, uploader metadata, view count, duration, and upload date) to `context.cacheDir/local_recommendations_cache.json` using `com.grack.nanojson`.
  - On cold start (e.g., after closing the app and clearing it from recents), `loadDiskCache(context)` restores the JSON cache into memory before checking TTL and `lastTopSeedUrl`, so valid recommendations render immediately with zero network requests.
- **Automatic**:
  - `RecommendedFragment.doInitialLoadLogic()` and `onResume()` call `startLoading(false)`.
  - `LocalRecommendationsEngine` returns `cachedItems` immediately (re-filtered via `StreamItemFilterHelper`) if `< 2 hours` old (`CACHE_TTL_MS`) **and** `lastTopSeedUrl` matches your most recently watched video.
  - Watching a new video changes `lastTopSeedUrl`, automatically triggering a refresh the next time you visit the tab.
- **Manual**:
  - Pulling down on `SwipeRefreshLayout` calls `reloadContent()` → `startLoading(true)`, bypassing the cache and rebuilding immediately.
  - `clearCache(context)` clears both the in-memory state and `local_recommendations_cache.json`.

---

## 5. Files Added & Modified

- **`app/src/main/java/org/schabi/newpipe/local/recommendations/LocalRecommendationsEngine.kt`** — Seed selection, RxJava parallel fetching, filtering, scoring, channel diversity, and 2-hour memory + JSON disk cache.
- **`app/src/main/java/org/schabi/newpipe/local/recommendations/RecommendedFragment.kt`** — `BaseListFragment<List<StreamInfoItem>, Void>` implementation with `SwipeRefreshLayout` and auto-refresh on resume.
- **`app/src/main/res/layout/fragment_recommended.xml`** — `SwipeRefreshLayout` + `NewPipeRecyclerView` + loading/empty/error states.
- **`app/src/main/java/org/schabi/newpipe/settings/tabs/Tab.java`** — Added `Tab.Type.RECOMMENDED` and `RecommendedTab` (`ID = 10`, `R.drawable.ic_stars`).
- **`app/src/main/res/values/strings.xml`** — Added `tab_recommended` and `recommended_empty_message`.

---

## 6. Issues Encountered & Fixes

1. **`wasCleared()` Reference in `RecommendedFragment.kt`**
   - *Symptom*: `compileDebugKotlin` failed with `Unresolved reference 'wasCleared'` in `RecommendedFragment.onResume()`.
   - *Fix*: Removed `&& !wasCleared()` (which belongs to `VideoDetailFragment`, not `BaseListFragment`), keeping `if (!isLoading.get() && infoListAdapter != null)`.
2. **Binge-Watching Dominance**
   - *Improvement*: Replaced `sortedStats.take(MAX_SEEDS)` with `selectDiverseSeeds(sortedStats)` (`MAX_SEEDS_PER_CHANNEL = 2` + fallback) so bingeing one creator does not crowd out earlier topics from the seed list.
3. **Slow Cold Start After Clearing App from Recents**
   - *Symptom*: Because the cache lived only in memory, force-closing or swiping the app away from recents forced a full network rebuild on the next open.
   - *Fix*: Added `local_recommendations_cache.json` disk persistence in `context.cacheDir` via `com.grack.nanojson` (`loadDiskCache` / `saveDiskCache`), preserving the 2-hour TTL and `lastTopSeedUrl` invalidation across app restarts.

---

## 7. Verification

- **Debug & Style Checks**: `.\gradlew.bat runKtlint compileDebugKotlin` passed (`:app:formatKtlint`, `:app:runKtlint`, `:app:compileDebugKotlin`).
- **Release Build & Install**: Built `arm64-v8a` release APK (`.\gradlew.bat assembleRelease -x lintVitalRelease`), signed with `apksigner`, verified, and installed on device via `adb install -r` (`Success`).
