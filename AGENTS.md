# AGENTS.md — Constituição Técnica do Projeto (TuneVault)

> Este arquivo é carregado automaticamente em todas as sessões. Mantenha-o enxuto. **Não leia todos os documentos de `docs/` de uma só vez** — use o Mapa de Contexto abaixo conforme a sessão ativa.

## 1. Visão e Plataforma-Alvo
- **Projeto:** Aplicativo Android pessoal **Offline-First** (`com.personal.tunevault`) para download de vídeos/músicas do YouTube, fatiamento assistido de álbuns, índice clicável de capítulos para podcasts/vídeos longos, gestão em pastas reais (SAF) + playlists com *Auto-Healing* e player unificado (áudio + vídeo em background).
- **Compatibilidade:** `minSdk = 29`, `targetSdk = 36` (Android 13 — Samsung M52; Android 15 — Redmi Pad 11"; Android 16).
- **Binários Nativos:** Filtrar estritamente `arm64-v8a` com alinhamento compatível com páginas de 16 KB e `packaging.jniLibs.useLegacyPackaging = true` (`ADR-01`).

## 2. Regras Inegociáveis de Arquitetura e Código
1. **Clean Architecture Estrita (`presentation -> domain <- data/playback/worker`):**
   - O pacote `domain` deve conter **100% Kotlin puro** (`kotlin.*`, `kotlinx.coroutines.*`). É **proibido** importar `android.*`, `androidx.*`, Room, Ktor/Retrofit, Media3 ou `YoutubeDL` dentro de `domain`.
2. **POO Pragmática, SOLID e Imutabilidade:**
   - Regras matemáticas/temporais vivem em *Rich Domain Models* imutáveis (ex: `SlicingTimeline`), nunca espalhadas em Composables ou ViewModels.
   - Polimorfismo via interfaces (`TracklistProvider`, Gateways e Repositories) injetadas com **Hilt**.
   - Em Jetpack Compose, use **Composição sobre Herança** (*Stateless Composables* + UDF `StateFlow<UiState>`). Proibido criar `BaseViewModel` ou `BaseActivity`.
   - Erros esperados de I/O, rede, extração ou permissão retornam `AppResult<D, DomainError>` (`sealed interface`), sem `try/catch` silenciosos.
3. **Dependências Críticas Travadas:**
   - Usar **exclusivamente** `io.github.junkfood02.youtubedl-android` (`library` e `ffmpeg`). Nunca usar o repositório legado abandonado `yausername`.
   - Armazenamento de mídia do usuário via **SAF público** (`ACTION_OPEN_DOCUMENT_TREE`), nunca preso em `Android/data` (`ADR-02`).

## 3. Ambiente de Shell (Windows PowerShell 5.1) e Comandos
- O terminal deste workspace roda **Windows PowerShell 5.1** (não é `bash` nem `pwsh 7`).
- **Não use `&&` ou `||`** para encadear comandos. Execute `.\gradlew.bat` diretamente (ex: `.\gradlew.bat testDebugUnitTest assembleDebug`).
- Evite flags/utilitários exclusivos de Linux (`rm -rf`, `head -n`, `grep`); prefira as ferramentas nativas de leitura/edição do agente ou cmdlets PowerShell.

## 4. Mapa de Divulgação Progressiva (`docs/`)
Carregue **apenas** os documentos indicados na sua Sessão atual:
- `docs/01-product-and-ux.md` — Regras de negócio (`RN-*`), fluxos e wireframes adaptativos (Phone `<600dp` vs Tablet 11" `≥840dp`).
- `docs/02-architecture-and-oop.md` — Estrutura de pacotes, Design Patterns, contratos Kotlin base do `domain` e schema ER + índices do `Room`.
- `docs/03-technical-adrs.md` — Decisões técnicas obrigatórias (`ADR-01` a `ADR-08`: `youtubedl-android`, SAF + *Fast Hash* `FileChannel`, Firefox URL Sanitizer + MusicBrainz, Preview de Transição + FFmpeg, Media3 + Foreground Services Android 13–16, Observabilidade `diagnostic_logs` + Pipeline de Baixa Latência `oEmbed`/Sticky Client, Fidelidade de Áudio + Seletores Anti-48k/DRC + Escada FFmpeg *Lossless-First* + Telemetria de Bitrate, Multi-Áudio Curado / Dublagens YouTube + Alternância Offline `Media3`).
- `docs/04-agentic-task-plan.md` — Quadro de progresso `[ ]`/`[x]`, **Handoff Notes** e especificação detalhada das Sessões.
- `SESSION_PROMPTS.md` — Prompts de abertura para cada novo chat e política de modelos/`/compact`.

## 5. Protocolo Obrigatório de Início e Fim de Sessão
1. **Ao iniciar:** Leia o topo de `docs/04-agentic-task-plan.md` (*Status & Handoff Notes*), a ficha da Sessão solicitada e apenas o *Contexto de Entrada* listado nela.
2. **Ao concluir:** Rode o comando de verificação Gradle exigido pela sessão, corrija eventuais falhas até ficar verde, marque `[x]` na sessão em `docs/04-agentic-task-plan.md` e atualize `Handoff Notes` com até 3 notas curtas de contexto relevante para a próxima sessão.
