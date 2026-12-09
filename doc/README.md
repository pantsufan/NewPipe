<p align="center"><img src="/assets/new_pipe_icon_5.png" width="120"></p>
<h1 align="center">MewPipe</h1>
<p align="center">A custom, privacy-first fork of <a href="https://github.com/TeamNewPipe/NewPipe">NewPipe</a> for Android — lightweight, zero-telemetry streaming with on-device recommendations, ambient mode, SponsorBlock, and content filtering.</p>

<p align="center">
  <a href="https://www.gnu.org/licenses/gpl-3.0"><img src="https://img.shields.io/badge/License-GPL%20v3-blue.svg" alt="License: GPLv3"></a>
</p>

<p align="center">
  <a href="#fork-changes-over-stock-newpipe">Fork Changes</a> &bull;
  <a href="#comparison">Comparison</a> &bull;
  <a href="#supported-services">Supported Services</a> &bull;
  <a href="#building">Building</a> &bull;
  <a href="#license--credits">License &amp; Credits</a>
</p>

---

## Fork Changes Over Stock NewPipe

All additions and modifications on `fork` (built on top of upstream NewPipe without modifying `NewPipeExtractor` or Room DB schemas):

* **Local Recommendations Tab** ([write-up](/doc/LOCAL_RECOMMENDATIONS.md)): Adds a **Recommended** main-page tab (`Tab.Type.RECOMMENDED`) that builds a personalized feed 100% on-device from your watch history — featuring diverse seed selection with binge-watch protection (max 2 seeds per channel), bounded parallel fetching, `StreamItemFilterHelper` filtering, recency + co-occurrence scoring, channel diversity capping, pull-to-refresh, and a 2-hour memory + JSON disk cache (`local_recommendations_cache.json`) for fast cold starts.
* **Real-Time Ambient Mode** ([write-up](/doc/AMBIENT_MODE.md)): Samples live `SurfaceView` frames (API 26+, dark themes) to cast a smooth YouTube-style color glow behind the portrait video details header and a 3-band vertical gradient across fullscreen letterbox sidebars.
* **Remaining Time Timestamp** ([write-up](/doc/REMAINING_TIME.md)): Shows live, playback-speed-adjusted remaining time (`-MM:SS`) on the right-side player timestamp (tap to toggle total duration, with a **Settings > Video and Audio > Show remaining time** toggle, default ON).
* **Seekbar Buffer Visibility & 2K/4K Buffer Tuning** ([write-up](/doc/BUFFER_AND_SEEKBAR_OPTIMIZATION.md)): Keeps the white seekbar buffer bar always visible (including on SponsorBlock videos by drawing markers directly in `MarkableSeekBar.onDraw()`) and tunes `LoadController` (`90s–180s` forward buffer, `8s` rebuffer cushion, `30s` back buffer) for smoother 2K/4K playback on slow connections.
* **SponsorBlock Integration** ([write-up](/doc/SPONSORBLOCK_PORT.md)): Ported from PipePipe to automatically skip or highlight sponsored segments and other categories.
* **Content Filters & Channel Blocking** ([write-up](/doc/CONTENT_FILTERS_PORT.md)): Ported from PipePipe to filter out Shorts, Paid, and Upcoming items across feeds (including What's New and Local Recommendations), plus global **Block channel** (long-press menu with instant list removal and **Settings > Content > Blocked channels** manager).
* **Search in Page** ([write-up](/doc/SEARCH_IN_PAGE_PORT.md)): Ported from PipePipe to filter loaded items live from the top-right overflow menu across History, Local Playlists, Bookmarks, Channel tabs, Remote Playlists, and Recommended.
* **Fullscreen Screen Lock** ([write-up](/doc/SCREEN_LOCK_PORT.md)): Ported from PipePipe with bottom-sheet interception disabled when the player screen is locked.
* **Warm Colors (Blue-Light Filter)** ([write-up](/doc/WARM_COLORS.md)): Optional **Settings > Video and Audio** toggle that switches playback to a hardware `ColorMatrix` `TextureView` (`R=1.0, G=0.90, B=0.68`) for comfortable night viewing with pure blacks intact.
* **Pin Video to Top** ([write-up](/doc/PIN_VIDEO_TO_TOP_PORT.md)): Ported from PipePipe to keep the video pinned while scrolling details/comments.
* **MewPipe Branding** ([write-up](/doc/MEWPIPE_BRANDING.md)): Renames the release app label (`app_name`) to **MewPipe**.
* **Drawer Cleanup & MewPipe About Page** ([write-up](/doc/DRAWER_AND_ABOUT_CUSTOMIZATION.md)): Removes the Kiosks section and **Donate** from the navigation drawer, rebrands the Compose **About** page to **MewPipe** without Donate, and lists all fork features there.
* **History UI**: Hides watch count from history page items.
* **Side-by-Side Install & ABI**: Uses `org.schabi.newpipe.custom` so MewPipe installs alongside stock NewPipe and targets `arm64-v8a`.

---

## Comparison

| Feature / Area | Stock NewPipe | PipePipe | MewPipe (`fork`) |
| --- | --- | --- | --- |
| **Base & Scope** | Upstream reference app | Heavy feature fork (modified extractor/DB) | Focused fork on upstream NewPipe (zero extractor/DB changes) |
| **Local Recommendations** | Not included | Not included | **100% on-device** from watch history + disk cache |
| **Real-Time Ambient Mode** | Not included | Not included | **Live `PixelCopy` glow** in portrait & fullscreen |
| **Remaining Time Timestamp** | Total duration only | Total duration | **Clickable `-MM:SS`** (playback-speed adjusted, default ON) |
| **SponsorBlock** | Not included | Built-in | Ported from PipePipe |
| **Content Filters & Channel Blocking** | Not included | Built-in | Client-side Shorts/Paid/Upcoming + global **Block channel** |
| **Pin Video to Top & Screen Lock** | Not included | Built-in | Ported from PipePipe (+ locked bottom-sheet fix) |

---

## Supported Services

* YouTube & YouTube Music
* PeerTube (and its instances)
* Bandcamp
* SoundCloud
* media.ccc.de

---

## Building

```powershell
# Lint & debug compile
.\gradlew.bat runKtlint runCheckstyle compileDebugKotlin compileDebugJavaWithJavac

# Release APK (arm64-v8a)
.\gradlew.bat assembleRelease -x lintVitalRelease
```

---

## License & Credits

* Built on top of [NewPipe](https://github.com/TeamNewPipe/NewPipe) by TeamNewPipe, with selected features ported from [PipePipe](https://github.com/InfinityLoop1308/PipePipe).
* Licensed under the **GNU General Public License v3.0** ([GPLv3](https://www.gnu.org/licenses/gpl-3.0.en.html)).
