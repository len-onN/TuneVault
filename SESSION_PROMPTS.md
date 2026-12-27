# SESSION_PROMPTS.md — Guia de Inicialização de Sessões (1 Novo Chat por Sessão)

> **Como usar este arquivo:**
> 1. Abra um **Novo Chat** limpo no Antigravity para a próxima sessão pendente em `docs/04-agentic-task-plan.md`.
> 2. Selecione no topo do chat o **Modelo Recomendado** indicado no cabeçalho da sessão abaixo.
> 3. Copie e cole o bloco de prompt correspondente.
> 4. Ao final de cada sessão, o próprio agente rodará os testes/build e deixará o `docs/04-agentic-task-plan.md` atualizado com `[x]` e notas de *Handoff* para a sessão seguinte.

---

## Sessão 01 — Bootstrap Android (API 29–36), Version Catalog, Hilt e Core Base
- **Modelo para selecionar:** `Gemini Helium (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 01 (Bootstrap Android, Version Catalog, Hilt e Core Base)** do projeto TuneVault.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Seção 1 de Status/Handoff e a ficha da **Sessão 01**)
   - `docs/02-architecture-and-oop.md` (Seções 1 e 2)
   - `docs/03-technical-adrs.md` (`ADR-01` e `ADR-05` item 3)
   *(Se precisar localizar ou configurar o Android SDK na máquina, leia e use a skill `android-cli`).*

2. Implemente integralmente todas as entregas da **Sessão 01** respeitando estritamente o filtro `arm64-v8a`, `useLegacyPackaging = true`, o fork `io.github.junkfood02.youtubedl-android`, `minSdk = 29` / `targetSdk = 36` e os tipos de Foreground Service no `AndroidManifest.xml`.

3. Valide executando `.\gradlew.bat testDebugUnitTest assembleDebug` até passar sem erros. Ao concluir, marque `[x]` na Sessão 01 em `docs/04-agentic-task-plan.md` e registre até 3 linhas objetivas em `Handoff Notes Recentes` (versões exatas adotadas e detalhes úteis para a Sessão 02).
```

---

## Sessão 02 — Camada `domain` Pura (Modelos Ricos, `SlicingTimeline` e Parsers)
- **Modelo para selecionar:** `Gemini Helium (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 02 (Camada `domain` Pura: Modelos Ricos, `SlicingTimeline`, `TimestampParser` e `YoutubeUrlSanitizer`)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Seção 1 de Status/Handoff Notes e a ficha da **Sessão 02**)
   - `docs/01-product-and-ux.md` (Módulos B, C e regra `RN-E04`)
   - `docs/02-architecture-and-oop.md` (Seções 3, 4 e 6)
   - `docs/03-technical-adrs.md` (`ADR-03` item 0 — links do Firefox, e `ADR-04` item 2 — `snapToSilences`)

2. Implemente toda a camada `domain` (100% Kotlin puro, zero imports `android.*`): entidades imutáveis, `SlicingTimeline` (com offset em cascata e `snapToSilences`), `YoutubeUrlSanitizer` (tratando compartilhamentos mobile do Firefox), `TimestampParser`, todas as interfaces de `domain/repository` e `domain/service`, e suíte completa de testes unitários (`SlicingTimelineTest`, `TimestampParserTest`, `YoutubeUrlSanitizerTest`).

3. Valide com `.\gradlew.bat testDebugUnitTest`. Ao passar 100%, marque `[x]` na Sessão 02 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes` para a Sessão 03.
```

---

## Sessão 03 — Persistência Local (`Room`, Índices, Mappers, DataStore e Repositories)
- **Modelo para selecionar:** `Gemini Helium (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 03 (Persistência Local: Room com 7 Tabelas + Índices, Mappers, DataStore e Repositories)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 03**)
   - `docs/02-architecture-and-oop.md` (Seção 5 completa — Diagrama ER e Índices Obrigatórios)
   - Os arquivos já criados em `app/src/main/java/com/personal/tunevault/domain/model/` e `domain/repository/`

2. Implemente `TuneVaultDatabase`, as 7 entidades Room com chaves estrangeiras `CASCADE` e todos os índices da Seção 5.1, DAOs reativos (`Flow`), `UserPreferencesDataStore`, Mappers `Entity <-> Domain`, implementações dos repositórios locais, módulo Hilt de banco/repositórios e testes unitários de mapeamento/serialização.

3. Valide com `.\gradlew.bat testDebugUnitTest assembleDebug`. Ao concluir com sucesso, marque `[x]` na Sessão 03 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 04 — Armazenamento SAF Público, *Fast Content Hash* e *Auto-Healing*
- **Modelo para selecionar:** `Gemini Neon (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 04 (Armazenamento SAF Público, Fast Content Hash via FileChannel e Scanner de Auto-Healing)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 04**)
   - `docs/01-product-and-ux.md` (Módulo D completo)
   - `docs/03-technical-adrs.md` (`ADR-02` completo)
   - Os contratos `StorageGateway`, `LibraryScannerGateway` e `MediaRepository` no código do `domain/`

2. Implemente `FastContentHasher` (`O(1)` via `FileChannel`, 64KB início + tamanho + 64KB fim), `SafStorageManager`, `LibraryAutoHealScanner` e `ReconcileLibraryUseCase` seguindo exatamente as 4 etapas do `ADR-02` (preservando `mediaId`, playlists e capítulos quando arquivos são movidos ou renomeados fora do app), mais testes unitários abrangentes do algoritmo de reconciliação.

3. Valide com `.\gradlew.bat testDebugUnitTest assembleDebug`. Ao concluir, marque `[x]` na Sessão 04 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 05 — Motor de Descoberta de Tracklists (YouTube Strategies + MusicBrainz)
- **Modelo para selecionar:** `Gemini Helium (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 05 (Motor de Descoberta de Tracklists: Strategies YouTube/Texto + Cliente MusicBrainz/CoverArt)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 05**)
   - `docs/01-product-and-ux.md` (Módulo B e `RN-E04`)
   - `docs/02-architecture-and-oop.md` (Seções 3.1 e 4 — `TracklistProvider`)
   - `docs/03-technical-adrs.md` (`ADR-03` itens 1, 2 e 3)
   - Os contratos em `domain/service/TracklistProvider.kt` e `domain/util/TimestampParser.kt` (ou equivalente criado na Sessão 02)

2. Implemente `MusicBrainzApiClient` (respeitando `User-Agent` obrigatório, rate-limit de `1.100ms` via `Mutex` e URL de capa do Cover Art Archive), as 4 implementações `TracklistProvider` injetadas via Hilt `@IntoSet`, `DiscoverTracklistsUseCase`, `ExtractOfflineChaptersFromDescriptionUseCase` e testes unitários com payloads JSON reais simulados.

3. Valide com `.\gradlew.bat testDebugUnitTest assembleDebug`. Ao concluir, marque `[x]` na Sessão 05 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 06 — Gateways Nativos (`yt-dlp` & `FFmpeg`) e Workers em Segundo Plano
- **Modelo para selecionar:** `Gemini Neon (High)` *(ou `Orchestrator (Carbon)`)*
- **Usar `/compact`?** Não *(usar apenas se houver longas iterações de build)*

```text
Vamos executar a **Sessão 06 (Gateways Nativos `yt-dlp` & `FFmpeg` + `DownloadWorker` e `AlbumSliceWorker`)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 06**)
   - `docs/01-product-and-ux.md` (Módulo A, Módulo C `RN-C05/C06` e Módulo F `RN-F01`)
   - `docs/03-technical-adrs.md` (`ADR-01`, `ADR-03` itens 1–2, `ADR-04` itens 2–3 e `ADR-05` item 3)
   - As interfaces `VideoExtractorGateway`, `AudioSlicerGateway` e `StorageGateway` em `domain/`

2. Implemente `YtDlpRequestBuilder`, `YtDlpExtractorAdapter` (incluindo top comments rápidos e auto-update), `FfmpegCommandBuilder`, `SilenceDetectorParser`, `FfmpegAudioSlicerAdapter` (silencedetect + corte em `cacheDir` -> SAF com tags/capa + Fast Hash), `DownloadWorker` (`dataSync`, salvando `rawDescription` e capítulos nativos automaticamente) e `AlbumSliceWorker` (`mediaProcessing`, com tratamento de `onTimeout`), além dos testes unitários dos Builders e do `SilenceDetectorParser`.

3. Valide com `.\gradlew.bat testDebugUnitTest assembleDebug`. Ao concluir, marque `[x]` na Sessão 06 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 07 — Motor de Reprodução Media3 (`PlaybackService`, Escopos e Preview de Transição)
- **Modelo para selecionar:** `Gemini Neon (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 07 (Motor de Reprodução Media3: `PlaybackService`, Vídeo-como-Áudio, Escopos e Preview de Transição)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 07**)
   - `docs/01-product-and-ux.md` (Módulo C `RN-C01/C02` e Módulo E completo)
   - `docs/03-technical-adrs.md` (`ADR-04` item 1 e `ADR-05` completo)
   - O contrato `PlaybackController` e repositórios de mídia/capítulos/playlists existentes

2. Implemente `PlaybackService : MediaSessionService()` (com continuidade de áudio em background para vídeos quando a superfície visual é desanexada), `PlaybackControllerImpl` (fila, shuffle, repeat, velocidade, sleep timer, destaque reativo do capítulo atual e gravação periódica de `lastPlayedPositionMs`), `PlayScopeUseCase` (Tudo, Pasta Geral, Subpasta isolada/recursiva e Playlist) e `PreviewTransitionController` (`-3s / +4s` virtual sem corte de arquivo).

3. Valide com `.\gradlew.bat testDebugUnitTest assembleDebug`. Ao concluir, marque `[x]` na Sessão 07 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 08 — Scaffold Adaptativo (Phone & Tablet 11"), Onboarding SAF e Ajustes
- **Modelo para selecionar:** `Gemini Helium (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 08 (Design System Adaptativo, Scaffold Phone/Tablet, Onboarding SAF e Tela de Ajustes)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 08**)
   - `docs/01-product-and-ux.md` (`RN-D01`, Módulo F e Seção `3.1` a `3.3`)
   - Os UseCases/Gateways de SAF, Reconciliação, Preferências e Auto-Update do `yt-dlp` já implementados

2. Implemente o `AdaptiveAppScaffold` (`NavigationBar` em `<600dp` para celular vs `NavigationRail` em telas grandes para o Redmi Pad 11" / Android 16, Edge-to-Edge e slot do Mini-Player), o fluxo de Onboarding (seleção da Pasta Raiz SAF + permissão `POST_NOTIFICATIONS` no Android 13+) e a Tela de **Ajustes** completa (pastas monitoradas, botão "Escanear e Reconciliar Agora" com relatório detalhado, qualidades padrão e botão "Atualizar `yt-dlp`").

3. Valide com `.\gradlew.bat testDebugUnitTest assembleDebug`. Ao concluir, marque `[x]` na Sessão 08 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 09 — Fluxo de Download, Fila Reativa e Overlay Rápido do Firefox
- **Modelo para selecionar:** `Gemini Helium (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 09 (Fluxo de Download, Fila Reativa e Overlay Rápido do Firefox via `ShareReceiverActivity`)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 09**)
   - `docs/01-product-and-ux.md` (Módulo A completo e Fluxo 1 da Seção 4)
   - `docs/03-technical-adrs.md` (`ADR-03` item 0 — compartilhamento pelo Firefox e `ShareReceiverActivity`)

2. Implemente `DownloadConfigSheetContent` (modos Vídeo, Música com Recorte Rápido e Álbum para Fatiar; escolha/criação rápida de Subpasta e vínculo a Playlist), a Tela **Baixar** com a fila reativa de downloads e ações, e a **`ShareReceiverActivity` translúcida** registrada no `AndroidManifest.xml` para `ACTION_SEND` (`text/plain`), sanitizando links do Firefox via `YoutubeUrlSanitizer` e permitindo enfileirar o download sem tirar o usuário da aba do navegador.

3. Valide com `.\gradlew.bat testDebugUnitTest assembleDebug`. Ao concluir, marque `[x]` na Sessão 09 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 10 — UI Biblioteca Offline + Mini-Player & Player Expandido com Aba `[📑 Índice]`
- **Modelo para selecionar:** `Orchestrator (Neon)` *(ou `Gemini Neon (High)`)*
- **Usar `/compact`?** **Sim (no checkpoint entre a Etapa A e a Etapa B se o chat estiver longo)**

```text
Vamos executar a **Sessão 10 (UI da Biblioteca Offline Adaptativa + Mini-Player e Player Expandido com Aba de Índice Clicável)** em duas etapas bem verificadas:

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 10**)
   - `docs/01-product-and-ux.md` (Módulos D e E, e Wireframes `3.2`, `3.3-A` e `3.4`)
   - `PlaybackController`, `PlayScopeUseCase`, `ChapterRepository` e `PlaylistRepository` existentes

2. **Etapa A — Biblioteca Adaptativa (`LibraryScreen` + `LibraryViewModel`):**
   - Implemente as abas `Tudo`, `Pastas` e `Playlists`, busca instantânea, chips `Todos / Músicas / Vídeos`, botão `[▶]` direto para tocar subpastas/playlists isoladamente, CRUD/reordenação de playlists, selo `📑 N tópicos` e layout **Two-Pane** para Tablet (`≥840dp`) vs **Single-Pane** para Smartphone.
   - Rode `.\gradlew.bat assembleDebug` para confirmar que a Etapa A compila limpa. *(Se a conversa estiver longa neste ponto, me avise para rodarmos `/compact` antes da Etapa B; caso contrário, prossiga direto).*

3. **Etapa B — Mini-Player e Player Expandido (`ExpandedPlayerScreen` + `PlayerViewModel`):**
   - Implemente o Mini-Player persistente no `AdaptiveAppScaffold` e o Player Expandido adaptativo com suporte a Vídeo (`PlayerView` desanexável para áudio contínuo em background + PiP), barra de progresso com marcadores de capítulos, controles completos e as abas **`[ Fila ]`** e **`[ 📑 Índice ]`** (com `[+ Marcar momento atual]`, `[🪄 Extrair da Descrição]` offline, destaque `🔊` do tópico atual e editar `✏️` / excluir `🗑️`).

4. Valide tudo com `.\gradlew.bat testDebugUnitTest assembleDebug`. Ao concluir, marque `[x]` na Sessão 10 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 11 — UI Estúdio de Fatiamento Adaptativo + Integração Geral & APK Final
- **Modelo para selecionar:** `Orchestrator (Carbon)` *(ou `Gemini Neon (High)`)*
- **Usar `/compact`?** **Opcional (antes da bateria final de Lint/APK)**

```text
Vamos executar a **Sessão 11 (UI do Estúdio de Fatiamento Adaptativo + Integração Final e Geração do APK)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 11**)
   - `docs/01-product-and-ux.md` (Módulos B e C, Wireframe `3.3-B` e Fluxo 2 da Seção 4)
   - `docs/03-technical-adrs.md` (`ADR-04` completo)
   - `SlicingTimeline`, `PreviewTransitionController`, `DiscoverTracklistsUseCase` e `AlbumSliceWorker` existentes

2. Implemente a lista de projetos/rascunhos do Estúdio (incluindo atalho para abrir qualquer mídia local da biblioteca no Estúdio) e a `SlicingStudioScreen` + `SlicingStudioViewModel` adaptativa (Two-Pane no Tablet 11" e layout vertical com cabeçalho compacto fixo no Smartphone):
   - Importação das 4 fontes (`YT Descrição`, `💬 Comentários`, `🎵 MusicBrainz` com escolha de Release e capa oficial quadrada, e `Colar Texto`);
   - Controles por faixa (`[-1s] [-.1s] [+.1s] [+1s]`, `[▶ Início]`, `[▶ Fim]`, `[⇄ Testar Transição (-3s/+4s)]`), chave **Propagar em Cascata**, `[🪄 Alinhar aos Silêncios]`, botão `[↩ Desfazer]` (pilha imutável) e salvamento automático em `slicing_drafts`;
   - Ações finais `[✂ Fatiar em Arquivos]` e `[📑 Salvar apenas como Índice Clicável]`.

3. Conecte todas as navegações finais do app e execute `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug`, corrigindo qualquer pendência até o APK `arm64-v8a` compilar limpo. Marque `[x]` na Sessão 11 em `docs/04-agentic-task-plan.md` e registre o resumo final de entrega.
```

---

## Sessão 12 — Resiliência MusicBrainz (HTTP 503): Retry/Backoff, Busca em 2 Etapas e Cache
- **Modelo para selecionar:** `Gemini Helium (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 12 (Resiliência MusicBrainz HTTP 503: Retry/Backoff, Busca em 2 Etapas, `User-Agent` Ktor, Diagnóstico e Cache)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 12**)
   - `docs/01-product-and-ux.md` (`RN-B03`)
   - `docs/03-technical-adrs.md` (`ADR-03` item 3)
   - `MusicBrainzApiClient.kt`, `MusicBrainzDtos.kt`, `MusicBrainzTracklistProvider.kt`, `TracklistModule.kt`, `SlicingStudioViewModel.kt`, `SlicingStudioUiState.kt` e `StudioComponents.kt`

2. Implemente as 4 melhorias especificadas na ficha da Sessão 12, mantendo `domain/` 100% Kotlin puro:
   - Plugin oficial `UserAgent` no `HttpClient(CIO)` (`TracklistNetworkModule`), endpoint canônico `/ws/2/release` e leitura do erro real (`error` JSON + `X-RateLimit-Zone`) para mensagens diagnósticas claras;
   - Espaçamento base de `1.250 ms` no `Mutex` e retry automático (3–4 tentativas) em HTTP `503`/`429` respeitando `Retry-After` ou backoff exponencial com jitter;
   - Busca em 2 etapas sob demanda no Estúdio (Etapa 1 lista os releases em 1 chamada; Etapa 2 chama `getReleaseDetails(mbid)` apenas ao tocar na edição escolhida, com feedback de loading e tratamento limpo de durações incompletas);
   - Cache leve em memória com TTL (~10 min) para buscas e detalhes, mais atualização/expansão dos testes unitários (`MusicBrainzApiClientTest`, `MusicBrainzTracklistProvider` e `SlicingStudioViewModelTest`).

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar sem erros. Ao concluir, marque `[x]` na Sessão 12 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 13 — Gerência Hierárquica de Pastas (Navegador Banda → Álbum, Renomear e Excluir Subpastas SAF)
- **Modelo para selecionar:** `Gemini Neon (High)`
- **Usar `/compact`?** Não *(opcional antes da bateria final de testes/build)*

```text
Vamos executar a **Sessão 13 (Gerência Hierárquica de Pastas: Navegador Banda → Álbum, Renomear e Excluir Subpastas SAF)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 13**)
   - `docs/01-product-and-ux.md` (`RN-A03` e `RN-D02`)
   - `docs/03-technical-adrs.md` (`ADR-02` completo, especialmente item 4)
   - `StorageGateway.kt`, `SafStorageManager.kt`, `ReconcileLibraryUseCase.kt`, `DownloadConfigSheetContent.kt`, `DownloadConfigController.kt`, `StudioComponents.kt` (`SliceExportDialog`), `SlicingStudioViewModel.kt`, `LibraryScreen.kt` e `LibraryViewModel.kt`

2. Implemente todas as entregas da ficha da Sessão 13, mantendo `domain/` 100% Kotlin puro:
   - Estender `StorageGateway` (`inspectSubfolder`, `renameSubfolder`, `deleteSubfolder` e `SubfolderInspection`) e criar `RenameFolderUseCase` e `DeleteFolderUseCase` (bloqueando raiz e tarefas ativas, validando nome/conflito, atualizando `media_items`/`slicing_drafts`/`download_tasks` e reconciliando via `ReconcileLibraryUseCase`);
   - Implementar as operações SAF em `SafStorageManager` (`DocumentsContract.renameDocument` / fallback `DocumentFile.renameTo`, e exclusão com `moveContentsToParent` via `DocumentsContract.moveDocument` / fallback seguro) + queries de atualização de prefixo `relativePath` nos DAOs/Repositories;
   - Criar o componente reutilizável `FolderBrowserDialog` / `FolderBrowserSheet` em `presentation/common/` com *breadcrumbs* (`Pasta Geral › Banda › Álbum`), `[+ Nova Pasta aqui]`, chip opcional `✨ Sugerir: Artista / Álbum`, `[✓ Selecionar esta pasta]` e menu `⋮` (`+ Criar subpasta aqui`, `✏️ Renomear`, `🗑️ Excluir` com proteção para pastas não vazias e opção de mover conteúdo para a pasta pai ou excluir tudo);
   - Integrar nos 3 pontos de uso: `DownloadConfigSheetContent` (Download + overlay Firefox `ShareReceiverActivity`), `SliceExportDialog` (Estúdio de Fatiamento) e aba **Pastas** da `LibraryScreen`;
   - Criar/atualizar testes unitários (`RenameFolderUseCase`, `DeleteFolderUseCase` e ViewModels afetados).

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar sem erros. Ao concluir, marque `[x]` na Sessão 13 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 14 — Calibração e Alinhamento de Minutagens MusicBrainz (Sequência + Duração, Multi-Disco, Proteção EOF e Snap Sequencial)
- **Modelo para selecionar:** `Gemini Neon (High)`
- **Usar `/compact`?** Não *(opcional antes da bateria final de testes/build)*

```text
Vamos executar a **Sessão 14 (Calibração e Alinhamento de Minutagens MusicBrainz: Sequência + Duração, Multi-Disco, Proteção EOF e Snap Sequencial)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 14**)
   - `docs/01-product-and-ux.md` (`RN-B03`, `RN-C04` e `RN-C05`)
   - `docs/02-architecture-and-oop.md` (Seção 4 — `TimeSegment`, `SliceSegment` e `SlicingTimeline`, e Seção 6)
   - `docs/03-technical-adrs.md` (`ADR-03` item 3 e `ADR-04` item 2)
   - `TimeModels.kt`, `SlicingTimeline.kt`, `GatewayModels.kt`, `ReleaseCatalogGateway.kt`, `MusicBrainzDtos.kt`, `MusicBrainzTracklistProvider.kt`, `SliceSegmentsSerializer.kt`, `SlicingStudioUiState.kt`, `SlicingStudioViewModel.kt`, `StudioComponents.kt` e `SlicingStudioScreen.kt`

2. Implemente integralmente as entregas da ficha da Sessão 14, mantendo `domain/` 100% Kotlin puro (zero imports `android.*`):
   - Preservar `referenceDurationMs` e `isDurationEstimated` em `TimeSegment`/`SliceSegment` (e `SliceSegmentsSerializer` retrocompatível, sem migração Room), nunca inflar `SlicingTimeline.totalDurationMs` acima da duração real do áudio local (`realAudioDurationMs`), e adicionar em `SlicingTimeline` os métodos imutáveis `anchorStartAt`, `recalculateFromReferenceDurations`, `scaleToAudioDuration` e `snapToSilencesGuidedByDurations` (propagação sequencial de âncora faixa a faixa eliminando drift acumulado e preservando transições gapless);
   - Filtrar mídias/faixas de vídeo ou dados (`DVD`, `Blu-ray`, `CD-ROM`, `recording.video == true`) no `MusicBrainzTracklistProvider`, suportar escolha de escopo em edições multi-disco (`Disco 1`, `Disco 2`, ..., `Todos os discos`, pré-destacando o melhor encaixe com a duração do áudio local sem requests HTTP extras) e inferir 1 faixa com `length == null` quando a duração do áudio local for conhecida;
   - No Estúdio (`SlicingStudioViewModel` + UI Phone/Tablet): ativar `Propagar em Cascata` automaticamente ao importar do MusicBrainz, exibir seletor de disco no `MusicBrainzImporterDialog` quando aplicável, adicionar o Banner/Card de Calibração MusicBrainz (`Áudio vs Oficial`, `Δ`, offset inicial + pausa entre faixas, ajuste proporcional) e botão rápido `📍 Início aqui` por faixa no cursor da pré-escuta, roteando `Alinhar aos Silêncios` para o modo sequencial guiado por durações quando `hasReferenceDurations` estiver ativo;
   - Expandir os testes unitários em `SlicingTimelineTest`, `TracklistProvidersTest`, `DbMappersAndSerializerTest` (se aplicável) e `SlicingStudioViewModelTest`.

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar sem erros. Ao concluir, marque `[x]` na Sessão 14 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 15 — Automação de Playlists e Álbuns Multi-Faixa do YouTube (Flat-Playlist, Lote e Fila Serial)
- **Modelo para selecionar:** `Gemini Neon (High)`
- **Usar `/compact`?** Não *(opcional antes da bateria final de testes/build se o chat ficar longo)*

```text
Vamos executar a **Sessão 15 (Automação de Playlists e Álbuns Multi-Faixa do YouTube: Inspeção Flat-Playlist, Lote e Fila Serial)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 15**)
   - `docs/01-product-and-ux.md` (`RN-A01` a `RN-A04`)
   - `docs/02-architecture-and-oop.md` (Seção 5 — `DOWNLOAD_TASKS` v2 e Seção 5.1)
   - `docs/03-technical-adrs.md` (`ADR-03` itens 0–1 e `ADR-05` item 4)
   - `YoutubeUrlSanitizer.kt`, `WorkflowModels.kt`, `GatewayModels.kt`, `YtDlpRequestBuilder.kt`, `YtDlpExtractorAdapter.kt`, `YtDlpDtos.kt`, `RunDownloadTaskUseCase.kt`, `DownloadTaskEntity.kt`, `TuneVaultDatabase.kt`, `DownloadWorker.kt`, `WorkManagerDownloadScheduler.kt`, `DownloadConfigController.kt`, `DownloadViewModel.kt`, `ShareReceiverViewModel.kt` e `DownloadScreen.kt`

2. Implemente integralmente as entregas da ficha da Sessão 15, mantendo `domain/` 100% Kotlin puro (zero imports `android.*`):
   - Evoluir `YoutubeUrlSanitizer` com `SanitizedYoutubeTarget` (`SingleVideo`, `PlaylistOnly`, `VideoInPlaylist`), mantendo `sanitize(...)` retrocompatível e descartando mixes automáticos (`RD*` em `/watch`, `WL`, `LL`, `LM`);
   - Adicionar `PlaylistInfo`/`PlaylistEntryInfo`, estender `DownloadTask` com campos opcionais de lote/metadados (`batchId`, `batchTitle`, `sourcePlaylistUrl`, `albumOverride`, `artistOverride`, `trackNumber`, `trackTotal`), `InspectYoutubePlaylistUseCase` (deduplicação via `sourceYoutubeId`) e `EnqueuePlaylistBatchUseCase` (1 playlist local opcional para o lote);
   - Executar migração não-destrutiva `Room v1 -> v2` (`MIGRATION_1_2` + schema `2.json` com índice `batchId` e query `getNextQueuedTask()` ordenada);
   - Implementar inspeção `--flat-playlist --yes-playlist --playlist-end` filtrando indisponíveis, padronização opcional `01 - Título.<ext>` + tags de álbum/artista/faixa (com remux lossless FFmpeg `-c copy` quando aplicável);
   - Evoluir `WorkManagerDownloadScheduler` e `DownloadWorker` para fila serial (`tunevault_download_serial_queue`) com pausa anti-throttle, falha isolada por faixa, cancelamento por lote e retomada segura frente ao timeout `dataSync`;
   - Atualizar `DownloadConfigController`, `DownloadConfigSheetContent` (Download + `ShareReceiverActivity` do Firefox) e `DownloadScreen` (`BatchDownloadCard` expansível), mais todos os testes unitários previstos.

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar sem erros. Ao concluir, marque `[x]` na Sessão 15 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 16 — Reconfiguração Rápida de Downloads Cancelados e Criação Diferida (*Lazy*) de Subpastas SAF
- **Modelo para selecionar:** `Gemini Helium (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 16 (Reconfiguração Rápida de Downloads Cancelados e Criação Diferida (*Lazy*) de Subpastas SAF)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 16**)
   - `docs/01-product-and-ux.md` (`RN-A03` e `RN-A04`)
   - `docs/03-technical-adrs.md` (`ADR-02` item 4 — *Staging Virtual*)
   - `DownloadConfigController.kt`, `DownloadViewModel.kt`, `DownloadScreen.kt`, `DownloadConfigSheetContent.kt`, `SlicingStudioViewModel.kt`, `FolderBrowserDialog.kt` (ou equivalente em `presentation/common/`) e `SafStorageManager.kt`

2. Implemente integralmente as entregas da ficha da Sessão 16, mantendo `domain/` 100% Kotlin puro:
   - Tornar a criação de novas pastas e sugestões (`✨ Sugerir: Artista / Álbum`) virtual (`stagedFolders` em memória) em `DownloadConfigController` e `SlicingStudioViewModel` (`SliceExportDialog`), deixando a criação física exclusivamente para `SafStorageManager.copyLocalFileToSaf` na gravação final (preservando criação imediata apenas na aba `Pastas` da `LibraryScreen`) e tratando Renomear/Excluir de pastas virtuais diretamente em memória no `FolderBrowserDialog`;
   - Tornar cards `CANCELLED` clicáveis (com botão `✏️ Editar e baixar`) na `DownloadScreen` para reabrir a configuração com o link original (`sourcePlaylistUrl ?: youtubeUrl`), restaurar todos os presets anteriores (incluindo reinjeção de pasta ainda virtual em `stagedFolders`), disparar a análise automaticamente e remover o card cancelado substituído apenas ao confirmar o novo envio;
   - Adicionar/expandir testes unitários cobrindo staging virtual e reconfiguração de downloads cancelados.

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar sem erros. Ao concluir, marque `[x]` na Sessão 16 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 17 — Correção da Edição Manual de Faixas no Estúdio de Fatiamento (Edição Atômica, Fronteiras Adjacentes/Cascata e Validação Explícita)
- **Modelo para selecionar:** `Gemini Helium (High)`
- **Usar `/compact`?** Não

```text
Vamos executar a **Sessão 17 (Correção da Edição Manual de Faixas no Estúdio de Fatiamento: Edição Atômica, Fronteiras Adjacentes/Cascata e Validação Explícita)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha da **Sessão 17**)
   - `docs/01-product-and-ux.md` (`RN-C03`, `RN-C04` e `RN-C07`)
   - `docs/02-architecture-and-oop.md` (Seção 4 — `SlicingTimeline`, `SegmentBoundaryMode`, `SegmentEditOutcome`)
   - `docs/03-technical-adrs.md` (`ADR-04` item 4)
   - `TimeFormatters.kt`, `SlicingTimeline.kt`, `SlicingStudioUiState.kt`, `SlicingStudioViewModel.kt`, `StudioComponents.kt` (`SegmentEditorDialog`) e `SlicingStudioScreen.kt`

2. Implemente integralmente as entregas da ficha da Sessão 17, mantendo `domain/` 100% Kotlin puro (zero imports `android.*`):
   - Aceitar vírgula decimal além de ponto em `TimeFormatters.parseToMillis` (ex.: `01:23,5` e `01:23.5`);
   - Implementar `SegmentBoundaryMode` (`ADJUST_ADJACENT`, `CASCADE_FOLLOWING`, `STRICT_NO_OVERLAP`), `SegmentEditOutcome`, `SlicingTimeline.editSegment(...)` (edição atômica que ajusta fronteira adjacente em tracklists contíguas ou propaga fim em cascata, suporta deslocamentos `newStart >= oldEnd`/`newEnd <= oldStart`, preserva hiatos ao encurtar e retorna `AppResult.Failure` explícito em invasões ou estouro de EOF — zero clamps silenciosos) e `SlicingTimeline.insertSegment(...)` (inserção cronológica preservando IDs/`referenceDurationMs` e recusando sobreposições sem descarte silencioso);
   - Atualizar `SegmentEditorDialog` / `SlicingStudioUiState` / `SlicingStudioViewModel` / `SlicingStudioScreen`: exibir limites vizinhos, chave "Propagar fim para faixas seguintes" (inicializada por `cascadeEnabled`) e atalhos `📍 Usar cursor` para Início/Fim; manter o diálogo aberto com `validationError` explícito em caso de erro; em sucesso, commitar no `undoStack`, auto-salvar e mostrar snackbar de confirmação; exibir feedback discreto quando nudges (`-1s`/`+.1s`) sem cascata encostarem no limite de uma faixa vizinha;
   - Expandir os testes unitários em `TimeFormattersTest`, `SlicingTimelineTest` e `SlicingStudioViewModelTest`.

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar sem erros (lembre de manter `BypassSandbox: true` ao rodar Gradle no Windows se o sandbox bloquear). Ao concluir, marque `[x]` na Sessão 17 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 18 — Observabilidade Local: Ring-Buffer de Diagnóstico (`Room v3`), Detalhes de Falha na Fila e Central de Logs em Ajustes
- **Modelo para selecionar:** `Gemini Helium (XHigh)`
- **Usar `/compact`?** Não *(inclui Checkpoint Estratégico entre a Etapa A e a Etapa B)*

```text
Vamos executar a **Sessão 18 (Observabilidade Local: Ring-Buffer de Diagnóstico `Room v3`, Detalhes de Falha na Fila e Central de Logs em Ajustes)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha completa da **Sessão 18**)
   - `docs/01-product-and-ux.md` (`RN-A04` e `RN-F03`)
   - `docs/02-architecture-and-oop.md` (Seção 4 — `DiagnosticLogger`, Seção 5 — `DIAGNOSTIC_LOGS` v3, Seções 5.1 e 6)
   - `docs/03-technical-adrs.md` (`ADR-06` — **Parte A** completa)
   - `TuneVaultDatabase.kt`, `DatabaseModule.kt`, `DbMappers.kt`, `YtDlpExtractorAdapter.kt`, `FfmpegAudioSlicerAdapter.kt`, `RunDownloadTaskUseCase.kt`, `MusicBrainzApiClient.kt`, `DownloadUiState.kt`, `DownloadViewModel.kt`, `DownloadScreen.kt`, `SettingsUiState.kt`, `SettingsViewModel.kt` e `SettingsScreen.kt`

2. Execute em duas etapas seguindo rigorosamente os algoritmos e invariantes da ficha da Sessão 18 e do `ADR-06` Parte A (mantendo `domain/` 100% Kotlin puro, zero imports `android.*`):
   - **Etapa A (Domínio + `Room v2 -> v3` + Instrumentação):** implemente `DiagnosticModels`, `DiagnosticLogger` (`NoOpDiagnosticLogger` default), `DiagnosticLogRepository`, `DiagnosticPayloadSanitizer` (truncamento `Head + Tail` em `8.192` chars preservando o `ERROR:` final) e `DiagnosticReportFormatter`; adicione `DiagnosticLogEntity`, `DiagnosticLogDao.insertAndPrune(maxEntries = 200)`, `MIGRATION_2_3` (`version = 3` + schema `3.json`), `RoomDiagnosticLogger` (`withContext(NonCancellable + dispatchers.io)` nunca-lançador) e instrumente `YtDlpExtractorAdapter` (com trilha consolidada dos estágios tentados, ignorando cancelamentos do usuário), `FfmpegAudioSlicerAdapter`, `RunDownloadTaskUseCase` (falhas SAF) e `MusicBrainzApiClient`.
   - **Checkpoint da Etapa A:** rode `.\gradlew.bat kspDebugKotlin testDebugUnitTest` (com `BypassSandbox: true` no Windows) e confira `app/schemas/.../3.json` antes de iniciar a UI.
   - **Etapa B (UI na Fila e em Ajustes + Testes):** crie `DiagnosticDetailDialog` com cópia em 1 toque; exiba resumo visível do erro no `BatchDownloadCard` mesmo recolhido + botão `Ver diagnóstico` em lotes e tarefas falhas; adicione o card **Registro de Erros e Diagnóstico** em `SettingsScreen` (filtros por categoria, detalhe completo, copiar relatório e limpar histórico) e implemente toda a matriz de testes da Sessão 18.

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar sem erros. Ao concluir, marque `[x]` na Sessão 18 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 19 — Aceleração de Inspeção e Download: Pré-Aquecimento Nativo, Fast Preview `oEmbed`, Cache TTL, Sticky `player_client` e Fragmentos Concorrentes
- **Modelo para selecionar:** `Gemini Neon (High)`
- **Usar `/compact`?** Não *(inclui Checkpoint Estratégico obrigatório entre a Etapa A e a Etapa B)*

```text
Vamos executar a **Sessão 19 (Aceleração de Inspeção e Download: Pré-Aquecimento Nativo, Fast Preview `oEmbed`, Cache TTL, Sticky `player_client` e Fragmentos Concorrentes)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha completa da **Sessão 19**)
   - `docs/01-product-and-ux.md` (`RN-A02`)
   - `docs/02-architecture-and-oop.md` (Seção 4 — `VideoQuickPreview` / `YoutubeQuickPreviewGateway` e Seção 6 item 6)
   - `docs/03-technical-adrs.md` (`ADR-06` — **Parte B** completa)
   - `TuneVaultApp.kt`, `NativeBinaryInitializer.kt`, `GatewayModels.kt`, `YtDlpRequestBuilder.kt`, `YtDlpExtractorAdapter.kt`, `TracklistModule.kt`, `MediaGatewaysModule.kt`, `RunDownloadTaskUseCase.kt`, `DrainDownloadQueueUseCase.kt`, `DownloadConfigController.kt`, `DownloadUiState.kt`, `DownloadConfigSheetContent.kt`, `DownloadViewModel.kt` e `ShareReceiverViewModel.kt`

2. Execute em duas etapas seguindo rigorosamente os algoritmos e invariantes de concorrência da ficha da Sessão 19 e do `ADR-06` Parte B (mantendo `domain/` 100% Kotlin puro, zero imports `android.*`, e **sem** usar `--load-info-json`):
   - **Etapa A (Motor Nativo, `oEmbed`, Caches e Finalização):** pré-aqueça `NativeBinaryInitializer.ensureInitialized()` assincronamente em `TuneVaultApp.onCreate()`; crie `VideoQuickPreview`, `YoutubeQuickPreviewGateway` e `KtorYoutubeQuickPreviewClient` (`oEmbed` com timeout `2,5s`); adicione `--concurrent-fragments 4` em `YtDlpRequestBuilder`; implemente `InspectionMetadataCache` (`TTL = 10 min`, `LRU 50`) e `WorkingPlayerClientCache` (`TTL = 30 min`, iniciando direto pelo cliente vencedor nas faixas seguintes de playlists e invalidando automaticamente se falhar) + marcadores recuperáveis expandidos em `YtDlpExtractorAdapter`; pule `extractLocalMetadata` redundante no SAF em `RunDownloadTaskUseCase` quando `VideoInfo` e duração já estiverem presentes, e ajuste `DrainDownloadQueueUseCase` (`650ms` apenas após tarefas executadas).
   - **Checkpoint da Etapa A:** rode `.\gradlew.bat testDebugUnitTest` (com `BypassSandbox: true` no Windows) após escrever os testes unitários dos caches, sticky client, `oEmbed` e use cases antes de editar o controller/UI.
   - **Etapa B (Inspeção Progressiva Monotônica & Cancelamento de Python Órfão):** integre `YoutubeQuickPreviewGateway` em `DownloadConfigController` respeitando a guarda monotônica (`quickPreview` destrava título, capa e sugestão `Artista/Álbum` em ~250ms, mas nunca sobrescreve `VideoInfo` completo já carregado e sobrevive caso o enriquecimento falhe); cancele imediatamente `inspectJob`/`inspectPlaylistJob` na entrada de `enqueue()` e no fechamento do sheet/overlay para eliminar disputa de CPU com o `DownloadWorker`; exiba indicador sutil `isRefiningMetadata` em `VideoPreviewCard` e complete toda a matriz de testes de corrida do `DownloadViewModelTest`.

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar sem erros. Ao concluir, marque `[x]` na Sessão 19 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 20 — Motor de Fidelidade de Áudio: Formato `Melhor Nativo`, Seletores Anti-48k/DRC, Escada FFmpeg *Lossless-First*, Sniffer de Capa e Probe Local
- **Modelo para selecionar:** `Gemini Neon (High)`
- **Usar `/compact`?** Não *(inclui Checkpoint Estratégico obrigatório entre a Etapa A e a Etapa B)*

```text
Vamos executar a **Sessão 20 (Motor de Fidelidade de Áudio: Formato `Melhor Nativo`, Seletores Anti-48k/DRC, Escada FFmpeg *Lossless-First*, Sniffer de Capa e Probe Local)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha completa da **Sessão 20**)
   - `docs/01-product-and-ux.md` (`RN-A02` itens 1–3 e `RN-C06`)
   - `docs/02-architecture-and-oop.md` (Seção 4 — `AudioFormat`, `AudioQualityTier`, `AudioStreamProbe` e Seção 6 item 7)
   - `docs/03-technical-adrs.md` (`ADR-07` — **Partes A e B** completas, mais `ADR-07` Parte C.1)
   - `DomainEnums.kt`, `GatewayModels.kt`, `WorkflowModels.kt`, `UserPreferencesDataStore.kt`, `EnqueueDownloadUseCase.kt`, `EnqueuePlaylistBatchUseCase.kt`, `YtDlpRequestBuilder.kt`, `YtDlpDtos.kt`, `YtDlpExtractorAdapter.kt`, `FfmpegCommandBuilder.kt`, `FfmpegAudioSlicerAdapter.kt`, `AlbumSliceWorker.kt`, `SafStorageManager.kt`, `DownloadUiState.kt`, `SettingsUiState.kt`, `StudioComponents.kt` (`SliceExportDialog`), `YtDlpRequestBuilderTest.kt`, `FfmpegCommandBuilderTest.kt` e `UserPreferencesDataStoreTest.kt`

2. Execute em duas etapas seguindo rigorosamente os guardrails do `ADR-07` Partes A/B e da ficha da Sessão 20 (mantendo `domain/` 100% Kotlin puro, zero imports `android.*`, e **sem** alterar o schema do Room nesta sessão):
   - **Etapa A (Modelos Puros + `AudioFormat.AUTO` + Seletores `yt-dlp` Multi-Tier + Probe Local Zero-IPC):** adicione `AudioFormat.AUTO` ("Melhor Nativo" como novo default quando sem preferência salva, expondo `AudioFormat.explicitFormats` no `SliceExportDialog` para não duplicar o chip lossless), `AudioQualityTier`, `AudioStreamProbe` e `AudioQualityClassifier`; implemente a matriz exata de seletores multi-tier (`abr>=96` + camada `NO_LOW_OR_DRC` que preserva HLS `itag 234` onde `abr == null`, `--audio-quality 0` universal e zero `--force-keyframes-at-cuts` em áudio); extraia `(audioCodec, audioBitrateKbps, sourceFormatId)` em 1 única passagem local de `MediaMetadataRetriever` + `.info.json` no `YtDlpExtractorAdapter` (nunca usando bitrate total de vídeo como áudio nem inflando por capa), bloqueando a promoção de clientes de fallback degradados (`LOW` / `< 96 kbps`) no `WorkingPlayerClientCache` e registrando `DiagnosticSeverity.WARNING`.
   - **Checkpoint da Etapa A:** atualize `UserPreferencesDataStoreTest` e `YtDlpRequestBuilderTest`, crie `AudioQualityClassifierTest` e rode `.\gradlew.bat testDebugUnitTest` (com `BypassSandbox: true` no Windows) até ficar 100% verde antes de editar o FFmpeg.
   - **Etapa B (`ImageFormatSniffer` + Escada FFmpeg *Lossless-First* + Tags Vorbis Stream-Level + Guarda SAF `.opus`):** crie `ImageFormatSniffer` por *magic bytes* (`JPEG`/`PNG`/`WEBP`) evitando que capas WebP salvas como `.jpg` quebrem `-c:v copy`; reestruture `FfmpegAudioSlicerAdapter.executeSliceWithFallback` nos 4 estágios obrigatórios (tentando **`-c:a copy` sem capa** no Estágio 2 + `WARNING` antes de jamais acionar `forceReencode = true`); adicione `-avoid_negative_ts make_zero` em stream copy, suba re-encodes para `mp3 -q:a 0` e `aac -b:a 256k`, emita `-metadata:s:a:0` junto com `-metadata` para `.opus`/`.ogg` em `buildTrackSliceArgs` e `buildMetadataRemuxArgs`, adicione a guarda de rename `.opus.ogg` -> `.opus` e extração de bitrate/codec em `SafStorageManager`, e complete toda a matriz de testes (`ImageFormatSnifferTest`, `FfmpegCommandBuilderTest`, `FfmpegAudioSlicerAdapterTest`, `YtDlpExtractorAdapterTest`).

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar sem erros. Ao concluir, marque `[x]` na Sessão 20 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 21 — Telemetria e Auditoria de Qualidade de Áudio (`Room v4`): Classificador Puro, Backfill `O(1)`-Safe do Acervo e Badges na UI
- **Modelo para selecionar:** `Gemini Helium (XHigh)`
- **Usar `/compact`?** Não *(inclui Checkpoint Estratégico obrigatório entre a Etapa A e a Etapa B)*

```text
Vamos executar a **Sessão 21 (Telemetria e Auditoria de Qualidade de Áudio `Room v4`: Backfill `O(1)`-Safe do Acervo e Badges na UI)**.

1. Leia primeiro (e apenas):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes e ficha completa da **Sessão 21**)
   - `docs/01-product-and-ux.md` (`RN-F04`)
   - `docs/02-architecture-and-oop.md` (Seção 4 — `AudioQualityAuditReport`, Seção 5 — `MEDIA_ITEMS` v4, Seções 5.1 e 6 item 8)
   - `docs/03-technical-adrs.md` (`ADR-07` — **Parte C** completa)
   - `LibraryModels.kt`, `AudioQualityClassifier.kt`, `MediaRepository.kt`, `MediaItemEntity.kt`, `MediaItemDao.kt`, `TuneVaultDatabase.kt`, `DatabaseModule.kt`, `DbMappers.kt`, `MediaRepositoryImpl.kt`, `RunDownloadTaskUseCase.kt`, `SliceAlbumUseCase.kt`, `LibraryAutoHealScanner.kt`, `PlaybackControllerImpl.kt`, `LibraryUiState.kt`, `LibraryViewModel.kt`, `LibraryComponents.kt`, `LibraryScreen.kt`, `ExpandedPlayerScreen.kt`, `SlicingStudioScreen.kt`, `DownloadConfigSheetContent.kt`, `SettingsUiState.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt` e `LibraryAutoHealScannerTest.kt`

2. Execute em duas etapas seguindo rigorosamente os algoritmos e invariantes de eficiência do `ADR-07` Parte C e da ficha da Sessão 21 (mantendo `domain/` 100% Kotlin puro, zero imports `android.*`):
   - **Etapa A (Persistência `Room v3 -> v4` + Fluxos Quentes + `AuditLibraryAudioQualityUseCase`):** adicione `audioCodec` e `audioBitrateKbps` em `MediaItem`/`MediaItemEntity`/`DbMappers`, implemente `MIGRATION_3_4` (`version = 4` + schema `4.json`) e queries no `MediaItemDao`/`MediaRepository`; propague `audioProbe` em `RunDownloadTaskUseCase`, `SliceAlbumUseCase` e nos novos imports do Passo 4 de `LibraryAutoHealScanner` (**proibido** adicionar `extractLocalMetadata` ao Passo 2 *Fast-Path Inalterados* — mantenha `metadataCallCount == 0`!); implemente `AuditLibraryAudioQualityUseCase` (cooperativo/cancelável e gravando fallback de codec em itens sem bitrate legível para evitar re-scan infinito) + enriquecimento *lazy* unitário ao reproduzir itens `AUDIO` sem telemetria.
   - **Checkpoint da Etapa A:** rode `.\gradlew.bat kspDebugKotlin testDebugUnitTest` (com `BypassSandbox: true` no Windows), confira `app/schemas/.../4.json` e confirme `LibraryAutoHealScannerTest` 100% verde antes de editar Compose.
   - **Etapa B (UI Adaptativa Phone/Tablet & Testes):** exiba rótulo enxuto (`OPUS 156k` / `AAC 128k`) no subtítulo de `MediaItemRow`, badge de alerta `⚠️` apenas em `AudioQualityTier.LOW` e chip condicional `⚠️ Baixa qualidade (N)` na `LibraryScreen` quando `N > 0`; exiba badge de fidelidade no `ExpandedPlayerScreen` e no cabeçalho do `SlicingStudioScreen`; adicione `shortHint` nos seletores de formato (`DownloadConfigSheetContent` e `SettingsScreen`), crie o card **Qualidade e Auditoria de Áudio** em `SettingsScreen` e implemente toda a matriz de testes da Sessão 21.

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar sem erros. Ao concluir, marque `[x]` na Sessão 21 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Sessão 22 — Multi-Áudio & Dublagens (Parte 1 — `Room v5`): Descoberta de Idiomas `yt-dlp`, Seletores Multi-Stream (`--audio-multistreams`) e Escolha Curada no Download
- **Modelo para selecionar:** `Gemini Neon (High)` *(alternativa ultra-econômica: `Gemini Helium (XHigh)`, pois todos os algoritmos e seletores estão fechados no `ADR-08` Parte A; `Neon (High)` é o recomendado por resolver em 1 passada a máquina de estados concorrente de `DownloadConfigController`)*
- **Usar `/compact`?** Não *(inclui Leitura Cirúrgica por faixas de linhas + Checkpoint Gradle filtrado com `--tests` entre Etapa A e Etapa B para máxima economia de tokens)*

```text
Vamos executar a **Sessão 22 (Multi-Áudio & Dublagens Parte 1 — `Room v5`: Descoberta de Idiomas `yt-dlp`, Seletores Multi-Stream e Escolha Curada no Download)**.

1. Leia primeiro (e APENAS estes trechos — respeite a leitura cirúrgica nos arquivos > 800 linhas para economizar contexto):
   - `AGENTS.md` (constituição e regras de Clean Architecture / PowerShell 5.1)
   - `docs/04-agentic-task-plan.md` (Quadro de Status/Handoff Notes no topo e a ficha completa da **Sessão 22**, que define entregáveis, guardrails e matriz de testes)
   - `docs/01-product-and-ux.md` (`RN-A02` item 5 — regras de UX para curadoria explícita de idiomas sem download cego e sem poluir vídeos de 1 idioma)
   - `docs/02-architecture-and-oop.md` (Seção 4 — contratos `AudioTrackRole`/`AudioTrackOption`; Seção 5 — `DOWNLOAD_TASKS` Room v5; Seção 6 item 9)
   - `docs/03-technical-adrs.md` (`ADR-08` — **Parte A** completa: diagnóstico das 6 armadilhas técnicas, gramática de `selectionKey`, dicionário determinístico PT-BR sem `Locale.getDefault()`, deduplicação `YtDlpDtos`, seletores `YtDlpRequestBuilder` e `MIGRATION_4_5`)
   - Arquivos de código compactos: `DomainEnums.kt`, `GatewayModels.kt`, `WorkflowModels.kt`, `DownloadTaskEntity.kt`, `TuneVaultDatabase.kt` (já na `version = 4` / `4.json`), `DatabaseModule.kt`, `DbMappers.kt`, `YtDlpDtos.kt`, `YtDlpRequestBuilder.kt`, `EnqueueDownloadUseCase.kt`, `RunDownloadTaskUseCase.kt`, `DownloadUiState.kt`, `ShareReceiverActivity.kt`, `DownloadViewModel.kt`, `ShareReceiverViewModel.kt`, `YtDlpRequestBuilderTest.kt`
   - Leitura cirúrgica por faixas nos 4 arquivos extensos (NÃO leia o arquivo inteiro sem necessidade):
     * `YtDlpExtractorAdapter.kt` (linhas 800–1310: `executeDownloadAttempt` e recovery `RECOVERABLE_MARKERS`);
     * `DownloadConfigController.kt` (linhas 140–660 e método `enqueue` no final);
     * `DownloadConfigSheetContent.kt` (linhas 90–530: parâmetros e `when (state.selectedMode)`);
     * `DownloadScreen.kt` (apenas as 2 chamadas de `DownloadConfigSheetContent`: two-pane linhas 280–335 e bottom-sheet single-pane).

2. Implemente em duas etapas seguindo rigorosamente o `ADR-08` Parte A (mantendo `domain/` 100% Kotlin puro, zero imports `android.*`, e defaults `emptyList()` em todos os modelos novos para zero quebra em cascata de fakes):
   - **Etapa A (Domínio Puro + `AudioLanguageFormatter` + `YtDlpDtos`/`YtDlpRequestBuilder` + `Room v4 -> v5`):**
     * Crie `AudioTrackRole`, `AudioTrackOption`, `VideoInfo.availableAudioTracks` (`hasMultipleAudioTracks`), `DownloadRequest.selectedAudioTrackKeys`, `DownloadTask.requestedAudioTracks` e `AudioLanguageFormatter` (dicionário PT-BR 100% puro cobrindo BCP-47 e ISO-639-2/B/T sem `Locale.getDefault()`, gramática `orig:<lang>`/`orig`/`dub:<lang>`/`autodub:<lang>`/`desc:<lang>`, CSV round-trip e `formatPlaybackTracks` com filtro `"SoundHandler"` já pronto para a Sessão 23);
     * Evolua `TuneVaultDatabase` da `version = 4` para `version = 5` (`MIGRATION_4_5`: `ALTER TABLE download_tasks ADD COLUMN requestedAudioTracks TEXT` + registro em `DatabaseModule` + schema `5.json`) e propague nos UseCases de Enqueue/Run;
     * Extraia e deduplique `availableAudioTracks` em `YtDlpJsonParser.parseVideoInfo` (fundindo `ORIGINAL`+`DUBBED` do mesmo idioma como `ORIGINAL`, descartando `language == null` duplicado quando já houver `ORIGINAL` explícito, ordenando `[Original, Português, Dublados A-Z, Auto-dublados (IA), Descritivos]`, retornando `emptyList()` quando `<= 1` faixa, e corrigindo `selectedAudioBitrateKbps` para ler `requestedAudioFormats.first().abr` antes de `dto.abr` quando houver 2+ áudios mesclados);
     * Implemente em `YtDlpRequestBuilder` os seletores single-track (`Camada A`) e multi-stream (`Camada B`: `--audio-multistreams` + `--merge-output-format mp4/mkv`), mantendo `selectedAudioTrackKeys.isEmpty()` 100% idêntico ao `ADR-07` e **sem** adicionar `/bestaudio` sem filtro de idioma em dublagens não-originais (preservando o auto-recovery do `WorkingPlayerClientCache`).
   - **Checkpoint Filtrado da Etapa A (economia de output no terminal):** crie `AudioLanguageFormatterTest`, expanda `YtDlpRequestBuilderTest`, `YtDlpExtractorAdapterTest` e `DbMappersTest`, e execute `.\gradlew.bat kspDebugKotlin testDebugUnitTest --tests "com.personal.tunevault.domain.util.AudioLanguageFormatterTest" --tests "com.personal.tunevault.data.remote.youtube.YtDlpRequestBuilderTest" --tests "com.personal.tunevault.data.remote.youtube.YtDlpExtractorAdapterTest" --tests "com.personal.tunevault.data.local.db.mapper.DbMappersTest"` (com `BypassSandbox: true`), confirmando `app/schemas/.../5.json` antes de tocar na UI.
   - **Etapa B (Curadoria no `DownloadConfigController` + UI nos 3 Call Sites + Testes de ViewModel):**
     * Em `DownloadConfigController`, pré-selecione apenas a faixa `Original` quando `fullInfo.hasMultipleAudioTracks` chegar no Estágio 2 (ou reconcilie as chaves restauradas em `prepareForReconfiguration`), garanta `size >= 1` em `VIDEO` e `.take(1)` ao mudar para `SINGLE_AUDIO`/`ALBUM_TO_SLICE`;
     * Renderize os *FilterChips* condicionais de **"Idioma do áudio"** em `DownloadConfigSheetContent` (ocultos quando `<= 1` idioma ou em modo playlist; com expansor `+N idiomas` acima de 6 opções e nunca usando `mergeall`) e conecte os callbacks nos **3 pontos de chamada** (`DownloadScreen` two-pane, `DownloadScreen` bottom-sheet e `ShareReceiverActivity`), cobrindo tudo em `DownloadViewModelTest` / `ShareReceiverViewModelTest`.

3. Valide ao final com a bateria completa `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` até passar 100% verde. Marque `[x]` na Sessão 22 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes` para a Sessão 23.
```

---

## Sessão 23 — Multi-Áudio & Dublagens (Parte 2 — `Media3`): Inspeção de Trilhas Locais, Troca de Idioma ao Vivo sem Reset e Seletor no Player Expandido
- **Modelo para selecionar:** `Gemini Helium (XHigh)`
- **Usar `/compact`?** Não *(contexto isolado e enxuto restrito à camada `playback/` + `presentation/player/`, sem precisar abrir arquivos de `yt-dlp`, `Room` ou `Download`)*

```text
Vamos executar a **Sessão 23 (Multi-Áudio & Dublagens Parte 2 — `Media3`: Inspeção de Trilhas Locais, Troca de Idioma ao Vivo sem Reset e Seletor no Player Expandido)**.

1. Leia primeiro (e APENAS estes arquivos — não carregue arquivos de `data/remote/youtube`, `Room` ou `presentation/download` para manter o contexto mínimo):
   - `AGENTS.md`
   - `docs/04-agentic-task-plan.md` (Status/Handoff Notes no topo e ficha completa da **Sessão 23**)
   - `docs/01-product-and-ux.md` (`RN-E05` e wireframe da Seção `3.4` — UX de alternância offline de faixa de áudio em tempo real)
   - `docs/02-architecture-and-oop.md` (Seção 4 — `PlaybackAudioTrack` e Seção 6 item 9)
   - `docs/03-technical-adrs.md` (`ADR-08` — **Parte B** completa: mapeamento de múltiplos `Tracks.Group` `C.TRACK_TYPE_AUDIO` em `.mp4`/`.mkv`, limpeza de `"SoundHandler"`, `TrackSelectionOverride` sem reset de posição e limpeza de overrides na transição de fila)
   - `GatewayModels.kt` (bloco de `PlaybackState`), `AudioLanguageFormatter.kt` (criado na Sessão 22), `PlaybackController.kt`, `PlaybackPlayerAdapter.kt`, `PlaybackControllerImpl.kt`, `PlayerUiState.kt`, `PlayerViewModel.kt`, `ExpandedPlayerScreen.kt` (linhas 90–395 e 540–804) e `PlaybackControllerImplTest.kt`

2. Implemente seguindo estritamente o `ADR-08` Parte B e os guardrails da Sessão 23 (`domain/` 100% Kotlin puro, zero imports `android.*`/`androidx.media3.*` no `domain`):
   - **Adaptação `Media3` e `PlaybackControllerImpl`:**
     * Adicione `PlaybackAudioTrack` e `PlaybackState.audioTracks` (`hasMultipleAudioTracks`, `activeAudioTrack`), mantendo implementações default no-op em `PlaybackController.selectAudioTrack` e `PlaybackPlayerAdapter.audioTracks` / `selectAudioTrack` para não quebrar fakes de outras suítes;
     * Em `Media3PlaybackPlayerAdapter`, escute `onTracksChanged` e `onTrackSelectionParametersChanged`, percorra **todos** os grupos `C.TRACK_TYPE_AUDIO` suportados (`id = "g${audioGroupOrdinal}_t${trackIndex}"` — pois em `.mp4`/`.mkv` cada stream de áudio é um `Tracks.Group` separado de `length = 1`!), formate rótulos amigáveis em PT-BR via `AudioLanguageFormatter.formatPlaybackTracks` (filtrando `"SoundHandler"` e desambiguando idiomas repetidos), aplique `TrackSelectionOverride` (`setOverrideForType` + `setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)`) na Main Thread preservando `currentPosition`, e limpe overrides de áudio em `setQueue` e `onMediaItemTransition` (quando `reason != MEDIA_ITEM_TRANSITION_REASON_REPEAT`);
     * Sincronize `audioTracks` em `PlaybackControllerImpl` e limpe-as em `stopAndClear()`.
   - **UI Condicional no `ExpandedPlayerScreen` & Testes Automatizados:**
     * Exiba o botão compacto de idioma (`Icons.Rounded.Translate` + `activeAudioTrack.shortBadge`) na barra de controles secundários de `PlayerControlsPane` **somente quando `playback.hasMultipleAudioTracks == true`** (`audioTracks.size > 1`), abrindo `AudioTrackSelectorSheet` (`ModalBottomSheet` com rótulo em PT-BR, `codec • kbps • canais` e snackbar `"Áudio alterado para ..."` ao trocar de faixa) tanto no layout single-pane quanto two-pane (Tablet 11");
     * Expanda `PlaybackControllerImplTest` (comprovando troca ao vivo sem resetar `positionMs`, transição limpa para mídia de 1 faixa e `stopAndClear`) e `PlayerViewModelTest`.

3. Valide com `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` (com `BypassSandbox: true`) até passar sem erros. Ao concluir, marque `[x]` na Sessão 23 em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes Recentes`.
```

---

## Prompts Utilitários Extras

### A) Prompt de Retomada (Caso uma sessão seja interrompida no meio)
- **Modelo:** O mesmo modelo recomendado da sessão interrompida

```text
A execução da **Sessão XX** foi interrompida antes do fechamento.
Leia `AGENTS.md`, a ficha da **Sessão XX** em `docs/04-agentic-task-plan.md`, verifique os arquivos já criados no workspace com uma listagem rápida, identifique o que falta para completar a Sessão XX, implemente o restante, rode o comando Gradle de verificação da sessão e finalize atualizando o checklist `[x]` e `Handoff Notes Recentes`.
```

### B) Prompt de Diagnóstico em Dispositivo Físico (Samsung M52 / Redmi Pad 11" via ADB)
- **Modelo:** `Gemini Carbon (High)` ou `Gemini Neon (High)`

```text
Conectei meu dispositivo físico via USB/ADB para testar o APK do TuneVault.
Leia `AGENTS.md`, `docs/03-technical-adrs.md` e a skill `android-cli`. Verifique o dispositivo conectado, instale/execute o APK debug, inspecione eventuais problemas reportados (abaixo descrevo o comportamento observado) e proponha/aplique a correção mantendo os testes unitários e o build verdes:

[DESCREVA AQUI O QUE ACONTECEU NO APARELHO]
```
