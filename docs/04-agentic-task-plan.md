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
- [x] **Sessão 16** — Reconfiguração Rápida de Downloads Cancelados e Criação Diferida (*Lazy*) de Subpastas SAF `[Gemini Helium (High)]`
- [x] **Sessão 17** — Correção da Edição Manual de Faixas no Estúdio de Fatiamento (Edição Atômica, Fronteiras Adjacentes/Cascata e Validação Explícita) `[Gemini Helium (High)]`
- [x] **Sessão 18** — Observabilidade Local: Ring-Buffer de Diagnóstico (`Room v3`), Detalhes de Falha na Fila e Central de Logs em Ajustes `[Gemini Helium (XHigh)]`
- [x] **Sessão 19** — Aceleração de Inspeção e Download: Pré-Aquecimento Nativo, Fast Preview `oEmbed`, Cache TTL, Sticky `player_client` e Fragmentos Concorrentes `[Gemini Neon (High)]`
- [x] **Sessão 20** — Motor de Fidelidade de Áudio: Formato `Melhor Nativo`, Seletores Anti-48k/DRC, Escada FFmpeg *Lossless-First*, Sniffer de Capa e Probe Local `[Gemini Neon (High)]`
- [x] **Sessão 21** — Telemetria e Auditoria de Qualidade de Áudio (`Room v4`): Classificador Puro, Backfill `O(1)`-Safe do Acervo e Badges na UI `[Gemini Helium (XHigh)]`
- [x] **Sessão 22** — Multi-Áudio & Dublagens (Parte 1 — `Room v5`): Descoberta de Idiomas `yt-dlp`, Seletores Multi-Stream (`--audio-multistreams`) e Escolha Curada no Download `[Gemini Neon (High)]`
- [x] **Sessão 23** — Multi-Áudio & Dublagens (Parte 2 — `Media3`): Inspeção de Trilhas Locais, Troca de Idioma ao Vivo sem Reset e Seletor no Player Expandido `[Gemini Helium (XHigh)]`

### 1.2. Handoff Notes Recentes (Memória Entre Chats)
- **Fix R8 / ProGuard Release (`ADR-01` item 4):** Em `app/proguard-rules.pro`, corrigido crash em release (`ExceptionInInitializerError` → `NoClassDefFoundError` em `ExtraFieldUtils.<clinit>()` durante `YoutubeDL.initPython()` → `ZipUtils.unzip()`): removidas duplicações/`aria2c`, adicionado `com.yausername.youtubedl_common.**` (nenhum dos 3 AARs `0.18.1` embarca `proguard.txt`) e escopado `org.apache.commons.compress.archivers.zip.** { *; }` (evita referências ausentes a `org.tukaani.xz.*`). Validado via `.\gradlew.bat :app:assembleRelease --offline --no-daemon` (`BUILD SUCCESSFUL`, **0** entradas `archivers.zip` em `usage.txt`, `pg_map_id: 0dc9569...`, os 6 `.so` executáveis alinhados em 16 KB). Pendente teste em aparelho real (Redmi Note 13 / Android 15 / HyperOS 2: `YoutubeDL.init`, `YoutubeDLUpdater`, download completo e ajuste de bateria *Sem restrições*). Pontos de atenção futuros (não bloqueantes em API 31+): `DownloadWorker` sem `getForegroundInfo()` em API 29–30, `runCatching` silencioso no pre-warm de `TuneVaultApp` e troca para release keystore fixo caso distribua fora desta máquina.
- **Sessão 23 concluída (Multi-Áudio & Dublagens Parte 2 — `Media3`, `ADR-08` Parte B):** `domain/` permanece 100% Kotlin puro (**0** imports proibidos). `PlaybackState` expõe `audioTracks`, `hasMultipleAudioTracks` e `activeAudioTrack` (reutilizando `PlaybackAudioTrack` e `AudioLanguageFormatter.formatPlaybackTracks` da Sessão 22); `PlaybackController.selectAudioTrack` e `PlaybackPlayerAdapter.audioTracks` / `selectAudioTrack` mantêm defaults no-op para compatibilidade com fakes existentes.
- **Inspeção & Troca ao Vivo `Media3`:** `Media3PlaybackPlayerAdapter` escuta `onTracksChanged` / `onTrackSelectionParametersChanged`, itera **todos** os grupos `C.TRACK_TYPE_AUDIO` suportados com ID composto `"g${groupOrdinal}_t${trackIndex}"` (cobrindo `.mp4`/`.mkv` com 1 stream por `Tracks.Group`), normaliza codec/bitrate/canais (`@OptIn(UnstableApi::class)` em `format.bitrate`), aplica `TrackSelectionOverride` + `setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)` na Main Thread preservando `currentPosition` e limpa overrides em `setQueue`, `stopAndClear` e `onMediaItemTransition` (`reason != REPEAT`, via `params.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO }`). `PlaybackControllerImpl` sincroniza `audioTracks` e limpa em `stopAndClear()`.
- **UI Condicional & Validação Final:** `PlayerControlsPane` (single-pane Phone e two-pane Tablet 11") exibe o botão compacto (`Icons.Rounded.Translate` + `activeAudioTrack.shortBadge`) somente quando `playback.hasMultipleAudioTracks == true`, abrindo `AudioTrackSelectorSheet` (`ModalBottomSheet` com `RadioButton`, subtítulo `codec • kbps • canais` e snackbar `"Áudio alterado para ..."` sem emissão redundante na faixa ativa); `PlayerViewModel` fecha automaticamente o sheet ao transicionar para mídia de 1 faixa. Testes ampliados em `PlaybackControllerImplTest` e `PlayerViewModelTest`; `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` **BUILD SUCCESSFUL** (**326/326** testes em **49** suítes, **0** erros de Lint). Obs.: manter `BypassSandbox: true` para Gradle no Windows.

---

## 2. Política de Modelos, Subagentes e `/compact`

| Estratégia | Regra Aplicada neste Plano |
| :--- | :--- |
| **1 Novo Chat por Sessão** | Padrão obrigatório entre as Sessões `01` a `11`. Zera o histórico de logs de compilação e mantém foco máximo nos arquivos daquela camada. |
| **`Gemini Helium (High / XHigh)`** | Usado nas **sessões delimitadas por contrato estrito** (`01`, `02`, `03`, `05`, `08`, `09`, `12`, `16`, `17`, `18`, `21`, `23`). Quando algoritmos, DDL SQLite, invariantes e matriz de testes já estão travados nos ADRs pelo Carbon, `Helium (High)` ou `Helium (XHigh)` entregam alta velocidade e economia drástica de tokens sem perda de qualidade. |
| **`Gemini Neon (High)`** | Usado nas **sessões de infraestrutura nativa e concorrência delicada** (`04`, `06`, `07`, `13`, `14`, `15`, `19`, `20`, `22`). Ideal quando há máquinas de estado assíncronas (`Mutex`, corrida monotônica `oEmbed` vs `yt-dlp`, locks de processos Python/FFmpeg e SAF), dispensando `Carbon`/`Orchestrator` na execução desde que guiado por checkpoints intermediários. |
| **Arquitetura *Carbon-Spec → Light-Exec*** | Padrão oficial de economia de tokens nas evoluções do projeto: reservar `Carbon (High)` apenas para especificar algoritmos/invariantes/armadilhas nos ADRs e delegar 100% da codificação + bateria Gradle a `Helium (XHigh)` (persistência/domínio/Media3/UI determinística) ou `Neon (High)` (concorrência/extratores nativos), usando **leitura cirúrgica por faixas de linhas** em arquivos `> 800` linhas, **valores default retrocompatíveis** em interfaces/DTOs (zero quebra em cascata de fakes de teste) e **checkpoints Gradle filtrados (`--tests`)** no meio da sessão. |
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

---

#### Sessão 17 — Correção da Edição Manual de Faixas no Estúdio de Fatiamento (Edição Atômica, Fronteiras Adjacentes/Cascata e Validação Explícita)
- **Modelo Recomendado:** `Gemini Helium (High)` | **Usar `/compact`?** Não.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 17**)
  - `docs/01-product-and-ux.md` (`RN-C03`, `RN-C04` e `RN-C07`)
  - `docs/02-architecture-and-oop.md` (Seção `4` — `SlicingTimeline`, `SegmentBoundaryMode`, `SegmentEditOutcome`)
  - `docs/03-technical-adrs.md` (`ADR-04` item `4`)
  - `TimeFormatters.kt`, `SlicingTimeline.kt`, `SlicingStudioUiState.kt`, `SlicingStudioViewModel.kt`, `StudioComponents.kt` (`SegmentEditorDialog`), `SlicingStudioScreen.kt`
- **Escopo de Escrita / Entregas:**
  1. **`core/common/` e `domain/` (100% Kotlin puro — zero imports `android.*`):**
     - Atualizar `TimeFormatters.parseToMillis` para aceitar vírgula decimal além de ponto (ex.: `01:23,5` e `00:03:00,2`) mantendo 100% de compatibilidade com formatos existentes (`MM:SS`, `H:MM:SS`, `HH:MM:SS.d`, `HH:MM:SS.mmm`).
     - Adicionar em `SlicingTimeline.kt`:
       - `SegmentBoundaryMode` (`ADJUST_ADJACENT`, `CASCADE_FOLLOWING`, `STRICT_NO_OVERLAP`) e `SegmentEditOutcome(timeline, adjustedAdjacentBoundary, cascadedFollowingCount)`;
       - `editSegment(index, newTitle, newStartMs, newEndMs, boundaryMode, minSegmentDurationMs): AppResult<SegmentEditOutcome, DomainError.InvalidInput>`: edição atômica que funciona mesmo em tracklists contíguas (ajustando a fronteira da faixa adjacente em `ADJUST_ADJACENT` ou propagando o delta do fim em `CASCADE_FOLLOWING`), suporta deslocamentos onde `newStartMs >= oldEndMs` ou `newEndMs <= oldStartMs`, preserva hiatos ao encurtar e **nunca** faz clamp silencioso (retorna `AppResult.Failure` com mensagem diagnóstica clara em colisões/estouro de duração);
       - `insertSegment(title, startMs, endMs, minSegmentDurationMs): AppResult<SlicingTimeline, DomainError.InvalidInput>`: insere nova faixa em ordem cronológica preservando IDs/`referenceDurationMs` das faixas existentes e retornando erro explícito em caso de sobreposição (substituindo o rebuild via `fromTimeSegments`).
  2. **`presentation/studio/` (`SlicingStudioUiState`, `SlicingStudioViewModel`, `StudioComponents`, `SlicingStudioScreen`):**
     - Estender `SegmentEditorDialogState` com `cascadeFollowing: Boolean` (inicializado por `uiState.cascadeEnabled`), contexto de fronteiras vizinhas (`prevSegmentEndMs`, `nextSegmentStartMs`, `audioDurationMs`) e suporte a preenchimento rápido pelo cursor atual da pré-escuta (`📍 Usar cursor` para Início e Fim).
     - Refatorar `onConfirmSegmentEditor()` para delegar a `timeline.editSegment(...)` (usando `CASCADE_FOLLOWING` quando `dialog.cascadeFollowing == true` e `ADJUST_ADJACENT` caso contrário) ou `timeline.insertSegment(...)`; **manter o diálogo aberto** com `validationError` explícito quando receber `AppResult.Failure`; em `AppResult.Success`, fechar o diálogo, commitar na pilha de `undoStack` (suportando `↩ Desfazer`), disparar auto-save e exibir snackbar confirmando a atualização (informando quando ajustou fronteira adjacente ou deslocou faixas seguintes).
     - Em `onAdjustSegmentStart` / `onAdjustSegmentEnd`, quando `cascadeEnabled == false` e o ajuste não alterar a timeline por encostar na fronteira vizinha, exibir snackbar breve explicando o limite e sugerindo ativar *Propagar em Cascata* ou tocar em *Editar*.
  3. **Testes Unitários:**
     - Expandir `TimeFormattersTest` (vírgula decimal, espaços e formatos inválidos);
     - Expandir `SlicingTimelineTest` cobrindo `editSegment` (estender início/fim em tracklist contígua com `ADJUST_ADJACENT`, encurtar preservando hiato, deslocamento atômico `newStart >= oldEnd` e `newEnd <= oldStart`, `CASCADE_FOLLOWING` propagando e barrando estouro de EOF, `STRICT_NO_OVERLAP`, rejeição ao invadir completamente faixa vizinha) e `insertSegment` (ordem cronológica, preservação de IDs/`referenceDurationMs`, rejeição de sobreposição/mesmo `startMs`);
     - Expandir `SlicingStudioViewModelTest` cobrindo o fluxo completo de `onOpenEditSegmentDialog` → edição de início/fim em tracklist contígua (com e sem cascata) → salvamento + `onUndo()`, rejeição mantendo diálogo aberto com `validationError`, inserção manual válida/conflitante, atalho de cursor e feedback de nudge bloqueado na fronteira.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde e zero imports `android.*` em `domain/`.

---

#### Sessão 18 — Observabilidade Local: Ring-Buffer de Diagnóstico (`Room v3`), Detalhes de Falha na Fila e Central de Logs em Ajustes
- **Modelo Recomendado:** `Gemini Helium (XHigh)` | **Usar `/compact`?** Não *(seguir o Checkpoint Estratégico entre Etapa A e Etapa B)*.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 18**)
  - `docs/01-product-and-ux.md` (`RN-A04` e `RN-F03`)
  - `docs/02-architecture-and-oop.md` (Seção `4` — `DiagnosticLogger`, Seção `5` — `DIAGNOSTIC_LOGS` v3, Seções `5.1` e `6`)
  - `docs/03-technical-adrs.md` (`ADR-06` — **Parte A** completa)
  - `TuneVaultDatabase.kt`, `DatabaseModule.kt`, `DbMappers.kt`, `YtDlpExtractorAdapter.kt`, `FfmpegAudioSlicerAdapter.kt`, `RunDownloadTaskUseCase.kt`, `MusicBrainzApiClient.kt`, `DownloadUiState.kt`, `DownloadViewModel.kt`, `DownloadScreen.kt`, `SettingsUiState.kt`, `SettingsViewModel.kt` e `SettingsScreen.kt`
- **Escopo de Escrita / Entregas:**
  1. **Etapa A — Domínio Puro, Sanitização `Head + Tail`, Persistência `Room v3` e Instrumentação de Falhas:**
     - **`domain/` (100% Kotlin puro — zero imports `android.*`):**
       - Criar `domain/model/DiagnosticModels.kt` (`DiagnosticSeverity`, `DiagnosticCategory`, `DiagnosticLogEntry`), `domain/service/DiagnosticLogger.kt` (`DiagnosticLogger` + `object NoOpDiagnosticLogger : DiagnosticLogger` como fallback default nos construtores para não quebrar suítes de teste existentes) e `domain/repository/DiagnosticLogRepository.kt` (`observeLogs(category: DiagnosticCategory? = null)`, `getLatestForTask(taskId: String)`, `getLogsForBatch(batchId: String)`, `getAllSnapshot()`, `clearAll()`).
       - Criar `domain/util/DiagnosticPayloadSanitizer.kt` implementando estritamente o algoritmo **`Head + Tail`** do `ADR-06` Parte A.2 (`MAX_TECHNICAL_CHARS = 8_192`: manter `HEAD = 1_536` + marcador `\n... [truncados X caracteres] ...\n` + `TAIL = 6_400` para jamais cortar o `ERROR:` final de `yt-dlp`/`FFmpeg`, além de mascarar eventuais query params sensíveis `key=`/`token=`/`auth=` preservando URLs canônicas do YouTube).
       - Criar formatador puro `DiagnosticReportFormatter.formatReport(entries, appVersion, sdkInt, extractorVersion, hasPrimaryRoot): String` para exportação legível em texto/Markdown.
     - **`data/local/db/` (`Room v2 -> v3` não-destrutiva + Ring-Buffer `MAX = 200`):**
       - Criar `DiagnosticLogEntity` com índices `timestampEpochMs`, `taskId` e `batchId`; criar `DiagnosticLogDao` com `@Transaction suspend fun insertAndPrune(entity: DiagnosticLogEntity, maxEntries: Int = 200)` executando o `DELETE ... WHERE id NOT IN (SELECT id FROM diagnostic_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT :maxEntries)` especificado no `ADR-06`.
       - Atualizar `TuneVaultDatabase` para `version = 3`, adicionar `MIGRATION_2_3` exatamente conforme o DDL do `ADR-06` Parte A.1 e registrá-la em `DatabaseModule.provideTuneVaultDatabase` (gerando `app/schemas/.../3.json`).
       - Implementar `DiagnosticLogRepositoryImpl` e `RoomDiagnosticLogger` (obrigatoriamente envolto em `withContext(NonCancellable + dispatchers.io) { runCatching { ... } }` para sobreviver a `CancellationException` e **nunca** lançar exceção para fluxos de negócio) + bindings Hilt em `DatabaseModule`.
     - **Instrumentação Cirúrgica nos Pontos de Falha (sem duplicar logs nem registrar cancelamentos do usuário):**
       - `YtDlpExtractorAdapter`: acumular em lista local os erros de cada tentativa/estágio (`Stage0(default)`, `StageA(update)`, `StageB(primary_fallback)`, `StageC(secondary_fallback)`) e, **somente quando a operação inteira falhar** (ignorando `Cancelled`/`CanceledException`), gravar 1 `DiagnosticLogEntry` rico (`INSPECT_VIDEO`, `INSPECT_PLAYLIST` ou `DOWNLOAD_EXTRACTOR`, com `taskId = request.processId` no download, `stageOrAttempt`, `extractorVersion` e `stderr`/mensagem bruta de cada estágio).
       - `FfmpegAudioSlicerAdapter`: registrar `FFMPEG_PROCESSING` (`ERROR` em `detectSilences`/`sliceAlbum`; `WARNING` em `applyAudioMetadataLossless` quando cair no fallback do arquivo original).
       - `RunDownloadTaskUseCase`: registrar `SAF_STORAGE` (`taskId = task.id`, `batchId = task.batchId`) quando falhar a resolução da raiz SAF, `copyLocalFileToSaf` ou `computeFastContentHash` (não re-logar falhas já registradas pelo `YtDlpExtractorAdapter`).
       - `MusicBrainzApiClient`: registrar `MUSICBRAINZ` apenas ao esgotar tentativas (`503`/`429` ou falha HTTP/rede final), incluindo `X-RateLimit-Zone` e número de tentativas.
     - **⚡ Checkpoint Estratégico da Etapa A:** Executar `.\gradlew.bat kspDebugKotlin testDebugUnitTest` (com `BypassSandbox: true`) e validar que `3.json` foi gerado sem divergências de índice/coluna antes de editar Compose!
  2. **Etapa B — Visibilidade Completa de Erros na `DownloadScreen` e Central de Diagnóstico em `SettingsScreen`:**
     - Criar componente reutilizável `DiagnosticDetailDialog` (em `presentation/common/`): exibe título/contexto, badges (`category`, `severity`, `stageOrAttempt`, `extractorVersion`, horário), `summaryMessage`, caixa rolável monoespaçada com `technicalDetails` completo e botão **`📋 Copiar diagnóstico`**.
     - Em `DownloadScreen` + `DownloadViewModel` + `DownloadUiState`:
       - No **`BatchDownloadCard` mesmo recolhido**: quando `batch.failedCount > 0`, exibir banner/linha de erro visível com o resumo agregado da falha (até 2 linhas, sem esconder o motivo atrás apenas do badge `"X falha(s)"`) e botão **`Ver diagnóstico`**.
       - Em `DownloadTaskCard` (`FAILED`) e nas linhas de faixas com falha do `BatchDownloadCard` expandido: adicionar ação clicável **`Ver diagnóstico`** (consulta `diagnosticLogRepository.getLatestForTask(task.id)` ou `getLogsForBatch(batchId)`, com fallback gracioso para `task.errorMessage` caso o histórico tenha sido limpo).
     - Em `SettingsScreen` + `SettingsViewModel` + `SettingsUiState`:
       - Adicionar `DiagnosticLogsSectionCard` (**"Registro de Erros e Diagnóstico"**): exibe contador de eventos recentes, chips de filtro (`Todos`, `YouTube / Downloads`, `FFmpeg / Estúdio`, `Armazenamento SAF`, `MusicBrainz`), lista compacta clicável abrindo `DiagnosticDetailDialog`, botão **`📋 Copiar relatório`** e ação **`🗑️ Limpar histórico`**.
  3. **Estratégia de Testes Unitários (Pontos Críticos Obrigatórios):**
     - `DiagnosticPayloadSanitizerTest`: entrada `< 8192` intacta; entrada de `25.000` chars com `ERROR: Sign in to confirm` nos últimos 200 bytes comprovando que o algoritmo `Head + Tail` preserva o cabeçalho **e** o erro final; mascaramento de tokens sensíveis preservando `?v=` e `?list=`.
     - `RoomDiagnosticLoggerTest` (ou fake repository test): poda exata em `200` itens (`205` inserções -> permanecem os `200` mais recentes), garantia de não lançar exceção mesmo se o DAO falhar, e execução sob corrotina cancelada (`NonCancellable`).
     - Expandir `YtDlpExtractorAdapterTest`: verificar que falha `HTTP 403` esgotando estágios registra 1 único `DiagnosticLogEntry` com trilha `Stage0 -> StageB -> StageC`, enquanto `cancelProcess` registra **0** logs.
     - Expandir `DownloadViewModelTest` e `SettingsViewModelTest`: abertura de diagnóstico por `taskId`/`batchId`, filtro por categoria, formatação de relatório e limpeza de logs.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde, `3.json` consistente com `MIGRATION_2_3` e zero imports `android.*` em `domain/`.

---

#### Sessão 19 — Aceleração de Inspeção e Download: Pré-Aquecimento Nativo, Fast Preview `oEmbed`, Cache TTL, Sticky `player_client` e Fragmentos Concorrentes
- **Modelo Recomendado:** `Gemini Neon (High)` | **Usar `/compact`?** Não *(seguir obrigatoriamente o Checkpoint Estratégico entre Etapa A e Etapa B)*.
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 19**)
  - `docs/01-product-and-ux.md` (`RN-A02`)
  - `docs/02-architecture-and-oop.md` (Seção `4` — `VideoQuickPreview` / `YoutubeQuickPreviewGateway` e Seção `6` item `6`)
  - `docs/03-technical-adrs.md` (`ADR-06` — **Parte B** completa)
  - `TuneVaultApp.kt`, `NativeBinaryInitializer.kt`, `GatewayModels.kt`, `YtDlpRequestBuilder.kt`, `YtDlpExtractorAdapter.kt`, `TracklistModule.kt`, `MediaGatewaysModule.kt`, `RunDownloadTaskUseCase.kt`, `DrainDownloadQueueUseCase.kt`, `DownloadConfigController.kt`, `DownloadUiState.kt`, `DownloadConfigSheetContent.kt`, `DownloadViewModel.kt` e `ShareReceiverViewModel.kt`
- **Escopo de Escrita / Entregas:**
  1. **Etapa A — Pré-Aquecimento Nativo, `oEmbed` Rápido via Ktor, Caches TTL/Sticky Client e Otimização de Extração/Finalização:**
     - **`domain/` (100% Kotlin puro — zero imports `android.*`):**
       - Adicionar `val isPartialPreview: Boolean = false` em `VideoInfo` (`GatewayModels.kt`), criar `VideoQuickPreview` + `fun VideoQuickPreview.toPartialVideoInfo(): VideoInfo` e `interface YoutubeQuickPreviewGateway` (`domain/service/YoutubeQuickPreviewGateway.kt`) com implementação default `NoOpYoutubeQuickPreviewGateway` para retrocompatibilidade em testes.
       - Em `RunDownloadTaskUseCase.finalizeLibraryMedia`: pular `storageGateway.extractLocalMetadata(safEntry.documentUri)` quando `info != null && (result.durationMs > 0L || info.durationMs > 0L)` (mantendo a chamada apenas como fallback quando metadados ou duração vierem vazios — elimina `300–900 ms` de SAF Binder IPC por faixa).
       - Em `DrainDownloadQueueUseCase`: ajustar `DEFAULT_INTER_TASK_DELAY_MS = 650L` e garantir que `delayFn` só dispare após uma iteração que efetivamente executou `runDownloadTaskUseCase` (nunca após tarefas puladas por já estarem canceladas).
     - **Pré-Aquecimento Assíncrono (`TuneVaultApp` + `NativeBinaryInitializer`):**
       - Injetar `NativeBinaryInitializer` e `DispatcherProvider` em `TuneVaultApp` e disparar em `onCreate()` uma corrotina `SupervisorJob() + dispatchers.io` chamando `nativeBinaryInitializer.ensureInitialized()` (ignorando falhas silenciosamente no boot e aproveitando o `initMutex` existente para thread-safety total com `ShareReceiverActivity`).
     - **Cliente `oEmbed` Ultrarrápido (`data/remote/youtube/KtorYoutubeQuickPreviewClient.kt`):**
       - Implementar `YoutubeQuickPreviewGateway` reutilizando o `HttpClient(CIO)` (com `timeout { connectTimeoutMillis = 2_000L; requestTimeoutMillis = 2_500L }` por requisição) no endpoint `https://www.youtube.com/oembed?url=<encodedCanonicalWatchUrl>&format=json`, decodificando `title`, `author_name` e `thumbnail_url` em `~150–350 ms` sem abrir processo Python. Registrar binding Hilt em `MediaGatewaysModule`.
     - **Caches em Memória, `WorkingPlayerClientCache` e `--concurrent-fragments 4` (`data/remote/youtube/`):**
       - Em `YtDlpRequestBuilder.buildDownloadRequest`: adicionar `--concurrent-fragments`, `"4"`. *(Proibido usar `--load-info-json`, conforme `ADR-06` Parte B.2).*
       - Criar `InspectionMetadataCache` (`TTL = 10 min`, `LRU max = 50`, `Mutex`-safe, relógio injetável `clock: () -> Long`) e integrá-lo em `YtDlpExtractorAdapter.fetchVideoInfo` e `fetchPlaylistInfo` (invalidando o cache quando `updateExtractor()` atualizar o binário). *Nota:* `InspectYoutubePlaylistUseCase` continua cruzando `mediaRepository.getExistingYoutubeIds` a cada chamada, mantendo o selo `"Já na biblioteca"` sempre em tempo real!
       - Criar `WorkingPlayerClientCache` (`TTL = 30 min`, relógio injetável) e expandir `RECOVERABLE_MARKERS` em `YtDlpExtractorAdapter` conforme `ADR-06` Parte B.4 (`"nsig extraction failed"`, `"signature extraction failed"`, `"failed to extract any player response"`, `"unable to extract"`, `"http error 429"`, `"sign in to confirm"`, `"not a bot"`):
         - Se houver `preferredClient` válido no cache, usá-lo já na **1ª tentativa** de `fetchVideoInfo`, `fetchPlaylistInfo` e `download` (evitando repetir `Stage 0 -> HTTP 403` faixa a faixa numa playlist!).
         - Se a 1ª tentativa com `preferredClient != null` falhar por erro recuperável, limpar o cache imediatamente e rodar a escada completa (`null -> OTA update -> FALLBACK_CLIENTS_PRIMARY -> FALLBACK_CLIENTS_SECONDARY`).
         - Ao suceder com `FALLBACK_CLIENTS_PRIMARY` ou `FALLBACK_CLIENTS_SECONDARY`, promovê-lo a `preferredClient` por 30 min; ao instalar atualização OTA (`updated == true`), resetar `preferredClient = null`.
     - **⚡ Checkpoint Estratégico da Etapa A:** Rodar `.\gradlew.bat testDebugUnitTest` (com `BypassSandbox: true`) validando todos os testes do motor nativo, caches e `RunDownloadTaskUseCase` antes de alterar o `DownloadConfigController`!
  2. **Etapa B — Inspeção Progressiva Monotônica e Cancelamento de Inspeções Órfãs (`presentation/download/`):**
     - Adicionar `val isRefiningMetadata: Boolean = false` em `DownloadConfigState`.
     - Em `DownloadConfigController`:
       - Injetar `youtubeQuickPreviewGateway: YoutubeQuickPreviewGateway = NoOpYoutubeQuickPreviewGateway`.
       - Implementar `cancelActiveInspections()` (`inspectJob?.cancel(); inspectPlaylistJob?.cancel()`, limpando flags `isInspecting`/`isRefiningMetadata`/`isInspectingPlaylist`) e invocá-lo:
         1. **Na primeira linha de `enqueue()`** (matando instantaneamente qualquer processo Python `info_<uuid>` ainda em voo para não disputar CPU com o `DownloadWorker`!);
         2. Em `DownloadViewModel.onDismissConfigSheet()` quando fechado no smartphone (`!supportsTwoPane` / fechamento do sheet) e no encerramento da `ShareReceiverActivity`.
       - Em `runInspection(canonicalUrl)` (vídeo único), aplicar estritamente a **Invariante de Fusão Monotônica** do `ADR-06` Parte B.2:
         - Disparar `quickPreview` e `inspectYoutubeUrlUseCase` concorrentemente no mesmo escopo de `inspectJob`;
         - Quando `quickPreview` retornar `Success` e `current.videoInfo == null`: atualizar `videoInfo = preview.toPartialVideoInfo()`, `isInspecting = false`, `isRefiningMetadata = true` (exibindo título, canal, thumbnail e chip `✨ Sugerir: Artista / Álbum` em ~250 ms!);
         - **Guarda anti-regressão:** Se `current.videoInfo?.isPartialPreview == false`, ignorar qualquer resultado tardio de `quickPreview`;
         - Quando `inspectYoutubeUrlUseCase` retornar `Success(fullInfo)`: aplicar `videoInfo = fullInfo.copy(isPartialPreview = false)`, `isInspecting = false`, `isRefiningMetadata = false`;
         - Se `inspectYoutubeUrlUseCase` retornar `Failure` mas `current.videoInfo != null` (prévia rápida já carregada): manter `current.videoInfo` intacto, limpar `isRefiningMetadata = false` e **não** bloquear nem poluir o card com erro fatal.
     - Em `DownloadConfigSheetContent` (`VideoPreviewCard`): exibir indicador sutil linear/badge `"Detalhando formatos e capítulos…"` quando `state.isRefiningMetadata == true`, mantendo todos os controles e o botão **Baixar** prontos para confirmação imediata com o título real já preenchido pela prévia rápida.
  3. **Estratégia de Testes Unitários (Pontos Críticos de Concorrência Obrigatórios):**
     - `KtorYoutubeQuickPreviewClientTest` (com `MockEngine` ou fake gateway): parsing JSON `oEmbed`, tratamento de `404`/`401` (vídeo privado/não incorporável) e timeout curto sem travar o fluxo.
     - Expandir `YtDlpRequestBuilderTest`: presença de `--concurrent-fragments 4` e ausência de `--load-info-json`.
     - Expandir `YtDlpExtractorAdapterTest`:
       1. Cache hit de `fetchVideoInfo` / `fetchPlaylistInfo` dentro do TTL de `10 min` (`engine.executedRequests.size == 1` para 2 chamadas seguidas) e expiração após avançar `clock` em `+11 min`;
       2. Promoção do *Sticky `player_client`*: Faixa 1 sofre `HTTP 403` no default, sucede em `FALLBACK_CLIENTS_PRIMARY`; Faixa 2 já inicia a 1ª tentativa direto com `FALLBACK_CLIENTS_PRIMARY` (1 única execução Python na Faixa 2!);
       3. Auto-cura do *Sticky `player_client`*: quando o cliente sticky falha com `403`, invalida o cache e recupera via cliente default/secundário;
       4. Novos marcadores recuperáveis (`nsig extraction failed` disparando auto-update/fallback).
     - Expandir `DownloadAndSliceUseCasesTest` e `DrainDownloadQueueUseCaseTest`: verificar que `extractLocalMetadata` **não** é chamado quando `VideoInfo` + `durationMs` já estão presentes (mas continua chamado como fallback quando `videoInfo == null`), e verificar o novo delay `650ms` ignorando tarefas pré-canceladas.
     - Expandir `DownloadViewModelTest` / `ShareReceiverViewModelTest`:
       1. Corrida controlada (`CompletableDeferred`): `quickPreview` completa em `10ms` (UI já exibe título real + `suggestedFolderPath` + `isRefiningMetadata = true`) e `fullInspect` completa depois enriquecendo `chapters`/`availableHeights`;
       2. Corrida inversa (guarda monotônica): `fullInspect` completa *antes* de `quickPreview` -> resposta tardia de `quickPreview` **não** apaga `chapters`/`durationMs`;
       3. Usuário confirma `onConfirmDownload()` logo após `quickPreview` (antes de `fullInspect` terminar) -> `inspectJob` é cancelado imediatamente e a `DownloadTask` recebe o título real vindo do `oEmbed` (nunca `"YouTube (id)"`);
       4. `fullInspect` falha após `quickPreview` ter sucedido -> título e sugestão de pasta permanecem intactos e o download pode ser confirmado.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde e zero imports `android.*` em `domain/`.

---

#### Sessão 20 — Motor de Fidelidade de Áudio: Formato `Melhor Nativo`, Seletores Anti-48k/DRC, Escada FFmpeg *Lossless-First*, Sniffer de Capa e Probe Local
- **Modelo Recomendado:** `Gemini Neon (High)` | **Usar `/compact`?** Não *(seguir obrigatoriamente o Checkpoint Estratégico entre Etapa A e Etapa B)*.
- **Pré-requisito Recomendado:** Executar após as Sessões `18` e `19` (para integrar diretamente com `DiagnosticLogger` e `WorkingPlayerClientCache`).
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 20**)
  - `docs/01-product-and-ux.md` (`RN-A02` itens `1–3` e `RN-C06`)
  - `docs/02-architecture-and-oop.md` (Seção `4` — `AudioFormat`, `AudioQualityTier`, `AudioStreamProbe` e Seção `6` item `7`)
  - `docs/03-technical-adrs.md` (`ADR-07` — **Partes A e B** completas, mais `ADR-07` Parte C.1 para `AudioQualityClassifier`)
  - `DomainEnums.kt`, `GatewayModels.kt`, `WorkflowModels.kt`, `UserPreferencesDataStore.kt`, `EnqueueDownloadUseCase.kt`, `EnqueuePlaylistBatchUseCase.kt`, `YtDlpRequestBuilder.kt`, `YtDlpDtos.kt`, `YtDlpExtractorAdapter.kt`, `FfmpegCommandBuilder.kt`, `FfmpegAudioSlicerAdapter.kt`, `AlbumSliceWorker.kt`, `SafStorageManager.kt`, `DownloadUiState.kt`, `SettingsUiState.kt`, `StudioComponents.kt` (apenas `SliceExportDialog`), `YtDlpRequestBuilderTest.kt`, `FfmpegCommandBuilderTest.kt` e `UserPreferencesDataStoreTest.kt`
- **Pontos Complexos & Cuidados Obrigatórios (Guardrails Anti-Regressão):**
  1. **Armadilha HLS `abr == null` no YouTube:** Nunca use `[abr>=96]` isolado sem camada secundária `NO_LOW_OR_DRC` (`[format_id!=139][format_id!*=139-][format_id!=233][format_id!*=233-][format_id!*=-drc]`), pois `web_safari`/`mweb` omitem `abr` no `itag 234` (`128 kbps AAC`).
  2. **Não Duplicar Chip Lossless no `SliceExportDialog`:** Em `StudioComponents.kt` (`SliceExportDialog`), iterar sobre `AudioFormat.explicitFormats` (`OPUS`, `M4A`, `MP3`), mantendo o chip `outputFormat == null` (`"Sem perda (Copy)"`) único.
  3. **Proibido `--force-keyframes-at-cuts` em Áudio:** Manter `--download-sections` limpo para preservar corte rápido via stream copy em `SINGLE_AUDIO`.
  4. **Zero Inflação de Bitrate por Capa Embutida e Zero Bitrate de Vídeo como Áudio:** Para `MediaType.VIDEO`, jamais usar `METADATA_KEY_BITRATE` do container `.mp4` como `audioBitrateKbps` (ele soma vídeo + áudio!); usar `info.abr`. Para `MediaType.AUDIO`, aplicar o fallback matemático `((fileSizeBytes * 8L) / durationMs).toInt()` **apenas** em containers sem stream de vídeo de capa (`opus`, `ogg`, `wav`, `aac`) com `durationMs >= 1_000L` e clamp `16..5_000`.
  5. **Não Alterar Schema do Room nesta Sessão:** Toda a persistência em `media_items` (`MIGRATION_3_4`) e UI de auditoria pertencem exclusivamente à **Sessão 21** — mantenha o escopo enxuto nos motores nativos e modelos de domínio/gateway.
- **Escopo de Escrita / Entregas:**
  1. **Etapa A — Modelos Puros de Fidelidade (`domain/`), Evolução `AudioFormat.AUTO` e Seletores `yt-dlp` + Probe Local:**
     - **`domain/` (100% Kotlin puro — zero imports `android.*`):**
       - Evoluir `AudioFormat` em `DomainEnums.kt` adicionando `AUTO("auto", "Melhor Nativo", "Opus ~160k / AAC 128k • Sem re-encode", isExplicitTargetContainer = false)` + `shortHint` + `AudioFormat.explicitFormats`. Atualizar o default (quando sem preferência explícita gravada) para `AudioFormat.AUTO` em `UserPreferencesDataStore`, `UserPreferences`, `DownloadRequest`, `EnqueueDownloadParams`, `EnqueuePlaylistBatchParams`, `DownloadConfigState` e `SettingsUiState` (e atualizar `StudioComponents.kt` no `SliceExportDialog` para `AudioFormat.explicitFormats`).
       - Criar `AudioQualityTier` (`HIGH`, `STANDARD`, `LOW`, `UNKNOWN`), `AudioStreamProbe(audioCodec, audioBitrateKbps, sourceFormatId, wasReencoded)` e `domain/util/AudioQualityClassifier.kt` conforme `ADR-07` Parte C.1.
       - Anexar `val audioProbe: AudioStreamProbe = AudioStreamProbe()` (com default retrocompatível!) em `DownloadResult` e `SlicedTrackOutput`, e adicionar `val audioCodec: String? = null` e `val audioBitrateKbps: Int? = null` em `LocalMediaMetadata`.
     - **`data/remote/youtube/` (`YtDlpRequestBuilder`, `YtDlpDtos`, `YtDlpExtractorAdapter`):**
       - Implementar em `YtDlpRequestBuilder` a matriz exata de seletores multi-tier do `ADR-07` Parte A.2 para `AUTO` (`--audio-format best --audio-quality 0`), `OPUS` (`--audio-quality 0`), `M4A` (`--audio-quality 0`), `MP3` (`--audio-quality 0`) e `VIDEO` (`NO_LOW_OR_DRC`).
       - Estender `YtDlpVideoInfoDto` / `VideoInfo` para ler `acodec`, `abr`, `tbr`, `asr` e `format_id` do `.info.json` sem quebrar payloads parciais.
       - Em `YtDlpExtractorAdapter`: unificar a leitura local POSIX em `probeLocalMediaFile(downloadedFile)` (1 única abertura de `MediaMetadataRetriever` lendo `DURATION` e `BITRATE`), resolver `AudioStreamProbe` seguindo a ordem estrita do `ADR-07` Parte A.3, bloquear a promoção de clientes de fallback ao `WorkingPlayerClientCache` quando o resultado for `AudioQualityTier.LOW` (invalidando o cache se já era sticky) e emitir `DiagnosticSeverity.WARNING` (`DOWNLOAD_EXTRACTOR`) em downloads `LOW`.
     - **⚡ Checkpoint Estratégico da Etapa A:** Atualizar `UserPreferencesDataStoreTest` e `YtDlpRequestBuilderTest`, criar `AudioQualityClassifierTest` e rodar `.\gradlew.bat testDebugUnitTest` (com `BypassSandbox: true`) até ficar 100% verde antes de mexer no FFmpeg!
  2. **Etapa B — `ImageFormatSniffer`, Escada `FFmpeg` *Lossless-First*, Tags Vorbis Stream-Level e Guarda SAF `.opus`:**
     - Criar `data/media/ffmpeg/ImageFormatSniffer.kt` inspecionando os primeiros `12 bytes` (`JPEG`, `PNG`, `WEBP`) e integrá-lo em `AlbumSliceWorker.resolveOfflineCoverArt` e `FfmpegAudioSlicerAdapter.resolveCoverArtFile` (inclusive verificando o formato real de arquivos locais de capa em disco antes de escolher `-c:v copy` vs `-c:v mjpeg` em `FfmpegCommandBuilder`).
     - Em `FfmpegCommandBuilder`:
       - Tratar `requestedFormat == null || requestedFormat == AudioFormat.AUTO` como stream copy lossless em `resolveOutputSpec`;
       - Adicionar `-avoid_negative_ts`, `"make_zero"` quando `effectiveStreamCopy == true` em `buildTrackSliceArgs`;
       - Elevar perfis de re-encode para `libmp3lame -q:a 0`, `aac -b:a 256k` e `libopus -b:a 160k`;
       - Emitir `-metadata:s:a:0` em conjunto com `-metadata` para `title`, `artist`, `album_artist`, `album` e `track` sempre que o container de saída for `opus` ou `ogg` tanto em `buildTrackSliceArgs` (Fatias) quanto em `buildMetadataRemuxArgs` (Playlists!).
     - Em `FfmpegAudioSlicerAdapter`:
       - Reestruturar `executeSliceWithFallback` na escada obrigatória de 4 estágios do `ADR-07` Parte B.2 (**Estágio 1:** copy + capa -> **Estágio 2:** copy SEM capa + `DiagnosticSeverity.WARNING` -> **Estágio 3:** re-encode + capa + `DiagnosticSeverity.WARNING` -> **Estágio 4:** re-encode SEM capa);
       - Medir `AudioStreamProbe` em cada `tempSliceFile` POSIX local antes de apagá-lo e popular `SlicedTrackOutput.audioProbe`.
     - Em `SafStorageManager`:
       - Extrair `audioCodec` e `audioBitrateKbps` no `extractLocalMetadata` (respeitando a regra anti-inflação para `VIDEO` e VBR `.opus`);
       - Adicionar guarda *best-effort* `DocumentsContract.renameDocument` em `copyLocalFileToSaf` caso o provedor OEM crie `.opus.ogg`.
  3. **Estratégia de Testes Unitários (Cobertura Obrigatória):**
     - `AudioQualityClassifierTest`: limites exatos para `OPUS` (`128k` -> `HIGH`, `112k` -> `STANDARD`, `64k` -> `LOW`), `AAC`/`MP3` (`192k` -> `HIGH`, `128k` -> `STANDARD`, `80k` -> `LOW`), `HE-AAC` (sempre `LOW`), `FLAC`/`PCM` (sempre `HIGH`), `null` (`UNKNOWN`) e formatação de badges.
     - `ImageFormatSnifferTest`: detecção exata por *magic bytes* para JPEG (`FF D8 FF`), PNG (`89 50 4E 47...`), WebP (`RIFF....WEBP` — inclusive quando o arquivo no disco se chama `cover.jpg`!) e entradas curtas/vazias.
     - Expandir `YtDlpRequestBuilderTest`: validar `AUTO` (`--audio-format best`, `--audio-quality 0`), presença universal de `--audio-quality 0` em `OPUS`/`M4A`/`MP3`, presença das camadas `abr>=96` + `NO_LOW_OR_DRC` em áudio e vídeo, e ausência de `--force-keyframes-at-cuts` com `--download-sections`.
     - Expandir `FfmpegCommandBuilderTest`: validar `-avoid_negative_ts make_zero` em stream copy, novos perfis de re-encode (`-q:a 0` em MP3, `-b:a 256k` em AAC), `-c:v mjpeg` automático quando `coverArtPath` contiver bytes WebP mesmo com nome `.jpg`, tags `-metadata:s:a:0` em `.opus`/`.ogg` (em `buildTrackSliceArgs` e `buildMetadataRemuxArgs`) e `resolveOutputSpec` para `AudioFormat.AUTO`.
     - Criar `FfmpegAudioSlicerAdapterTest` (injetando executor de processo FFmpeg fake/testável ou wrapper leve): comprovar matematicamente que quando o Estágio 1 (`copy + capa`) falha com erro de muxer de imagem, o **Estágio 2 (`copy SEM capa`, `-c:a copy`)** é executado e vence **sem jamais invocar `-c:a aac` / `forceReencode`**, registrando 1 `WARNING` no `DiagnosticLogger`; e que o Estágio 3 (`forceReencode`) só dispara quando o Estágio 2 (`copy SEM capa`) também falha.
     - Expandir `YtDlpExtractorAdapterTest`: verificar parsing de `acodec`/`abr`/`format_id` do `.info.json`, e comprovar que um fallback entregando `itag 139` (`48 kbps`) emite `DiagnosticSeverity.WARNING` e **não** fica gravado no `WorkingPlayerClientCache`.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde e zero imports `android.*` em `domain/`.

---

#### Sessão 21 — Telemetria e Auditoria de Qualidade de Áudio (`Room v4`): Classificador Puro, Backfill `O(1)`-Safe do Acervo e Badges na UI
- **Modelo Recomendado:** `Gemini Helium (XHigh)` | **Usar `/compact`?** Não *(seguir o Checkpoint Estratégico entre Etapa A e Etapa B)*.
- **Pré-requisito Obrigatório:** Executar após as Sessões `18` (`Room v3`) e `20` (`AudioStreamProbe` / `AudioQualityClassifier`).
- **Contexto de Entrada (Ler Apenas):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 21**)
  - `docs/01-product-and-ux.md` (`RN-F04`)
  - `docs/02-architecture-and-oop.md` (Seção `4` — `AudioQualityAuditReport`, Seção `5` — `MEDIA_ITEMS` v4, Seções `5.1` e `6` item `8`)
  - `docs/03-technical-adrs.md` (`ADR-07` — **Parte C** completa)
  - `LibraryModels.kt`, `AudioQualityClassifier.kt`, `MediaRepository.kt`, `MediaItemEntity.kt`, `MediaItemDao.kt`, `TuneVaultDatabase.kt`, `DatabaseModule.kt`, `DbMappers.kt`, `MediaRepositoryImpl.kt`, `RunDownloadTaskUseCase.kt`, `SliceAlbumUseCase.kt`, `LibraryAutoHealScanner.kt`, `PlaybackControllerImpl.kt`, `LibraryUiState.kt`, `LibraryViewModel.kt`, `LibraryComponents.kt`, `LibraryScreen.kt`, `ExpandedPlayerScreen.kt`, `SlicingStudioScreen.kt`, `DownloadConfigSheetContent.kt`, `SettingsUiState.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt` e `LibraryAutoHealScannerTest.kt`
- **Pontos Complexos & Cuidados Obrigatórios (Guardrails Anti-Regressão):**
  1. **Invariante Inegociável do Auto-Healing (`O(1)` Fast-Path):** **NÃO** chame `extractLocalMetadata` no Passo 2 (*Fast-Path Inalterados*) de `LibraryAutoHealScanner.scanAndReconcile()`! `LibraryAutoHealScannerTest` exige `storage.metadataCallCount == 0` para arquivos inalterados; apenas o Passo 4 (novos imports / refresh de conteúdo modificado) propaga `metadata?.audioCodec` e `metadata?.audioBitrateKbps`.
  2. **Prevenção de Re-Scan Infinito na Auditoria Retroativa:** Se um arquivo legado tiver bitrate ilegível pelo `MediaMetadataRetriever` e não permitir cálculo seguro (ex.: `.mp4` de vídeo sem tag de bitrate de áudio), `AuditLibraryAudioQualityUseCase` deve gravar pelo menos `audioCodec` derivado do container/MIME (ex.: `"AAC"` ou `"UNKNOWN"`) para que `WHERE audioBitrateKbps IS NULL AND audioCodec IS NULL` não reprocesse o mesmo arquivo eternamente a cada auditoria!
  3. **UI Enxuta em Smartphones (`< 600dp`):** Em `MediaItemRow`, faixas `HIGH`/`STANDARD` mostram apenas texto curto no subtítulo (`• OPUS 156k`); reserve `TuneVaultBadgePill` de destaque exclusivamente para faixas degradadas (`AudioQualityTier.LOW` -> `⚠️ 48 kbps`), evitando truncar o título da música.
- **Escopo de Escrita / Entregas:**
  1. **Etapa A — Persistência `Room v3 -> v4` (`MIGRATION_3_4`), Propagação nos Fluxos Quentes e `AuditLibraryAudioQualityUseCase`:**
     - **`domain/` (100% Kotlin puro — zero imports `android.*`):**
       - Estender `MediaItem` (`LibraryModels.kt`) com `val audioCodec: String? = null` e `val audioBitrateKbps: Int? = null`, expondo propriedades computadas puras `audioQualityTier: AudioQualityTier` e `compactQualityLabel: String?` delegadas a `AudioQualityClassifier`.
       - Estender `MediaRepository` com `observeMissingAudioQualityCount(): Flow<Int>`, `getItemsMissingAudioQuality(limit: Int): List<MediaItem>` e `updateAudioQuality(mediaId: Long, audioCodec: String?, audioBitrateKbps: Int?)`.
       - Criar `domain/usecase/storage/AuditLibraryAudioQualityUseCase.kt` (`AudioQualityAuditProgress`, `AudioQualityAuditReport`): inspeciona em lote cooperativo/cancelável os itens pendentes via `storageGateway.extractLocalMetadata`, classifica cada resultado e persiste via `mediaRepository.updateAudioQuality`.
       - Propagar `(audioCodec, audioBitrateKbps)` nos 3 pontos de criação: `RunDownloadTaskUseCase.finalizeLibraryMedia` (a partir de `result.audioProbe`, com fallback para `localMeta`), `SliceAlbumUseCase` (a partir de `output.audioProbe`) e Passo 4 de `LibraryAutoHealScanner` (novos imports).
     - **`data/local/db/` (`Room v3 -> v4` + `4.json`) e Enriquecimento Lazy:**
       - Adicionar `audioCodec: String? = null` e `audioBitrateKbps: Int? = null` em `MediaItemEntity` e `DbMappers` (incluindo projeções `QueryModels` caso `MediaItemWithChapterCount` liste colunas explicitamente!).
       - Atualizar `TuneVaultDatabase` para `version = 4`, implementar `MIGRATION_3_4` conforme `ADR-07` Parte C.2 e registrá-la em `DatabaseModule` (gerando `app/schemas/.../4.json`).
       - Implementar queries em `MediaItemDao` e `MediaRepositoryImpl` (atualizando também `InMemoryMediaRepository` nos testes existentes com defaults limpos).
       - Em `PlaybackControllerImpl` (ou `SlicingStudioViewModel.activateDraft`): ao carregar um item `AUDIO` local com `audioCodec == null && audioBitrateKbps == null`, disparar enriquecimento unitário assíncrono em `dispatchers.io` (`runCatching`) sem bloquear o início da reprodução.
     - **⚡ Checkpoint Estratégico da Etapa A:** Executar `.\gradlew.bat kspDebugKotlin testDebugUnitTest` (com `BypassSandbox: true`), confirmar geração limpa do schema `4.json` e verificar que `LibraryAutoHealScannerTest` continua 100% verde (`metadataCallCount == 0` no fast-path)!
  2. **Etapa B — Badges de Qualidade, Filtro `⚠️ Baixa qualidade` e Card de Auditoria em Ajustes (`presentation/`):**
     - **`LibraryScreen`, `LibraryComponents`, `LibraryViewModel` e `LibraryUiState`:**
       - Exibir `item.compactQualityLabel` no subtítulo de `MediaItemRow` para `HIGH`/`STANDARD` e `TuneVaultBadgePill` de alerta para `AudioQualityTier.LOW`.
       - Adicionar filtro opcional `onlyLowQualityAudio: Boolean = false` em `LibraryUiState`/`LibraryViewModel`, exibindo o chip **`⚠️ Baixa qualidade (N)`** na barra de chips apenas quando `lowQualityCount > 0` no acervo carregado.
     - **`ExpandedPlayerScreen` & `SlicingStudioScreen`:**
       - Exibir linha/badge de fidelidade (`OPUS • 156 kbps` ou alerta `⚠️ Qualidade baixa • 48 kbps`) nos metadados da faixa ativa do Player Expandido e no card do áudio-fonte do Estúdio.
     - **`DownloadConfigSheetContent` & `SettingsScreen` / `SettingsViewModel`:**
       - Exibir `selectedAudioFormat.shortHint` logo abaixo dos chips de `AudioFormat` em `DownloadConfigSheetContent` e `DefaultQualitySectionCard`.
       - Adicionar `AudioQualityAuditSectionCard` em `SettingsScreen`: exibe contagem de mídias pendentes de inspeção, botão **"Auditar Qualidade do Acervo"** (com barra de progresso e cancelamento se em execução) e resumo da última auditoria (`Analisadas`, `Alta/Padrão`, `Baixa < 96 kbps`).
  3. **Estratégia de Testes Unitários (Cobertura Obrigatória):**
     - `AuditLibraryAudioQualityUseCaseTest`:
       1. Inspeciona lote misto (`OPUS 160k`, `AAC 128k`, `HE-AAC 48k`, item ilegível), contabiliza `highOrStandardCount == 2`, `lowQualityCount == 1`, `unreadableOrSkippedCount == 1` e grava fallback de codec no item ilegível para não ficar pendente na segunda execução (`countPending == 0`);
       2. Cancelamento cooperativo no meio do lote interrompe novas chamadas a `extractLocalMetadata` preservando os itens já atualizados.
     - Expandir `DownloadAndSliceUseCasesTest`: confirmar que `RunDownloadTaskUseCase` e `SliceAlbumUseCase` persistem `audioCodec` e `audioBitrateKbps` vindos de `audioProbe` nos `MediaItem` criados.
     - Expandir `LibraryAutoHealScannerTest`: confirmar que novos arquivos externos importados no Passo 4 recebem `audioCodec`/`audioBitrateKbps`, enquanto o Passo 2 (*Fast-Path*) mantém `storage.metadataCallCount == 0`.
     - Expandir `LibraryViewModelTest` e `SettingsViewModelTest`: validar visibilidade e filtragem do chip `⚠️ Baixa qualidade (N)` e execução/relatório da auditoria de qualidade em Ajustes.
- **Critério de Verificação:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde, `4.json` consistente com `MIGRATION_3_4` e zero imports `android.*` em `domain/`.

---

#### Sessão 22 — Multi-Áudio & Dublagens (Parte 1 — `Room v5`): Descoberta de Idiomas `yt-dlp`, Seletores Multi-Stream (`--audio-multistreams`) e Escolha Curada no Download
- **Modelo Recomendado:** `Gemini Neon (High)` *(alternativa ultra-econômica viável: `Gemini Helium (XHigh)`, pois toda a gramática e os seletores já estão travados no `ADR-08` Parte A; `Neon (High)` é o titular por lidar em 1 única passada com a máquina de estados concorrente de `DownloadConfigController` de 1.540 linhas)* | **Usar `/compact`?** Não *(seguir o Checkpoint Estratégico filtrado com `--tests` entre Etapa A e Etapa B)*.
- **Pré-requisito Obrigatório:** `TuneVaultDatabase` já na **`version = 4`** (`4.json`, Sessão 21). Se a Sessão 21 já estiver implementada na árvore local mas ainda desmarcada no quadro `1.1`, confirme rapidamente `4.json` e evolua o banco para **`version = 5` (`MIGRATION_4_5` -> `5.json`)**.
- **Contexto de Entrada (Ler Apenas — Usar Leitura Cirúrgica nos Arquivos Grandes para Economizar Tokens):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 22**)
  - `docs/01-product-and-ux.md` (`RN-A02` item `5`)
  - `docs/02-architecture-and-oop.md` (Seção `4` — `AudioTrackRole`/`AudioTrackOption`, Seção `5` — `DOWNLOAD_TASKS` v5 e Seção `6` item `9`)
  - `docs/03-technical-adrs.md` (`ADR-08` — **Parte A** completa)
  - Arquivos completos pequenos/médios: `DomainEnums.kt`, `GatewayModels.kt`, `WorkflowModels.kt`, `DownloadTaskEntity.kt`, `TuneVaultDatabase.kt`, `DatabaseModule.kt`, `DbMappers.kt`, `YtDlpDtos.kt`, `YtDlpRequestBuilder.kt`, `EnqueueDownloadUseCase.kt`, `RunDownloadTaskUseCase.kt`, `DownloadUiState.kt`, `ShareReceiverActivity.kt`, `DownloadViewModel.kt`, `ShareReceiverViewModel.kt`, `YtDlpRequestBuilderTest.kt`
  - **Leitura Cirúrgica por Faixas (NÃO ler as 4.000 linhas inteiras de uma vez):**
    - `YtDlpExtractorAdapter.kt`: apenas `executeDownloadAttempt` / `resolveAudioStreamProbe` (linhas `800–1310`);
    - `DownloadConfigController.kt`: apenas `prepareAndInspect`, `prepareForReconfiguration`, `runInspection`, `selectMode` e `enqueue` (linhas `140–660` e bloco final de `enqueue`);
    - `DownloadConfigSheetContent.kt`: apenas assinatura de `DownloadConfigSheetContent` e bloco de opções por modo `when (state.selectedMode)` (linhas `90–530`);
    - `DownloadScreen.kt`: apenas as **2 chamadas** de `DownloadConfigSheetContent` (two-pane linhas `280–335` e bottom-sheet single-pane).
- **Pontos Complexos & Guardrails Anti-Regressão Obrigatórios:**
  1. **Zero Download Cego (`mergeall` Proibido):** Nunca usar `mergeall[vcodec=none]`. Quando `videoInfo.hasMultipleAudioTracks == true`, apenas a faixa `Original` (ou a 1ª da lista) inicia marcada; o usuário escolhe `1` idioma em `SINGLE_AUDIO`/`ALBUM_TO_SLICE` ou `1..K` idiomas em `VIDEO` (nunca permitindo `0` marcados).
  2. **Retrocompatibilidade Byte-a-Byte com `ADR-07` quando `selectedAudioTrackKeys.isEmpty()`:** Se a lista de faixas de áudio selecionadas for vazia (vídeos comuns de 1 idioma ou lotes de playlist), `YtDlpRequestBuilder` **deve** produzir exatamente os mesmos seletores e flags da Sessão 20 (`--merge-output-format mp4`, sem `--audio-multistreams`), mantendo 100% dos testes existentes verdes sem alteração.
  3. **Proibição de `/bestaudio` Sem Idioma em Dublagens Explícitas:** Em tokens `dub:<lang>`, `autodub:<lang>` e `desc:<lang>`, **não** coloque `/bestaudio` genérico ao final do seletor `-f`; deixe falhar com `"Requested format is not available"` caso um `player_client` *sticky* restrito omita as trilhas dubladas, permitindo que o `YtDlpExtractorAdapter` limpe o `WorkingPlayerClientCache` e recupere automaticamente em outro cliente!
  4. **Anti-Soma de `dto.abr` em Merges Multi-Áudio:** Em `YtDlpJsonParser.parseVideoInfo`, quando `dto.requestedFormats` contiver **2 ou mais** streams com `acodec != "none"`, priorizar `requestedAudioFormats.first().abr` sobre `dto.abr` (que no `yt-dlp` pode somar `128k + 128k = 256k`).
  5. **Dicionário PT-BR 100% Puro Sem `Locale.getDefault()` e Conexão nos 3 Call Sites:** `AudioLanguageFormatter` não deve depender do idioma do SO/JVM para testes determinísticos, e os novos callbacks `onAudioTrackToggled` / `onResetExtraAudioTracks` **devem** ser conectados nos **3** locais de `DownloadConfigSheetContent` (`DownloadScreen` two-pane, `DownloadScreen` bottom-sheet e `ShareReceiverActivity`).
- **Escopo de Escrita / Entregas:**
  1. **Etapa A — Modelos Puros, `AudioLanguageFormatter`, Deduplicação `YtDlpDtos`, Seletores `YtDlpRequestBuilder` e `Room v4 -> v5`:**
     - **`domain/` (100% Kotlin puro — zero imports `android.*`):**
       - Adicionar `AudioTrackRole` em `DomainEnums.kt`, `AudioTrackOption` + `VideoInfo.availableAudioTracks` (`hasMultipleAudioTracks`) + `DownloadRequest.selectedAudioTrackKeys` em `GatewayModels.kt`, e `DownloadTask.requestedAudioTracks: List<String> = emptyList()` em `WorkflowModels.kt` (todos com defaults `emptyList()`!).
       - Criar `domain/util/AudioLanguageFormatter.kt` implementando o dicionário determinístico BCP-47 + ISO-639-2/B/T -> Português, `normalizeLanguageCode`, gramática `selectionKey` (`orig:<lang>`, `orig`, `dub:<lang>`, `autodub:<lang>`, `desc:<lang>`, `desc`), `encodeTrackKeysCsv` / `decodeTrackKeysCsv` e `parseSelectionKey` (além de já deixar pronto `formatPlaybackTracks` com filtro `"SoundHandler"` para reuso direto na Sessão 23!).
       - Propagar `selectedAudioTrackKeys` em `EnqueueDownloadParams` / `EnqueueDownloadUseCase` (sanitizando `.take(1)` quando `mode != VIDEO`) e `RunDownloadTaskUseCase`.
     - **`data/local/db/` (`Room v4 -> v5` + `5.json`) & `data/remote/youtube/`:**
       - Adicionar `val requestedAudioTracks: String? = null` em `DownloadTaskEntity`, atualizar `DbMappers.kt`, incrementar `TuneVaultDatabase` para `version = 5`, criar `MIGRATION_4_5` (`ALTER TABLE download_tasks ADD COLUMN requestedAudioTracks TEXT`) e registrá-la em `DatabaseModule` (gerando `app/schemas/.../5.json`).
       - Estender `YtDlpFormatDto` e `YtDlpJsonParser.parseVideoInfo` com a extração/deduplicação/ordenação de `availableAudioTracks` (Original 1º, `pt*` 2º, Dubbed A–Z, Auto-Dubbed `(IA)`, Descriptive por último; `emptyList()` quando `<= 1` faixa) e a proteção anti-soma de `abr` em `requested_formats` multi-áudio.
       - Estender `YtDlpRequestBuilder.buildDownloadRequest` com os seletores single-track (`Camada A`) e multi-stream (`Camada B`: `--audio-multistreams` + `--merge-output-format mp4/mkv` + grupos isolados por parênteses).
     - **⚡ Checkpoint Estratégico Filtrado da Etapa A (Economia de Contexto):** Criar `AudioLanguageFormatterTest`, expandir `YtDlpRequestBuilderTest` e `DbMappersTest`, e rodar `.\gradlew.bat kspDebugKotlin testDebugUnitTest --tests "com.personal.tunevault.domain.util.AudioLanguageFormatterTest" --tests "com.personal.tunevault.data.remote.youtube.YtDlpRequestBuilderTest" --tests "com.personal.tunevault.data.local.db.mapper.DbMappersTest"` (com `BypassSandbox: true`), confirmando `5.json` gerado limpo antes de editar a camada `presentation/`!
  2. **Etapa B — Curadoria de Idiomas no `DownloadConfigController` e UI Condicional em `DownloadConfigSheetContent`:**
     - Em `DownloadUiState.kt` (`DownloadConfigState`): adicionar `selectedAudioTrackKeys: List<String> = emptyList()` e `showAllAudioTracks: Boolean = false`.
     - Em `DownloadConfigController.kt`:
       - Pré-selecionar `[originalTrack.selectionKey]` ao receber `fullInfo` multi-áudio no Estágio 2 (ou reconciliar chaves previamente restauradas em `prepareForReconfiguration` por `selectionKey` exato -> `baseLanguage` + `role` -> fallback Original);
       - Implementar `toggleAudioTrack(selectionKey)`, `resetExtraAudioTracks()` e `toggleShowAllAudioTracks()`, mantendo invariante `size >= 1` em `VIDEO` e reduzindo para `.take(1)` ao alternar para `SINGLE_AUDIO` ou `ALBUM_TO_SLICE`;
       - Passar `selectedAudioTrackKeys` para `enqueueDownloadUseCase` (em vídeo único).
     - Em `DownloadConfigSheetContent.kt` (+ repasse nos 3 call sites em `DownloadViewModel`/`DownloadScreen` e `ShareReceiverViewModel`/`ShareReceiverActivity`):
       - Renderizar seção condicional **"Idioma do áudio"** (`AnimatedVisibility`) exclusivamente quando `!state.isPlaylistMode && state.videoInfo?.hasMultipleAudioTracks == true`:
         - Subtítulo dinâmico claro: em `SINGLE_AUDIO`/`ALBUM_TO_SLICE` → `"Escolha 1 faixa de áudio para baixar"`; em `VIDEO` com `1` marcada → `"1 faixa selecionada • Toque em outros idiomas para vídeo multi-áudio"`; em `VIDEO` com `K >= 2` marcadas → `"$K faixas selecionadas • Multi-áudio no mesmo vídeo"` (+ ação `Manter só 1` quando `K >= 2`).
         - `FlowRow` de `FilterChip`s exibindo até `6` opções iniciais (sempre incluindo Original, Português e quaisquer chips já marcados) + chip expansor **`+N idiomas`** / **`Recolher`** quando o vídeo tiver mais de 6 idiomas.
  3. **Estratégia de Testes Unitários (Cobertura Obrigatória):**
     - `AudioLanguageFormatterTest`: tradução determinística PT-BR para códigos BCP-47 (`pt-BR`, `en-US`, `es-419`, `zh-Hans`) e ISO-639-2/B/T de 3 letras (`por`, `eng`, `spa`, `ger`/`deu`, `fre`/`fra`, `jpn`), normalização de `"und"`/`null`, round-trip CSV de `selectionKey` e filtragem/desambiguação de `"SoundHandler"` em `formatPlaybackTracks`.
     - Expandir `YtDlpRequestBuilderTest`:
       1. Vídeo de 1 único idioma (`251`, `140`, `139`, `251-drc` todos em inglês) → `availableAudioTracks` retorna `emptyList()` (`hasMultipleAudioTracks == false`);
       2. Vídeo multi-idioma real com DASH + HLS (`en-US` original + HLS `en-US` sem nota + `pt-BR` dublado + `es` auto-dubbed + `en-US` descriptive + stream órfão `language = null` original) → deduplica exatamente nas 4 opções esperadas sem duplicar Original, ordenando `[Inglês (Original), Português (BR), Espanhol (IA), Inglês (Descritivo)]`;
       3. Vídeo onde a faixa original vem com `language = null` (`language_preference = 10`) e dublagem `pt-BR` → preserva `selectionKey = "orig"` na 1ª posição;
       4. Merge multi-áudio no `.info.json` com `dto.abr = 256.0` (soma) e `requested_formats = [video 137, audio 140-0 (128k), audio 140-1 (128k)]` → `selectedAudioBitrateKbps` reporta `128.0` (nunca `256.0`!);
       5. Seletores `buildDownloadRequest`: lista vazia idêntica ao `ADR-07`; 1 dublagem (`dub:pt-BR`) em `SINGLE_AUDIO` (`AUTO`/`M4A`) e `VIDEO` contendo `[language=pt-BR]` + fallback `[language^=pt]` e **sem** cauda `/bestaudio` sem filtro; 2 faixas (`orig:en-US` + `dub:pt-BR`) em `VIDEO` ativando `--audio-multistreams`, `--merge-output-format mp4/mkv` e 2 grupos de áudio isolados por `+`.
     - Expandir `YtDlpExtractorAdapterTest`: comprovar que se um `player_client` sticky no `WorkingPlayerClientCache` falhar com `"ERROR: [youtube] id: Requested format is not available"` ao baixar uma dublagem `dub:pt-BR`, o adaptador limpa o cache sticky e sucede automaticamente no próximo estágio!
     - Expandir `DownloadViewModelTest` / `ShareReceiverViewModelTest` e `DbMappersTest`: pré-seleção automática de `Original` após Stage 2, multi-seleção em `VIDEO` impedindo desmarcar a última faixa (`size >= 1`), redução automática para `.take(1)` ao mudar de `VIDEO` para `SINGLE_AUDIO`, round-trip `DownloadTaskEntity <-> DownloadTask` e restauração fiel de `requestedAudioTracks` ao editar um download cancelado (`prepareForReconfiguration`).
- **Critério de Verificação Final:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde, `5.json` consistente com `MIGRATION_4_5` e zero imports `android.*` em `domain/`.

---

#### Sessão 23 — Multi-Áudio & Dublagens (Parte 2 — `Media3`): Inspeção de Trilhas Locais, Troca de Idioma ao Vivo sem Reset e Seletor no Player Expandido
- **Modelo Recomendado:** `Gemini Helium (XHigh)` | **Usar `/compact`?** Não *(contexto ultra-enxuto: apenas 6 arquivos de produção em `playback/` e `presentation/player/`, zero arquivos de `yt-dlp`/`Room`/`Download`)*.
- **Pré-requisito Obrigatório:** Executar após a **Sessão 22** (reutiliza diretamente `AudioLanguageFormatter.formatPlaybackTracks` já criado e testado em `domain/util/`).
- **Contexto de Entrada (Ler Apenas — Contexto Isolado de Baixo Custo):**
  - `AGENTS.md`
  - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 23**)
  - `docs/01-product-and-ux.md` (`RN-E05` e Seção `3.4`)
  - `docs/02-architecture-and-oop.md` (Seção `4` — `PlaybackAudioTrack` e Seção `6` item `9`)
  - `docs/03-technical-adrs.md` (`ADR-08` — **Parte B** completa)
  - `GatewayModels.kt` (apenas `PlaybackState` / `PlaybackAudioTrack`), `AudioLanguageFormatter.kt`, `PlaybackController.kt`, `PlaybackPlayerAdapter.kt`, `PlaybackControllerImpl.kt`, `PlayerUiState.kt`, `PlayerViewModel.kt`, `ExpandedPlayerScreen.kt` (linhas `90–395` e `540–804`), `PlaybackControllerImplTest.kt`
- **Pontos Complexos & Guardrails Anti-Regressão Obrigatórios:**
  1. **Múltiplos `Tracks.Group` de `length = 1` em Containers Locais `.mp4`/`.mkv`:** No `Mp4Extractor` e `MatroskaExtractor` do Media3, cada stream de áudio separado do arquivo é um `Tracks.Group` distinto (`type == C.TRACK_TYPE_AUDIO`, `length = 1`). Nunca assuma que todas as faixas de áudio vivem dentro de `groups.first { it.type == C.TRACK_TYPE_AUDIO }`! Itere sobre **todos** os grupos `C.TRACK_TYPE_AUDIO` usando o ID composto `"g${audioGroupOrdinal}_t${trackIndex}"` e filtre `group.isTrackSupported(trackIndex)`.
  2. **Defaults em Interfaces para Zero Quebra de Fakes:** Mantenha implementações default no-op em `PlaybackController.selectAudioTrack` e `PlaybackPlayerAdapter.audioTracks` / `selectAudioTrack` para não quebrar fakes em testes de outras telas.
  3. **Limpeza de Overrides na Troca de Mídia:** Em `Media3PlaybackPlayerAdapter`, limpe overrides de `C.TRACK_TYPE_AUDIO` ao trocar de item na fila (`onMediaItemTransition` quando `reason != MEDIA_ITEM_TRANSITION_REASON_REPEAT`) e em `setQueue(...)`, evitando acúmulo de `TrackGroup`s antigos na sessão.
  4. **Invisibilidade Total em Mídias de 1 Faixa:** O botão de idioma na linha secundária de `PlayerControlsPane` só deve existir na árvore Compose quando `playback.hasMultipleAudioTracks == true` (`playback.audioTracks.size > 1`), preservando intacto o layout de músicas e vídeos comuns em telas compactas (`< 600dp`).
- **Escopo de Escrita / Entregas:**
  1. **Contratos de Domínio e Adaptação Media3 (`domain/` + `playback/`):**
     - Adicionar `PlaybackAudioTrack` e `audioTracks: List<PlaybackAudioTrack> = emptyList()` (`hasMultipleAudioTracks`, `activeAudioTrack`) em `PlaybackState` (`GatewayModels.kt`), e `fun selectAudioTrack(trackId: String) {}` em `PlaybackController.kt`.
     - Em `PlaybackPlayerAdapter.kt` (`Media3PlaybackPlayerAdapter`):
       - Escutar `onTracksChanged` e `onTrackSelectionParametersChanged` no `playerListener` disparando `activeListener?.onSnapshotChanged()`;
       - Mapear todos os grupos `C.TRACK_TYPE_AUDIO` suportados via `AudioLanguageFormatter.formatPlaybackTracks` (filtrando `"SoundHandler"`, traduzindo códigos ISO de 2/3 letras para PT-BR e desambiguando idiomas repetidos);
       - Implementar `selectAudioTrack(trackId)` via `TrackSelectionOverride` (`setOverrideForType` + `setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)`) na Main Thread sem alterar `currentPosition`, e limpar overrides de áudio ao transicionar para outro item da fila.
     - Em `PlaybackControllerImpl.kt`: sincronizar `audioTracks = currentAdapter.audioTracks` em `applyAdapterSnapshot`, limpar `audioTracks = emptyList()` em `stopAndClear()` e delegar `selectAudioTrack(trackId)` ao `adapter` (seguido de `syncStateFromAdapter()`).
  2. **UI Reativa no Player Expandido (`presentation/player/`):**
     - Adicionar `showAudioTrackSheet: Boolean = false` em `PlayerUiState.kt`, e `onToggleAudioTrackSheet(Boolean)` + `onSelectAudioTrack(PlaybackAudioTrack)` em `PlayerViewModel.kt` (fechando o sheet e exibindo snackbar `"Áudio alterado para ${track.label}."` quando `trackId` mudar).
     - Em `ExpandedPlayerScreen.kt`: exibir botão compacto (`Icons.Rounded.Translate` + `activeAudioTrack.shortBadge`) na barra de controles secundários quando `playback.hasMultipleAudioTracks` for `true`, abrindo `AudioTrackSelectorSheet` (`ModalBottomSheet` listando rótulo amigável, subtítulo técnico `codec • kbps • canais` e seleção ativa).
  3. **Estratégia de Testes Unitários (Cobertura Obrigatória):**
     - Expandir `PlaybackControllerImplTest` (estendendo `FakePlaybackPlayerAdapter` com `audioTracks` mutável e `selectAudioTrack`):
       1. Vídeo dual-áudio (`g0_t0` Inglês selecionado, `g1_t0` Português) expõe `hasMultipleAudioTracks == true` e `activeAudioTrack.id == "g0_t0"`;
       2. `controller.selectAudioTrack("g1_t0")` alterna imediatamente `activeAudioTrack` para Português **preservando `positionMs` exato** (zero reset para `0L`);
       3. Transição para a próxima mídia de faixa única na fila reseta `audioTracks` para 1 faixa (`hasMultipleAudioTracks == false`), e `stopAndClear()` limpa `audioTracks` para `emptyList()`.
     - Criar ou expandir `PlayerViewModelTest`: abertura/fechamento de `showAudioTrackSheet`, invocação de `playbackController.selectAudioTrack` com emissão de snackbar ao escolher nova faixa e não-emissão redundante ao tocar na faixa já ativa.
- **Critério de Verificação Final:** `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` verde e zero imports `android.*` em `domain/`.
