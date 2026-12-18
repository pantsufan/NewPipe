# How to Find, Test, and Update YouTube InnerTube Clients (`NewPipe` & `NewPipeExtractor`)

If YouTube deprecates `IOS_PRODUCER` or `VISIONOS` (or starts returning `HTTP 403` / `LOGIN_REQUIRED` / `UNPLAYABLE`), use this guide to find a working InnerTube client, verify it from the terminal, and wire it into both repositories.

---

## 1. Where to Find Updated Working Clients

1. **`biolend83/tubehaus` (`clients.json` on `android-app` branch)**
   - URL: `https://github.com/biolend83/tubehaus/blob/android-app/clients.json`
   - Contains ready-to-use InnerTube `clientName`, `clientId`, `clientVersion`, `deviceMake`, `deviceModel`, `osName`, `osVersion`, and `User-Agent` strings.
   - `IOS_PRODUCER` (`0.147.945`, ID `92`) was sourced from here.

2. **`yt-dlp/yt-dlp` (`INNERTUBE_CLIENTS` in `yt_dlp/extractor/youtube/`)**
   - URL: `https://github.com/yt-dlp/yt-dlp/tree/master/yt_dlp/extractor/youtube`
   - Actively updated whenever YouTube blocks a client or enforces `poToken` / `n`-parameter checks.
   - Look for clients that return direct `adaptiveFormats` URLs without requiring `PO_TOKEN` or `LOGIN_REQUIRED`.

3. **`TeamNewPipe/NewPipeExtractor` (`dev` branch & PRs)**
   - URL: `https://github.com/TeamNewPipe/NewPipeExtractor`
   - Check `ClientsConstants.java` and `YoutubeStreamExtractor.java` for upstream client bumps (for example `VISIONOS` version/OS bumps).

4. **`MetrolistGroup/innertubex` (`YouTubeClient.kt` & `PlaybackClientCatalog.kt`)**
   - URL: `https://github.com/MetrolistGroup/innertubex`
   - Check `src/commonMain/kotlin/com/metrolist/innertubex/models/YouTubeClient.kt` and `src/commonMain/kotlin/com/metrolist/innertubex/extraction/strategy/PlaybackClientCatalog.kt` for an actively benchmarked catalog of InnerTube clients (`clientName`, `clientVersion`, `clientId`, `userAgent`, device fields, and PoToken/SABR requirements).

---

## 2. Quick Verification Before Editing Code (PowerShell)

Always test a candidate client directly against YouTube's `/youtubei/v1/player` endpoint and `googlevideo.com` before modifying Java/Kotlin files.

Replace the client fields and `User-Agent` below with your candidate client's values:

```powershell
$videoId = "B7kigyLp7dg"
$ua = "com.google.android.apps.youtube.creator/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)"
$clientName = "IOS_PRODUCER"
$clientVersion = "0.147.945"
$clientId = "92"

$body = @{
    context = @{
        client = @{
            clientName = $clientName
            clientVersion = $clientVersion
            deviceMake = "Apple"
            deviceModel = "iPhone16,2"
            osName = "iPhone"
            osVersion = "18.3.2.22D82"
            hl = "en"
            gl = "US"
        }
    }
    videoId = $videoId
    contentCheckOk = $true
    racyCheckOk = $true
} | ConvertTo-Json -Depth 6

$headers = @{
    "User-Agent" = $ua
    "X-YouTube-Client-Name" = $clientId
    "X-YouTube-Client-Version" = $clientVersion
}

$resp = Invoke-RestMethod -Method Post `
    -Uri "https://www.youtube.com/youtubei/v1/player?prettyPrint=false" `
    -ContentType "application/json" `
    -Headers $headers `
    -Body $body

Write-Host "status=$($resp.playabilityStatus.status)"
$formats = $resp.streamingData.adaptiveFormats
Write-Host "adaptiveCount=$($formats.Count)"

$firstUrl = ($formats | Where-Object { $_.url } | Select-Object -First 1).url
Write-Host "has_n=$($firstUrl -match '[?&]n=')"

# Test actual media chunk download with the SAME User-Agent
$chunkResp = Invoke-WebRequest -Method Get -Uri $firstUrl `
    -Headers @{ "User-Agent" = $ua; "Range" = "bytes=0-1000" }
Write-Host "googlevideo HTTP=$($chunkResp.StatusCode) bytes=$($chunkResp.RawContentLength)"
```

### What a Good Client Output Looks Like
- `status=OK`
- `adaptiveCount > 0` with direct `.url` fields (not only `signatureCipher`)
- `has_n=False` (ideal—no `n`-parameter solver needed)
- `googlevideo HTTP=206` (or `200`), **not** `403`

---

## 3. Where to Update Clients in Code

### A. `NewPipeExtractor` (`c:\Users\Joro\Documents\Projects\NewPipeExtractor`)

1. **`ClientsConstants.java`**  
   `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/ClientsConstants.java`
   - Case 1 (Version bump only): Update `IOS_PRODUCER_CLIENT_VERSION`, `IOS_PRODUCER_USER_AGENT`, `VISIONOS_CLIENT_VERSION`, etc.
   - Case 2 (New client): Add `*_CLIENT_ID`, `*_CLIENT_NAME`, `*_CLIENT_VERSION`, `*_DEVICE_MODEL`, `*_VERSION`, and `*_USER_AGENT`.

2. **`InnertubeClientRequestInfo.java`**  
   `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/InnertubeClientRequestInfo.java`
   - Update or add a factory method (e.g., `ofIosProducerClient()` at line 126) returning `ClientInfo` (`clientName`, `clientVersion`, `clientId`, `osName`, `osVersion`, `deviceMake`, `deviceModel`).

3. **`YoutubeParsingHelper.java`**  
   `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/YoutubeParsingHelper.java`
   - `getIosProducerUserAgent()` (line 1102): Returns the client's `User-Agent`.
   - `isIosProducerStreamingUrl(String url)` (line 1349): Checks `url.contains("c=IOS_PRODUCER")` (update the `c=` parameter check if adding a different client name).

4. **`YoutubeStreamHelper.java`**  
   `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/YoutubeStreamHelper.java`
   - `getIosProducerPlayerResponse(...)` (line 158): Builds the `/player` request using `InnertubeClientRequestInfo.ofIosProducerClient()` and the matching `User-Agent` header.

5. **`YoutubeDashManifestCreatorsUtils.java`**  
   `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/dashmanifestcreators/YoutubeDashManifestCreatorsUtils.java`
   - Line 624: `else if (isIosProducerStreamingUrl(baseStreamingUrl))` ensures DASH manifest/init requests also send `getIosProducerUserAgent()`.

6. **`YoutubeStreamExtractor.java`**  
   `extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/extractors/YoutubeStreamExtractor.java`
   - `onFetchPage()` (line 856): Calls `fetchIosProducerClient(localization, contentCountry, videoId)`.
   - `fetchIosProducerClient(...)` (line 981): Fetches and validates `iosProducerStreamingData` (swallowing exceptions so fallback clients still run).
   - `fetchWebClientMetadataAndSetThumbnails(...)` (line 1007): Skips `poTokenProvider`, `getSignatureTimestamp`, and `extractSabrConfig` when `iosProducerStreamingData != null || visionOsStreamingData != null`.
   - `getItags(...)` (line 1204): Controls stream priority order (`IOS_PRODUCER` + `VISIONOS` first, `WEB` SABR fallback only when `streamList.isEmpty()`).

---

### B. `NewPipe` (`c:\Users\Joro\Documents\Projects\NewPipe`)

7. **`YoutubeHttpDataSource.java`**  
   `app/src/main/java/org/schabi/newpipe/player/datasource/YoutubeHttpDataSource.java`
   - Line 674:
     ```java
     } else if (isIosProducerStreamingUrl(requestUrl)) {
         requestProperties.set("User-Agent", getIosProducerUserAgent());
     ```
   - **Critical:** YouTube checks that the `User-Agent` used by ExoPlayer on `googlevideo.com` matches the client in `c=...` of the stream URL. If you add a new client in `NewPipeExtractor`, add its `is<Client>StreamingUrl` / `get<Client>UserAgent` branch here too.

---

## 4. Rebuild, Verify, and Commit

1. **Checkstyle & Lint + Debug Install:**
   ```powershell
   $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
   .\gradlew.bat :NewPipeExtractor:extractor:checkstyleMain :app:installDebug
   ```
2. **Signed Release Install (JDK 21 required for `lintVitalRelease`):**
   ```powershell
   $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
   $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
   .\gradlew.bat :app:installRelease `
       '-Dorg.gradle.java.home=C:\Program Files\Android\Android Studio\jbr' `
       '-Pandroid.injected.signing.store.file=C:\Users\Joro\.android\newpipe-custom-release.jks' `
       '-Pandroid.injected.signing.store.password=<store_password>' `
       '-Pandroid.injected.signing.key.alias=newpipe_custom' `
       '-Pandroid.injected.signing.key.password=<key_password>'
   ```
3. **Test on Device:**
   - Open a video and verify playback starts without 403.
   - Switch to a related video and close/open another video to verify both metadata and playback load cleanly.
4. **Commit & Push (`feat/sabr`):**
   - Commit `NewPipeExtractor` first (`git -C ..\NewPipeExtractor ...`), then `NewPipe`.
