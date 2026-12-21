# TuneVault

[Português](README.md) | **English**

Personal-use, **Offline-First** Android application to download videos and music from YouTube, slice albums and compilations with precision, organize your library in real device folders (SAF) and playlists with *Auto-Healing*, and play everything offline (including video audio in the background).

> **Personal use notice:** This project is built for personal use and studying modern Android architecture (`Kotlin`, `Jetpack Compose`, `Clean Architecture`, `Media3`, `Room`, and `SAF`). It is not affiliated with Google or YouTube and does not host or distribute copyrighted content. Please respect copyright laws and the Terms of Service of the platforms you use.

---

## About the idea

**TuneVault** lets you download videos, songs, full albums, concerts, and podcasts while on Wi-Fi and take everything with you for **100% offline** playback, without locking your files inside inaccessible internal Android directories (`Android/data`).

It brings together in a single app:
- Fast downloads (including directly from Firefox/browser **Share** menus);
- Assisted album slicing into individual tracks without quality loss;
- Clickable chapter indexes for podcasts and long videos kept as a single file;
- Hybrid organization using real physical folders plus independent playlists that don't break when you move or rename files from your phone's file manager or PC.

---

## Main features

- **Capture & Download (Video & Music):**
  - Paste a link directly in the app or share from Firefox, other browsers, or YouTube (`ShareReceiverActivity` translucent overlay, without leaving the browser).
  - Automatic cleanup of mobile URLs and tracking/mix parameters (`m.youtube.com`, `youtu.be`, `/shorts/`, `/live/`, `list=RD...`).
  - Three modes: **Video** (selectable resolution), **Music / Single Track** (`M4A/AAC`, `Opus`, or `MP3`, with optional quick trim), and **Album / Compilation** (downloads raw audio and sends it to the Slicing Studio).
  - Background queue with progress notifications (`WorkManager` + Android 13–16 compliant *Foreground Services*).
  - Automatic local caching of YouTube description and native chapters for offline use.

- **Tracklist & Chapter Discovery:**
  - Extraction from **native YouTube chapters or video description** (works offline after download).
  - On-demand lookup in **top comments and pinned comment** containing timestamps.
  - Planned/under-fix **MusicBrainz + Cover Art Archive** integration *(see [Known issues & next steps](#known-issues--next-steps))*.
  - **Free-text paste** from any source with timestamps (Wikipedia, Discogs, Setlist.fm) or manual editing.

- **Audio Slicing Studio:**
  - Instant local preview with **Play Start**, **Play End**, and **Test Transition (`⇄`)** (plays the last 3s of the current track and jumps to the first 4s of the next, without pre-cutting files).
  - Decoupled start and end points (drops gaps, silences, or banter between tracks).
  - Fine adjustments (`-1s`, `-0.1s`, `+0.1s`, `+1s`) with a **Cascade Propagate** toggle to shift all following tracks at once.
  - **Snap to Silence** (*Auto-Snap* via `FFmpeg silencedetect`) and immediate **Undo**.
  - Lossless export (`-c copy`, with optional conversion), embedded metadata, cover art, optional playlist creation, and optional raw-file cleanup.
  - Alternative **Save as Clickable Index Only** (zero extra disk space and zero reprocessing).

- **Real Folders (SAF), Playlists & *Auto-Healing*:**
  - Storage inside a public folder chosen by the user via *Storage Access Framework* (e.g. `Music/TuneVault`).
  - Logical playlists in `Room`, independent from the physical folder layout.
  - ***Auto-Healing*:** uses a fast content fingerprint (`file size + partial hash of first 64 KB and last 64 KB` via `FileChannel`). If you move or rename files with your file manager or PC, the app reconciles paths while preserving playlists and chapters, and automatically imports new media placed in the folder.

- **Unified Offline Player (Audio & Video):**
  - Playback scopes: **Play All** (All/Music/Video filter), **Play Folder/Subfolder only** (or including child subfolders), and **Play Playlist**.
  - `MediaSessionService` (Media3/ExoPlayer) with lock-screen, notification, and Bluetooth controls.
  - **Video-as-audio in background:** minimizing the app or locking the screen keeps the audio playing (with optional *Picture-in-Picture* support).
  - Dynamic queue, *Shuffle*, *Repeat*, playback speed (`0.5x`–`2.0x`), *Sleep Timer*, and automatic position resume.
  - Dedicated **Index** tab inside the Expanded Player to jump to, create (`[+ Bookmark current time]`), extract offline from description, edit, and delete chapters without cluttering library lists.

- **Adaptive UI & Maintenance:**
  - **Material 3 Adaptive** layout designed for phones (`< 600dp`, `NavigationBar`) and tablets (`≥ 840dp`, `NavigationRail` + *Two-Pane* layout in Library and Studio).
  - In-app `yt-dlp` binary updater and manual scan/reconciliation diagnostics button in **Settings**.

---

## Basic usage

1. **Initial setup:** On first launch, pick a **public root folder** (for example, `Music/TuneVault`) so your files stay accessible outside the app.
2. **Download a song or video:**
   - Open the **Download** tab and paste a link, **or**
   - From Firefox/browser/YouTube, tap **Share → TuneVault**, choose the mode (**Music**, **Video**, or **Album / Slice**), destination folder (and optional playlist), and confirm.
3. **Slice a full album:**
   - In the **Studio** tab, open the draft created by the download (or any long audio file from the Library).
   - Import the tracklist (YouTube description, comments, or pasted text), verify cuts using **Test Transition (`⇄`)**, adjust as needed (enable **Cascade Propagate** when there's an intro), and tap **Slice into Files** — or **Save as Clickable Index Only**.
4. **Organize and listen offline:**
   - In the **Library** tab, switch between **All**, **Folders**, and **Playlists**.
   - Tap the **`▶`** button next to any folder or playlist to immediately play that scope.
   - For long videos or podcasts, open the Expanded Player and use the **Index** tab to jump between topics or bookmark new moments.
5. **Maintenance:**
   - If YouTube changes its API and a download fails, update `yt-dlp` from **Settings**.
   - If you move or add files manually inside the app folder, run **scan/reconcile** from the Library or Settings.

---

## Requirements & build

- **Platform:** Android 10 through Android 16 (`minSdk = 29`, `targetSdk = 36`, `compileSdk = 36`).
- **Native ABI:** `arm64-v8a` (16 KB memory page-size aligned, with `packaging.jniLibs.useLegacyPackaging = true`).
- **Build environment:** JDK 17 and Android SDK 36 configured in `local.properties`.

Build and test commands (Windows PowerShell):

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

*(Linux / macOS: `./gradlew testDebugUnitTest assembleDebug`)*

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

---

## Core stack

- **Language & UI:** Kotlin, Jetpack Compose, Material 3 Adaptive, Navigation Compose.
- **Architecture:** Clean Architecture (`presentation → domain ← data/playback/worker`), UDF (`StateFlow<UiState>`), 100% pure Kotlin `domain`.
- **DI & Async:** Hilt, Coroutines, Flow, WorkManager.
- **Persistence & Storage:** Room (SQLite), DataStore Preferences, Storage Access Framework (SAF) + `FileChannel` *Fast Hash*.
- **Media & Extraction:** Media3 (`ExoPlayer` + `MediaSessionService`), `io.github.junkfood02.youtubedl-android` (`yt-dlp` + `FFmpeg`).
- **Networking & Serialization:** Ktor Client (CIO) + Kotlinx Serialization.

---

## Known issues & next steps

- **MusicBrainz returning `HTTP 503` (pending fix):** Official tracklist/timestamp lookup via MusicBrainz currently fails with `HTTP 503` (rate limiting/server load). The planned fix (Session 12) includes:
  - Installing Ktor's official `UserAgent` plugin;
  - Longer spacing between requests, automatic retry with backoff, and `Retry-After` handling;
  - 2-step on-demand lookup (list releases in 1 request, fetch tracks only for the selected release);
  - Short-TTL in-memory cache and clear diagnostic messaging (`global` vs `per-ip`).
- **Hierarchical folder management (planned — Session 13):** `General Folder › Artist › Album` browser with *breadcrumbs*, subfolder creation at the current level, safe renaming, and content-protected deletion across download, slicing, and library flows.

---

## Internal documentation

Full product specifications, architecture, ADRs, and session plan live in [`docs/`](docs/):
- [`docs/01-product-and-ux.md`](docs/01-product-and-ux.md) — Business rules, flows, and wireframes.
- [`docs/02-architecture-and-oop.md`](docs/02-architecture-and-oop.md) — Architecture, domain contracts, and Room schema.
- [`docs/03-technical-adrs.md`](docs/03-technical-adrs.md) — Critical technical decisions (`ADR-01` to `ADR-05`).
- [`docs/04-agentic-task-plan.md`](docs/04-agentic-task-plan.md) — Progress log and upcoming sessions.

---

## License

To be defined before final repository publication.
