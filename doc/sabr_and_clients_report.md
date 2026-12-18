# NewPipe & NewPipeExtractor (`feat/sabr`) — Full Technical Report

**Date:** 2026-12-18  
**Device Tested:** `LXX518 - 14` (`adb-AGN3FW24LB012132-xEl2KI (2)._adb-tls-connect._tcp`)  
**Repositories:**
- **Client (`NewPipe`):** `c:\Users\Joro\Documents\Projects\NewPipe` — branch `feat/sabr` (based on `origin/fork`, `origin` = `https://github.com/pantsufan/NewPipe.git`)
- **Extractor (`NewPipeExtractor`):** `c:\Users\Joro\Documents\Projects\NewPipeExtractor` — branch `feat/sabr` (based on `upstream/dev`, `origin` = `https://github.com/pantsufan/NewPipeExtractor.git`)

---

## 1. Executive Summary

To resolve widespread YouTube `HTTP 403` playback errors in NewPipe:
1. **Repository & Build Wiring:** Set up `feat/sabr` branches in both `NewPipe` and `NewPipeExtractor`, and enabled Gradle composite build linking (`includeBuild("../NewPipeExtractor")`) in [settings.gradle.kts](file:///c:/Users/Joro/Documents/Projects/NewPipe/settings.gradle.kts#L33-L38).
2. **SABR + UMP Protocol Implementation:** Implemented YouTube's Server-Side Adaptive Bitrate (SABR) / UMP streaming stack across `NewPipeExtractor` (protobuf schema, UMP frame reader, SABR protocol helper, `DeliveryMethod.SABR`, `SabrConfig`) and `NewPipe` (`SabrSession`, `SabrDataSource`, `PlaybackResolver`).
3. **WebView `n`-Parameter Solver (`yt-dlp/ejs`):** Added `NParamSolver` in `NewPipeExtractor` and `NParamSolverImpl` in `NewPipe` using `yt.solver.lib.min.js` + `yt.solver.core.min.js` (`v0.9.0`) inside an Android `WebView`, eliminating `HTTP 403` on SABR requests.
4. **Client Strategy (`IOS_PRODUCER` + `VISIONOS` Primary, `WEB` SABR Fallback):** Added the `IOS_PRODUCER` InnerTube client (`0.147.945`, ID `92`) and prioritized direct `IOS_PRODUCER` / `VISIONOS` `HTTP 200` streams (which do not require `n`-parameter deobfuscation or `poToken` attestation), keeping `WEB` SABR as an automatic fallback when direct streams are unavailable.
5. **Second-Video Failure Fix:** Fixed `YoutubeStreamExtractor.onFetchPage()` so it skips `PoTokenProviderImpl`, `getSignatureTimestamp`, and `NParamSolverImpl` whenever `IOS_PRODUCER` or `VISIONOS` succeeds, and isolated `NParamSolverImpl`'s `WebView` to `https://localhost/` with an immediate missing-function guard.

**Final Result:** Videos load and play cleanly, and switching to related videos or closing and opening subsequent videos works without `HTTP 403` errors.

---

## 2. Architecture & Implementation Details

### 2.1 Git & Gradle Setup
- **`NewPipeExtractor`:** Checked out `feat/sabr` from `upstream/dev` with `origin` pointing to `https://github.com/pantsufan/NewPipeExtractor.git` and `upstream` pointing to `https://github.com/TeamNewPipe/NewPipeExtractor.git`.
- **`NewPipe`:** Checked out `feat/sabr` from `origin/fork`.
- **Composite Build:** Uncommented `includeBuild("../NewPipeExtractor")` in [settings.gradle.kts](file:///c:/Users/Joro/Documents/Projects/NewPipe/settings.gradle.kts#L33-L38) to substitute `com.github.TeamNewPipe:NewPipeExtractor` with the local `:extractor` project.

### 2.2 SABR & UMP Protocol (`NewPipeExtractor`)
- **Protobuf Schema:** Created [sabr.proto](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/proto/youtube/sabr/sabr.proto) (`protobuf2`, `protobuf-javalite 4.37.0`) defining:
  - `UMPPartId`, `CompressionType`, `FormatId`, `Range`, `TimeRange`, `BufferedRange`, `ClientAbrState`, `StreamerContext`, `VideoPlaybackAbrRequest`, `MediaHeader`, `NextRequestPolicy`, `PlaybackCookie`, `SabrRedirect`, `SabrError`, `SabrContextUpdate`, `SabrContextSendingPolicy`, `StreamProtectionStatus`, `FormatInitializationMetadata`.
- **UMP Parser:** Created [UmpReader.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/sabr/UmpReader.java) to decode UMP varint headers and frame parts.
- **SABR Helper:** Created [SabrProtocolHelper.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/sabr/SabrProtocolHelper.java) to build `VideoPlaybackAbrRequest` payloads and parse UMP responses.
- **Extractor Model Extensions:**
  - Added `SABR` to [DeliveryMethod.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/stream/DeliveryMethod.java).
  - Created [SabrConfig.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/stream/SabrConfig.java) (serializable config holding SABR URL, ustreamer config, `poToken`, etc.).
  - Added `getSabrConfig()` / `setSabrConfig()` to [StreamExtractor.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/stream/StreamExtractor.java) and [StreamInfo.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/stream/StreamInfo.java).

### 2.3 SABR Playback (`NewPipe`)
- **`SabrSession.kt` & `SabrDataSource.kt`:** Implemented in `app/src/main/java/org/schabi/newpipe/player/sabr/` to manage SABR HTTP POST requests, UMP frame demuxing, and ExoPlayer `DataSource` reads.
- **`PlaybackResolver.java`:** Added `case SABR:` in `createYoutubeMediaSourceOfVideoStreamType` ([PlaybackResolver.java](file:///c:/Users/Joro/Documents/Projects/NewPipe/app/src/main/java/org/schabi/newpipe/player/resolver/PlaybackResolver.java)) to wire `SabrDataSource` into ExoPlayer.

### 2.4 `n`-Parameter Solver (`yt-dlp/ejs`)
- **Extractor Hook:** Created [NParamSolver.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/NParamSolver.java) and wired it as a fallback in `YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(...)` ([YoutubeJavaScriptPlayerManager.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/YoutubeJavaScriptPlayerManager.java)).
- **Android WebView Solver:** Downloaded `yt.solver.lib.min.js` and `yt.solver.core.min.js` (`yt-dlp/ejs v0.9.0`) into `app/src/main/assets/` and created [NParamSolverImpl.kt](file:///c:/Users/Joro/Documents/Projects/NewPipe/app/src/main/java/org/schabi/newpipe/util/potoken/NParamSolverImpl.kt), registered in [App.kt](file:///c:/Users/Joro/Documents/Projects/NewPipe/app/src/main/java/org/schabi/newpipe/App.kt).

### 2.5 InnerTube Clients (`IOS_PRODUCER`, `VISIONOS`, `WEB`)
- Added `IOS_PRODUCER` (`0.147.945`, client ID `92`, sourced from `biolend83/tubehaus` `clients.json`) to:
  - [ClientsConstants.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/ClientsConstants.java)
  - [InnertubeClientRequestInfo.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/InnertubeClientRequestInfo.java)
  - [YoutubeParsingHelper.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/YoutubeParsingHelper.java)
  - [YoutubeStreamHelper.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/YoutubeStreamHelper.java)
  - [YoutubeDashManifestCreatorsUtils.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/dashmanifestcreators/YoutubeDashManifestCreatorsUtils.java)
- Updated [YoutubeHttpDataSource.java](file:///c:/Users/Joro/Documents/Projects/NewPipe/app/src/main/java/org/schabi/newpipe/player/datasource/YoutubeHttpDataSource.java) so ExoPlayer sends the matching `IOS_PRODUCER` User-Agent when fetching `googlevideo.com` URLs.
- Updated [YoutubeStreamExtractor.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/extractors/YoutubeStreamExtractor.java) to fetch `VISIONOS` + `IOS_PRODUCER` + `WEB` metadata in `onFetchPage()`, and prioritize `IOS_PRODUCER` / `VISIONOS` in `getItags()`, using `WEB` SABR only if `streamList.isEmpty()`.

---

## 3. Bugs Encountered & Exact Fixes

### Bug 1: `SABR HTTP 403` with `&n_deobf_err=1`
- **Observed Symptom:** `SabrSession` logged `SABR HTTP 403` with `Content-Length: 0`, `poTokenPresent=true`, and `&n_deobf_err=1` in the URL query string.
- **Root Cause:** `YoutubeJavaScriptPlayerManager`'s built-in regex-based `n`-parameter extractor failed on the current YouTube `base.js`, leaving the `n` parameter unsolved (`n_deobf_err=1`).
- **Fix:** Integrated `yt-dlp/ejs` (`yt.solver.lib.min.js` + `yt.solver.core.min.js`) via `NParamSolver` / `NParamSolverImpl` as a fallback in `YoutubeJavaScriptPlayerManager`.

### Bug 2: `NParamSolverImpl` JS Parsing Error (`SyntaxError: Unexpected token 'v', "var _yt_pl"... is not valid JSON`)
- **Observed Symptom:** `E NParamSolverImpl: JS error solving n-param: SyntaxError: Unexpected token 'v', "var _yt_pl"... is not valid JSON`.
- **Root Cause:** The `base.js` string was passed into `evaluateJavascript` without proper JSON string quoting/escaping when constructing the JS call.
- **Fix:** Quoted `playerData` and `nParam` using `JSONObject.quote(...)` in `NParamSolverImpl.kt`.

### Bug 3: `NParamSolverImpl` Module/Export Error (`TypeError: Cannot read properties of undefined (reading 'default')`)
- **Observed Symptom:** `E NParamSolverImpl: JS error solving n-param: TypeError: Cannot read properties of undefined (reading 'default')`.
- **Root Cause:** `yt.solver.lib.min.js` exports `meriyah` and `astring` under `lib.lib`, and `yt.solver.core.min.js` expects `globalThis.require` / `jsc.default`.
- **Fix:** Inlined `yt.solver.lib.min.js` in `NParamSolverImpl.kt` with a shim unwrapping `lib.lib || lib.default || lib` onto `globalThis.meriyah`, `globalThis.astring`, and `globalThis.require`, followed by `yt.solver.core.min.js`.
- **Verification:** Logcat confirmed `D NParamSolverImpl: Solved n-param: QPPbvCKaqKZvmoK_ -> pKlnGwIjcUMH7w`, and `SabrSession` stopped returning `HTTP 403`.

### Bug 4: SABR `HTTP 200` Returning 11-Byte Control Frames (`ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED`)
- **Observed Symptom:**
  - `SabrSession: SABR HTTP 200 bytes=105 playerTimeMs=0` followed by repeated `bytes=11` frames and `D SabrSession: StreamProtectionStatus: status=2 maxRetries=0`.
  - Player threw `ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED` (ExoPlayer received no media segments).
- **Root Cause:**
  1. YouTube's SABR endpoint returned `StreamProtectionStatus: status=2` (attestation/poToken rejected on `googlevideo.com`), so it sent only 11-byte UMP status frames instead of media bytes.
  2. `YoutubeStreamExtractor.getItags()` was adding `WEB` SABR (`WEBM`) streams alongside `IOS_PRODUCER` (`MPEG_4`), causing NewPipe to select `WEB` SABR by default instead of the working `IOS_PRODUCER` direct `HTTP 200` streams.
- **Fix:** Updated [YoutubeStreamExtractor.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/extractors/YoutubeStreamExtractor.java#L1204-L1249) so `IOS_PRODUCER` and `VISIONOS` direct streams are used first, and `WEB` SABR is only added if `streamList.isEmpty()`.

### Bug 5: First Video Plays, Second Video Fails to Load (Even Video Details)
- **Observed Symptom:** First video (`B7kigyLp7dg`) played, but selecting a related video or closing and opening a second video (`pk4B9KlVQHU`) failed to load even metadata/details. Logcat showed:
  - Repeated `PoTokenProviderImpl: poToken for pk4B9KlVQHU`
  - `E class org.schabi.newpipe.App: RxJavaPlugins.ErrorHandler called with -> : throwable = [io.reactivex.rxjava3.exceptions.UndeliverableException]`
  - `I chromium: [INFO:CONSOLE:1] "Uncaught ReferenceError: solveChallenge is not defined", source: https://m.youtube.com/ (1)`
- **Root Causes:**
  1. `YoutubeStreamExtractor.fetchWebClientMetadataAndSetThumbnails()` was unconditionally running `PoTokenProviderImpl.getWebClientPoToken()`, `YoutubeJavaScriptPlayerManager.getSignatureTimestamp()`, and `extractSabrConfig()` (calling `NParamSolverImpl.solveNParam()`) inside `onFetchPage()` on **every** video—even when `IOS_PRODUCER` / `VISIONOS` had already succeeded.
  2. `NParamSolverImpl`'s `WebView` used `baseUrl = "https://www.youtube.com/"`, and after the first solve, the WebView ended up on `https://m.youtube.com/` where `solveChallenge` was undefined, causing `req.latch.await(25, TimeUnit.SECONDS)` to block `onFetchPage()` for 25 seconds.
- **Fixes:**
  1. In [YoutubeStreamExtractor.java](file:///c:/Users/Joro/Documents/Projects/NewPipeExtractor/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/extractors/YoutubeStreamExtractor.java#L1007-L1049), added `needSabrFallback = (iosProducerStreamingData == null && visionOsStreamingData == null)` so `poTokenProvider`, `getSignatureTimestamp`, and `extractSabrConfig` are skipped whenever a direct client succeeds.
  2. In [NParamSolverImpl.kt](file:///c:/Users/Joro/Documents/Projects/NewPipe/app/src/main/java/org/schabi/newpipe/util/potoken/NParamSolverImpl.kt#L88-L93), changed `loadDataWithBaseURL` `baseUrl` to `"https://localhost/"` and guarded `solveChallenge` so a missing function calls `NSolverBridge.onError(...)` immediately instead of timing out after 25 seconds.

---

## 4. Complete File Inventory

### `NewPipeExtractor` (`feat/sabr`, uncommitted)
- **Modified:**
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/ClientsConstants.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/InnertubeClientRequestInfo.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/YoutubeJavaScriptPlayerManager.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/YoutubeParsingHelper.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/YoutubeStreamHelper.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/dashmanifestcreators/YoutubeDashManifestCreatorsUtils.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/extractors/ItagInfo.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/extractors/YoutubeStreamExtractor.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/stream/DeliveryMethod.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/stream/StreamExtractor.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/stream/StreamInfo.java`
- **Created:**
  - `extractor/src/main/proto/youtube/sabr/sabr.proto`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/NParamSolver.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/sabr/UmpReader.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/sabr/SabrProtocolHelper.java`
  - `extractor/src/main/java/org/schabi/newpipe/extractor/stream/SabrConfig.java`

### `NewPipe` (`feat/sabr`, uncommitted)
- **Modified:**
  - `settings.gradle.kts`
  - `app/src/main/java/org/schabi/newpipe/App.kt`
  - `app/src/main/java/org/schabi/newpipe/player/datasource/YoutubeHttpDataSource.java`
  - `app/src/main/java/org/schabi/newpipe/player/resolver/PlaybackResolver.java`
- **Created:**
  - `app/src/main/java/org/schabi/newpipe/util/potoken/NParamSolverImpl.kt`
  - `app/src/main/java/org/schabi/newpipe/player/sabr/SabrSession.kt`
  - `app/src/main/java/org/schabi/newpipe/player/sabr/SabrDataSource.kt`
  - `app/src/main/assets/n_solver.html`
  - `app/src/main/assets/yt.solver.lib.min.js`
  - `app/src/main/assets/yt.solver.core.min.js`

---

## 5. Build, Git & Verification Status
- **Git Commits & Branches:**
  - `NewPipeExtractor` (`feat/sabr`, commit `02c7f9894`, pushed to `origin/feat/sabr`): `feat(youtube): add SABR/UMP support, NParamSolver hook, and IOS_PRODUCER client`
  - `NewPipe` (`feat/sabr`, commit `4e4c247c1`, pushed to `origin/feat/sabr`): `feat(youtube): add SABR playback, WebView n-param solver, and IOS_PRODUCER UA support`
  - `NewPipe` `fork` / `origin/fork` restored to `079c5a444`.
- **Debug Build & Install:** `.\gradlew.bat :app:installDebug` succeeded (`BUILD SUCCESSFUL in 1m 1s`), installing `app-debug.apk` on `LXX518 - 14`.
- **Signed Release Build & Install:** `.\gradlew.bat :app:installRelease` (using Android Studio JDK 21 and signed via Gradle injected signing properties with `newpipe-custom-release.jks`) succeeded (`BUILD SUCCESSFUL in 5m 9s`), installing `app-release.apk` on `LXX518 - 14`.
- **On-Device Playback:** Confirmed by user testing that initial video playback and subsequent/related video loading now work properly.
- **Note on `WEB` SABR Fallback:** `SabrSession` currently receives `StreamProtectionStatus: status=2` from `googlevideo.com` (indicating `poToken` attestation rejection on `WEB` SABR), so `IOS_PRODUCER` / `VISIONOS` handles active playback while `WEB` SABR remains a fallback path.
