# 05 — Agentic Engineering Retrospective: What Worked, Scaling Bottlenecks & `O(1)` Context Architecture

[Português](05-agentic-engineering-retrospective.md) | **English** · [← Back to main README](../README.en.md)

> [!IMPORTANT]
> **Why were the original files (`AGENTS.md`, `SESSION_PROMPTS.md`, and `docs/01..04`) kept without retroactive refactoring?**
> This document critically evaluates the AI-assisted engineering methodology used to build **TuneVault** across **23 bounded sessions**. We deliberately chose **not to retroactively split or rewrite** the original development artifacts after completion: keeping them intact preserves 100% traceability against the Git commit history and transparently showcases both the practices that sustained a **~59.8k-line Kotlin** codebase with zero architectural drift and the real token-consumption bottlenecks that emerged as the app grew — along with how to redesign context architecture for `O(1)` scaling.

---

## 1. Project Overview & Empirical Delivery Metrics

**TuneVault** was built using ***Spec-Driven Agentic Engineering***: no complex feature was ever requested via open-ended prompting (*"build a media player"* or *"add dubbing support"*). Instead, every capability first went through formal business-rule specification (`RN-*`), pure domain contract design, and *Architecture Decision Records* (`ADR-01` through `ADR-08`), followed by isolated execution sessions gated by mandatory compile, lint, and unit-test verification.

### 1.1. Delivered Codebase Snapshot (End of Session 23)

| Layer / Scope | Kotlin Files | Lines of Code | Role & Verified Invariant |
| :--- | ---: | ---: | :--- |
| `domain/` (Pure Domain) | 51 | 6,507 | **0 Android/framework imports** (lean average of `127` LOC/file) |
| `data/` (Room v5, SAF, Ktor, `yt-dlp`, `FFmpeg`) | 50 | 10,106 | 8 SQLite tables, non-destructive migrations `1→5`, `O(1)` *Auto-Healing* |
| `presentation/` (Compose Material 3 Adaptive) | 36 | 21,825 | UDF (`StateFlow<UiState>`), adaptive Phone `<600dp` & Tablet `≥840dp` UI |
| `playback/` (`Media3` / `ExoPlayer`) | 7 | 2,000 | `MediaSessionService`, background video-as-audio & live multi-audio switching |
| `core/` + root (`Hilt`, `AppResult`, `Theme`) | 18 | 1,399 | Explicit typed error handling with zero silent `try/catch` blocks |
| `worker/` (`WorkManager` Android 13–16) | 5 | 1,013 | Serial queue resilient to Android 15/16 `dataSync` / `mediaProcessing` timeouts |
| **Subtotal — Production Code (`src/main`)** | **167** | **42,850** | Clean `assembleDebug` + `lintDebug` (`0` errors) |
| **Unit Test Suite (`src/test`)** | **50** | **16,931** | **49 test suites / 326 unit tests** (`100%` passing) |
| **Total Kotlin Codebase** | **217** | **59,781** | Delivered across **23 context-bounded sessions** |

---

## 2. What Worked Exceptionally Well (Methodology Strengths)

Five methodological decisions prevented the architectural drift typically seen when AI coding agents generate tens of thousands of lines of code:

1. **Always-Loaded, Lean Technical Constitution ([`AGENTS.md`](../AGENTS.md) — `37` lines / `~1,145` tokens):**
   - Locked non-negotiable boundaries from Turn 1: zero `android.*` imports inside `domain/`, no `BaseViewModel` inheritance, strict pinning to the active `junkfood02/youtubedl-android` fork, 16 KB page-size alignment (`arm64-v8a`), and **Windows PowerShell 5.1** command rules (eliminating wasted turns from `&&` chaining or POSIX-only flags).
2. **Design Before Code (*ADR-First* in [`docs/03-technical-adrs.md`](03-technical-adrs.md)):**
   - Subtle platform pitfalls — such as YouTube HLS `itag 234` omitting `abr` (`ADR-07`), `FFmpeg` writing Ogg/Opus tags at stream level `0:a:0` rather than container level (`ADR-07`), `Head + Tail` log truncation preserving trailing `ERROR:` diagnostics (`ADR-06`), and clearing `Media3` `TrackSelectionOverride` across queue transitions (`ADR-08`) — were solved in ADRs *before* coding started, preventing dozens of costly trial-and-error loops.
3. **`1 Fresh Chat per Session` + `Handoff Notes` Isolation:**
   - Eliminated stale compiler log buildup (*context rot*) across sessions and forced cross-session state transfer into at most 3 concise bullet points at the top of the task plan.
4. **Mid-Project Tactical Evolution (*Carbon-Spec → Light-Exec*):**
   - During Phase 5 (Sessions `12–23`), we recognized that running heavy reasoning models for every coding turn was wasteful once contracts were locked. Separating **deep architectural specification (ADRs)** from **fast contract-bound execution** — paired with **backward-compatible defaults** on domain interfaces/DTOs (preventing cascading test-fake breakage across 49 suites) and **filtered mid-session Gradle checkpoints** — sharply reduced rework.
5. **Deterministic Verification Gate:**
   - No session could be marked `[x]` without `testDebugUnitTest`, `lintDebug`, and `assembleDebug` passing cleanly.

---

## 3. What We Learned at Scale: Diagnosing Context & Token Bottlenecks

The biggest lesson from scaling TuneVault from its initial MVP (Sessions `01–11`) to a full-featured ~60k-LOC application (Session `23`) was unmistakable: **a documentation layout that feels lightweight at Session 10 silently imposes a growing `O(S)` token tax unless engineered up front for `O(1)` constant context overhead.**

### 3.1. Why Unnecessary Context Is Multiplicatively Expensive in Agentic Loops

In tool-using coding agents, a session is never a single LLM call. A typical implementation session spans `T ≈ 15 to 25` turns (reading docs, searching code, reading `.kt` files, batching edits, running Gradle, inspecting test failures, fixing, and re-verifying). Because **every turn resends the accumulated conversation history**, excess context loaded in early turns compounds across the entire session:

$$\text{Billed Input Tokens} \approx \sum_{t=1}^{T} \text{Accumulated Context}_t$$

In concrete terms: **pulling `35,000` unnecessary tokens on Turn 1 of a 20-turn session does not waste `35,000` tokens — it wastes roughly `600,000 to 700,000` billed input tokens across that single session** (even with prompt caching, it still increases latency, crowds active attention, and burns rate/quota budgets).

### 3.2. Real Documentation Artifact Telemetry (End of Session 23)

*(Standardized estimate: `1 token ≈ 3.8 bytes` across mixed prose + Kotlin/SQL code snippets).*

| File | Size (Bytes) | Lines | Est. Tokens | Intended Read Scope vs. Practical Reality |
| :--- | ---: | ---: | ---: | :--- |
| [`AGENTS.md`](../AGENTS.md) | 4,350 B | 37 | **~1,145** | Auto-loaded every session (already lean, ~250 tokens trimmable). |
| [`docs/02-architecture-and-oop.md`](02-architecture-and-oop.md) | 29,133 B | 550 | **~7,667** | Only 1 section/table needed; full read pulls unrelated contracts. |
| [`docs/01-product-and-ux.md`](01-product-and-ux.md) | 41,980 B | 305 | **~11,047** | Only 1–2 `RN-*` rules needed; full read pulls all 6 modules + wireframes. |
| [`SESSION_PROMPTS.md`](../SESSION_PROMPTS.md) | 57,306 B | 585 | **~15,081** | **0 tokens needed by the agent** (human copy-paste input), yet listed in `AGENTS.md`. |
| [`docs/03-technical-adrs.md`](03-technical-adrs.md) | 85,439 B | 553 | **~22,484** | Only 1 ADR needed per session (`~0.5k` to `~6.7k` tok), but bundled all 8 ADRs in one file. |
| [`docs/04-agentic-task-plan.md`](04-agentic-task-plan.md) | 105,573 B | 691 | **~27,782** | Only top *Handoff* + 1 active spec (`~1.5k` tok) needed, but retained 23 completed specs. |
| **Total Markdown Footprint** | **323,781 B** | **2,721** | **~85,206** | **Naive non-ranged reads risk injecting `40k–65k` tokens before writing a line of code.** |

#### Asymmetric Growth Inside `docs/03-technical-adrs.md`

| ADR | Line Range | Bytes | Est. Tokens | Scaling Behavior |
| :--- | :---: | ---: | ---: | :--- |
| `ADR-01` (Gradle / 16 KB Binaries) | `7..31` (25) | 1,873 B | ~493 | Compact initial spec |
| `ADR-02` (SAF + Fast Hash + Auto-Heal) | `32..75` (44) | 6,251 B | ~1,645 | Compact initial spec |
| `ADR-03` (YouTube + MusicBrainz) | `76..126` (51) | 9,492 B | ~2,498 | Expanded in Sessions 12–15 |
| `ADR-04` (Slicing Studio + `silencedetect`) | `127..175` (49) | 8,123 B | ~2,138 | Expanded in Sessions 14 & 17 |
| `ADR-05` (Media3 + Foreground Services) | `176..202` (27) | 3,113 B | ~819 | Compact initial spec |
| `ADR-06` (Observability + Low-Latency Pipeline) | `203..293` (91) | 11,685 B | ~3,075 | Added in Sessions 18–19 |
| `ADR-07` (Audio Fidelity + Bitrate Telemetry) | `294..413` (120) | 21,718 B | **~5,715** | Added in Sessions 20–21 *(crosses cumulative 46 KB tool truncation limit)* |
| `ADR-08` (Curated Multi-Audio + `Media3`) | `414..553` (140) | 25,413 B | **~6,688** | Added in Sessions 22–23 *(invisible to a single un-ranged file read!)* |

### 3.3. Five Structural Bottlenecks Identified in the Current Workflow

```mermaid
flowchart TD
    A["Sessions 01-11 (MVP): Docs = ~18k tok"] --> B["Sessions 12-23 (Growth): Docs reach ~85k tok"]
    B --> C["Issue 1: Live task plan retains 22 finished specs (~27.8k tok)"]
    B --> D["Issue 2: 03-technical-adrs.md hits 85.4 KB across only 553 lines"]
    D --> E["Silent 46,080-byte read truncation mid-ADR-07 -> Extra turn with ByteOffset"]
    B --> F["Issue 3: Human-only SESSION_PROMPTS.md (~15.1k tok) listed in agent map"]
    B --> G["Issue 4: Presentation & adapter Kotlin hotspots reach 1,400-2,490 LOC (~17k-27k tok)"]
    C & E & F & G --> H["Compounding Cost: +35k to +60k tok in Turns 1-3 = +700k to +1.2M billed input tokens over 20 turns"]
```

1. **`O(S)` Dead-Context Accumulation in Live Files (`04-agentic-task-plan.md` & `03-technical-adrs.md`):**
   - At MVP completion (Session 11), `03` and `04` totaled under `16k` tokens. By Session 23, they totaled **`50,266` tokens**. Implementing live `Media3` audio-track switching in Session 23 required only `~1,200` tokens from `docs/04` (*Handoff* + Session 23 card) and `~3,200` tokens from `ADR-08` Part B (`~4.4k` tokens total), yet the two files carried **`~45.8k` tokens of unrelated historical context**.
2. **The Hidden Byte-Limit Trap (`46,080 B`) vs. Line-Limit (`800 lines`):**
   - Modern agent file-reading tools enforce two simultaneous per-call caps: **`800` lines OR `46,080` bytes**.
   - Because `docs/03-technical-adrs.md` has only `553` lines (well below 800!), it looks small enough for a single read — yet its dense specification paragraphs total **`85,439` bytes**. Any un-ranged `read_file` call silently truncated at byte `46,080` (right inside `ADR-07`), forcing an extra turn with `ByteOffset=46080` just to reach `ADR-08`.
3. **Human-Operator File Exposed in the Agent Map (`SESSION_PROMPTS.md`):**
   - Listing `SESSION_PROMPTS.md` (`~15,081` tokens) in Section 4 of `AGENTS.md` invites autonomous agents to open a file meant strictly for the human developer starting a new chat.
4. **Granularity Asymmetry Between `domain/` and `presentation/` / `data/` Hotspots:**
   - While `domain/` stayed remarkably modular (`51` files averaging `127` lines), stateful UI controllers and media adapters grew into large monoliths:
     - `SlicingStudioViewModel.kt`: **2,490 lines** (`103.4 KB` / `~27,215` tokens)
     - `StudioComponents.kt`: **1,934 lines** (`88.0 KB` / `~23,146` tokens)
     - `DownloadConfigController.kt`: **1,673 lines** (`73.2 KB` / `~19,251` tokens)
     - `SlicingStudioScreen.kt`: **1,574 lines** (`72.1 KB` / `~18,964` tokens)
     - `YtDlpExtractorAdapter.kt`: **1,444 lines** (`63.7 KB` / `~16,759` tokens)
   - Although we mitigated this in later prompts via surgical line-range reads, `2,000+` LOC files still require extra symbol searches and carry higher context overhead per edit.
5. **Post-Greenfield Invariant Lag in `AGENTS.md`:**
   - Written at Session 01, `AGENTS.md` was never updated with two critical maintenance invariants introduced once the app had a live schema and 49 test suites: **(a)** mandatory non-destructive `Room MIGRATION_X_Y` + `app/schemas/` JSON verification, and **(b)** backward-compatible default values on shared interfaces/DTOs to avoid cascading test-fake breakage.

---

## 4. Evaluating Context-Scaling Design Options (`O(1)` Token Architectures)

Below is a technical comparison of **four context-architecture designs**, quantifying token savings, hidden collateral effects, and best-fit project scenarios.

### Executive Comparison (Simulated Across a Typical 20-Turn Feature Session)

| Criterion | Naive Baseline (Un-ranged reads) | Option 1: Surgical *In-Place* Read Discipline | Option 2: *Hot/Shard/Cold* Tiering + Modular ADRs | Option 3: Gradle Multi-Module + Nested `AGENTS.md` + LOC Cap | Option 4: Dynamic Local MCP / RAG Retrieval |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Doc Tokens in Turns 1–2** | `~45k – 65k` tok | `~7k – 11k` tok *(model-dependent)* | **`~3.8k – 6.5k` tok *(deterministic)*** | **`~3.0k – 5.5k` tok *(deterministic)*** | `~2.0k – 4.0k` tok *(per query)* |
| **Source (`.kt`) Tokens Read** | `~35k – 65k` tok | `~15k – 25k` tok *(line ranges)* | `~15k – 25k` tok *(line ranges)* | **`~8k – 14k` tok *(files `<= 500` LOC)*** | `~8k – 15k` tok |
| **Cumulative Savings (20 Turns)** | *Baseline (0%)* | `~500k – 800k` input tok (`~55–65%`) | **`~750k – 1.05M` input tok (`~75–85%`)** | **`~950k – 1.35M` input tok (`~85–92%`)** | `~850k – 1.2M` input tok *(but +turns)* |
| **Maintenance Overhead** | None | Very low | **Low** | Medium to High | High (extra infra) |
| **Primary Collateral Risk** | Cost scales as `O(S)` | Single un-ranged read spikes context | Broken historical links if done naively *(mitigable)* | Gradle boilerplate + uneven nested `AGENTS.md` support | *Retrieval miss* dropping a critical invariant |

---

### Option 1 — Surgical *In-Place* Governance (Read Discipline Without File Restructuring)

Keeps `docs/01..04` as single files, trims `AGENTS.md` (`~850` tokens), removes `SESSION_PROMPTS.md` from the agent read map, and codifies three rules in `AGENTS.md`: **(1)** mandatory symbol/heading search (`grep` for `## ADR-0X`, `RN-XX`, or function name) before `read_file`; **(2)** strict `StartLine..EndLine` reads on any file `> 250` lines; and **(3)** mid-session filtered Gradle runs (`.\gradlew.bat testDebugUnitTest --tests <Suite>`) before the final full verification gate.

- **Real advantages:**
  - Zero file moves: `git blame` and every historical cross-reference remain untouched.
  - Simplest human browsing experience (four numbered docs in `docs/`).
- **Disadvantages & collateral effects:**
  - **Probabilistic rather than structural savings:** relies on 100% agent compliance on every tool call. One un-ranged read on an 85 KB file permanently injects `~12k` tokens into the session transcript.
  - Does not stop `04-agentic-task-plan.md` from growing indefinitely.
- **Best-fit scenario:** Short-to-medium MVPs (up to `~12–15` sessions or `< 25k` LOC) maintained by a solo developer.

---

### Option 2 — *Hot / Shard / Cold* Architecture with Index-Preserving Modular ADRs (`O(1)` Doc Scaling) ⭐ *Best Trade-Off for Projects of This Scale*

Physically partitions documentation into **three thermal memory tiers**, guaranteeing that default entry-point files maintain **constant `O(1)` size** whether the project has 20 or 200 completed sessions:

```mermaid
flowchart LR
    subgraph HOT["1. Hot Memory — Constant Size O(1) (~2.3k tok)"]
        A1["AGENTS.md (~800 tok): Invariants + Token-Budget Rules"]
        A2["docs/04-agentic-task-plan.md (~1,500 tok): Baseline Snapshot + Active Handoff + Current Session"]
    end
    subgraph SHARD["2. On-Demand Shards — Single Non-Truncated Read (~0.5k to 6.7k tok)"]
        B1["docs/03-technical-adrs.md (~600 tok): Canonical Index Table"]
        B2["docs/adrs/ADR-01..08.md: Load ONLY the task's ADR"]
        B3["docs/01 & 02: Anchored reads by RN-* / Section"]
    end
    subgraph COLD["3. Cold Archive — 0 Tokens Read by Agent"]
        C1["docs/archive/task-plan-01-23.md"]
        C2["docs/archive/session-prompts-01-23.md"]
        C3["Root SESSION_PROMPTS.md (~60 lines): Live Human Template Only"]
    end
    HOT --> SHARD
    SHARD -. "Human audit & portfolio history" .-> COLD
```

- **How to engineer out the collateral traps of naive file splitting:**
  - **Keep `docs/03-technical-adrs.md` as a ~45-line Canonical Index (`~600` tokens) instead of deleting it:** preserves the `01..04` visual numbering for human reviewers, prevents broken links in old commits/archived specs, and removes the verbose ADR summary list from `AGENTS.md`.
  - **Prevent "baseline amnesia" in `04-agentic-task-plan.md`:** when moving completed sessions `01–23` to `docs/archive/`, retain a 10-line *Current Baseline Snapshot* (`Room v5`, `ADR-01..08`, `49 suites / 326 tests`, *Carbon-Spec → Light-Exec* routing table) so Session `24+` never loses system-wide context.
  - **Eliminate 46 KB byte-truncation completely:** every standalone ADR (`1.8 KB` to `25.4 KB`) fits cleanly in a single read call.
- **Real advantages:**
  - **Deterministic `~80–88%` reduction in documentation context** (`~51k` tokens → `~4.5k–6.5k` tokens), saving **`~750k to 1M+` billed input tokens** over a 20-turn session without relying on the LLM guessing line numbers accurately.
  - Preserves 100% of historical specs in `docs/archive/` for portfolio inspection.
- **Disadvantages & collateral effects:**
  - Extracting `ADR-01..08` into separate files breaks default `git log --follow` 1:1 rename detection because no single ADR exceeds 50% of the original monolith's byte size (mitigated by recording origin session/commit metadata in each ADR header).
  - Adds a lightweight archival step at the end of milestones and does not by itself shrink `2,000+` LOC `.kt` files.
- **Best-fit scenario:** Long-lived single-app products (`15 to 100+` sessions, `25k to 100k` LOC) — the exact architecture recommended if TuneVault enters a new major feature phase.

---

### Option 3 — Physical Code Modularization + Hierarchical `AGENTS.md` + Strict File LOC Caps

Pairs **Option 2** with physical source-code decomposition: splits the Gradle build into feature/layer modules (`:core`, `:domain`, `:data:db`, `:data:youtube`, `:playback`, `:feature:download`, `:feature:studio`, `:feature:library`), enforces an architectural cap of **`<= 500–600` lines per `.kt` file** (extracting focused sub-state holders, delegates, and smaller Composables from `SlicingStudioViewModel` and `StudioComponents`), and places module-specific rules in nested `AGENTS.md` files while shrinking the root `AGENTS.md` to `~450` tokens.

- **Real advantages:**
  - **Solves both documentation and source-code token bottlenecks simultaneously:** no single class read injects `20k–27k` tokens; incremental compilation and `--tests` run only on the touched Gradle module; unlocks parallel multi-agent execution (*subagents/worktrees*) across features with minimal merge conflicts.
- **Disadvantages & collateral effects:**
  - **Non-trivial build engineering overhead:** convention plugins, multi-module Hilt graphs, and module boundary boilerplate add real maintenance friction for a solo personal app.
  - **Inconsistent nested `AGENTS.md` discovery across tools:** different agent harnesses and IDEs load subdirectory `AGENTS.md` files differently, creating risk that a local rule is silently skipped when an agent edits from the workspace root.
- **Best-fit scenario:** Large production codebases (`> 80k–100k` LOC), multi-developer teams, or parallel multi-agent swarms working concurrently across distinct feature domains.

---

### Option 4 — Dynamic Specification Retrieval via Local MCP Server / RAG

Replaces direct Markdown file reads with a local MCP server (or indexed CLI) exposing structured queries such as `get_adr_section("ADR-07", "B.2")`, `get_business_rule("RN-E05")`, or `list_package_invariants("playback")`, returning only `300–800` tokens per lookup.

- **Real advantages:**
  - Lowest raw token payload per lookup, scaling even to hundreds of ADRs and thousands of business rules.
- **Disadvantages & collateral effects:**
  - **Breaks zero-config `git clone` portability:** requires maintaining and syncing a local index/server alongside docs.
  - **High risk of *Retrieval Misses* (Semantic False Negatives):** in dense technical specs where a neighboring guardrail prevents a subtle bug (e.g., `ADR-07` forbidding `--force-keyframes-at-cuts` on audio or warning against `.mp4` container bitrate inflation), top-k chunk retrieval can return the happy-path algorithm while omitting the adjacent constraint — causing a bug that burns 10 debugging turns and wipes out any RAG token savings.
  - Extra tool calls add round-trip latency and extra turn resends.
- **Best-fit scenario:** Massive enterprise monorepos (`> 500k` LOC, dozens of services, hundreds of ADRs) where even sharded indices exceed comfortable context budgets.

---

## 5. Key Takeaways: An `O(1)` Blueprint for Future Agentic Projects

Building **TuneVault** demonstrated that **effective agentic engineering is fundamentally state management and context-budget engineering**:

1. **Start lean, but structure for `O(1)` from Session 01:** a tool-agnostic `~800–1,100`-token `AGENTS.md` paired with 1 file per ADR (`docs/adrs/ADR-XX.md`) behind a lightweight index table avoids both architectural drift and the hidden `46 KB` read-truncation cliff.
2. **Separate *Human Operator Inputs*, *Hot Agent Memory*, and *Cold Archives*:** historical prompts (`SESSION_PROMPTS.md`) and completed session cards are high-value portfolio and audit records, but they should move out of the agent's active read path as soon as a session is marked `[x]`.
3. **Evolve the constitution as the codebase matures:** once a project moves past greenfield into versioned schemas (`Room` migrations) and dozens of test suites, promote maintenance invariants (non-destructive migrations and backward-compatible contract defaults) directly into `AGENTS.md`.
4. **Treat file LOC hotspots as a direct token-cost metric:** in AI-assisted development, a `2,000+` line `ViewModel` or `Composable` is not just a cohesion code smell — it is a per-turn financial and latency multiplier on every future maintenance session.
5. **Preserve the *Deep-Spec → Light-Exec + Deterministic Gate* asymmetry:** spending deep reasoning tokens once to lock edge cases in an ADR and delegating implementation to short, `--tests`-checkpointed sessions remains the highest-leverage pattern for software quality and token efficiency.
