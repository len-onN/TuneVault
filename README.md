# TuneVault

**Português** | [English](README.en.md)

Gerenciador de biblioteca de mídia **Offline-First** para Android, com **pastas reais (SAF) + *Auto-Healing***, **Estúdio de Fatiamento *lossless* (`FFmpeg`)**, **Player adaptativo unificado (`Media3`) com troca de idioma ao vivo** e arquivamento local assistido (via `yt-dlp`) para podcasts, palestras, gravações próprias e mídias públicas ou *Creative Commons*.

Este repositório cumpre um **duplo papel de portfólio**:
1. **Engenharia Android moderna em produção pessoal** (`Kotlin`, `Jetpack Compose`, `Material 3 Adaptive`, `Clean Architecture` estrita, `Media3`, `Room v5`, `SAF`, `FFmpeg`, `WorkManager` e `Hilt`).
2. **Engenharia Agêntica (*Spec-Driven Development*)** — todos os artefatos de especificação, ADRs, prompts de sessão e *handoff notes* estão versionados de forma transparente para demonstrar como orquestrar agentes de IA em 23 sessões delimitadas sem degradação arquitetural.

> [!TIP]
> **📘 Destaque de Portfólio — Estudo de Caso & Retrospectiva de Engenharia Agêntica:**
> Leia **[`docs/05-agentic-engineering-retrospective.md`](docs/05-agentic-engineering-retrospective.md)** para uma análise técnica completa e quantitativa de como este projeto (~59,8 mil linhas de Kotlin) foi construído: **o que funcionou**, **telemetria real do gasto de tokens com contexto** (incluindo o crescimento `O(S)` dos documentos, a armadilha de truncamento em `46 KB` e *hotspots* de código) e a **comparação de 4 arquiteturas de contexto `O(1)`** com vantagens, efeitos colaterais e cenários ideais.

> **Aviso legal e de distribuição:** Este projeto é disponibilizado **exclusivamente como código-fonte** para fins educacionais, de estudo arquitetural e uso pessoal. Não é publicado na Google Play Store e não distribui binários (`.apk`) prontos em *Releases*. O TuneVault não possui afiliação com o Google ou YouTube, não hospeda nem distribui conteúdo protegido por direitos autorais e **não contorna DRM**. Utilize apenas com mídias próprias, em domínio público, *Creative Commons* ou cujo arquivamento seja autorizado, respeitando os direitos autorais e os Termos de Serviço das plataformas.

---

## Destaques de Arquitetura e Engenharia

- **Clean Architecture Estrita (`presentation → domain ← data/playback/worker`):**
  - A camada `domain/` é **100% Kotlin puro** (`kotlin.*`, `kotlinx.coroutines.*`) — zero imports de `android.*`, `androidx.*`, Room, Ktor, Media3 ou `YoutubeDL`.
  - Regras temporais/matemáticas vivem em *Rich Domain Models* imutáveis (`SlicingTimeline`, `AudioQualityClassifier`, `AudioLanguageFormatter`, `YoutubeUrlSanitizer`, `DiagnosticPayloadSanitizer`).
  - Erros esperados usam `AppResult<D, DomainError>` (`sealed interface`), sem `try/catch` silenciosos.
- **Armazenamento Público (`SAF`) com *Auto-Healing* `O(1)` (`ADR-02`):**
  - Biblioteca gravada em pasta pública escolhida pelo usuário (`ACTION_OPEN_DOCUMENT_TREE`), acessível fora do app e livre do confinamento de `Android/data`.
  - Impressão digital rápida de `128 KB` (`64 KB iniciais + 8B tamanho + 64 KB finais` via `FileChannel`): mover ou renomear arquivos pelo gerenciador do celular ou PC reconcilia os caminhos no banco preservando playlists, capítulos e histórico.
  - Navegador hierárquico de pastas (`Pasta Geral › Artista › Álbum`) com *breadcrumbs*, criação diferida (*lazy staging*), renomeação segura e exclusão com proteção de conteúdo.
- **Persistência Evoluída (`Room v5`, 8 Tabelas + Migrações Não-Destrutivas):**
  - Schemas versionados (`1.json` → `5.json`) com migrações explícitas (`1→2→3→4→5`), chaves estrangeiras `CASCADE` e índices de consulta.
  - Inclui *ring-buffer* local de observabilidade (`diagnostic_logs`, teto transacional de 200 eventos) com truncamento `Head + Tail` para nunca perder o `ERROR:` final de `yt-dlp`/`FFmpeg`.
- **Qualidade de Verificação:**
  - **49 suítes / 326 testes unitários** cobrindo domínio puro, mappers, migrações/serializadores, SAF *Auto-Healing*, builders `yt-dlp`/`FFmpeg`, caches TTL, corrida monotônica `oEmbed` vs `yt-dlp`, `Media3` e ViewModels.

---

## Principais Funcionalidades

### 1. Biblioteca Offline, Pastas Reais (SAF) e Playlists
- Organização híbrida: **pastas físicas reais** (navegação hierárquica com renomeação/exclusão segura e opção de mover conteúdo para a pasta pai) + **playlists lógicas** independentes no `Room`.
- ***Auto-Healing*:** reconcilia movimentações e renomeações externas e indexa automaticamente arquivos novos copiados manualmente para a pasta monitorada.
- **Telemetria e auditoria de qualidade de áudio (`Room v4`, `ADR-07`):** exibe codec e bitrate efetivos (`OPUS`, `AAC`, `HE-AAC`, `MP3`, `FLAC`, `PCM`), destaca faixas degradadas (`< 96 kbps` ou `HE-AAC` de baixa taxa), oferece chip de filtro rápido na Biblioteca e auditoria retroativa cooperativa em Ajustes.

### 2. Estúdio de Fatiamento *Lossless* & Descoberta de Tracklists
- **Pré-escuta instantânea zero-copy:** botões **Ouvir Início**, **Ouvir Fim** e **Testar Transição (`⇄`)** (reproduz os últimos 3s da faixa atual e salta para os primeiros 4s da próxima sem cortar o arquivo antes da hora).
- **Edição atômica e segura:** início/fim desvinculados, ajuste fino (`-1s`, `-0.1s`, `+0.1s`, `+1s`), **Propagar em Cascata**, âncora no cursor atual (`📍 Início aqui`), validação explícita de fronteiras/colisões e pilha **`Desfazer`**.
- **Alinhamento assistido aos silêncios (`FFmpeg silencedetect`):** inclui modo guiado por durações oficiais para eliminar *drift* acumulado preservando transições *gapless*.
- **4 fontes de tracklist (Strategy Pattern + Hilt `@IntoSet`):**
  1. Capítulos nativos / descrição (cache local offline após o download);
  2. Top comentários / comentário fixado com timestamps (sob demanda);
  3. **MusicBrainz WS/2 + Cover Art Archive** (`ADR-03`, plugin oficial `UserAgent`, backoff/retry com `Retry-After`, cache TTL, busca em 2 etapas, filtro multi-disco e calibração por duração);
  4. Colagem livre de texto com minutagens ou edição manual.
- **Exportação flexível:** corte sem perda (`-c copy` ou escada *lossless-first* `FFmpeg` com preservação de tags em nível de stream para Ogg/Opus e sniffer de capa), ou **Salvar apenas como Índice Clicável** (zero espaço extra).

### 3. Player Offline Unificado (`Media3` + Multi-Áudio ao Vivo)
- Escopos: **Tocar Tudo** (filtro Tudo/Áudio/Vídeo), **Pasta/Subpasta isolada** (ou recursiva) e **Playlist**.
- `MediaSessionService` (`ExoPlayer`) com controles de tela de bloqueio/notificação/Bluetooth, áudio em background para vídeos, *Picture-in-Picture*, *Shuffle*, *Repeat*, velocidade (`0.5x`–`2.0x`), *Sleep Timer* e retomada automática de posição.
- **Aba dedicada `Índice` no Player Expandido:** navegação, marcação no momento atual (`[+ Marcar momento atual]`), extração offline da descrição, edição e exclusão de capítulos.
- **Alternância offline de faixa de áudio / dublagem (`ADR-08` Parte B):** detecta containers `.mp4`/`.mkv` com 2+ trilhas de áudio, exibe seletor compacto com nomes amigáveis em português (`PT-BR`, `EN`, codec/kbps/canais) e aplica `TrackSelectionOverride` em tempo real sem resetar `positionMs` nem contaminar a próxima mídia da fila.

### 4. Pipeline de Captura, Baixa Latência e Multi-Áudio (`yt-dlp`)
- Compartilhamento direto do navegador/Firefox (`ShareReceiverActivity` em overlay translúcido) com sanitização e classificação (`YoutubeUrlSanitizer`: vídeo único, playlist/álbum ou vídeo dentro de playlist, descartando mixes `list=RD*` e parâmetros de tracking).
- Modos **Vídeo**, **Música / Faixa Única** (padrão `Melhor Nativo` anti-48k/DRC, com opção de recorte rápido), **Álbum / Fatiar** e **Lote de Playlist** (inspeção `flat-playlist`, deduplicação contra o acervo local e fila serial com isolamento de falhas).
- **Curadoria multi-áudio (`ADR-08` Parte A, `Room v5`):** descobre idiomas disponíveis e permite escolher 1 faixa em áudio/álbum ou múltiplas trilhas embutidas no `.mp4` (`--audio-multistreams`).
- **Baixa latência (`ADR-06` Parte B):** pré-aquecimento nativo no boot, prévia rápida via YouTube `oEmbed` (`~150–350 ms`) com corrida monotônica contra a inspeção completa, cache TTL, *Sticky `player_client`* com auto-cura, `--concurrent-fragments 4` e cancelamento de inspeções órfãs ao confirmar.
- **Reconfiguração rápida e observabilidade:** cards `CANCELLED` reabrem com presets restaurados; cards/lotes `FAILED` exibem motivo imediato e abrem diagnóstico completo (também acessível em Ajustes com filtro por categoria, cópia de relatório e limpeza).
- **Interface adaptativa:** Material 3 Adaptive (`NavigationBar` em phones `< 600dp` vs `NavigationRail` + *Two-Pane* em tablets `≥ 840dp`), compatível com Android 10–16 (`minSdk = 29`, `targetSdk = 36`, `arm64-v8a`, páginas de 16 KB).

---

## Metodologia de Engenharia Agêntica (*Spec-Driven*)

Este projeto foi construído ao longo de **23 sessões concluídas** utilizando um fluxo estruturado de desenvolvimento assistido por IA, mantido integralmente no repositório para consulta:

- **[`AGENTS.md`](AGENTS.md):** constituição técnica enxuta carregada em todas as sessões (invariantes de arquitetura, dependências travadas, regras de shell PowerShell 5.1 e mapa de divulgação progressiva).
- **[`docs/01-product-and-ux.md`](docs/01-product-and-ux.md):** regras de negócio (`RN-*`), fluxos e wireframes adaptativos (Phone vs Tablet 11").
- **[`docs/02-architecture-and-oop.md`](docs/02-architecture-and-oop.md):** estrutura de pacotes, padrões de projeto, contratos puros de domínio e schema ER do `Room`.
- **[`docs/03-technical-adrs.md`](docs/03-technical-adrs.md):** 8 Architecture Decision Records (`ADR-01` a `ADR-08`) especificando algoritmos, invariantes, migrações SQL e armadilhas conhecidas *antes* da implementação.
- **[`docs/04-agentic-task-plan.md`](docs/04-agentic-task-plan.md):** histórico das 23 sessões (`[x]`), roteamento de modelos (*spec* profunda → execução leve/rápida) e *Handoff Notes* entre chats limpos.
- **[`SESSION_PROMPTS.md`](SESSION_PROMPTS.md):** prompts delimitados por contexto (1 novo chat por sessão), com leituras restritas e portão obrigatório de verificação Gradle.
- **[`docs/05-agentic-engineering-retrospective.md`](docs/05-agentic-engineering-retrospective.md):** **retrospectiva crítica e quantitativa da metodologia** — avalia os pontos fortes, explicita os gargalos de tokens identificados ao longo do crescimento da base (`~85,2k` tokens acumulados em `.md` e *hotspots* `.kt`) e compara 4 desenhos metodológicos para economia de contexto `O(1)` independente da escala da aplicação (mantendo os artefatos originais `01..04` intactos para fidelidade histórica com o Git).

---

## Stack Principal

| Camada | Tecnologias |
| :--- | :--- |
| **Linguagem & UI** | Kotlin, Jetpack Compose, Material 3 Adaptive, Navigation Compose |
| **Arquitetura** | Clean Architecture (`presentation → domain ← data/playback/worker`), UDF (`StateFlow<UiState>`), `domain` Kotlin puro |
| **DI & Concorrência** | Hilt, Coroutines, Flow, WorkManager (`dataSync` / `mediaProcessing`) |
| **Persistência & SAF** | Room (`v5`, 8 tabelas, migrações `1→5`), DataStore Preferences, SAF + `FileChannel` *Fast Hash* |
| **Mídia & Extração** | Media3 (`ExoPlayer` + `MediaSessionService`), `io.github.junkfood02.youtubedl-android` (`yt-dlp` + `FFmpeg`) |
| **Rede & Serialização** | Ktor Client (CIO), Kotlinx Serialization (MusicBrainz WS/2, Cover Art Archive, `oEmbed`) |
| **Testes** | JUnit 4, `kotlinx-coroutines-test`, Turbine, MockK, Ktor MockEngine (49 suítes / 326 testes) |

---

## Requisitos e Compilação

- **Plataforma:** Android 10 ao Android 16 (`minSdk = 29`, `targetSdk = 36`, `compileSdk = 36`).
- **ABI nativa:** `arm64-v8a` (compatível com páginas de memória de 16 KB e `packaging.jniLibs.useLegacyPackaging = true`).
- **Ambiente:** JDK 17 e Android SDK 36 configurados em `local.properties`.

Build, lint e testes (Windows PowerShell):

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

*(Linux / macOS: `./gradlew testDebugUnitTest lintDebug assembleDebug`)*

O APK de debug é gerado localmente em `app/build/outputs/apk/debug/app-debug.apk`. Para builds *release* minificados (`.\gradlew.bat assembleRelease`), [app/proguard-rules.pro](app/proguard-rules.pro) preserva `youtubedl-android` (`library`, `common`, `ffmpeg`) e `org.apache.commons.compress.archivers.zip.**` (`ExtraFieldUtils` via reflection — `ADR-01`).

---

## Estado Atual

Todas as **23 sessões planejadas** estão concluídas (`ADR-01` a `ADR-08`), incluindo as correções e evoluções que anteriormente apareciam como pendentes (resiliência MusicBrainz `HTTP 503`, calibração por duração/multi-disco, gerência hierárquica de pastas SAF, automação de playlists, observabilidade local, baixa latência `oEmbed`/Sticky Client, fidelidade de áudio e multi-áudio offline no `Media3`).

Eventuais evoluções futuras (ex.: otimização/modularização dos documentos agênticos e novos refinamentos em campo) passam primeiro por especificação em ADR antes da codificação.

---

## Licença

Distribuído sob a licença **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**, em conformidade com o empacotamento de binários `FFmpeg` (GPLv3) via `io.github.junkfood02.youtubedl-android`.
