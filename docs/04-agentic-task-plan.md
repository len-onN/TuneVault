# 04 — Plano de Implementação Agêntico (Sessões Delimitadas por Contexto)

> **Propósito deste documento:** Dividir a construção completa do aplicativo em **11 Sessões Coesas** otimizadas para execução em **1 Novo Chat por Sessão**, com delimitação estrita de contexto (*Context Bounding*), indicação do modelo ideal, pontos estratégicos de `/compact` e quadro vivo de *Handoff* entre chats.

---

## 1. Quadro Vivo de Status & Handoff Notes

> **Instrução para o Agente:** Ao concluir uma sessão com build/testes verdes, marque `[x]` na linha correspondente abaixo e adicione (ou atualize) notas objetivas em **Handoff Notes Recentes** caso exista algum detalhe importante de implementação para a sessão seguinte.

### 1.1. Progresso das Sessões
- [x] **Sessão 01** — Bootstrap Android (API 29–36), Version Catalog, Hilt e Core Base `[Helium (High)]`
- [x] **Sessão 02** — Camada `domain` Pura: Modelos Ricos, `SlicingTimeline`, `TimestampParser` e `YoutubeUrlSanitizer` `[Helium (High)]`
- [x] **Sessão 03** — Persistência Local: `Room` (7 Tabelas + Índices), Mappers, DataStore e Repositories `[Helium (High)]`
- [x] **Sessão 04** — Armazenamento SAF Público, *Fast Content Hash* (`FileChannel`) e Scanner de *Auto-Healing* `[Neon (High)]`
- [x] **Sessão 05** — Motor de Descoberta de Tracklists (Strategies YouTube/Texto + Cliente MusicBrainz/CoverArt) `[Helium (High)]`
- [x] **Sessão 06** — Gateways Nativos (`yt-dlp` & `FFmpeg`) + Workers Background (`DownloadWorker` & `AlbumSliceWorker`) `[Neon (High) / Orchestrator]`
- [x] **Sessão 07** — Motor de Reprodução Media3 (`PlaybackService`, Vídeo-como-Áudio, Escopos e Preview de Transição) `[Neon (High)]`
- [x] **Sessão 08** — Design System Adaptativo, Scaffold Phone/Tablet, Onboarding SAF e Tela de Ajustes `[Helium (High)]`
- [x] **Sessão 09** — Fluxo de Download, Fila Reativa e Overlay Rápido do Firefox (`ShareReceiverActivity`) `[Helium (High)]`
- [x] **Sessão 10** — UI Biblioteca Offline (Tudo/Pastas/Playlists) + Mini-Player & Player Expandido com Aba `[📑 Índice]` `[Orchestrator (Neon)]` *(com `/compact`)*
- [x] **Sessão 11** — UI Estúdio de Fatiamento Adaptativo (Phone & Tablet Two-Pane) + Validação Geral & APK Final `[Orchestrator (Carbon) / Neon (High)]` *(com `/compact` opcional)*
- [x] **Sessão 12** — Resiliência MusicBrainz (HTTP 503): Retry/Backoff, Busca em 2 Etapas, `User-Agent` Ktor, Diagnóstico e Cache `[Gemini Helium (High)]`
- [x] **Sessão 13** — Gerência Hierárquica de Pastas (Navegador Banda → Álbum, Renomear e Excluir Subpastas SAF) `[Gemini Neon (High)]`
- [x] **Sessão 14** — Calibração e Alinhamento de Minutagens MusicBrainz (Sequência + Duração, Multi-Disco, Proteção EOF e Snap Sequencial) `[Gemini Neon (High)]`
- [x] **Sessão 15** — Automação de Playlists e Álbuns Multi-Faixa do YouTube (Inspeção Flat-Playlist, Lote e Fila Serial) `[Gemini Neon (High)]`
- [ ] **Sessão 16** — Reconfiguração Rápida de Downloads Cancelados e Criação Diferida (*Lazy*) de Subpastas SAF `[Gemini Helium (High)]`

### 1.2. Handoff Notes Recentes (Memória Entre Chats)
- **Sessão 15 concluída (Playlists/Álbuns Multi-Faixa e Fila Serial):** Camada `domain/` mantida 100% Kotlin puro (**0** imports proibidos). `YoutubeUrlSanitizer` agora classifica `SanitizedYoutubeTarget` (`SingleVideo`, `PlaylistOnly`, `VideoInPlaylist`) mantendo `sanitize(...)` retrocompatível e descartando mixes (`RD*` em `/watch`) e listas efêmeras (`WL`, `LL`, `LM`). Criados `PlaylistInfo`/`PlaylistEntryInfo`, campos opcionais de lote/overrides em `DownloadTask`, `InspectYoutubePlaylistUseCase` (deduplicação via `sourceYoutubeId`), `EnqueuePlaylistBatchUseCase` (1 playlist local opcional para o lote) e `DrainDownloadQueueUseCase` (fila serial com pausa `1.200ms` e falha isolada). `RunDownloadTaskUseCase` padroniza `01 - Título.<ext>` e executa remux lossless `FFmpeg -c copy -metadata` via `AudioSlicerGateway.applyAudioMetadataLossless` quando há overrides de áudio.
- **Room v1 → v2 + `yt-dlp` Flat-Playlist + Worker Serial:** Adicionados `MIGRATION_1_2` não-destrutiva + schema exportado `2.json` com colunas nullable e índice `index_download_tasks_batchId`, `getNextQueuedTask()` (`ORDER BY createdAtEpochMs ASC, COALESCE(trackNumber, 2147483647) ASC, id ASC`), `getExistingYoutubeIds`, `buildPlaylistInfoRequest` (`--flat-playlist --yes-playlist --playlist-end <max+1>`) e `YtDlpJsonParser.parsePlaylistInfo` (filtro de indisponíveis + `isTruncated`). `WorkManagerDownloadScheduler` e `DownloadWorker` agora drenam o trabalho único `tunevault_download_serial_queue` com cancelamento individual sem derrubar demais faixas e continuação segura frente ao timeout `dataSync` do Android 15/16.
- **UI Download/Firefox + Verificação Verde:** `DownloadConfigController`, `DownloadConfigSheetContent` (Download + `ShareReceiverActivity`), `DownloadViewModel` e `DownloadScreen` agora suportam alternância `Apenas esta faixa` vs `Playlist / Álbum`, checklist com selo `Já na biblioteca`, edição de álbum/artista, toggles de numeração/playlist local e `BatchDownloadCard` expansível (`Cancelar lote` / `Tentar falhas novamente`). Resultado: `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` **BUILD SUCCESSFUL** (**237/237** testes em **40** suites, **0** falhas/erros de lint/compilação). Obs.: manter `BypassSandbox: true` ao rodar Gradle no Windows.

---

## 2. Política de Modelos, Subagentes e `/compact`

| Estratégia | Regra Aplicada neste Plano |
| :--- | :--- |
| **1 Novo Chat por Sessão** | Padrão obrigatório entre as Sessões `01` a `11`. Zera o histórico de logs de compilação e mantém foco máximo nos arquivos daquela camada. |
| **`Gemini Helium (High)`** | Usado nas **6 sessões bem delimitadas por contrato** (`01`, `02`, `03`, `05`, `08`, `09`). Como os ADRs e schemas já foram escritos pelo Carbon, o Helium entrega alta velocidade e baixo gasto de cota. |
| **`Gemini Neon (High)`** | Usado nas **3 sessões de infraestrutura Android/Nativa delicada** (`04` SAF/FileChannel, `06` yt-dlp/FFmpeg/Workers, `07` Media3 Service). |
| **`Orchestrator (Neon / Carbon)`** | Usado nas **2 sessões extensas de integração UI + Estado Reativo** (`10` e `11`), alternando automaticamente planejamento profundo e escrita rápida em lote. |
| **Uso cirúrgico de `/compact`** | Reservado **apenas** para as Sessões **`10`** e **`11`** (no *checkpoint* intermediário indicado na própria sessão), caso o histórico passe de ~20 turnos. Nas demais sessões não é necessário. |
| **Subagentes Paralelos** | Indicados explicitamente nas Sessões `02` e `05`, onde há componentes independentes testáveis isoladamente. |

---

## 3. Especificação Detalhada das Sessões

---

### FASE 1 — Fundação, Domínio Puro e Persistência Local

#### Sessão 01 — Bootstrap Android (API 29–36), Version Catalog, Hilt e Core Base
- **Modelo Recomendado:** `Gemini Helium (High)` | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/02-architecture-and-oop.md` (Seções `1` e `2`)
  - `docs/03-technical-adrs.md` (`ADR-01` e `ADR-05` item `3`)
- **Nota de Ambiente:** Se o Android SDK/JDK precisar ser localizado ou configurado na máquina, consulte a skill local `android-cli` (`android info` / `android sdk`).
- **Escopo de Escrita / Entregas:**
  1. Configurar projeto Gradle Kotlin DSL (`settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties`, wrapper) com `namespace = "com.personal.tunevault"`, `minSdk = 29`, `targetSdk = 36`, `compileSdk = 36`.
  2. Aplicar em `app/build.gradle.kts` todas as diretivas do `ADR-01`: `abiFilters += listOf("arm64-v8a")`, `packaging.jniLibs.useLegacyPackaging = true`, dependências Compose BOM + Material 3 Adaptive (`material3-adaptive-navigation-suite`, `adaptive-layout`), Room (KSP), DataStore, Hilt (KSP), WorkManager (`work-runtime-ktx`, `hilt-work`), Media3 (`exoplayer`, `session`, `ui`), Ktor Client (CIO + ContentNegotiation + Kotlinx Serialization), `io.github.junkfood02.youtubedl-android` (`library`, `ffmpeg`), Coroutines e JUnit/Turbine/MockK (ou fakes puros) para testes.
  3. Configurar `TuneVaultApp : Application()` (`@HiltAndroidApp`), `MainActivity` mínima com `enableEdgeToEdge()`, e `AndroidManifest.xml` já contendo permissões e declarações de tipos de *Foreground Service* do Android 13–16 (`mediaPlayback`, `dataSync`, `mediaProcessing`).
  4. Criar `core/common/` (`AppResult<out D, out E>`, `DomainError`, `DispatcherProvider`, formatadores `TimeFormatters` `HH:MM:SS.d`) e `core/designsystem/` (tema Material 3 dinâmico).
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest assembleDebug` verde.

---

#### Sessão 02 — Camada `domain` Pura: Modelos Ricos, `SlicingTimeline`, `TimestampParser` e `YoutubeUrlSanitizer`
- **Modelo Recomendado:** `Gemini Helium (High)` *(pode usar subagentes `Helium` paralelos para os testes de parsers)* | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/01-product-and-ux.md` (Módulos `B`, `C` e `RN-E04`)
  - `docs/02-architecture-and-oop.md` (Seções `3`, `4` e `6`)
  - `docs/03-technical-adrs.md` (`ADR-03` item `0` e `ADR-04` item `2`)
- **Escopo de Escrita / Entregas (Estritamente `domain/` e `src/test/.../domain/`):**
  1. Modelos ricos imutáveis em `domain/model/`: `MediaItem`, `MediaType`, `MediaChapter`, `SegmentSource`, `TimeSegment`, `SliceSegment`, `SlicingTimeline` (com `adjustStart`, `adjustEnd` suportando `cascade: Boolean`, `splitSegment`, `removeSegment`, `mergeWithNext` e `snapToSilences` com decaimento `150ms`/`100ms` do `ADR-04`), `Playlist`, `PlaylistWithItems`, `MonitoredRoot`, `DownloadTask`, `DownloadMode`, `DownloadStatus`, `SlicingDraft`, `PlayScope`, `ReconciliationReport`.
  2. Utilitários puros de domínio:
     - `YoutubeUrlSanitizer`: extrai URL do YouTube de textos mistos vindos do `ACTION_SEND` do **Firefox** (`"Título\nhttps://m.youtube.com/..."`), suporta `m.youtube.com`, `music.youtube.com`, `youtu.be`, `/shorts/`, `/live/`, e limpa `list=RD...` / parâmetros de tracking.
     - `TimestampParser`: extrai `List<TimeSegment>` de descrições, comentários ou textos colados (`MM:SS`, `H:MM:SS`, colchetes, parênteses, timestamp no início ou fim da linha, limpeza de prefixos numéricos `01. -`).
  3. Contratos completos (interfaces) em `domain/repository/` (`MediaRepository`, `ChapterRepository`, `PlaylistRepository`, `DownloadTaskRepository`, `SlicingDraftRepository`, `PreferencesRepository`) e `domain/service/` (`TracklistProvider`, `VideoExtractorGateway`, `AudioSlicerGateway`, `StorageGateway`, `LibraryScannerGateway`, `PlaybackController`).
  4. Testes unitários abrangentes: `SlicingTimelineTest`, `TimestampParserTest`, `YoutubeUrlSanitizerTest`.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest` verde e zero imports `android.*` em `domain/`.

---

#### Sessão 03 — Persistência Local: `Room` (7 Tabelas + Índices), Mappers, DataStore e Repositories
- **Modelo Recomendado:** `Gemini Helium (High)` | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/02-architecture-and-oop.md` (Seção `5` — Diagrama ER e Índices)
  - Interfaces criadas em `com.personal.tunevault.domain.repository.*`
- **Escopo de Escrita / Entregas (`data/local/db/`, `data/local/datastore/`, `data/repository/`, `core/di/DatabaseModule.kt`):**
  1. Entidades Room para as 7 tabelas (`MonitoredRootEntity`, `MediaItemEntity`, `MediaChapterEntity`, `PlaylistEntity`, `PlaylistEntryEntity`, `DownloadTaskEntity`, `SlicingDraftEntity`) com **todas as chaves estrangeiras `CASCADE` e índices de performance especificados na Seção 5.1**.
  2. DAOs reativos retornando `Flow` e queries específicas para escopos de reprodução (`relativePath = ''`, `relativePath = :path`, `LIKE :path || '/%'`), busca textual local e atualização de `lastPlayedPositionMs`.
  3. `TuneVaultDatabase`, `UserPreferencesDataStore` (preferências de qualidade padrão de vídeo/áudio e flags de onboarding) e Mappers bidirecionais limpos `Entity <-> Domain`.
  4. Implementações concretas dos repositórios de persistência + bindings Hilt `@Binds` + testes unitários de mapeamento e serialização de `SlicingDraft`.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest assembleDebug` verde.

---

### FASE 2 — Armazenamento SAF, Auto-Healing e Motores de Extração/Áudio

#### Sessão 04 — Armazenamento SAF Público, *Fast Content Hash* (`FileChannel`) e Scanner de *Auto-Healing*
- **Modelo Recomendado:** `Gemini Neon (High)` | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/01-product-and-ux.md` (Módulo `D`)
  - `docs/03-technical-adrs.md` (`ADR-02` completo)
  - Contratos `StorageGateway`, `LibraryScannerGateway`, `MediaRepository`
- **Escopo de Escrita / Entregas (`data/local/saf/`, `domain/usecase/ReconcileLibraryUseCase.kt`):**
  1. `FastContentHasher`: implementação do hash de 128 KB (`64 KB início + 8B tamanho + 64 KB fim`) via `FileChannel` sobre `ParcelFileDescriptor` (com sobrecarga sobre `File`/`ByteArrayChannel` para testes puros na JVM).
  2. `SafStorageManager`: persistência de `takePersistableUriPermission`, criação e listagem hierárquica de subpastas reais via `DocumentFile`, cópia segura de arquivos temporários para subpastas SAF, exclusão opcional e extração de metadados locais (`MediaMetadataRetriever`).
  3. `LibraryAutoHealScanner` + `ReconcileLibraryUseCase`: algoritmo em 4 etapas do `ADR-02` (fast-path de inalterados, reconciliação `O(1)` por `(fileSizeBytes, partialHashHex)` preservando o `mediaId` em movimentações/renomeações externas, importação automática de mídias novas jogadas na pasta e marcação `isMissing`).
  4. Testes unitários simulando movimentação entre subpastas, renomeação, adição externa e arquivo ausente, provando que `mediaId` não muda.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest assembleDebug` verde.

---

#### Sessão 05 — Motor de Descoberta de Tracklists (Strategies YouTube/Texto + Cliente MusicBrainz/CoverArt)
- **Modelo Recomendado:** `Gemini Helium (High)` *(pode paralelizar subagente para `MusicBrainzApiClient` + testes)* | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/01-product-and-ux.md` (Módulo `B` e `RN-E04`)
  - `docs/02-architecture-and-oop.md` (Seções `3.1` e `4` — `TracklistProvider`)
  - `docs/03-technical-adrs.md` (`ADR-03` itens `1`, `2` e `3`)
- **Escopo de Escrita / Entregas (`data/remote/musicbrainz/`, `data/tracklist/`, `domain/usecase/tracklist/`):**
  1. `MusicBrainzApiClient` usando Ktor Client com `User-Agent` descritivo obrigatório, `Mutex` com intervalo mínimo de `1.100 ms` entre chamadas, busca de Releases (`/ws/2/release/`), busca de faixas com duração (`/ws/2/release/{mbid}?inc=recordings`) e resolução da URL de capa quadrada (`coverartarchive.org/release/{mbid}/front-500`).
  2. Implementação das 4 Strategies `TracklistProvider` injetadas via Hilt `@IntoSet`:
     - `YoutubeMetadataTracklistProvider` (prioriza `chapters` nativos; fallback para `TimestampParser` na `description`);
     - `YoutubeCommentsTracklistProvider` (filtra top comentários com `>= 2` timestamps crescentes);
     - `MusicBrainzTracklistProvider` (converte durações das faixas em `TimeSegment` acumulados);
     - `RawTextTracklistProvider` (texto livre colado pelo usuário).
  3. Casos de uso: `DiscoverTracklistsUseCase` e `ExtractOfflineChaptersFromDescriptionUseCase` (permite gerar `MediaChapter` offline a partir de `mediaItem.rawDescription`).
  4. Testes unitários com payloads JSON reais do MusicBrainz e comentários/descrições simulados.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest assembleDebug` verde.

---

#### Sessão 06 — Gateways Nativos (`yt-dlp` & `FFmpeg`) + Workers Background (`DownloadWorker` & `AlbumSliceWorker`)
- **Modelo Recomendado:** `Gemini Neon (High)` ou `Orchestrator (Carbon)` | **Usar `/compact`?** Apenas se necessário.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/01-product-and-ux.md` (Módulos `A`, `C` `RN-C05/C06` e `F` `RN-F01`)
  - `docs/03-technical-adrs.md` (`ADR-01`, `ADR-03` itens `1–2`, `ADR-04` itens `2–3` e `ADR-05` item `3`)
- **Escopo de Escrita / Entregas (`data/remote/youtube/`, `data/media/ffmpeg/`, `worker/`, `domain/usecase/download/`, `domain/usecase/slice/`):**
  1. `YtDlpRequestBuilder` + `YtDlpExtractorAdapter`: inicialização thread-safe única (`YoutubeDL` + `FFmpeg`), inspeção de metadados (`--dump-single-json --no-playlist`), busca limitada de top comentários (`max_comments=30,15,0,0`), download de vídeo/áudio/recorte único com callback `Flow` de progresso e cancelamento por `processId`, e auto-update (`UpdateChannel.STABLE`).
  2. `FfmpegCommandBuilder` + `SilenceDetectorParser` + `FfmpegAudioSlicerAdapter`: detecção local de silêncios (`silencedetect=noise=-35dB:d=0.4`) e fatiamento em lote (`-c copy` quando compatível, tags completas + capa em `cacheDir/slices/` → cópia para subpasta SAF → cálculo de *Fast Content Hash* → registro no `Room`).
  3. `DownloadWorker` (`ForegroundInfo` tipo `dataSync`) salvando automaticamente `rawDescription` e capítulos nativos (`RN-A05`) e adicionando à playlist alvo se configurada; `AlbumSliceWorker` (`ForegroundInfo` tipo `mediaProcessing`) com suporte gracioso a `onTimeout()`.
  4. Testes unitários determinísticos: `YtDlpRequestBuilderTest`, `FfmpegCommandBuilderTest`, `SilenceDetectorParserTest`.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest assembleDebug` verde.

---

### FASE 3 — Motor de Reprodução Unificado (Media3 ExoPlayer)

#### Sessão 07 — Motor de Reprodução Media3 (`PlaybackService`, Vídeo-como-Áudio, Escopos e Preview de Transição)
- **Modelo Recomendado:** `Gemini Neon (High)` | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/01-product-and-ux.md` (Módulo `C` `RN-C01/C02` e Módulo `E` completo)
  - `docs/03-technical-adrs.md` (`ADR-04` item `1` e `ADR-05` completo)
- **Escopo de Escrita / Entregas (`playback/service/`, `playback/controller/`, `domain/usecase/playback/`):**
  1. `PlaybackService : MediaSessionService()` configurado com `ExoPlayer`, `AudioAttributes` com foco automático de áudio (*audio focus* + pausa ao desconectar fone Bluetooth `setHandleAudioBecomingNoisy(true)`), e reprodução contínua do áudio de vídeos quando a superfície visual é desanexada (tela apagada/minimizado).
  2. `PlaybackControllerImpl` conectando via `MediaController` ao `PlaybackService`, expondo `StateFlow<PlaybackState>` (item atual, fila, `isPlaying`, `positionMs`, `durationMs`, `playbackSpeed`, `repeatMode`, `shuffleEnabled`, `activeSleepTimer`, `currentChapters` e `activeChapter` calculado reativamente), além de persistir periodicamente `lastPlayedPositionMs` para mídias longas (`> 10 min`).
  3. `PlayScopeUseCase`: carrega e inicia reprodução para *Tocar Tudo* (com filtro `All/Audio/Video`), *Pasta Geral isolada*, *Subpasta isolada ou recursiva* e *Playlist*.
  4. `PreviewTransitionController`: player dedicado local para o Estúdio de Fatiamento executando *"Ouvir Início (4s)"*, *"Ouvir Fim (4s)"* e **"Testar Transição (`-3s` da Faixa `i` → salto de silêncio → `+4s` da Faixa `i+1`)"** conforme `ADR-04`.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest assembleDebug` verde.

---

### FASE 4 — Interface Adaptativa Jetpack Compose (Phone & Tablet 11")

#### Sessão 08 — Design System Adaptativo, Scaffold Phone/Tablet, Onboarding SAF e Tela de Ajustes
- **Modelo Recomendado:** `Gemini Helium (High)` | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/01-product-and-ux.md` (`RN-D01`, Módulo `F` e Seção `3.1–3.3`)
  - `docs/02-architecture-and-oop.md` (Seção `2` — `presentation`)
- **Escopo de Escrita / Entregas (`presentation/navigation/`, `presentation/onboarding/`, `presentation/settings/`):**
  1. `AdaptiveAppScaffold`: detecta `WindowWidthSizeClass` para alternar automaticamente entre `NavigationBar` inferior (`Compact` — Samsung M52) e `NavigationRail` lateral (`Medium/Expanded` — Redmi Pad 11" / Android 16), reservando o slot persistente do Mini-Player.
  2. Fluxo de **Onboarding / Permissão Inicial**: seletor amigável da Pasta Raiz Pública (`ActivityResultContracts.OpenDocumentTree`) + solicitação limpa de `POST_NOTIFICATIONS` no Android 13+.
  3. Tela de **Ajustes (`SettingsScreen` + `SettingsViewModel`)**: gerenciamento da pasta principal e pastas monitoradas extras, botão **"Escanear e Reconciliar Biblioteca"** exibindo card com o `ReconciliationReport` (*novos, reconciliados, ausentes*), preferências padrão de qualidade (Vídeo/Áudio) e botão **"Atualizar Motor `yt-dlp`"** com feedback de versão/status.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest assembleDebug` verde.

---

#### Sessão 09 — Fluxo de Download, Fila Reativa e Overlay Rápido do Firefox (`ShareReceiverActivity`)
- **Modelo Recomendado:** `Gemini Helium (High)` | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/01-product-and-ux.md` (Módulo `A` completo e Seção `4` Fluxo `1`)
  - `docs/03-technical-adrs.md` (`ADR-03` item `0` — `ShareReceiverActivity` e Firefox)
- **Escopo de Escrita / Entregas (`presentation/download/`, registro no `AndroidManifest.xml`):**
  1. Componentes reutilizáveis de Configuração de Download (`DownloadConfigSheetContent`): colar link da área de transferência, preview de capa/título/duração, abas de modo (**Vídeo** com escolha de resolução, **Música** com opção de Recorte Rápido início/fim, **Álbum para Fatiar**), seletor de *Pasta Geral / Subpasta* (com diálogo `"+ Nova Subpasta"`) e seletor opcional *"Adicionar à Playlist / Nova Playlist"*.
  2. Tela principal **Baixar (`DownloadScreen` + `DownloadViewModel`)**: barra de captura de URL + lista da Fila de Downloads (em andamento, concluídos, falhos com *Tentar Novamente*, e botão direto *"Abrir no Estúdio"* para álbuns baixados).
  3. **`ShareReceiverActivity` translúcida** registrada no `AndroidManifest.xml` para `Intent.ACTION_SEND` (`text/plain`): sanitiza links vindos do **Firefox** via `YoutubeUrlSanitizer`, exibe `ModalBottomSheet` rápido sobre o próprio Firefox e fecha imediatamente ao enfileirar o download para o usuário seguir navegando sem sair da aba.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest assembleDebug` verde.

---

#### Sessão 10 — UI Biblioteca Offline (Tudo/Pastas/Playlists) + Mini-Player & Player Expandido com Aba `[📑 Índice]`
- **Modelo Recomendado:** `Orchestrator (Neon)` ou `Gemini Neon (High)` | **Usar `/compact`?** **Sim** *(Checkpoint recomendado após compilar a Biblioteca completa, antes de iniciar o Player Expandido)*.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/01-product-and-ux.md` (Módulos `D` e `E`, Wireframes `3.2`, `3.3-A` e `3.4`)
- **Escopo de Escrita / Entregas (`presentation/library/`, `presentation/player/`):**
  1. **Tela Biblioteca Adaptativa (`LibraryScreen` + `LibraryViewModel`):**
     - Layout 1 coluna no celular e **Two-Pane (*List-Detail*)** no tablet 11".
     - Abas `Tudo` | `Pastas` | `Playlists` + busca local instantânea + chips `Todos / Músicas / Vídeos`.
     - Navegação em subpastas com botão `[▶]` direto para tocar pasta isolada (ou incluir subpastas), criação de subpastas, CRUD completo de Playlists com reordenação e selo `📑 N tópicos` nos itens com capítulos.
  2. *(Checkpoint sugerido para `/compact` caso a conversa esteja extensa)*
  3. **Mini-Player & Player Expandido (`ExpandedPlayerScreen` + `PlayerViewModel`):**
     - Suporte unificado a capa quadrada (áudio) e superfície de vídeo (`Media3 PlayerView` com desanexação limpa ao minimizar para manter áudio em background + botão Picture-in-Picture).
     - Controles completos (seekbar com marcadores visuais dos capítulos, `-15s/+15s`, shuffle, repeat, velocidade `0.5x..2.0x`, sleep timer).
     - Painel inferior/lateral com 2 abas: **`[ Fila ]`** (próximas mídias, remover/reordenar) e **`[ 📑 Índice ]`** (`[+ Marcar momento atual]`, `[🪄 Extrair da Descrição]` 100% offline, salto `seek` em 1 toque, destaque `🔊` do tópico atual, editar `✏️` e excluir `🗑️`).
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest assembleDebug` verde.

---

#### Sessão 11 — UI Estúdio de Fatiamento Adaptativo + Validação Geral & APK Final
- **Modelo Recomendado:** `Orchestrator (Carbon)` ou `Gemini Neon (High)` | **Usar `/compact`?** Opcional antes da auditoria final de lint/testes.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/01-product-and-ux.md` (Módulos `B` e `C`, Wireframe `3.3-B` e Fluxo `2`)
  - `docs/03-technical-adrs.md` (`ADR-04`)
- **Escopo de Escrita / Entregas (`presentation/studio/` + integração final de navegação):**
  1. **Lista de Projetos/Rascunhos do Estúdio + Abertura de Qualquer Mídia Local** da biblioteca para fatiar ou gerar índice de capítulos.
  2. **Tela do Estúdio de Fatiamento (`SlicingStudioScreen` + `SlicingStudioViewModel`):**
     - Layout adaptativo: **Two-Pane** no Redmi Pad 11" (Player de pré-escuta + controles globais à esquerda; Tracklist e importadores à direita) e layout vertical ergonômico com player compacto fixo no topo no Samsung M52.
     - Importador integrado das 4 fontes: `[YT Descrição]`, `[💬 Comentários]`, `[🎵 MusicBrainz]` (modal de busca Artista/Álbum, seleção de edição/Release e preview da capa oficial quadrada) e `[Colar Texto]`.
     - Controles cirúrgicos por faixa: edição de título/tempos, botões `[-1s] [-.1s] [+.1s] [+1s]`, `[▶ Início]`, `[▶ Fim]`, **`[⇄ Testar Transição (-3s/+4s)]`**, chave global **Propagar em Cascata**, botão **`[🪄 Alinhar aos Silêncios]`**, pilha **`[↩ Desfazer]`** e auto-save em `slicing_drafts`.
     - Ações de conclusão: **`[✂ Fatiar em Arquivos]`** (escolhendo subpasta, criação de playlist e exclusão opcional do bruto) **ou** **`[📑 Salvar apenas como Índice Clicável]`** (para podcasts/shows mantidos em arquivo único).
  3. Conectar todas as rotas pendentes no `AdaptiveAppScaffold` e executar bateria completa de testes unitários, lint e geração do APK final `arm64-v8a`.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde e APK gerado em `app/build/outputs/apk/debug/`.

---

### FASE 5 — Polimento Pós-Entrega & Estabilização em Campo

#### Sessão 12 — Resiliência MusicBrainz (HTTP 503): Retry/Backoff, Busca em 2 Etapas, `User-Agent` Ktor, Diagnóstico e Cache
- **Modelo Recomendado:** `Gemini Helium (High)` | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 12**)
  - `docs/01-product-and-ux.md` (`RN-B03`)
  - `docs/03-technical-adrs.md` (`ADR-03` item `3`)
  - `MusicBrainzApiClient.kt`, `MusicBrainzDtos.kt`, `MusicBrainzTracklistProvider.kt`, `TracklistModule.kt`, `SlicingStudioViewModel.kt`, `SlicingStudioUiState.kt` e `StudioComponents.kt`
- **Escopo de Escrita / Entregas:**
  1. **`TracklistNetworkModule` (`core/di/TracklistModule.kt`):** Instalar o plugin oficial `UserAgent` no `HttpClient(CIO)` com formato válido exigido pela MetaBrainz (evitando duplicidade de header ou fallback do engine).
  2. **`MusicBrainzApiClient`:**
     - Usar endpoint canônico `/ws/2/release` (sem barra final desnecessária que possa causar redirect extra).
     - Aumentar espaçamento base no `Mutex` para `1.250 ms` (medido após o término de cada chamada).
     - Implementar retry automático (até `3–4` tentativas) em respostas `HTTP 503` e `429`, respeitando `Retry-After` quando presente ou aplicando backoff exponencial com *jitter* (ex.: `1,5s → 3s → 6s`).
     - Ler o corpo JSON (`error`) e o header `X-RateLimit-Zone` (`global` vs `per-ip`) quando todas as tentativas falharem, retornando mensagem diagnóstica clara ao usuário (sobrecarga global ou limite por IP compartilhado/CGNAT).
     - Adicionar cache leve em memória (`Mutex`-safe) com TTL curto (~10 min) para `searchReleases` e `getReleaseDetails`.
  3. **Fluxo em 2 Etapas Sob Demanda (de 6 para 2 requisições por fluxo):**
     - **Etapa 1 (1 request):** Ao clicar em *"Buscar Releases Oficiais"*, listar os resumos (`MusicBrainzReleaseSummaryDto`: título, artista, ano, país, formato de mídia, quantidade de faixas e capa do Cover Art Archive).
     - **Etapa 2 (1 request):** Chamar `getReleaseDetails(mbid)` apenas quando o usuário tocar na edição escolhida no `MusicBrainzImporterDialog` (exibindo indicador de carregamento no item/diálogo e tratando graciosamente edições com durações incompletas).
     - Manter a camada `domain/` 100% Kotlin puro (`kotlin.*`, `kotlinx.coroutines.*`).
  4. **Testes Unitários:** Atualizar e expandir `MusicBrainzApiClientTest`, testes do `MusicBrainzTracklistProvider` e `SlicingStudioViewModelTest` cobrindo retry `503` + `Retry-After`, esgotamento de tentativas com mensagem diagnóstica, cache TTL e fluxo em 2 etapas.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde e zero imports `android.*` em `domain/`.

---

#### Sessão 13 — Gerência Hierárquica de Pastas (Navegador Banda → Álbum, Renomear e Excluir Subpastas SAF)
- **Modelo Recomendado:** `Gemini Neon (High)` | **Usar `/compact`?** Não *(opcional antes da bateria final se o chat ficar longo)*.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 13**)
  - `docs/01-product-and-ux.md` (`RN-A03` e `RN-D02`)
  - `docs/03-technical-adrs.md` (`ADR-02` completo, especialmente item `4`)
  - `StorageGateway.kt`, `SafStorageManager.kt`, `ReconcileLibraryUseCase.kt`, `DownloadConfigSheetContent.kt`, `DownloadConfigController.kt`, `StudioComponents.kt` (`SliceExportDialog`), `SlicingStudioViewModel.kt`, `LibraryScreen.kt` e `LibraryViewModel.kt`
- **Escopo de Escrita / Entregas:**
  1. **`domain/` (100% Kotlin puro):** Estender `StorageGateway` (`inspectSubfolder`, `renameSubfolder`, `deleteSubfolder` e modelo `SubfolderInspection`) e criar `RenameFolderUseCase` + `DeleteFolderUseCase` com validação de raiz/nome/conflito, bloqueio quando houver download/fatiamento ativo na pasta, atualização de `media_items`/`slicing_drafts`/`download_tasks` e reconciliação via `ReconcileLibraryUseCase`.
  2. **`data/local/saf/` e `data/local/db/`:** Implementar `inspectSubfolder`, `renameSubfolder` (`DocumentsContract.renameDocument` + fallback `DocumentFile.renameTo`) e `deleteSubfolder` (modo `moveContentsToParent` via `DocumentsContract.moveDocument`/fallback e modo recursivo) em `SafStorageManager`, além de queries auxiliares de atualização de prefixo `relativePath` nos DAOs/Repositories.
  3. **`presentation/common/` (`FolderBrowserDialog` / `FolderBrowserSheet` reutilizável):** Navegador hierárquico com *breadcrumbs* (`Pasta Geral › Banda › Álbum`), navegação por clique na pasta, `[+ Nova Pasta aqui]` criando no nível atual (aceitando também `Banda/Álbum`), chip opcional **`✨ Sugerir: Artista / Álbum`**, botão `[✓ Selecionar esta pasta]` e menu `⋮` por pasta (`+ Criar subpasta aqui`, `✏️ Renomear`, `🗑️ Excluir` com fluxo distinto para pasta vazia vs. não vazia com opção de mover conteúdo para a pasta pai ou excluir tudo).
  4. **Integração nos 3 pontos de uso:** Substituir o seletor plano em `DownloadConfigSheetContent` (Download + overlay Firefox `ShareReceiverActivity`), substituir os chips horizontais em `SliceExportDialog` (Estúdio de Fatiamento) e adicionar o menu `⋮` completo (`+ Criar subpasta aqui`, `✏️ Renomear`, `🗑️ Excluir`) na aba **Pastas** da `LibraryScreen`.
  5. **Testes Unitários:** Criar testes para `RenameFolderUseCase`, `DeleteFolderUseCase` (pasta vazia, mover para pai, excluir tudo, bloqueio de raiz/conflito/tarefa ativa) e cobertura nos ViewModels afetados.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde e zero imports `android.*` em `domain/`.

---

#### Sessão 14 — Calibração e Alinhamento de Minutagens MusicBrainz (Sequência + Duração, Multi-Disco, Proteção EOF e Snap Sequencial)
- **Modelo Recomendado:** `Gemini Neon (High)` | **Usar `/compact`?** Não *(opcional antes da bateria final se o chat ficar longo)*.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 14**)
  - `docs/01-product-and-ux.md` (`RN-B03`, `RN-C04` e `RN-C05`)
  - `docs/02-architecture-and-oop.md` (Seção `4` — `TimeSegment`, `SliceSegment` e `SlicingTimeline`, e Seção `6`)
  - `docs/03-technical-adrs.md` (`ADR-03` item `3` e `ADR-04` item `2`)
  - `TimeModels.kt`, `SlicingTimeline.kt`, `GatewayModels.kt`, `ReleaseCatalogGateway.kt`, `MusicBrainzDtos.kt`, `MusicBrainzTracklistProvider.kt`, `SliceSegmentsSerializer.kt`, `SlicingStudioUiState.kt`, `SlicingStudioViewModel.kt`, `StudioComponents.kt` e `SlicingStudioScreen.kt`
- **Escopo de Escrita / Entregas:**
  1. **`domain/` (100% Kotlin puro — zero imports `android.*`):**
     - Estender `TimeSegment` e `SliceSegment` com `referenceDurationMs: Long? = null` e `isDurationEstimated: Boolean = false` (100% retrocompatíveis com defaults), além de enriquecer `TracklistCandidate` (duração oficial total `officialTotalDurationMs`, contagem/lista de faixas estimadas, rótulo de disco) e criar o modelo de inspeção `ReleaseTracklistInspection` (opções por disco vs. todos os discos + índice recomendado pelo menor `|Δ duração|`) no `ReleaseCatalogGateway`.
     - Implementar em `SlicingTimeline`:
       - Fábrica segura para faixas baseadas em duração (`fromTimeSegments` / `fromDurationSegments`) que **jamais** infla `totalDurationMs` acima da duração real do áudio local (`realAudioDurationMs`), encaixando proporcionalmente dentro de `[0, realAudioDurationMs]` quando `sum(durations) > realAudioDurationMs` sem descartar faixas e preservando `referenceDurationMs`;
       - `anchorStartAt(index, playheadMs, cascade)` para reancorar uma faixa diretamente na posição atual do player de pré-escuta;
       - `recalculateFromReferenceDurations(introOffsetMs, interTrackGapMs)` e `scaleToAudioDuration(introOffsetMs, outroMarginMs)`;
       - `snapToSilencesGuidedByDurations(silences, toleranceMs = 12_000L, leadingToleranceMs = 10_000L)` propagando a âncora real faixa a faixa (`expectedEnd[i] = actualStart[i] + referenceDuration[i]`) para eliminar *drift* acumulado e preservar transições *gapless* quando não houver silêncio na fronteira prevista.
  2. **`data/remote/musicbrainz/`, `data/tracklist/` e `data/local/db/mapper/`:**
     - Atualizar `MusicBrainzDtos.kt` (`recording.video: Boolean? = null`) e `MusicBrainzTracklistProvider.kt` para: (a) filtrar mídias de vídeo/dados (`DVD`, `Blu-ray`, `CD-ROM`, `VCD`, `recording.video == true`); (b) expor opções por disco (`Disco 1`, `Disco 2`, ..., `Todos os discos`) quando houver `>= 2` mídias de áudio, sem requisições HTTP extras; (c) inferir a duração quando faltar `length` em **exatamente 1 faixa** e `targetAudioDurationMs` for suficiente, marcando `isDurationEstimated = true`.
     - Atualizar `SliceSegmentsSerializer.kt` para persistir `referenceDurationMs` e `isDurationEstimated` com defaults retrocompatíveis (sem exigir migração de schema do `Room`).
  3. **`presentation/studio/` (ViewModel + UI Adaptativa Phone/Tablet):**
     - Corrigir `SlicingStudioViewModel.applyCandidate` e o listener de `previewController.state` para nunca inflar `timeline.totalDurationMs` além da duração real do áudio local; ativar `cascadeEnabled = true` automaticamente ao importar do MusicBrainz e rotear `onAlignToSilences()` para `snapToSilencesGuidedByDurations` quando `timeline.hasReferenceDurations` for verdadeiro.
     - Atualizar `MusicBrainzImporterDialog` para exibir seletor rápido de disco quando a edição escolhida possuir múltiplos discos de áudio (destacando `★ Melhor encaixe` com a duração do áudio local).
     - Adicionar no Editor do Estúdio o **Card/Banner de Calibração MusicBrainz** (`Áudio real vs Soma oficial`, badge `Δ`, alerta se exceder/divergir ou tiver faixa estimada `~`, controles rápidos de `Offset inicial + Pausa entre faixas` e `Ajustar proporcionalmente ao áudio`) e ação rápida **`📍 Início aqui`** em `SliceSegmentCard` para ancorar no cursor atual da pré-escuta.
  4. **Testes Unitários:**
     - Expandir `SlicingTimelineTest` (proteção contra estouro de EOF, `recalculateFromReferenceDurations`, `scaleToAudioDuration`, `anchorStartAt` e `snapToSilencesGuidedByDurations` vencendo drift acumulado de `> 15s` ao longo do álbum sem quebrar transições *gapless*);
     - Expandir `TracklistProvidersTest` (filtro de DVD/vídeo, seleção multi-disco com recomendação por duração, inferência de 1 faixa sem `length` vs. rejeição de 2+ ausentes) e `SlicingStudioViewModelTest` (auto-cascata, proteção de `totalDurationMs`, seleção de disco, calibração e undo).
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde e zero imports `android.*` em `domain/`.

---

#### Sessão 15 — Automação de Playlists e Álbuns Multi-Faixa do YouTube (Inspeção Flat-Playlist, Lote e Fila Serial)
- **Modelo Recomendado:** `Gemini Neon (High)` | **Usar `/compact`?** Não *(opcional antes da bateria final de testes/build se o chat ficar longo)*.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 15**)
  - `docs/01-product-and-ux.md` (`RN-A01` a `RN-A04`)
  - `docs/02-architecture-and-oop.md` (Seção `5` — `DOWNLOAD_TASKS` v2 e Seção `5.1`)
  - `docs/03-technical-adrs.md` (`ADR-03` itens `0`–`1` e `ADR-05` item `4`)
  - `YoutubeUrlSanitizer.kt`, `WorkflowModels.kt`, `GatewayModels.kt`, `YtDlpRequestBuilder.kt`, `YtDlpExtractorAdapter.kt`, `YtDlpDtos.kt`, `RunDownloadTaskUseCase.kt`, `DownloadTaskEntity.kt`, `TuneVaultDatabase.kt`, `DownloadWorker.kt`, `WorkManagerDownloadScheduler.kt`, `DownloadConfigController.kt`, `DownloadViewModel.kt`, `ShareReceiverViewModel.kt` e `DownloadScreen.kt`
- **Escopo de Escrita / Entregas:**
  1. **`domain/` (100% Kotlin puro — zero imports `android.*`):**
     - Evoluir `YoutubeUrlSanitizer` com `SanitizedYoutubeTarget` (`SingleVideo`, `PlaylistOnly`, `VideoInPlaylist`) mantendo `sanitize(...)` retrocompatível, aceitando `OLAK5uy_*`, `PL*`, `UU*`, `FL*`, `RDCLAK5uy_*` em `/playlist?list=` e descartando mixes automáticos (`RD*` em `/watch`, `WL`, `LL`, `LM`).
     - Criar modelos `PlaylistInfo` / `PlaylistEntryInfo` em `GatewayModels.kt` e estender `DownloadTask` com campos opcionais de lote/metadados (`batchId`, `batchTitle`, `sourcePlaylistUrl`, `albumOverride`, `artistOverride`, `trackNumber`, `trackTotal`).
     - Estender `VideoExtractorGateway` com `fetchPlaylistInfo(url, maxEntries = 100)`, criar `InspectYoutubePlaylistUseCase` (cruzando `sourceYoutubeId` já presentes no `MediaRepository` para deduplicação) e `EnqueuePlaylistBatchUseCase` (criando 1 única playlist local opcional para o lote e enfileirando as tarefas ordenadas).
  2. **`data/local/db/` (Migração `Room v1 -> v2` não-destrutiva):**
     - Adicionar `MIGRATION_1_2` adicionando as colunas `nullable` e índice `batchId` em `download_tasks` (atualizando schema exportado Room `2.json` em `app/schemas/`).
     - Adicionar query `getNextQueuedTask()` (`ORDER BY createdAtEpochMs ASC, trackNumber ASC`) em `DownloadTaskDao` e consulta de `sourceYoutubeId` existentes em `MediaItemDao`.
  3. **`data/remote/youtube/` & `RunDownloadTaskUseCase`:**
     - Implementar `buildPlaylistInfoRequest` (`--dump-single-json --flat-playlist --yes-playlist --skip-download --no-warnings --playlist-end <max+1>`) em `YtDlpRequestBuilder` e `parsePlaylistInfo` em `YtDlpDtos`/`YtDlpJsonParser` (filtrando `[Private video]`, `[Deleted video]`, `[Unavailable video]` e marcando `isTruncated`).
     - No `RunDownloadTaskUseCase`, padronizar opcionalmente o nome do arquivo (`01 - Título.<ext>`), preencher `album`/`artist`/`trackNumber` no `MediaItem` a partir dos overrides do lote e aplicar remux *lossless* rápido via `FFmpeg -c copy -metadata ...` quando overrides de áudio estiverem presentes.
  4. **`worker/` (Fila Serial *Drain Queue Worker*):**
     - Evoluir `WorkManagerDownloadScheduler` e `DownloadWorker` para o trabalho único serial `tunevault_download_serial_queue`: drena 1 tarefa `QUEUED` por vez com pausa curta anti-throttle (`~1,2s`), isola falhas individuais sem cancelar as demais faixas, suporta cancelamento individual ou por `batchId` e re-enfileira continuação segura frente ao timeout `dataSync` do Android 15/16.
  5. **`presentation/download/` (Phone, Tablet & `ShareReceiverActivity`):**
     - Integrar `VideoInPlaylist` (seletor rápido _"Apenas esta faixa"_ vs _"Playlist / Álbum completo"*) e `PlaylistOnly` em `DownloadConfigController` + `DownloadConfigSheetContent` (preview do álbum/playlist, título/artista editáveis, checklist de faixas com selo _"Já na biblioteca"_, sugestão `Artista/Álbum`, toggle criar 1 playlist local e toggle numerar faixas).
     - Adicionar `BatchDownloadCard` expansível em `DownloadScreen` exibindo progresso consolidado (`X/N concluídas`), _"Cancelar lote"_ e _"Tentar falhas novamente"_.
  6. **Testes Unitários:** Expandir `YoutubeUrlSanitizerTest`, `YtDlpRequestBuilderTest`, testes do parser JSON de playlist, `EnqueuePlaylistBatchUseCaseTest`, fila serial e `DownloadViewModelTest`.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde e zero imports `android.*` em `domain/`.

---

#### Sessão 16 — Reconfiguração Rápida de Downloads Cancelados e Criação Diferida (*Lazy*) de Subpastas SAF
- **Modelo Recomendado:** `Gemini Helium (High)` | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 16**)
  - `docs/01-product-and-ux.md` (`RN-A03` e `RN-A04`)
  - `docs/03-technical-adrs.md` (`ADR-02` item `4` — *Staging Virtual*)
  - `DownloadConfigController.kt`, `DownloadViewModel.kt`, `DownloadScreen.kt`, `DownloadConfigSheetContent.kt`, `SlicingStudioViewModel.kt`, `FolderBrowserDialog.kt` (ou componente equivalente em `presentation/common/`) e `SafStorageManager.kt` (`copyLocalFileToSaf`)
- **Escopo de Escrita / Entregas:**
  1. **Criação Diferida (*Lazy/Virtual*) de Subpastas SAF (`DownloadConfigController` + `SlicingStudioViewModel`):**
     - Parar de chamar `storageGateway.createSubfolder(treeUri, normalized)` imediatamente ao criar pasta ou aplicar `✨ Sugerir: Artista / Álbum` nos fluxos de configuração de Download e Exportação do Estúdio (`SliceExportDialog`).
     - Manter pastas ainda não existentes no disco apenas em `stagedFolders: Set<String>` em memória (validadas via `FolderPathUtils`), deixando a criação física exclusivamente para `SafStorageManager.copyLocalFileToSaf` (`resolveOrCreateDirectory`) no momento final da gravação do arquivo concluído. *(Preservar criação imediata apenas na aba `Pastas` da `LibraryScreen`.)*
     - Tratar **Renomear** e **Excluir** de pastas que existam somente em `stagedFolders` diretamente em memória dentro do `FolderBrowserDialog`, sem invocar `RenameFolderUseCase` / `DeleteFolderUseCase` no SAF (evitando erros `NotFound`).
  2. **Reabertura e Reconfiguração Rápida de Downloads Cancelados (`DownloadConfigController`, `DownloadViewModel`, `DownloadScreen`):**
     - Tornar cards `CANCELLED` clicáveis (e exibir botão explícito **`✏️ Editar e baixar`** em itens e lotes cancelados).
     - Ao acionar, preencher o link original (`sourcePlaylistUrl ?: youtubeUrl`), restaurar os presets anteriores (`mode`, `targetRelativePath` — reinjetando em `stagedFolders` se a pasta ainda não existir fisicamente —, `targetPlaylistId`, qualidade/formato e `trimStartMs`/`trimEndMs`), disparar automaticamente a análise (`prepareAndInspect`), abrir o sheet de configuração no celular (ou focar o painel lateral no tablet) e guardar `reconfiguringTaskIds`.
     - Remover automaticamente o(s) registro(s) `CANCELLED` substituído(s) somente após o novo download ser confirmado com sucesso (se o usuário fechar o painel sem confirmar, o card cancelado permanece intacto).
  3. **Testes Unitários:** Cobrir staging virtual (zero chamadas prematuras a `storageGateway.createSubfolder`, renomear/excluir pasta virtual em memória) e fluxo completo de clique no card cancelado → re-análise com presets restaurados → substituição do card ao confirmar novo envio em `DownloadConfigControllerTest` / `DownloadViewModelTest` e `SlicingStudioViewModelTest`.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde e zero imports `android.*` em `domain/`.
