# MewPipe Branding (`fork`)

This document describes the **MewPipe** app rebranding on `fork`.

---

## 1. What Was Changed

- Updated the release `app_name` resource value in `app/build.gradle.kts` from `"NewPipe Custom"` to `"MewPipe"`, so the installed release build appears as **MewPipe** in the Android launcher and system app info while keeping the side-by-side `applicationId` (`org.schabi.newpipe.custom`).

---

## 2. Files Modified

- **`app/build.gradle.kts`** — Changed `resValue("string", "app_name", "MewPipe")`.

---

## 3. Verification

- **Release Build & Install**: Built `arm64-v8a` release APK (`.\gradlew.bat assembleRelease -x lintVitalRelease`), signed with `apksigner`, verified, and installed on device via `adb install -r` (`Success`).
