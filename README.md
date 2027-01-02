<div align="center">

# Apple Patches

<br>

<p align="center">
  <a href="https://github.com/apple-bonkers/morphe-patches/releases/latest"><img src="https://img.shields.io/github/v/release/apple-bonkers/morphe-patches?style=flat-square&color=blue" alt="GitHub Release"></a>
  <a href="https://github.com/apple-bonkers/morphe-patches/releases"><img src="https://img.shields.io/github/v/release/apple-bonkers/morphe-patches?include_prereleases&sort=semver&style=flat-square&label=pre-release&color=orange" alt="GitHub Pre-release"></a>
  <a href="https://github.com/apple-bonkers/morphe-patches/actions"><img src="https://img.shields.io/github/actions/workflow/status/apple-bonkers/morphe-patches/release.yml?branch=main&style=flat-square&label=CI" alt="CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/apple-bonkers/morphe-patches?style=flat-square" alt="License"></a>
  <a href="https://morphe.software"><img src="https://img.shields.io/badge/Morphe-compatible-00D26A?style=flat-square" alt="Morphe Compatibility"></a>
  <a href="https://play.google.com/store/apps/details?id=com.apple.android.music"><img src="https://img.shields.io/badge/Apple%20Music-v7.0.0--7.1.0-FA243C?logo=apple-music&logoColor=white&style=flat-square" alt="Apple Music 7.0.0-7.1.0"></a>
  <a href="https://play.google.com/store/apps/details?id=com.amazon.mShop.android.shopping"><img src="https://img.shields.io/badge/Amazon%20Shopping-v32.21.0.100-FF9900?style=flat-square" alt="Amazon Shopping 32.21.0.100"></a>
</p>

<p align="center">
  <strong>Custom patches by Nich87, features added by applebonkers, for use with <a href="https://morphe.software">Morphe</a>.</strong><br>
  This is an independent project based on the <a href="https://github.com/MorpheApp/morphe-patches-template">Morphe patches template</a>.<br>
  Provides Apple Music patches (Liquid Glass bottom bar, custom fonts, LRCLIB &amp; local lyrics, on-device pronunciation guides, a full-song lyrics editor, on-device stereo &amp; Dolby Atmos vocal separation, library backup/downloads, and Japanese metadata repair) and Amazon Shopping patches (ad removal, clean share links, hiding the Alexa AI/Rufus tab and upsells, disabling screenshot detection/telemetry/video autoplay, and opening external links in your browser). Each patch can be selected independently.
</p>

</div>

## Using the patches

Add the source to Morphe Manager with the button below, or enter `https://github.com/apple-bonkers/apple-patches` manually.

<a href="https://morphe.software/add-source?github=apple-bonkers/apple-patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

Enable pre-releases for development builds from `dev`.

## Patches

<!-- PATCHES_START EXPANDED -->
> **[v1.20.0-dev.1](https://github.com/apple-bonkers/apple-patches/releases/tag/v1.20.0-dev.1)**&nbsp;&nbsp;•&nbsp;&nbsp;`dev`&nbsp;&nbsp;•&nbsp;&nbsp;67 patches total
<details open>
<summary>📦 Apple Music&nbsp;&nbsp;•&nbsp;&nbsp;59 patches</summary>
<br>

**Package name:** `com.apple.android.music`

**🎯 Supported versions:**

| 7.1.0 | 7.0.3 | 7.0.2 | 7.0.1 | 7.0.0 |
| :---: | :---: | :---: | :---: | :---: |

| 💊&nbsp;Patch | 📜&nbsp;Description | ⚙️&nbsp;Options |
|----------|----------------|-----------|
| [10-band equalizer](#10-band-equalizer) | Adds a 10-band peaking EQ with preamp, bass/treble shelves, built-in presets, AutoEq database browser/import, and per-output-device profiles (Speaker, Bluetooth, Wired/USB). Replaces the native Equalizer button under Settings > Audio. |  |
| [8D audio](#8d-audio) | Adds a pure-Java rotating 8D audio effect with Classic Orbit, Wide Hall, and Gentle Sway presets plus speed, width, reverb, and direction controls under Apple Patches > Audio and the Now Playing audio quality sheet. |  |
| [Add a song to multiple playlists](#add-a-song-to-multiple-playlists) | Select multiple playlists in Apple's Add to Playlist screen and add the song to all selected playlists in order. |  |
| [Android Auto album and artist browsing](#android-auto-album-and-artist-browsing) | Browse a library album or artist in Android Auto and play its songs in order starting at the selected track. |  |
| [Android Auto full library lists](#android-auto-full-library-lists) | Adds Songs to the Android Auto library and shows complete song, album, artist, and playlist lists. |  |
| [Android Auto full playback queue](#android-auto-full-playback-queue) | Show all upcoming tracks in a single scrollable Android Auto playback queue. |  |
| [Apple Music clone support](#apple-music-clone-support) | Use with Morphe's Clone app to install a separately signed copy alongside Apple Music. |  |
| [Audio quality signal path](#audio-quality-signal-path) | Shows the live audio signal path (current output, source format, resampling, playback device, connected hardware, and Bluetooth codec) when you tap a Now Playing quality badge. |  |
| [Blur unfocused lyrics](#blur-unfocused-lyrics) | Blurs unfocused synced lyrics during playback. Can be turned off in Lyrics settings. Requires Android 12 or later. |  |
| [Classic Replay highlight reel](#classic-replay-highlight-reel) | Renders Apple Music Replay 2026 (and newer) highlight reels in the classic 2025, 2024, or 2023 format—or the original 2026 format—via an in-Replay switcher with accurate year branding, localized strings, image/video sharing, and an optional toggle to apply the chosen format to earlier years (2022–2025). |  |
| [Classic playlist collage artwork](#classic-playlist-collage-artwork) | Creates new playlists with the classic 4-up track collage artwork instead of auto-generated title-gradient covers, while keeping custom photo uploads and manual cover style selection. |  |
| [Crossfade settings](#crossfade-settings) | Adds expanded Crossfade controls (Automatic/Manual, duration slider, smooth skip, and exclusion rules) under Settings > Audio using Apple Music's native crossfade engine. |  |
| [Custom font](#custom-font) | Replaces Apple Music's font across views, Compose screens, and lyrics using imported .ttf/.otf/.ttc files or system fonts, with optional SF Pro Latin preservation and per-scope settings. |  |
| [Custom launcher icon](#custom-launcher-icon) | Recreates the classic white music note on a pink-to-red gradient, or uses your own PNG launcher icon. | • Custom icon<br>• Themed icon |
| [Default startup tab](#default-startup-tab) | Choose which tab (Home, New, Radio, Library, or Search) opens when launching Apple Music under Apple Patches > Appearance and controls. |  |
| [Disable audio ducking](#disable-audio-ducking) | Prevents notifications and navigation prompts from lowering music volume. Can be turned off in settings. |  |
| [Discord Rich Presence](#discord-rich-presence) | Shares playback on Discord using local IPC or OAuth, with optional song and project buttons. | • Discord Application ID |
| [Dolby Atmos (Binaural)](#dolby-atmos-binaural) | Enables Dolby Atmos playback on phones without native Dolby Atmos using Apple's binaural mix, with Automatic (headphones and earbuds only), Always On (including phone speakers), and Off modes in Audio settings. |  |
| [Fix Ethernet connectivity](#fix-ethernet-connectivity) | Uses Wi-Fi settings for lyrics, browsing, streaming quality and downloads over Ethernet. |  |
| [Fix Wear OS media controls](#fix-wear-os-media-controls) | Lets watch companion apps with notification access control playback and select upcoming songs. |  |
| [Fix album artist navigation](#fix-album-artist-navigation) | Recovers the artist ID for album headers when Apple Music returns incomplete artist relationships, so tapping the artist name consistently opens the artist profile. |  |
| [Fix playlist header metadata](#fix-playlist-header-metadata) | Keeps audio badges and the updated date when a playlist refresh omits them from the catalog response. |  |
| [Fix search history download icon flicker](#fix-search-history-download-icon-flicker) | Keeps the downloaded icon stable for songs in Recently Searched. |  |
| [Hide bottom bar tabs](#hide-bottom-bar-tabs) | Choose which tabs appear in the phone bottom bar and tablet navigation in Apple Music settings. |  |
| [Immersive player](#immersive-player) | Expand Now Playing artwork edge to edge, hide system bars and fade controls after inactivity. |  |
| [Keep playback controls visible in lyrics](#keep-playback-controls-visible-in-lyrics) | Adds a switch in Lyrics settings to keep playback controls visible during playback and scrolling. Off by default. |  |
| [Keep playing after closing](#keep-playing-after-closing) | Keeps music playing when you swipe Apple Music away from recent apps. |  |
| [LRCLIB lyrics](#lrclib-lyrics) | Loads synced and unsynced lyrics from LRCLIB (lrclib.net) with automatic matching, manual search, per-song overrides, timing offsets, LRC export, and a source indicator. Can be used standalone or alongside Local LRC lyrics. |  |
| [Library import, export and downloads](#library-import-export-and-downloads) | Adds JSON library and playlist backups, additive import, and a native download action for the entire library. |  |
| [Liquid Glass bottom bar](#liquid-glass-bottom-bar) | Adds live refractive glass to Apple Music's mini-player, bottom tabs, tablet sidebar, top navigation, floating buttons, playlist actions and search bar, with an animated selection lens and a glass transition between the mini-player and Now Playing. Android 13 or newer is required for refraction and for adjusting blur and opacity in settings. |  |
| [ListenBrainz scrobbling](#listenbrainz-scrobbling) | Scrobbles played tracks and sends Now Playing updates to ListenBrainz using your personal user token. Configure in Apple Patches > Services. |  |
| [Local LRC lyrics](#local-lrc-lyrics) | Loads local LRC and Apple TTML files for individual songs or from an auto-matched folder, and accepts pasted plain text, LRC, or Apple TTML. Works offline with per-song overrides, timing offsets, LRC export, and a source indicator. Works standalone or alongside LRCLIB lyrics. |  |
| [Local smart playlists](#local-smart-playlists) | Builds local smart playlists from grouped playlist and song rules, with optional limits, sorting, and live updates. |  |
| [Lyrics editor](#lyrics-editor) | Adds an Apple Music-style full-song lyrics editor (accessed by long-pressing any lyric line) with batch editing, timing adjustments, interlude insertion with native three-dot indicators, LRC export, and edit restore controls. |  |
| [Lyrics frame rate limit](#lyrics-frame-rate-limit) | Caps syllable-synced lyrics at 60 or 90 fps and line-synced lyrics at 60 fps. Off by default in Lyrics settings. |  |
| [Material You accent](#material-you-accent) | Sets Apple Music's accent to a custom HEX color or the Android 12+ system palette. | • Custom accent color |
| [Mini-player previous button](#mini-player-previous-button) | Adds Apple Music's previous track button to the left of play/pause in the phone mini-player. |  |
| [Minimize bottom bar on scroll](#minimize-bottom-bar-on-scroll) | Combines the mini-player and bottom tabs into one row when scrolling down on phones. The left button can follow the current tab or open a tab you choose. |  |
| [Music recommendations](#music-recommendations) | Adds a Library section with Apple Music songs picked from listening history, favorite genres and related artists. |  |
| [Now Playing swipe gestures](#now-playing-swipe-gestures) | Swipe left or right to change tracks on Now Playing, the mini-player, or the track header in Lyrics and Queue. Swipe up on Now Playing to open Lyrics or Queue. |  |
| [On-device pronunciation guides](#on-device-pronunciation-guides) | Generates on-device pronunciation guides for Apple Music, custom, and external lyrics (offline Japanese Kuromoji dictionary and Android ICU) with word-synced karaoke and unsynced lyrics support. |  |
| [On-device vocal separation](#on-device-vocal-separation) | Adds a vocal and accompaniment mix slider to the lyrics screen. Supports stereo and Dolby Atmos PCM after a one-time model download. |  |
| [Playback history](#playback-history) | Adds a Library section for browsing and playing recently played Apple Music tracks. |  |
| [Playback quality switch](#playback-quality-switch) | Choose Dolby Atmos, Apple’s binaural mix or the highest available stereo quality in the Now Playing Audio Quality sheet. Streams an alternate format when needed and keeps downloads available offline. |  |
| [Pre-buffer tuning](#pre-buffer-tuning) | Adds Normal, Balanced, High, and Lossless Max presets tuning ExoPlayer's in-memory pre-buffer durations under Apple Patches > Audio without modifying disk cache. |  |
| [Predictive back gesture](#predictive-back-gesture) | Slide back with a swipe, the Back button or the toolbar arrow. Swipe back to collapse Now Playing. Requires Android 14 or later. |  |
| [Pure Black (AMOLED) theme](#pure-black-amoled-theme) | Overrides dark-mode window and surface backgrounds to pure #000000 with an optional subtle #0A0A0A card lift, preserving Material You accents, Liquid Glass, and Now Playing artwork backgrounds. | • Card surface style |
| [Repair Japanese library metadata](#repair-japanese-library-metadata) | Finds romanized library metadata and repairs selected songs using Japanese catalog data, preserving library entries and syncing changes to the account. |  |
| [Repair unavailable library tracks](#repair-unavailable-library-tracks) | Detects unavailable tracks in the library and playlists, compares playable album replacements using Apple Music equivalents, ISRC and catalog search, and repairs selected tracks while preserving playlist positions. |  |
| [Samsung Modes and Routines support](#samsung-modes-and-routines-support) | Adds Apple Music to Samsung Modes and Routines' Play music action so a routine can resume the current playback queue. |  |
| [Silence trimmer](#silence-trimmer) | Automatically trims leading or sustained dead air below a configurable dB threshold and minimum silence duration under Apple Patches > Audio. |  |
| [Sleep timer](#sleep-timer) | Adds a sleep timer under Apple Patches > Audio with preset durations, custom minutes, end-of-track stop, and optional 15-second fade out. |  |
| [Song tempo and key](#song-tempo-and-key) | Shows the tempo and key of the current song below the audio quality badge on Now Playing. |  |
| [Spatial Audio Engine](#spatial-audio-engine) | Adds Android 13+ Spatializer & Sony head-tracking integration (Pixel), double-spatialization protection for Pixel and Samsung, universal pure-Java DSP modes (Sennheiser-friendly crossfeed, 360° stereo upmix, and Dolby Atmos PCM binaural rendering), and per-device profiles under Apple Patches > Audio. |  |
| [Speed and pitch presets](#speed-and-pitch-presets) | Adds Nightcore, Slowed + Reverb, Daycore, and custom speed, pitch, and reverb controls under Apple Patches > Audio and the Now Playing audio quality sheet. Keeps playback progress and synced lyrics aligned with the active playback speed. |  |
| [Tablet split-view Now Playing](#tablet-split-view-now-playing) | Switches navigation and Now Playing with the window shape. Wide windows use tablet navigation and two columns for Now Playing, lyrics and Up Next. Square and tall windows use the phone layout. |  |
| [USB DAC bit-perfect output](#usb-dac-bit-perfect-output) | Adds bit-perfect USB DAC output to bypass Android resampling and mixing via Android 14+ USB exclusive/native-rate mixer modes or an experimental userspace USB Direct driver with DAC hardware volume. Configured from the Now Playing audio quality sheet. |  |
| [Volume fade](#volume-fade) | Smoothly ramps volume down before pausing, up when resuming, and optionally on seek. Configurable under Apple Patches > Audio. |  |
| [lrc.red lyrics](#lrc-red-lyrics) | Loads synced word/line TTML, Lyricsfile, and LRC lyrics from lrc.red alongside local LRC files, pasted lyrics, per-song overrides, timing offsets, LRC export, and a source indicator. |  |

</details>

<details open>
<summary>📦 Amazon Shopping&nbsp;&nbsp;•&nbsp;&nbsp;8 patches</summary>
<br>

**Package name:** `com.amazon.mShop.android.shopping`

**🎯 Supported versions:**

| 32.21.0.100 |
| :---: |

| 💊&nbsp;Patch | 📜&nbsp;Description | ⚙️&nbsp;Options |
|----------|----------------|-----------|
| [Clean share links](#clean-share-links) | Strips tracking parameters from shared Amazon URLs and shortens product links to amazon.<tld>/dp/<ASIN>. |  |
| [Disable screenshot detection](#disable-screenshot-detection) | Disables Amazon Shopping's screenshot share-sheet detection and screen capture blocking. |  |
| [Disable telemetry and analytics](#disable-telemetry-and-analytics) | Blocks Amazon Shopping metrics, telemetry, and analytics WebView requests without affecting browsing or checkout. |  |
| [Disable video autoplay](#disable-video-autoplay) | Prevents product and live videos from autoplaying inside Amazon Shopping pages until you tap play. |  |
| [Hide Alexa AI / Rufus tab](#hide-alexa-ai-rufus-tab) | Removes the Rufus / Alexa AI tab from the bottom navigation bar. |  |
| [Hide shopping upsells and clutter](#hide-shopping-upsells-and-clutter) | Hides Amazon Live, Prime/Audible/Kindle promo banners, Subscribe & Save upsells, and cross-sell carousels like Frequently Bought Together. |  |
| [Open external links in browser](#open-external-links-in-browser) | Opens non-Amazon links in your default browser instead of inside Amazon Shopping's WebView, while keeping auth and payment flows in-app. |  |
| [Remove ads](#remove-ads) | Blocks Amazon ad/tracking requests and hides sponsored results in product and search pages. |  |

</details>

<!-- PATCHES_END -->

## Development

Use JDK 21 and Android SDK Platform 36. Authenticate GitHub CLI with the
`read:packages` scope, then build on `dev`:

```sh
gh auth refresh --hostname github.com --scopes read:packages
./scripts/gradle.sh buildAndroid
```

The Android bundle is written to `patches/build/libs/patches-*.mpp`.
The local launcher reads credentials from GitHub CLI and uses a separate
temporary Gradle cache. It does not store the token in this repository.

See [DEVELOPMENT.md](DEVELOPMENT.md) for setup, validation and release rules,
and [CONTRIBUTING.md](CONTRIBUTING.md) for contributions. Coding agents must
also read [AGENTS.md](AGENTS.md) and the repository's development skill.

## License

Licensed under [GPLv3](LICENSE), with the name restrictions in [NOTICE](NOTICE).

## Credits
Huge thanks to Nich87 for adding most of the Apple Music patches.
