# TuneVault

[Português](README.md) | **English**

**Offline-First** Android media library manager featuring **real system folders (SAF) with *Auto-Healing***, a **lossless audio slicing studio (`FFmpeg`)**, an **adaptive unified player (`Media3`) with live multi-audio track switching**, and assisted local archiving (via `yt-dlp`) for podcasts, lectures, personal recordings, and public or *Creative Commons* media.

This repository serves a **dual portfolio purpose**:
1. **Modern Android engineering** (`Kotlin`, `Jetpack Compose`, `Material 3 Adaptive`, strict `Clean Architecture`, `Media3`, `Room v5`, `SAF`, `FFmpeg`, `WorkManager`, and `Hilt`).
2. **Agentic / Spec-Driven Engineering** — specifications, ADRs, session prompts, and handoff notes are intentionally kept in the repository to demonstrate how AI coding agents were orchestrated across 23 bounded sessions without architectural drift.

> [!TIP]
> **📘 Portfolio Highlight — Agentic Engineering Case Study & Retrospective:**
> Read **[`docs/05-agentic-engineering-retrospective.en.md`](docs/05-agentic-engineering-retrospective.en.md)** for a full quantitative post-mortem of how this ~59.8k-LOC Kotlin codebase was built: **what worked**, **real context token telemetry** (including `O(S)` doc growth, the hidden `46 KB` read-truncation cliff, and `.kt` file hotspots), and a **trade-off evaluation of 4 `O(1)` context-scaling architectures** across real-world scenarios.

> **Legal & distribution notice:** This project is published **strictly as source code** for educational, architectural study, and personal use. It is not distributed on Google Play and does not ship pre-built `.apk` binaries in *Releases*. TuneVault is not affiliated with Google or YouTube, does not host or distribute copyrighted content, and **does not bypass DRM**. Use it only with media you own, public-domain / *Creative Commons* content, or material you are authorized to archive, respecting copyright laws and platform Terms of Service.

---

## Architecture & Engineering Highlights

- **Strict Clean Architecture (`presentation → domain ← data/playback/worker`):**
  - The `domain/` package is **100% pure Kotlin** (`kotlin.*`, `kotlinx.coroutines.*`) — zero imports of `android.*`, `androidx.*`, Room, Ktor, Media3, or `YoutubeDL`.
  - Temporal and algorithmic rules live in immutable *Rich Domain Models* (`SlicingTimeline`, `AudioQualityClassifier`, `AudioLanguageFormatter`, `YoutubeUrlSanitizer`, `DiagnosticPayloadSanitizer`).
  - Expected failures flow through `AppResult<D, DomainError>` (`sealed interface`) with no silent `try/catch` blocks.
- **Public Storage (`SAF`) with `O(1)` *Auto-Healing* (`ADR-02`):**
  - Media is stored inside a user-selected public folder (`ACTION_OPEN_DOCUMENT_TREE`), accessible outside the app instead of trapped in `Android/data`.
  - Uses a `128 KB` fast content fingerprint (`first 64 KB + 8B file size + last 64 KB` via `FileChannel`): moving or renaming files externally reconciles database paths while preserving playlists, chapters, and playback history.
  - Hierarchical folder browser (`Root › Artist › Album`) with *breadcrumbs*, deferred *lazy staging*, safe renaming, and content-protected deletion.
- **Evolved Persistence (`Room v5`, 8 Tables + Non-Destructive Migrations):**
  - Versioned schemas (`1.json` → `5.json`) with explicit migrations (`1→2→3→4→5`), `CASCADE` foreign keys, and targeted query indexes.
  - Includes a local observability *ring-buffer* (`diagnostic_logs`, transactional cap of 200 entries) using `Head + Tail` truncation so the trailing `ERROR:` lines from `yt-dlp`/`FFmpeg` are never lost.
- **Automated Verification:**
  - **49 test suites / 326 unit tests** covering pure domain logic, mappers/serializers, SAF *Auto-Healing*, `yt-dlp`/`FFmpeg` builders, TTL caches, monotonic `oEmbed` vs `yt-dlp` races, `Media3` track selection, and ViewModels.

---

## Core Features

### 1. Offline Library, Real Folders (SAF) & Playlists
- Hybrid organization: **real physical folders** (hierarchical navigation with safe rename/delete and optional move-to-parent flow) + independent logical **playlists** stored in `Room`.
- ***Auto-Healing*:** reconciles external moves/renames and automatically indexes new media placed manually inside monitored folders.
- **Audio quality telemetry & audit (`Room v4`, `ADR-07`):** tracks real codec and effective bitrate (`OPUS`, `AAC`, `HE-AAC`, `MP3`, `FLAC`, `PCM`), flags degraded items (`< 96 kbps` or low-rate `HE-AAC`), exposes a quick filter chip in the Library, and offers a cooperative retroactive audit in Settings.

### 2. Lossless Slicing Studio & Tracklist Discovery
- **Zero-copy instant preview:** **Play Start**, **Play End**, and **Test Transition (`⇄`)** (plays the last 3s of the current track and jumps to the first 4s of the next without pre-cutting).
- **Atomic & safe editing:** decoupled start/end points, fine nudges (`-1s`, `-0.1s`, `+0.1s`, `+1s`), **Cascade Propagate**, playhead anchoring (`📍 Start here`), explicit boundary/overlap validation, and an **Undo** stack.
- **Assisted silence alignment (`FFmpeg silencedetect`):** includes duration-guided snapping to prevent cumulative *drift* while preserving *gapless* transitions.
- **4 tracklist sources (Strategy Pattern + Hilt `@IntoSet`):**
  1. Native chapters / video description (cached locally for offline use);
  2. Top comments / pinned comment with timestamps (on demand);
  3. **MusicBrainz WS/2 + Cover Art Archive** (`ADR-03`, official Ktor `UserAgent` plugin, retry/backoff with `Retry-After`, TTL cache, 2-step selection, multi-disc filtering, and duration calibration);
  4. Free-text timestamp paste or manual editing.
- **Flexible export:** lossless slicing (`-c copy` or *lossless-first* `FFmpeg` ladder with stream-level metadata handling for Ogg/Opus and cover-art sniffer), or **Save as Clickable Index Only** (zero extra disk usage).

### 3. Unified Offline Player (`Media3` + Live Multi-Audio Switching)
- Playback scopes: **Play All** (All/Audio/Video filter), **Folder/Subfolder only** (or recursive), and **Playlist**.
- `MediaSessionService` (`ExoPlayer`) with lock-screen/notification/Bluetooth controls, background video-as-audio playback, *Picture-in-Picture*, *Shuffle*, *Repeat*, speed (`0.5x`–`2.0x`), *Sleep Timer*, and automatic position resume.
- **Dedicated `Index` tab inside the Expanded Player:** chapter navigation, live bookmarking (`[+ Bookmark current time]`), offline extraction from cached descriptions, editing, and deletion.
- **Offline audio track / dub switching (`ADR-08` Part B):** inspects local `.mp4`/`.mkv` containers with 2+ audio tracks, presents a compact selector with friendly language labels (`PT-BR`, `EN`, codec/kbps/channels), and applies `TrackSelectionOverride` live without resetting `positionMs` or leaking overrides to the next queued item.

### 4. Capture Pipeline, Low Latency & Multi-Audio (`yt-dlp`)
- Direct browser/Firefox sharing (`ShareReceiverActivity` translucent overlay) with URL sanitization and classification (`YoutubeUrlSanitizer`: single video, playlist/album, or video-in-playlist, stripping tracking params and ephemeral `list=RD*` mixes).
- Modes: **Video**, **Music / Single Track** (default `Best Native` anti-48k/DRC selector with optional quick trim), **Album / Slice**, and **Playlist Batch** (`flat-playlist` inspection, library deduplication, and serial queue with per-track failure isolation).
- **Curated multi-audio (`ADR-08` Part A, `Room v5`):** discovers available language tracks and supports single-track selection for audio/albums or multi-stream embedding in `.mp4` (`--audio-multistreams`).
- **Low-latency pipeline (`ADR-06` Part B):** async native warm-up on app boot, fast YouTube `oEmbed` preview (`~150–350 ms`) with monotonic merge against full inspection, TTL metadata cache, self-healing *Sticky `player_client`*, `--concurrent-fragments 4`, and immediate cancellation of orphaned inspections on enqueue.
- **Quick reconfiguration & diagnostics:** `CANCELLED` cards reopen with prior presets restored; `FAILED` items and batches expose immediate summaries and full diagnostic dialogs (also browsable, filterable, copyable, and clearable in Settings).
- **Adaptive UI:** Material 3 Adaptive (`NavigationBar` on phones `< 600dp` vs `NavigationRail` + *Two-Pane* on tablets `≥ 840dp`), targeting Android 10–16 (`minSdk = 29`, `targetSdk = 36`, `arm64-v8a`, 16 KB page alignment).

---

## Agentic / Spec-Driven Engineering Workflow

This project was delivered across **23 completed sessions** using a structured AI-assisted workflow preserved in the repository:

- **[`AGENTS.md`](AGENTS.md):** lean technical constitution loaded into every session (architectural invariants, pinned dependencies, PowerShell 5.1 shell constraints, and progressive-disclosure docs map).
- **[`docs/01-product-and-ux.md`](docs/01-product-and-ux.md):** business rules (`RN-*`), flows, and adaptive wireframes (Phone vs 11" Tablet).
- **[`docs/02-architecture-and-oop.md`](docs/02-architecture-and-oop.md):** package layout, design patterns, pure domain contracts, and `Room` ER schema.
- **[`docs/03-technical-adrs.md`](docs/03-technical-adrs.md):** 8 Architecture Decision Records (`ADR-01` through `ADR-08`) locking algorithms, invariants, SQL migrations, and pitfalls *before* coding.
- **[`docs/04-agentic-task-plan.md`](docs/04-agentic-task-plan.md):** progress log for all 23 sessions (`[x]`), model routing (deep spec → fast/light execution), and *Handoff Notes* across clean chats.
- **[`SESSION_PROMPTS.md`](SESSION_PROMPTS.md):** context-bounded session prompts (1 fresh chat per session), scoped read lists, and mandatory Gradle verification gates.
- **[`docs/05-agentic-engineering-retrospective.en.md`](docs/05-agentic-engineering-retrospective.en.md):** **critical & quantitative methodology retrospective** — evaluates strengths, measures real token-consumption bottlenecks as the app scaled (`~85.2k` tokens across `.md` artifacts plus `.kt` hotspots), and compares 4 `O(1)` context-architecture designs with pros, collateral trade-offs, and best-fit scenarios (while keeping original `01..04` artifacts untouched for historical Git fidelity).

---

## Core Stack

| Layer | Technologies |
| :--- | :--- |
| **Language & UI** | Kotlin, Jetpack Compose, Material 3 Adaptive, Navigation Compose |
| **Architecture** | Clean Architecture (`presentation → domain ← data/playback/worker`), UDF (`StateFlow<UiState>`), pure Kotlin `domain` |
| **DI & Concurrency** | Hilt, Coroutines, Flow, WorkManager (`dataSync` / `mediaProcessing`) |
| **Persistence & SAF** | Room (`v5`, 8 tables, migrations `1→5`), DataStore Preferences, SAF + `FileChannel` *Fast Hash* |
| **Media & Extraction** | Media3 (`ExoPlayer` + `MediaSessionService`), `io.github.junkfood02.youtubedl-android` (`yt-dlp` + `FFmpeg`) |
| **Networking & JSON** | Ktor Client (CIO), Kotlinx Serialization (MusicBrainz WS/2, Cover Art Archive, `oEmbed`) |
| **Testing** | JUnit 4, `kotlinx-coroutines-test`, Turbine, MockK, Ktor MockEngine (49 suites / 326 tests) |

---

## Requirements & Build

- **Platform:** Android 10 through Android 16 (`minSdk = 29`, `targetSdk = 36`, `compileSdk = 36`).
- **Native ABI:** `arm64-v8a` (16 KB memory page-size aligned, `packaging.jniLibs.useLegacyPackaging = true`).
- **Environment:** JDK 17 and Android SDK 36 configured in `local.properties`.

Build, lint, and unit tests (Windows PowerShell):

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

*(Linux / macOS: `./gradlew testDebugUnitTest lintDebug assembleDebug`)*

The debug APK is written locally to `app/build/outputs/apk/debug/app-debug.apk`. For minified *release* builds (`.\gradlew.bat assembleRelease`), [app/proguard-rules.pro](app/proguard-rules.pro) keeps `youtubedl-android` (`library`, `common`, `ffmpeg`) and `org.apache.commons.compress.archivers.zip.**` (reflective `ExtraFieldUtils` — `ADR-01`).

---

## Current Status

All **23 planned sessions** are completed (`ADR-01` through `ADR-08`), including items that older docs listed as pending (MusicBrainz `HTTP 503` resilience, duration/multi-disc calibration, hierarchical SAF folder management, playlist batch automation, local observability, `oEmbed` / Sticky Client acceleration, audio fidelity telemetry, and offline multi-audio switching in `Media3`).

Future changes (such as further modularizing the agentic documentation and ongoing field refinements) follow the ADR-first workflow before implementation.

---

## License

Licensed under the **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**, ensuring compatibility with `FFmpeg` (GPLv3) binaries packaged via `io.github.junkfood02.youtubedl-android`.
