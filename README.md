# TuneVault

**Português** | [English](README.en.md)

Aplicativo Android **Offline-First** de uso pessoal para baixar vídeos e músicas do YouTube, fatiar álbuns e compilações com precisão, organizar sua biblioteca em pastas reais do sistema (SAF) e playlists com *Auto-Healing*, e reproduzir tudo offline (inclusive áudio de vídeos em segundo plano).

> **Aviso de uso pessoal:** Este é um projeto desenvolvido para uso pessoal e estudo de arquitetura Android moderna (`Kotlin`, `Jetpack Compose`, `Clean Architecture`, `Media3`, `Room` e `SAF`). Não possui afiliação com o Google ou YouTube e não hospeda nem distribui conteúdo protegido por direitos autorais. Respeite os direitos autorais e os Termos de Serviço das plataformas utilizadas.

---

## Sobre a ideia

A proposta do **TuneVault** é permitir que você baixe vídeos, músicas, álbuns completos, shows e podcasts enquanto está no Wi-Fi e leve tudo no bolso para consumir **100% offline**, sem ficar preso em pastas internas inacessíveis do Android (`Android/data`).

Ele junta em um só app:
- Download rápido (inclusive direto pelo menu **Compartilhar** do Firefox/navegador);
- Fatiamento assistido de álbuns em faixas individuais sem perda de qualidade;
- Índice clicável de capítulos para podcasts e vídeos longos mantidos em arquivo único;
- Organização híbrida com pastas físicas reais + playlists independentes que não quebram quando você move ou renomeia arquivos pelo gerenciador do celular ou PC.

---

## Principais funcionalidades

- **Captura e Download (Vídeo & Música):**
  - Cole um link diretamente no app ou compartilhe do Firefox, de outros navegadores ou do YouTube (`ShareReceiverActivity` em overlay translúcido, sem precisar sair do navegador).
  - Limpeza automática de URLs mobile e parâmetros de rastreamento/mix (`m.youtube.com`, `youtu.be`, `/shorts/`, `/live/`, `list=RD...`).
  - Três modos: **Vídeo** (escolha de resolução), **Música / Faixa Única** (`M4A/AAC`, `Opus` ou `MP3`, com recorte rápido opcional) e **Álbum / Compilação** (baixa o áudio bruto e encaminha para o Estúdio de Fatiamento).
  - Fila em segundo plano com notificação de progresso (`WorkManager` + *Foreground Services* compatíveis com Android 13–16).
  - Cache local automático da descrição e dos capítulos nativos do YouTube para uso offline.

- **Descoberta de Tracklists e Capítulos:**
  - Extração a partir dos **capítulos nativos ou da descrição do YouTube** (funciona offline após o download).
  - Busca sob demanda nos **top comentários e comentário fixado** que contenham timestamps.
  - Integração planejada/em ajuste com **MusicBrainz + Cover Art Archive** *(veja [Problemas conhecidos](#problemas-conhecidos-e-próximos-passos))*.
  - **Colagem livre** de qualquer texto com minutagens (Wikipedia, Discogs, Setlist.fm) ou edição manual.

- **Estúdio de Fatiamento (Audio Slicing Studio):**
  - Pré-escuta local instantânea com botões **Ouvir Início**, **Ouvir Fim** e **Testar Transição (`⇄`)** (toca os últimos 3s da faixa atual e salta para os primeiros 4s da próxima, sem cortar arquivos previamente).
  - Início e fim desvinculados (descarta hiatos, silêncios ou falas entre faixas).
  - Ajuste fino (`-1s`, `-0.1s`, `+0.1s`, `+1s`) com chave **Propagar em Cascata** para deslocar faixas seguintes de uma só vez.
  - **Alinhar aos Silêncios** (*Auto-Snap* via `FFmpeg silencedetect`) e **Desfazer** imediato.
  - Exportação sem perda (`-c copy`, com opção de conversão), metadados, capa, criação opcional de playlist e remoção opcional do arquivo bruto.
  - Alternativa **Salvar apenas como Índice Clicável** (zero espaço extra e zero reprocessamento).

- **Pastas Reais (SAF), Playlists e *Auto-Healing*:**
  - Armazenamento em pasta pública escolhida pelo usuário via *Storage Access Framework* (ex.: `Music/TuneVault`).
  - Playlists lógicas no `Room`, independentes da estrutura física de pastas.
  - ***Auto-Healing*:** usa uma impressão digital rápida (`tamanho + hash parcial de 64 KB iniciais e 64 KB finais` via `FileChannel`). Se você mover ou renomear arquivos pelo gerenciador de arquivos ou PC, o app reconcilia os caminhos preservando playlists e capítulos, além de importar mídias novas colocadas manualmente na pasta.

- **Player Offline Unificado (Áudio & Vídeo):**
  - Escopos de reprodução: **Tocar Tudo** (filtro Tudo/Músicas/Vídeos), **Tocar Pasta/Subpasta isoladamente** (ou incluindo subpastas filhas) e **Tocar Playlist**.
  - `MediaSessionService` (Media3/ExoPlayer) com controles na tela de bloqueio, notificação e Bluetooth.
  - **Vídeo como áudio em background:** ao minimizar o app ou bloquear a tela, o áudio continua tocando (com suporte opcional a *Picture-in-Picture*).
  - Fila dinâmica, *Shuffle*, *Repeat*, velocidade (`0.5x`–`2.0x`), *Sleep Timer* e retomada automática de posição.
  - Aba dedicada **Índice** no Player Expandido para navegar, criar (`[+ Marcar momento atual]`), extrair offline da descrição, editar e excluir capítulos sem poluir as listas.

- **Interface Adaptativa e Manutenção:**
  - Layout **Material 3 Adaptive** pensado para smartphones (`< 600dp`, `NavigationBar`) e tablets (`≥ 840dp`, `NavigationRail` + visualização *Two-Pane* na Biblioteca e no Estúdio).
  - Atualização interna do binário `yt-dlp` e botão de diagnóstico/reconciliação manual na tela de **Ajustes**.

---

## Como usar (básico)

1. **Configuração inicial:** Ao abrir o app pela primeira vez, selecione uma **pasta raiz pública** (por exemplo, `Music/TuneVault`) para que seus arquivos fiquem acessíveis também fora do app.
2. **Baixar uma música ou vídeo:**
   - Abra a aba **Baixar** e cole o link, **ou**
   - No Firefox/navegador/YouTube, toque em **Compartilhar → TuneVault**, escolha o modo (**Música**, **Vídeo** ou **Álbum / Fatiar**), a pasta de destino (e playlist opcional) e confirme.
3. **Fatiar um álbum completo:**
   - Na aba **Estúdio**, abra o rascunho criado no download (ou qualquer áudio longo da Biblioteca).
   - Importe a lista de faixas (descrição do YouTube, comentários ou texto colado), valide as viradas com **Testar Transição (`⇄`)**, ajuste se precisar (ative **Propagar em Cascata** quando houver vinheta inicial) e toque em **Fatiar em Arquivos** — ou **Salvar apenas como Índice Clicável**.
4. **Organizar e ouvir offline:**
   - Na aba **Biblioteca**, alterne entre **Tudo**, **Pastas** e **Playlists**.
   - Toque no botão **`▶`** ao lado de qualquer pasta ou playlist para reproduzir imediatamente aquele escopo.
   - Em vídeos longos ou podcasts, abra o Player Expandido e use a aba **Índice** para pular entre tópicos ou marcar novos momentos.
5. **Manutenção:**
   - Se o YouTube mudar sua API e algum download falhar, use **Ajustes** para atualizar o `yt-dlp`.
   - Se mover ou adicionar arquivos manualmente na pasta do celular, use o botão de **escanear/reconciliar** na Biblioteca ou em Ajustes.

---

## Requisitos e compilação

- **Plataforma:** Android 10 ao Android 16 (`minSdk = 29`, `targetSdk = 36`, `compileSdk = 36`).
- **Arquitetura nativa:** `arm64-v8a` (com suporte a páginas de memória de 16 KB e `packaging.jniLibs.useLegacyPackaging = true`).
- **Ambiente de build:** JDK 17 e Android SDK 36 configurados em `local.properties`.

Comandos de build e teste (Windows PowerShell):

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

*(Linux / macOS: `./gradlew testDebugUnitTest assembleDebug`)*

O APK de debug é gerado em `app/build/outputs/apk/debug/app-debug.apk`.

---

## Stack principal

- **Linguagem & UI:** Kotlin, Jetpack Compose, Material 3 Adaptive, Navigation Compose.
- **Arquitetura:** Clean Architecture (`presentation → domain ← data/playback/worker`), UDF (`StateFlow<UiState>`), `domain` 100% Kotlin puro.
- **Injeção de Dependência & Async:** Hilt, Coroutines, Flow, WorkManager.
- **Persistência & Armazenamento:** Room (SQLite), DataStore Preferences, Storage Access Framework (SAF) + `FileChannel` *Fast Hash*.
- **Mídia & Extração:** Media3 (`ExoPlayer` + `MediaSessionService`), `io.github.junkfood02.youtubedl-android` (`yt-dlp` + `FFmpeg`).
- **Rede & Serialização:** Ktor Client (CIO) + Kotlinx Serialization.

---

## Problemas conhecidos e próximos passos

- **MusicBrainz retornando `HTTP 503` (em correção):** A busca oficial de minutagens/faixas via MusicBrainz atualmente falha com erro `HTTP 503` (rate-limit/sobrecarga). A correção planejada (Sessão 12) inclui:
  - Plugin oficial `UserAgent` no Ktor;
  - Espaçamento maior entre requisições, retry automático com backoff e leitura de `Retry-After`;
  - Busca em 2 etapas sob demanda (listar edições em 1 requisição e carregar faixas apenas da edição selecionada);
  - Cache em memória de curto prazo e mensagem de diagnóstico clara (`global` vs `per-ip`).
- **Gerência hierárquica de pastas (planejada — Sessão 13):** Navegador `Pasta Geral › Banda › Álbum` com *breadcrumbs*, criação de subpastas no nível atual, renomeação segura e exclusão com proteção de conteúdo nos fluxos de download, fatiamento e biblioteca.

---

## Documentação interna

A especificação completa de produto, arquitetura, ADRs e plano de sessões está na pasta [`docs/`](docs/):
- [`docs/01-product-and-ux.md`](docs/01-product-and-ux.md) — Regras de negócio, fluxos e wireframes.
- [`docs/02-architecture-and-oop.md`](docs/02-architecture-and-oop.md) — Arquitetura, contratos do domínio e schema Room.
- [`docs/03-technical-adrs.md`](docs/03-technical-adrs.md) — Decisões técnicas críticas (`ADR-01` a `ADR-05`).
- [`docs/04-agentic-task-plan.md`](docs/04-agentic-task-plan.md) — Histórico de progresso e próximas sessões.

---

## Licença

A definir antes da publicação definitiva do repositório.
