# Porting Search in Page from PipePipe to NewPipe (`fork`)

This document explains how **Search in page** (inspired by PipePipe's toolbar list-filtering feature) was implemented in **MewPipe** across both remote and local list fragments.

---

## 1. What Was Built

- **Search in page (`InPageSearchHelper.java`)**:
  - Adds a **Search in page** (`R.string.search_in_page`) option to the top-right overflow menu with an expandable `androidx.appcompat.widget.SearchView`.
  - Automatically focuses the input and opens the soft keyboard when expanded (`InputMethodManager.showSoftInput`).
  - Filters loaded items live in-memory while keeping a non-destructive backup (`originalItems`) that restores all items when the query is cleared or collapsed.
- **Supported Screens**:
  - **`BaseListFragment`**: Recommended, Channel tabs, Remote Playlists, Kiosks (`InfoItem`s — matches title, uploader name, short description, and comment text).
  - **`BaseLocalListFragment`**: Watch History (`StatisticsPlaylistFragment`), Local Playlists (`LocalPlaylistFragment`), Bookmarked Playlists (`BookmarkFragment`) (`LocalItem`s — matches stream title, uploader name, and playlist name).
  - **`SearchFragment`**: Opted out via `supportsInPageSearch() = false` since it already has a dedicated search bar.

---

## 2. Files Added & Modified

- **`app/src/main/java/org/schabi/newpipe/util/InPageSearchHelper.java`** — Expandable `SearchView` menu integration, non-destructive list backup/restore, `matchesInfoItem()`, and `matchesLocalItem()`.
- **`app/src/main/java/org/schabi/newpipe/fragments/list/BaseListFragment.java`** — Hooked `InPageSearchHelper` into `onCreateOptionsMenu()`, `startLoading()`, and `onDestroyView()`, with `supportsInPageSearch()`.
- **`app/src/main/java/org/schabi/newpipe/fragments/list/search/SearchFragment.java`** — Overrode `supportsInPageSearch()` to `false`.
- **`app/src/main/java/org/schabi/newpipe/local/BaseLocalListFragment.java`** — Hooked `InPageSearchHelper` into `onCreateOptionsMenu()`, `startLoading()`, and `onDestroyView()`.
- **`app/src/main/res/values/strings.xml`** — Added `search_in_page` and `search_in_page_hint`.

---

## 3. Verification

- **Style & Compile Checks**: `.\gradlew.bat runKtlint runCheckstyle compileDebugKotlin compileDebugJavaWithJavac` passed (`BUILD SUCCESSFUL in 45s`).
- **Release Build & Install**: Built `arm64-v8a` release APK (`.\gradlew.bat assembleRelease -x lintVitalRelease`), signed with `apksigner`, verified, and installed via `adb install -r` (`Success`).
