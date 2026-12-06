# Sidebar Drawer Cleanup & MewPipe About Page (`fork`)

This document explains how the **Kiosks** section and **Donate** entries were removed from the navigation drawer, how the **About** screen was rebranded to **MewPipe** with a **MewPipe Features** list, and how to restore or maintain these changes during future upstream NewPipe merges.

---

## 1. What Was Changed

1. **Navigation Drawer (`MainActivity.java`)**:
   - **Removed Kiosks Section (`menu_kiosks_group`)**: Removed the dynamic loop that populated `Gaming trends`, `Trending music`, `Trending movies and shows`, `Trending podcasts`, `Trending`, and `Live` in the second drawer section.
   - **Removed Donate (`ITEM_ID_DONATION`)**: Removed the **Donate** item from `menu_options_about_group`, leaving **Settings** and **About & FAQ**.
2. **About Screen (`:shared` Compose Multiplatform)**:
   - **Rebranded to MewPipe**: Updated `BuildConfig.APP_NAME` (`"MewPipe"`), `title_activity_about` (`"About MewPipe"`), and `app_description` (`"A custom privacy-first NewPipe fork."`).
   - **Removed Donate Link**: Removed the `donation_title` / `URL_DONATION` `Link` item from `defaultLinks()` in `AboutPage.kt`.
   - **Added Fork Feature List**: Added a **MewPipe Features** section (`fork_features_title` / `fork_features_description`) above the links list.

---

## 2. How It Was Removed (Technical Details)

### 2.1 Drawer Menu (`app/src/main/java/org/schabi/newpipe/MainActivity.java`)
- **`addDrawerMenuForCurrentService()`**:
  - Removed the `service.getKioskList().getAvailableKiosks()` loop that called `menu.add(R.id.menu_kiosks_group, kioskMenuItemId, 0, KioskTranslator.getTranslatedKioskName(...))`.
  - Removed `menu.add(R.id.menu_options_about_group, ITEM_ID_DONATION, ORDER, R.string.donation_title)`.
- **`drawerItemSelected(MenuItem)` & `optionsAboutSelected(MenuItem)`**:
  - Removed the `groupId == R.id.menu_kiosks_group` branch and the `kioskSelected(MenuItem)` helper.
  - Removed `ITEM_ID_DONATION` constant and its `case` in `optionsAboutSelected()`.
  - Removed the now-unused `KioskTranslator` import to satisfy Checkstyle.

> **Note**: `R.id.menu_kiosks_group` in XML menu definitions, `KioskTranslator.java`, `KioskFragment`, and `R.string.donation_url` were intentionally left intact—so kiosk tabs configured on the main page (`ChooseTabsFragment`) or deep links continue working without breaking anything.

### 2.2 About Page (`:shared` Module)
NewPipe's About screen lives in the Compose Multiplatform `:shared` module rather than `app/` XML layouts:
- **`shared/build.gradle.kts`**: Changed `const val APP_NAME = "NewPipe"` → `"MewPipe"` inside the generated `BuildConfig` block.
- **`shared/src/commonMain/composeResources/values/strings.xml`**:
  - Updated `title_activity_about` (`About MewPipe`) and `app_description`.
  - Added `fork_features_title` and `fork_features_description` (remember to escape `%` as `%%` in Compose `strings.xml`, e.g. `100%% on-device`).
- **`shared/src/commonMain/kotlin/net/newpipe/app/screen/about/AboutPage.kt`**:
  - Added a `Column` item rendering `fork_features_title` + `fork_features_description` directly below the header.
  - Removed the `Link` entry for `Res.string.donation_title` from `defaultLinks()`.

---

## 3. Future Maintenance & How to Restore

- **Rebasing on Upstream NewPipe**:
  - Expect potential minor merge conflicts in `MainActivity.java` around `addDrawerMenuForCurrentService()` and `AboutPage.kt` if upstream adds/reorders drawer items or About links.
  - Keeping `KioskTranslator` and `menu_kiosks_group` XML untouched minimizes diff surface.
- **To Restore Kiosks in the Drawer**:
  - Re-add the `for (final String ks : service.getKioskList().getAvailableKiosks())` loop in `MainActivity.addDrawerMenuForCurrentService()`, the `menu_kiosks_group` branch in `drawerItemSelected()`, and `kioskSelected()`.
- **To Update the Feature List in About**:
  - Edit `fork_features_description` in `shared/src/commonMain/composeResources/values/strings.xml`.

---

## 4. Verification

- `.\gradlew.bat runKtlint runCheckstyle assembleRelease -x lintVitalRelease` — `BUILD SUCCESSFUL in 4m 45s`
- Signed with `apksigner`, verified, and installed on device via `adb install -r` (`Success`).
