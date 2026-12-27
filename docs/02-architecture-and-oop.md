# 02 — Arquitetura de Software, POO, SOLID e Design Patterns

> **Propósito deste documento:** Definir a estrutura arquitetural da aplicação, as fronteiras entre camadas, o uso pragmático de Programação Orientada a Objetos (POO), Clean Code e Design Patterns em Kotlin, os contratos principais do Domínio e o esquema relacional do banco de dados (`Room`).

---

## 1. Visão Macro: Clean Architecture Pragmática + UDF

A aplicação adota **Clean Architecture em 3 camadas concêntricas** combinada com **Fluxo Unidirecional de Dados (UDF / MVI)** na interface em Jetpack Compose.

```mermaid
flowchart TD
    subgraph Presentation["Camada Presentation (Jetpack Compose + ViewModels)"]
        UI["Telas Adaptativas (Phone / Tablet)"]
        VM["ViewModels (StateFlow<UiState> + Intents)"]
    end

    subgraph PlaybackAndWorkers["Camada Platform Services (Android 13-16)"]
        MS["MediaSessionService (ExoPlayer)"]
        WM["WorkManager (DownloadWorker / SliceWorker)"]
    end

    subgraph Domain["Camada Domain (Kotlin Puro — Zero Android SDK)"]
        UC["Use Cases / Interactors"]
        MODEL["Rich Domain Models (Imutáveis)"]
        PORTS["Interfaces / Gateways (Repositories & Engines)"]
    end

    subgraph Data["Camada Data (Infraestrutura & Persistência)"]
        REPO["Repository Implementations"]
        ROOM["Room SQLite + DataStore"]
        SAF["SAF Storage + Fast Fingerprint Scanner"]
        YTDLP["youtubedl-android (yt-dlp + FFmpeg)"]
        MB["MusicBrainz & CoverArt HTTP Client"]
    end

    UI --> VM
    VM --> UC
    VM --> MS
    WM --> UC
    MS --> PORTS
    UC --> MODEL
    UC --> PORTS
    REPO -.->|implementa| PORTS
    REPO --> ROOM
    REPO --> SAF
    REPO --> YTDLP
    REPO --> MB
```

### 1.1. Regra de Dependência Estrita
1. **`domain` não conhece ninguém:** É composto 100% por Kotlin padrão (`kotlin.*`, `kotlinx.coroutines.flow.*`). **É proibido** importar `android.*`, `androidx.*`, `Room`, `Retrofit/Ktor` ou `YoutubeDL` dentro de `domain`. Isso garante lógica de negócio 100% testável na JVM em milissegundos.
2. **`data` e `service` dependem de `domain`:** Implementam as interfaces (*Ports/Gateways*) definidas no `domain` (Inversão de Dependência — **D** do SOLID).
3. **`presentation` depende de `domain`:** Consome `UseCases` e modelos do `domain`, expondo `StateFlow<UiState>` imutáveis para os `@Composable`.

---

## 2. Estrutura de Pacotes do Projeto

Para manter compilação rápida em um projeto pessoal sem o peso de configurar dezenas de `build.gradle.kts`, iniciamos em módulo `:app` com **isolamento estrito de pacotes** (pronto para extração multi-módulo caso desejado no futuro):

```text
com.personal.tunevault/
├── core/
│   ├── common/          # AppResult<T, E>, DispatcherProvider, extensões puras de tempo/formatação
│   ├── di/              # Módulos Hilt (@Module, @Binds, @Provides)
│   └── designsystem/    # Tema Material 3, tipografia, componentes base adaptativos
├── domain/
│   ├── model/           # Entidades ricas: MediaItem, MediaChapter, SlicingTimeline, SliceSegment, Playlist...
│   ├── repository/      # Contratos de persistência: MediaRepository, PlaylistRepository, ChapterRepository
│   ├── service/         # Gateways externos: VideoExtractorGateway, AudioSlicerGateway, TracklistProvider...
│   └── usecase/         # Casos de uso orquestradores (download, fatiamento, auto-healing, capítulos, playback)
├── data/
│   ├── local/
│   │   ├── db/          # TuneVaultDatabase, Entities Room, DAOs, Mappers DB <-> Domain
│   │   ├── datastore/   # UserPreferencesDataStore (pasta raiz SAF, qualidades padrão)
│   │   └── saf/         # SafStorageManager, FastContentHasher, LibraryAutoHealScanner
│   ├── remote/
│   │   ├── youtube/     # YtDlpExtractorAdapter, YtDlpRequestBuilder
│   │   └── musicbrainz/ # MusicBrainzApiClient, DTOs JSON, RateLimiter
│   ├── media/
│   │   └── ffmpeg/      # FfmpegAudioSlicerAdapter, FfmpegCommandBuilder, SilenceDetectorParser
│   └── repository/      # Implementações concretas dos repositórios do Domain
├── playback/
│   ├── service/         # PlaybackService (MediaSessionService), notificações de mídia
│   └── controller/      # PlaybackControllerImpl, PreviewTransitionPlayer (para o Estúdio)
├── worker/
│   ├── DownloadWorker.kt
│   └── AlbumSliceWorker.kt
└── presentation/
    ├── navigation/      # AdaptiveAppScaffold (NavigationBar vs NavigationRail), Rotas tipadas
    ├── library/         # Telas Tudo, Pastas, Playlists (Single-pane e Two-pane)
    ├── download/        # Tela/BottomSheet de captura de URL + Share Intent Receiver Activity
    ├── studio/          # Estúdio de Fatiamento + Importador de Tracklist
    ├── player/          # MiniPlayer + ExpandedPlayer (com abas Fila e Índice/Capítulos)
    └── settings/        # Ajustes SAF, Reconciliação e Auto-Update do yt-dlp
```

---

## 3. Uso Adequado de POO, SOLID e Design Patterns (Sem *Overengineering*)

Em Kotlin moderno, a melhor engenharia combina **POO (polimorfismo por interfaces, encapsulamento de invariantes em objetos de domínio)** com **Programação Funcional/Reativa (imutabilidade, `sealed interface`, `Flow`)**. Abaixo estão os padrões aplicados onde realmente resolvem problemas do projeto:

### 3.1. Catálogo de Design Patterns Aplicados

| Design Pattern | Onde é Aplicado | Problema Real que Resolve | Princípio SOLID |
| :--- | :--- | :--- | :--- |
| **Strategy** | `TracklistProvider` (4 implementações: *YT Metadata*, *YT Comments*, *MusicBrainz*, *Raw Text*) | Permite extrair minutagens de fontes totalmente distintas entregando uma mesma lista `List<TimeSegment>` tanto para o **Estúdio de Fatiamento** quanto para o **Índice Clicável de Podcasts** | **OCP** (Aberto para novas fontes sem tocar no Estúdio/Player) e **LSP** |
| **Rich Domain Model + Memento Imutável** | `SlicingTimeline` e `SliceSegment` | Encapsula regras críticas (Offset em Cascata, validação de sobreposição/limites, *Snap* em silêncios). Por ser imutável, uma simples pilha `ArrayDeque<SlicingTimeline>` entrega **Undo/Redo (`Desfazer`)** instantâneo e livre de *bugs* de mutação | **SRP** (Regras matemáticas de corte não vazam para a UI/ViewModel) |
| **Adapter / Gateway** | `YtDlpExtractorAdapter`, `FfmpegAudioSlicerAdapter`, `SafStorageManager`, `PlaybackControllerImpl` | Isola bibliotecas pesadas C++/Java/Android (`youtubedl-android`, `FFmpeg`, `ExoPlayer`, `DocumentFile`) atrás de interfaces Kotlin limpas baseadas em `suspend` e `Flow` | **DIP** (Domínio não depende de detalhes de frameworks) e **ISP** |
| **Builder** | `YtDlpRequestBuilder` e `FfmpegCommandBuilder` | Evita concatenação frágil de flags CLI (`-ss`, `-to`, `-c copy`, metadados com aspas/acentos), permitindo testar unitariamente a geração exata dos comandos antes mesmo de invocar binários nativos | **SRP** |
| **Repository (SSOT)** | `MediaRepositoryImpl`, `PlaylistRepositoryImpl`, `ChapterRepositoryImpl` | Faz do banco `Room` a *Single Source of Truth* (Fonte Única da Verdade): workers e scanners gravam no banco, e a UI atualiza automaticamente observando `Flow` | **SRP** e **DIP** |
| **Observer Reativo (UDF)** | `StateFlow<UiState>` nos ViewModels + `Flow` nos DAOs Room | Sincroniza barra de progresso do player, destaque automático do capítulo atual do podcast e progresso de downloads sem *callbacks* manuais ou *memory leaks* | Baixo acoplamento |

### 3.2. Onde **NÃO** Usar Herança / POO Clássica (Anti-Patterns Evitados)
1. **Proibido `BaseViewModel`, `BaseActivity` ou hierarquias de herança na UI:** Em Jetpack Compose utiliza-se **Composição sobre Herança** (*Stateless Composables* recebendo estado e lambdas).
2. **Proibido "Use Case Pass-Through" vazio sem critério:** Se uma leitura é apenas observar uma lista direta do repositório sem regra adicional (ex: listar pastas), o ViewModel pode observar o repositório ou um UseCase enxuto, mas **toda operação que coordena regras ou múltiplos gateways** (ex: `ReconcileLibraryUseCase`, `SliceAlbumUseCase`, `ImportTracklistUseCase`, `PlayScopeUseCase`) **deve** residir em um Use Case testável no `domain`.
3. **Proibido exceções não checadas para fluxo esperado de erro:** Falhas previsíveis (rede indisponível, link inválido do YouTube, permissão SAF revogada, MusicBrainz sem resultados) retornam tipos explícitos `sealed interface AppResult<out D, out E : DomainError>` em vez de estourar `try/catch` genéricos pela UI.

---

## 4. Contratos Principais do Domínio (Referência para Implementação)

Estes contratos servem de âncora para que todas as sessões de desenvolvimento mantenham compatibilidade exata:

```kotlin
package com.personal.tunevault.domain.model

enum class MediaType { AUDIO, VIDEO }

enum class SegmentSource {
    YOUTUBE_NATIVE,
    YOUTUBE_DESCRIPTION,
    YOUTUBE_COMMENT,
    MUSICBRAINZ,
    USER_MANUAL
}

/** Representa um intervalo de tempo reutilizável tanto para Capítulos Clicáveis quanto para Fatiamento. */
data class TimeSegment(
    val title: String,
    val startMs: Long,
    val endMs: Long?, // Pode ser null durante parsing antes de conhecer a duração final
    val source: SegmentSource,
    val referenceDurationMs: Long? = null, // Duração oficial de catálogo (ex.: MusicBrainz)
    val isDurationEstimated: Boolean = false // True quando inferida por diferença do áudio local
) {
    init {
        require(startMs >= 0) { "startMs cannot be negative: $startMs" }
        require(endMs == null || endMs > startMs) { "endMs ($endMs) must be greater than startMs ($startMs)" }
        require(referenceDurationMs == null || referenceDurationMs > 0L) {
            "referenceDurationMs must be positive when provided: $referenceDurationMs"
        }
    }
}

/** Entidade Rica do Estúdio de Fatiamento: imutável e 100% testável em memória. */
data class SliceSegment(
    val id: String,
    val trackNumber: Int,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val referenceDurationMs: Long? = null,
    val isDurationEstimated: Boolean = false
) {
    init {
        require(startMs >= 0 && endMs > startMs) { "Invalid slice range: [$startMs, $endMs]" }
        require(referenceDurationMs == null || referenceDurationMs > 0L) {
            "referenceDurationMs must be positive when provided: $referenceDurationMs"
        }
    }
    val durationMs: Long get() = endMs - startMs
}

enum class SegmentBoundaryMode {
    /** Ajusta automaticamente a fronteira da faixa imediatamente anterior/seguinte quando a edição avança sobre ela (mantendo duração mínima). */
    ADJUST_ADJACENT,
    /** Desloca as faixas seguintes (index + 1 .. lastIndex) pelo delta aplicado ao fim, preservando hiatos/durações subsequentes. */
    CASCADE_FOLLOWING,
    /** Mantém vizinhos intactos; retorna falha diagnóstica se houver qualquer colisão com faixa adjacente. */
    STRICT_NO_OVERLAP
}

data class SegmentEditOutcome(
    val timeline: SlicingTimeline,
    val adjustedAdjacentBoundary: Boolean = false,
    val cascadedFollowingCount: Int = 0
)

data class SlicingTimeline(
    val totalDurationMs: Long,
    val segments: List<SliceSegment>
) {
    val hasReferenceDurations: Boolean
        get() = segments.isNotEmpty() && segments.any { it.referenceDurationMs != null }

    /** Ajusta uma faixa e, se cascade=true, propaga o mesmo deltaMs para todas as faixas seguintes (k..N). */
    fun adjustStart(index: Int, deltaMs: Long, cascade: Boolean): SlicingTimeline { /* ... */ }
    fun adjustEnd(index: Int, deltaMs: Long, cascade: Boolean): SlicingTimeline { /* ... */ }

    /**
     * Edição direta e atômica de título, início e fim (RN-C07 / ADR-04 item 4).
     * Nunca faz clamp silencioso: retorna AppResult.Failure com mensagem diagnóstica quando
     * a operação violaria a duração mínima de uma faixa vizinha ou o limite total do áudio.
     */
    fun editSegment(
        index: Int,
        newTitle: String,
        newStartMs: Long,
        newEndMs: Long,
        boundaryMode: SegmentBoundaryMode = SegmentBoundaryMode.ADJUST_ADJACENT,
        minSegmentDurationMs: Long = DEFAULT_MIN_SEGMENT_DURATION_MS
    ): AppResult<SegmentEditOutcome, DomainError.InvalidInput> { /* ... */ }

    /**
     * Insere uma nova faixa em ordem cronológica preservando IDs e durações de referência das
     * demais faixas, falhando explicitamente em caso de sobreposição (sem descarte silencioso).
     */
    fun insertSegment(
        title: String,
        startMs: Long,
        endMs: Long,
        minSegmentDurationMs: Long = DEFAULT_MIN_SEGMENT_DURATION_MS
    ): AppResult<SlicingTimeline, DomainError.InvalidInput> { /* ... */ }

    /** Reancora o início da faixa [index] no cursor do player (com cascata opcional). */
    fun anchorStartAt(index: Int, playheadMs: Long, cascade: Boolean = true): SlicingTimeline { /* ... */ }

    /** Recalcula faixas a partir de [referenceDurationMs] aplicando offset inicial + pausa uniforme entre faixas. */
    fun recalculateFromReferenceDurations(
        introOffsetMs: Long = 0L,
        interTrackGapMs: Long = 0L
    ): SlicingTimeline { /* ... */ }

    /** Escala proporcionalmente as durações para caber na janela útil do áudio local [introOffsetMs..total-outroMarginMs]. */
    fun scaleToAudioDuration(
        introOffsetMs: Long = segments.firstOrNull()?.startMs ?: 0L,
        outroMarginMs: Long = 0L
    ): SlicingTimeline { /* ... */ }

    /** Encaixa fronteiras próximas (dentro de toleranceMs) aos intervalos reais de silêncio detectados. */
    fun snapToSilences(silences: List<LongRange>, toleranceMs: Long = 5_000L): SlicingTimeline { /* ... */ }

    /**
     * Alinhamento sequencial guiado por durações (RN-C05 / ADR-04): propaga a âncora real faixa a faixa
     * (`expectedEnd[i] = actualStart[i] + referenceDuration[i]`), eliminando drift acumulado e preservando
     * transições gapless quando não há silêncio próximo à fronteira prevista.
     */
    fun snapToSilencesGuidedByDurations(
        silences: List<LongRange>,
        toleranceMs: Long = 12_000L,
        leadingToleranceMs: Long = 10_000L
    ): SlicingTimeline { /* ... */ }
}
```

```kotlin
package com.personal.tunevault.domain.service

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.model.*

/** Strategy Pattern: cada fonte de minutagem implementa este contrato. */
interface TracklistProvider {
    val sourceType: SegmentSource
    suspend fun discover(query: TracklistQuery): AppResult<List<TracklistCandidate>, DomainError>
}

data class TracklistCandidate(
    val providerLabel: String,      // Ex: "Comentário de @RockFan (420 likes)" ou "MusicBrainz: UK 1973 CD (10 faixas)"
    val coverArtUrl: String? = null,
    val segments: List<TimeSegment>
)

/** Observabilidade pura de domínio (RN-F03 / ADR-06): captura estruturada e nunca-lançadora de falhas. */
enum class DiagnosticSeverity { WARNING, ERROR }

enum class DiagnosticCategory {
    INSPECT_VIDEO,
    INSPECT_PLAYLIST,
    DOWNLOAD_EXTRACTOR,
    FFMPEG_PROCESSING,
    SAF_STORAGE,
    LIBRARY_SCAN,
    MUSICBRAINZ
}

data class DiagnosticLogEntry(
    val id: Long = 0L,
    val timestampEpochMs: Long,
    val severity: DiagnosticSeverity = DiagnosticSeverity.ERROR,
    val category: DiagnosticCategory,
    val operation: String,
    val summaryMessage: String,
    val technicalDetails: String,
    val targetUrlOrPath: String? = null,
    val contextTitle: String? = null,
    val taskId: String? = null,
    val batchId: String? = null,
    val stageOrAttempt: String? = null,
    val extractorVersion: String? = null,
    val appVersion: String = ""
)

interface DiagnosticLogger {
    suspend fun record(entry: DiagnosticLogEntry)
}

/** Prévia ultrarrápida (~200ms via HTTP oEmbed, zero processo Python) para vídeos únicos (RN-A02 / ADR-06). */
data class VideoQuickPreview(
    val youtubeId: String,
    val canonicalUrl: String,
    val title: String,
    val uploader: String? = null,
    val thumbnailUrl: String? = null
)

interface YoutubeQuickPreviewGateway {
    suspend fun fetchQuickPreview(canonicalVideoUrl: String): AppResult<VideoQuickPreview, DomainError>
}

/** Classificação e telemetria pura de fidelidade de áudio (RN-A02, RN-F04 / ADR-07). */
enum class AudioFormat(
    val extension: String,
    val label: String,
    val shortHint: String,
    val isExplicitTargetContainer: Boolean = true
) {
    AUTO("auto", "Melhor Nativo", "Opus ~160k / AAC 128k • Sem re-encode", isExplicitTargetContainer = false),
    OPUS("opus", "Opus", "~160 kbps VBR • Alta eficiência"),
    M4A("m4a", "M4A / AAC", "128 kbps AAC • Alta compatibilidade"),
    MP3("mp3", "MP3", "VBR V0 (~245 kbps) • Convertido");

    companion object {
        val explicitFormats: List<AudioFormat> = entries.filter { it.isExplicitTargetContainer }
    }
}

enum class AudioQualityTier { HIGH, STANDARD, LOW, UNKNOWN }

data class AudioStreamProbe(
    val audioCodec: String? = null,
    val audioBitrateKbps: Int? = null,
    val sourceFormatId: String? = null,
    val wasReencoded: Boolean = false
)

data class AudioQualityAuditReport(
    val inspectedCount: Int,
    val highOrStandardCount: Int,
    val lowQualityCount: Int,
    val unreadableOrSkippedCount: Int,
    val durationMs: Long
)

/** Seleção curada de faixas de áudio/dublagens e alternância offline em tempo real (RN-A02.5, RN-E05 / ADR-08). */
enum class AudioTrackRole {
    ORIGINAL,
    DUBBED,
    AUTO_DUBBED,
    DESCRIPTIVE
}

data class AudioTrackOption(
    val selectionKey: String,          // Token canônico auto-descritivo: "orig:en-US", "orig", "dub:pt-BR", "autodub:es", "desc:en-US"
    val languageCode: String? = null,  // Código BCP-47 normalizado quando informado pelo YouTube
    val displayLabel: String,          // Ex.: "Inglês (EUA) • Original", "Português (Brasil)", "Espanhol • Auto-dublado (IA)"
    val shortChipLabel: String,        // Ex.: "Inglês (Original)", "Português (BR)", "Espanhol (IA)", "Inglês (Descritivo)"
    val role: AudioTrackRole = AudioTrackRole.DUBBED,
    val bestBitrateKbps: Int? = null
) {
    val isOriginal: Boolean
        get() = role == AudioTrackRole.ORIGINAL
}

data class PlaybackAudioTrack(
    val id: String,                    // Identificador determinístico sem acoplamento Media3: "g0_t0", "g1_t0"
    val label: String,                 // Ex.: "Português (Brasil)", "Inglês (Padrão)"
    val shortBadge: String,            // Ex.: "PT-BR", "EN", "FAIXA 2"
    val languageCode: String? = null,
    val codec: String? = null,         // Ex.: "AAC", "OPUS"
    val channelCount: Int? = null,
    val bitrateKbps: Int? = null,
    val isSelected: Boolean = false,
    val isDefault: Boolean = false
)
```

---

## 5. Modelo Relacional do Banco de Dados (`Room` — SQLite)

O banco local gerencia **metadados, playlists, capítulos clicáveis, fila de downloads, rascunhos do estúdio e impressões digitais do Auto-Healing**.

```mermaid
erDiagram
    MONITORED_ROOTS {
        long id PK
        string treeUri UK
        string displayName
        boolean isPrimaryRoot
        long addedAtEpochMs
    }

    MEDIA_ITEMS {
        long id PK
        string documentUri UK
        string relativePath "'' = Pasta Geral, 'Ambient/OpenArchive' = Subpasta"
        string fileName
        string title
        string artist
        string album
        int trackNumber
        string mediaType "AUDIO | VIDEO"
        long durationMs
        long fileSizeBytes
        string partialHashHex "Fast Hash 128KB para Auto-Healing"
        string thumbnailPath
        string sourceYoutubeId
        string rawDescription "Cache offline para extrair capítulos sem internet"
        string audioCodec "Nullable — OPUS | AAC | HE-AAC | MP3 | FLAC | PCM (Room v4)"
        int audioBitrateKbps "Nullable — bitrate real medido em kbps (Room v4)"
        long lastPlayedPositionMs "Retomada de podcasts e vídeos longos"
        boolean isMissing
        long createdAtEpochMs
    }

    MEDIA_CHAPTERS {
        long id PK
        long mediaId FK
        string title
        long startMs
        long endMs
        string source "YOUTUBE_NATIVE | DESCRIPTION | COMMENT | USER_MANUAL"
        int orderIndex
    }

    PLAYLISTS {
        long id PK
        string name
        string description
        long createdAtEpochMs
        long updatedAtEpochMs
    }

    PLAYLIST_ENTRIES {
        long id PK
        long playlistId FK
        long mediaId FK
        int positionIndex
        long addedAtEpochMs
    }

    DOWNLOAD_TASKS {
        string id PK
        string youtubeUrl
        string title
        string mode "VIDEO | SINGLE_AUDIO | ALBUM_TO_SLICE"
        string targetRelativePath
        long targetPlaylistId
        long trimStartMs
        long trimEndMs
        string status
        int progressPercent
        string rawTempFilePath
        string errorMessage
        string requestedQuality
        string requestedAudioTracks "Nullable — tokens canônicos CSV ex: 'orig:en-US,dub:pt-BR' (Room v5)"
        string batchId "Nullable — agrupa faixas de uma mesma playlist"
        string batchTitle "Nullable — título do álbum/playlist"
        string sourcePlaylistUrl "Nullable — URL original da playlist"
        string albumOverride "Nullable — tag álbum aplicada ao finalizar"
        string artistOverride "Nullable — tag artista aplicada ao finalizar"
        int trackNumber "Nullable — numeração da faixa no lote (1..N)"
        int trackTotal "Nullable — total de faixas do lote"
        long createdAtEpochMs
    }

    SLICING_DRAFTS {
        long id PK
        string sourceFilePath
        string sourceYoutubeUrl
        string albumTitle
        string artistName
        string coverArtPath
        string targetRelativePath
        boolean createPlaylist
        string segmentsJson
        long updatedAtEpochMs
    }

    DIAGNOSTIC_LOGS {
        long id PK
        long timestampEpochMs "Indexado para ordenação e poda O(1)"
        string severity "WARNING | ERROR"
        string category "INSPECT_* | DOWNLOAD_EXTRACTOR | FFMPEG_* | SAF_* | MUSICBRAINZ"
        string operation
        string summaryMessage
        string technicalDetails "Head+Tail limitado a 8 KB"
        string targetUrlOrPath "Nullable"
        string contextTitle "Nullable"
        string taskId "Nullable — correlação direta com card falho"
        string batchId "Nullable — correlação com lote falho"
        string stageOrAttempt "Nullable — estágios/player_client tentados"
        string extractorVersion "Nullable"
        string appVersion
    }

    MEDIA_ITEMS ||--o{ MEDIA_CHAPTERS : "possui capítulos/marcadores (CASCADE)"
    PLAYLISTS ||--o{ PLAYLIST_ENTRIES : "contém itens (CASCADE)"
    MEDIA_ITEMS ||--o{ PLAYLIST_ENTRIES : "referenciado em (CASCADE)"
```

### 5.1. Índices Obrigatórios de Performance no Room
* `media_items`:
  * `Index(value = ["fileSizeBytes", "partialHashHex"])` → Garante busca `O(1)` durante a reconciliação (*Auto-Healing*) mesmo com milhares de músicas movidas de pasta.
  * `Index(value = ["relativePath"])` → Acelera a filtragem instantânea de *"Tocar apenas Pasta Geral"* vs *"Tocar Subpasta X"*.
  * `Index(value = ["documentUri"], unique = true)` → Evita duplicidade na varredura SAF.
  * `sourceYoutubeId` (consulta de deduplicação em lote) → Identifica instantaneamente faixas já baixadas na biblioteca ao inspecionar playlists do YouTube.
* `media_chapters`:
  * `Index(value = ["mediaId", "startMs"])` → Carrega o índice clicável ordenado de qualquer podcast/vídeo instantaneamente.
* `playlist_entries`:
  * `Index(value = ["playlistId", "positionIndex"])` → Ordenação rápida de playlists e *drag-and-drop*.
* `download_tasks` (*Room v2 — `MIGRATION_1_2` não-destrutiva*):
  * `Index(value = ["batchId"])` → Agrupa e controla lotes de playlists na fila (progresso consolidado, cancelar lote e retry de falhas).
  * Ordenação determinística da fila serial: `WHERE status = 'QUEUED' ORDER BY createdAtEpochMs ASC, trackNumber ASC`.
* `diagnostic_logs` (*Room v3 — `MIGRATION_2_3` não-destrutiva, ring-buffer auto-podado em `MAX = 200`*):
  * `Index(value = ["timestampEpochMs"])` → Ordenação cronológica reversa instantânea e poda automática das linhas excedentes.
  * `Index(value = ["taskId"])` e `Index(value = ["batchId"])` → Lookup imediato do diagnóstico completo ao tocar em uma tarefa ou lote com falha na `DownloadScreen`.
* Evolução `media_items` (*Room v4 — `MIGRATION_3_4` não-destrutiva*):
  * Colunas `audioCodec TEXT` e `audioBitrateKbps INTEGER` (`nullable`) para telemetria de fidelidade e filtro instantâneo de faixas degradadas (`WHERE isMissing = 0 AND audioBitrateKbps IS NULL` para backfill paginado sem impactar o fast-path `O(1)` do scanner SAF).
* Evolução `download_tasks` (*Room v5 — `MIGRATION_4_5` não-destrutiva*):
  * Coluna `requestedAudioTracks TEXT` (`nullable`) preservando a lista ordenada de tokens canônicos (`orig:en-US,dub:pt-BR`) selecionados pelo usuário para execução resiliente via `WorkManager` e restauração fiel na reconfiguração de downloads cancelados (`RN-A04`).

---

## 6. Estratégia de Testes Automatizados (Clean Code Verification)

Cada sessão agêntica deve validar seu código com testes rápidos na JVM (`./gradlew testDebugUnitTest`), focando onde o retorno sobre investimento é alto:
1. **`TimestampParserTest`:** Dezenas de variações reais de descrições e comentários do YouTube (`00:00`, `1:02:34`, `[03:12]`, timestamps no fim da linha, linhas de texto comuns misturadas).
2. **`SlicingTimelineTest`:** Offset em cascata positivo/negativo, trava em `0ms` e `totalDurationMs` (sem inflar além do EOF), hiatos de silêncio desvinculados, calibração por `referenceDurationMs` (`introOffset` + `interTrackGap` + escala proporcional), *Auto-Snap* direto e sequencial guiado por durações (com faixas *gapless* misturadas a pausas longas) e pilha de *Undo*.
3. **`LibraryAutoHealScannerTest`:** Simulação de arquivos movidos de `Pasta Geral` para `Subpasta A/B` e renomeados, comprovando que o `mediaId` original e as `PlaylistEntries`/`MediaChapters` permanecem 100% intactos.
4. **`FfmpegCommandBuilderTest` & `SilenceDetectorParserTest`:** Validação determinística das listas de argumentos e parsing de logs do `silencedetect`.
5. **`DiagnosticPayloadSanitizerTest` & `DiagnosticLogRingBufferTest`:** Truncamento `Head + Tail` preservando o `ERROR:` final de logs longos do `yt-dlp`/`FFmpeg`, sanitização de URIs, resiliência `NonCancellable` sem propagar exceções e poda exata em `200` registros.
6. **`ProgressiveInspectionAndClientCacheTest`:** Invariante de fusão monotônica (`quickPreview` nunca sobrescreve `VideoInfo` completo já resolvido), cancelamento imediato de processos Python órfãos ao enfileirar/fechar o sheet, TTL do cache de metadados e promoção/invalidação do *sticky* `player_client` entre faixas consecutivas de uma playlist.
7. **`AudioFidelitySelectorsAndLosslessSlicerTest`:** Matriz de seletores `yt-dlp` (`AUTO`, `OPUS`, `M4A`, `MP3`, `VIDEO`) rejeitando `itag 139`/`233` (`48 kbps`) e `-drc` sem bloquear HLS `itag 234` (`abr == null`), garantia de `--audio-quality 0` universal, `ImageFormatSniffer` por *magic bytes* (`JPEG`/`PNG`/`WebP`), escada `FFmpeg` *Lossless-First* em 4 estágios (tentando `-c:a copy` sem capa antes de permitir `forceReencode`), tags Vorbis `-metadata:s:a:0` em `.opus`/`.ogg` e não-promoção de cliente degradado (`< 96 kbps`) no `WorkingPlayerClientCache`.
8. **`AudioQualityClassifierAndAuditTest`:** Classificação psicoacústica pura (`OPUS ≥ 128k` -> `HIGH`, `HE-AAC` ou `< 96k` -> `LOW`), migração `MIGRATION_3_4`, preservação estrita de `metadataCallCount == 0` no fast-path de `LibraryAutoHealScanner`, auditoria paginada/cancelável em `AuditLibraryAudioQualityUseCase` e filtro condicional `⚠️ Baixa qualidade` na Biblioteca.
9. **`MultiAudioExtractionAndLiveTrackSwitchTest`:** Dicionário puro determinístico `AudioLanguageFormatter` (BCP-47 + ISO-639-2/B/T sem depender de `Locale.getDefault()` + filtragem de `"SoundHandler"`), deduplicação de variantes `Original` / `Dubbed` / `Auto-Dubbed (IA)` / `Descriptive` e `language == null` em `YtDlpJsonParser`, seletores `YtDlpRequestBuilder` single-dub e multi-stream (`--audio-multistreams --merge-output-format mp4/mkv`) sem cauda `/bestaudio` sem filtro em dublagens (garantindo auto-recovery de `WorkingPlayerClientCache`), proteção contra soma de `dto.abr` em `requested_formats` multi-áudio, `MIGRATION_4_5` e alternância em tempo real de trilhas de áudio em `PlaybackControllerImpl` / `PlayerViewModel`.
