# 03 — Decisões Técnicas Críticas (ADRs — Architecture Decision Records)

> **Propósito deste documento:** Resolver antecipadamente os desafios técnicos mais delicados do projeto (Android 13–16, binários nativos 16 KB, SAF + *Auto-Healing* rápido, MusicBrainz rate-limit, preview de transição sem corte prévio e FFmpeg lossless). Modelos executores (`Helium` / `Neon`) **devem seguir estas decisões à risca**, sem reinventar soluções alternativas.

---

## ADR-01: Stack Gradle, Fork Ativo do `youtubedl-android` e Binários 16 KB (Android 13–16)

### Contexto
O repositório antigo `com.github.yausername:youtubedl-android` foi descontinuado e falha em versões recentes do Android (14, 15 e 16). Além disso, o Android 15 e o Android 16 exigem alinhamento de páginas de memória de 16 KB para bibliotecas nativas e nossos dispositivos-alvo (Samsung M52, Redmi Pad 11" e smartphones modernos Android 16) são todos `arm64-v8a`.

### Decisão Obrigatória
1. **Dependência Correta (Maven Central):** Utilizar o fork mantido ativamente pela comunidade (*Seal* / `junkfood02`):
   * `io.github.junkfood02.youtubedl-android:library:<latest-0.17.x+>`
   * `io.github.junkfood02.youtubedl-android:ffmpeg:<latest-0.17.x+>`
   * *(Opcional)* `io.github.junkfood02.youtubedl-android:aria2c:<latest-0.17.x+>` para conexões paralelas rápidas.
2. **Filtro de ABI e Empacotamento JNI no `app/build.gradle.kts`:**
   * Configurar `ndk { abiFilters += listOf("arm64-v8a") }` no `defaultConfig` (reduz o APK em ~65% eliminando `x86`, `x86_64` e `armeabi-v7a` desnecessários).
   * **Regra Crítica de Inicialização:** O `youtubedl-android` empacota Python + `yt-dlp` + `FFmpeg` como arquivos `.zip.so` dentro de `jniLibs` que precisam ser extraídos no disco na primeira execução. Portanto, **é obrigatório** configurar no `build.gradle.kts`:
     ```kotlin
     packaging {
         jniLibs {
             useLegacyPackaging = true
         }
     }
     ```
   * Sem `useLegacyPackaging = true`, `YoutubeDL.getInstance().init(context)` lança falha de inicialização em runtime!
3. **Auto-Update do Extrator:** Expor no `VideoExtractorGateway` a chamada `YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)` executada em `Dispatchers.IO`.

---

## ADR-02: Armazenamento SAF Público + *Fast Content Hash* (128 KB via `FileChannel`) e *Auto-Healing*

### Contexto
No Android 13, 15 e 16, a pasta interna `Android/data/<package>` é inacessível aos gerenciadores de arquivos nativos (Samsung *Meus Arquivos* / Xiaomi *Gerenciador de Arquivos*). Ao mesmo tempo, ler centenas de megabytes via `InputStream` comum do SAF para calcular hash completo travaria a varredura de biblioteca.

### Decisão Obrigatória
1. **Pasta Pública via SAF (`ACTION_OPEN_DOCUMENT_TREE`):**
   * O usuário seleciona uma pasta pública (ex: `Music/TuneVault`) e o app persiste a permissão com:
     `contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)`.
   * Subpastas são criadas e navegadas como diretórios reais via `DocumentFile.fromTreeUri(...)`.
2. **Algoritmo de *Fast Content Hash* em `O(1)` (`1–2 ms` até em vídeos de 2 GB):**
   * **Nunca** ler o arquivo inteiro nem usar `InputStream.skip()` em arquivos grandes no SAF.
   * Abrir `contentResolver.openFileDescriptor(documentUri, "r")` e usar `FileInputStream(pfd.fileDescriptor).channel` (`java.nio.channels.FileChannel`):
     * Se `fileSize <= 131_072` (128 KB): calcular `SHA-256` de todos os bytes.
     * Se `fileSize > 131_072`:
       1. Ler os primeiros `65_536` bytes (`position(0)`);
       2. Alimentar o `MessageDigest` com os 8 bytes do `fileSize` (big-endian);
       3. Fazer *seek* direto no kernel `channel.position(fileSize - 65_536)` e ler os últimos `65_536` bytes;
       4. Retornar string hexadecimal minúscula (`64 chars`).
3. **Algoritmo de Reconciliação (*Auto-Healing*) em 4 Etapas:**
   * **Passo 1 (Varredura):** Percorrer recursivamente todas as raízes `monitored_roots`, coletando `(documentUri, relativePath, fileName, fileSizeBytes)` para extensões suportadas (`mp3, m4a, aac, opus, ogg, flac, wav, mp4, mkv, webm`).
   * **Passo 2 (Fast-Path Inalterados):** Se `documentUri` já consta em `media_items` com o mesmo `fileSizeBytes` e `isMissing == false` → manter como está sem recalcular hash.
   * **Passo 3 (Detecção de Movidos/Ausentes):** Registros do banco cujos `documentUri` não apareceram no Passo 1 entram no conjunto `missingCandidates` (agrupados em memória por `Pair(fileSizeBytes, partialHashHex)`).
   * **Passo 4 (Match & Heal vs. Novo Import):** Para cada arquivo desconhecido encontrado no Passo 1:
     * Calcular `(fileSizeBytes, partialHashHex)`.
     * Se houver correspondência em `missingCandidates`: executar `UPDATE` atualizando `documentUri`, `relativePath`, `fileName` e `isMissing = false` **mantendo o mesmo `id` primário** (isso preserva automaticamente todas as `playlist_entries` e `media_chapters`!).
     * Se não houver correspondência: extrair metadados básicos via `MediaMetadataRetriever` e executar `INSERT` como nova mídia na biblioteca.
     * Quaisquer `missingCandidates` restantes ao fim da varredura são marcados com `isMissing = true` (sem deletar suas playlists até que o usuário confirme limpeza de órfãos).
4. **Gestão Hierárquica, Renomeação e Exclusão Segura de Subpastas SAF:**
   * **Contratos no `StorageGateway` / `SafStorageManager`:**
     * `inspectSubfolder(treeUri, relativePath)`: conta arquivos reais (inclusive não-mídia) e subpastas internas via `DocumentsContract` / `DocumentFile` antes de confirmar exclusões.
     * `renameSubfolder(treeUri, oldRelativePath, newFolderName)`: bloqueia a raiz `""`, valida caracteres inválidos (`/\:*?"<>|`) e conflito de nome no mesmo nível, e renomeia via `DocumentsContract.renameDocument` (fallback `DocumentFile.renameTo`).
     * `deleteSubfolder(treeUri, relativePath, moveContentsToParent: Boolean)`: bloqueia a raiz `""`; quando `moveContentsToParent = true`, move os filhos diretos para o diretório pai via `DocumentsContract.moveDocument` (com fallback seguro de cópia + remoção quando o provedor não suportar `moveDocument`) antes de apagar a pasta vazia; quando `false`, apaga recursivamente via SAF.
   * **Orquestração Pura no `domain/` (`RenameFolderUseCase` e `DeleteFolderUseCase`):**
     * Bloqueia a operação se houver download ou fatiamento ativo apontando para aquela subpasta.
     * Em **Renomear**: atualiza o prefixo `relativePath` em `media_items`, `slicing_drafts.targetRelativePath` e `download_tasks.targetRelativePath`, e dispara reconciliação via `ReconcileLibraryUseCase` para curar eventuais alterações de `documentUri` feitas pelo `ExternalStorageProvider`, preservando `mediaId`, `playlist_entries` e `media_chapters`.
     * Em **Excluir**: se `moveContentsToParent = true`, atualiza caminhos e reconcilia via `ReconcileLibraryUseCase` (preservando mídias, playlists e capítulos); se exclusão total, remove registros das mídias apagadas no `Room` e reseta `targetRelativePath` de rascunhos/tarefas afetados para a pasta pai (ou `""`).
   * **Staging Virtual (*Lazy Creation*) em Fluxos de Configuração:**
     * Em `DownloadConfigController` (Download + `ShareReceiverActivity`) e em `SlicingStudioViewModel` (`SliceExportDialog`), pastas novas digitadas ou aplicadas via `✨ Sugerir: Artista / Álbum` são armazenadas apenas em `stagedFolders: Set<String>` em memória (validadas via `FolderPathUtils`), **sem** invocar `storageGateway.createSubfolder` antes da conclusão do arquivo.
     * No `FolderBrowserDialog`, operações de **Renomear** e **Excluir** sobre pastas que existam apenas em `stagedFolders` (ainda não materializadas no SAF) devem ser tratadas diretamente em memória — nunca chamando `RenameFolderUseCase` / `DeleteFolderUseCase` no SAF (que retornariam `NotFound`).
     * A criação física da árvore de diretórios ocorre exclusivamente no instante da gravação final dentro de `SafStorageManager.copyLocalFileToSaf` (que já invoca `resolveOrCreateDirectory`), eliminando 100% das pastas vazias órfãs em cancelamentos. Na aba `Pastas` da `LibraryScreen`, a criação de subpastas permanece física e imediata.

---

## ADR-03: Extração YouTube (Descrição/Comentários) e Regras da API MusicBrainz

### Contexto
Precisamos extrair metadados, capítulos, descrições e top comentários sem lentidão, e consultar a API oficial do MusicBrainz sem sofrer bloqueio HTTP `403`/`503`.

### Decisão Obrigatória
0. **Sanitização e Classificação de Links do Firefox / Navegadores Mobile (`YoutubeUrlSanitizer`):**
   * No Android, o Firefox compartilha links via `Intent.ACTION_SEND` (`mimeType = "text/plain"`), mas o `Intent.EXTRA_TEXT` frequentemente contém **título da página + quebra de linha/espaço + URL mobile** (ex: `"Pink Floyd Full Album\nhttps://m.youtube.com/watch?v=abc123&list=RDabc123&pp=..."`).
   * É **obrigatório** manter a classe pura e testável `YoutubeUrlSanitizer` no `domain` preservando compatibilidade com `sanitize(...)` e evoluindo a classificação para `SanitizedYoutubeTarget` (`sealed interface`):
     1. Extraia via Regex a primeira URL válida dentro de qualquer texto livre (`EXTRA_TEXT`), aceitando todos os subdomínios e formatos (`m.youtube.com`, `www.youtube.com`, `youtube.com`, `music.youtube.com`, `youtu.be`, `/watch?v=`, `/playlist?list=`, `/shorts/`, `/live/`, `/embed/`);
     2. Remova parâmetros de rastreamento (`pp`, `si`, `feature`) e descarte mixes automáticos e listas pessoais efêmeras (`list=RD*` em `/watch`, `WL`, `LL`, `LM`);
     3. Classifique deterministicamente o alvo em:
        * **`SingleVideo(videoId, canonicalUrl)`:** vídeo único ou `/watch?v=...` com lista descartada, normalizado para `https://www.youtube.com/watch?v=<11_CHAR_ID>`;
        * **`PlaylistOnly(playlistId, canonicalPlaylistUrl)`:** `/playlist?list=...` aceitando IDs válidos de álbum/playlist (`OLAK5uy_*`, `PL*`, `UU*`, `FL*`, `RDCLAK5uy_*`), normalizado para `https://www.youtube.com/playlist?list=<LIST_ID>`;
        * **`VideoInPlaylist(videoId, canonicalVideoUrl, playlistId, canonicalPlaylistUrl)`:** `/watch?v=<ID>&list=<LIST_ID>` com lista não-efêmera, permitindo à UI oferecer a alternância rápida _"Apenas esta faixa"_ vs _"Playlist / Álbum completo"_.
   * Declarar uma `ShareReceiverActivity` com tema translúcido (*BottomSheet overlay*) e `<intent-filter>` para `android.intent.action.SEND` (`category.DEFAULT`, `mimeType="text/plain"`), permitindo enfileirar o download (vídeo único ou lote de playlist) e voltar instantaneamente para a aba aberta do Firefox.
1. **Inspeção Rápida do YouTube (`yt-dlp` — Vídeo Único e Playlist):**
   * **Metadados + Descrição + Capítulos Nativos (Vídeo):** `--dump-single-json --no-playlist --flat-playlist` (quando aplicável).
   * **Inspeção Rápida de Playlist / Álbum Multi-Faixa:**
     ```text
     --dump-single-json --flat-playlist --yes-playlist --skip-download --no-warnings --playlist-end <max+1>
     ```
     * Limite padrão de **100 faixas** (`max = 100`, solicitando `max+1` para detectar truncamento e expor `isTruncated = true` na UI sem risco de travamento/OOM).
     * Filtra automaticamente entradas sem ID válido ou indisponíveis (`[Private video]`, `[Deleted video]`, `[Unavailable video]`) e cruza `entry.id` com `sourceYoutubeId` existentes no `Room` para sinalizar faixas já baixadas.
     * Em lotes com numeração/metadados de álbum ativos, padroniza o nome do arquivo no SAF (`01 - Título.<ext>`, `02 - Título.<ext>`…), aplica `albumOverride`, `artistOverride` e `trackNumber` no `MediaItem` e executa remux *lossless* rápido via `FFmpeg -c copy -metadata ...` quando aplicável em arquivos de áudio.
   * Sempre persistir `videoInfo.description` na coluna `media_items.rawDescription` no momento do download. Se `videoInfo.chapters` não for vazio, converter e inserir automaticamente em `media_chapters` (`source = YOUTUBE_NATIVE`).
2. **Busca Rápida de Top Comentários + Fixado (`yt-dlp`):**
   * Executar apenas sob demanda do usuário com limitação estrita de páginas para responder em poucos segundos:
     ```text
     --dump-single-json --skip-download --write-comments --extractor-args "youtube:comment_sort=top;max_comments=30,15,0,0"
     ```
   * Filtrar comentários onde o `TimestampParser` encontrar **ao menos 2 linhas com timestamps em ordem estritamente crescente**.
3. **Regras Obrigatórias do Cliente MusicBrainz + Cover Art Archive (Resiliência HTTP `503`):**
   * **Base URL e Endpoints Canônicos:** Usar `https://musicbrainz.org/ws/2/release` (sem barra final desnecessária que possa gerar redirect extra contado contra o rate-limit) e `https://musicbrainz.org/ws/2/release/{mbid}?inc=recordings&fmt=json`.
   * **Header `User-Agent` via Plugin Oficial do Ktor (`install(UserAgent)`):** Configurar `install(UserAgent)` no `HttpClient(CIO)` em `TracklistNetworkModule` para garantir header único (sem duplicidade nem fallback padrão do engine) no formato descritivo exigido pela MetaBrainz:
     `TuneVaultPersonalAndroid/<version> ( <contato-ou-url> )` *(ex.: `TuneVaultPersonalAndroid/1.0 ( https://local.personal.app )` ou e-mail/URL real do projeto).*
   * **Rate Limiting Estrito + Retry Automático com Backoff e `Retry-After` (`HTTP 503` / `429`):**
     * Manter espaçamento mínimo de **1.250 ms** entre requisições consecutivas ao host `musicbrainz.org`, garantido por `Mutex` no `MusicBrainzApiClient` (medido após o término de cada chamada).
     * Em respostas `503` ou `429`, executar automaticamente até **3–4 tentativas** dentro do `Mutex`, respeitando o header `Retry-After` quando enviado pelo servidor ou aplicando backoff exponencial com *jitter* (ex.: `1,5s → 3s → 6s`).
     * Se todas as tentativas falharem, ler o corpo JSON (`error`) e o header `X-RateLimit-Zone` (`global` vs `per-ip`) para devolver mensagem diagnóstica clara ao usuário (sobrecarga global dos servidores MusicBrainz ou limite por IP compartilhado/CGNAT).
   * **Busca em 2 Etapas Sob Demanda (de 6 para 2 requisições por fluxo) e Tratamento de Sequência + Duração:**
     * **Etapa 1 (1 request):** `searchReleases` (`/ws/2/release?query=...&limit=5&fmt=json`) retorna os resumos (`MusicBrainzReleaseSummaryDto`: título, artista, ano, país, formato de mídia e contagem de faixas) com a URL de capa quadrada oficial no Cover Art Archive (`https://coverartarchive.org/release/{mbid}/front-500`, seguindo redirects `307` — host independente que não consome cota do MusicBrainz).
     * **Etapa 2 (1 request) — Filtro de Mídia, Multi-Disco e Inferência Controlada:** `getReleaseDetails(mbid)` (`/ws/2/release/{mbid}?inc=recordings&fmt=json`) só é chamado **quando o usuário toca na edição escolhida**, aplicando as seguintes regras de conversão de sequência + duração para `TimeSegment`:
       1. **Filtro de mídias/faixas não-áudio:** Ignorar mídias cujo `format` seja claramente de vídeo/dados (`DVD`, `DVD-Video`, `HD-DVD`, `Blu-ray`, `BD`, `VCD`, `SVCD`, `CD-ROM`, `LaserDisc`, `VHS`) e faixas marcadas como vídeo/dados (`recording.video == true`), preservando apenas faixas de áudio reais.
       2. **Opções de escopo em edições Multi-Disco (`ReleaseTracklistInspection`):** Quando restarem `>= 2` mídias de áudio (ex.: `2xCD Deluxe`), gerar a partir da mesma resposta JSON (zero requests extras) tanto os candidatos individuais por disco (`Disco 1`, `Disco 2`, ...) quanto o candidato combinado (`Todos os discos`), pré-selecionando como recomendado o candidato que minimizar `|officialTotalDurationMs - targetAudioDurationMs|` quando `targetAudioDurationMs > 0`.
       3. **Inferência segura quando faltar 1 única duração:** Para cada candidato, resolver `durationMs = track.length ?: track.recording?.length`. Se exatamente **1 faixa** tiver `durationMs == null` e `targetAudioDurationMs != null && targetAudioDurationMs > sumKnownMs + MIN_INFERRED_TRACK_MS` (ex.: `5_000 ms`), inferir `inferredMs = targetAudioDurationMs - sumKnownMs` e marcar `isDurationEstimated = true` (registrando `referenceDurationMs = inferredMs`). Se `>= 2` faixas não tiverem duração (ou não houver `targetAudioDurationMs` suficiente), retornar erro diagnóstico claro informando quantas faixas estão sem duração cadastrada naquela edição.
       4. **Preservação de `referenceDurationMs` e Proteção de EOF (`totalDurationMs`):** Cada `TimeSegment`/`SliceSegment` originado do MusicBrainz carrega `referenceDurationMs = officialTrackDurationMs`. Ao aplicar o candidato no Estúdio quando a duração real do áudio local (`realAudioDurationMs > 0`) for conhecida, `SlicingTimeline.totalDurationMs` **jamais** pode ser inflado acima de `realAudioDurationMs`: se `sum(durations) > realAudioDurationMs`, encaixar inicialmente as faixas de forma proporcional dentro de `[0, realAudioDurationMs]` mantendo `referenceDurationMs` intacto e sinalizando o delta `Δ = realAudioDurationMs - officialTotalDurationMs` na UI.
   * **Cache Leve em Memória (TTL curto, ex.: 10 min):** Cachear em memória (`Mutex`-safe) os resultados recentes de `searchReleases` e `getReleaseDetails` durante a sessão para evitar re-consultar o servidor ao reabrir o diálogo ou alternar entre edições/discos do mesmo álbum.

---

## ADR-04: Estúdio de Fatiamento — Preview de Transição Zero-Copy, `silencedetect` e Corte Lossless

### Contexto
Cortar arquivos repetidamente a cada ajuste de `0.1s` desgastaria armazenamento e demoraria segundos. O usuário precisa ouvir a transição exata *antes* de cortar, ajustar silêncios facilmente e exportar com qualidade original intacta.

### Decisão Obrigatória
1. **Preview de Transição Virtual (`PreviewTransitionController` sobre `ExoPlayer`):**
   * Para testar a transição da Faixa `i` (`endMs = E`) para a Faixa `i + 1` (`startMs = S`):
     1. Posicionar o player local em `maxOf(0L, E - 3_000L)` e iniciar `play()`;
     2. Rodar um *loop* leve em coroutine (`delay(25L)`) enquanto o preview estiver ativo;
     3. Assim que `player.currentPosition >= E`: se `S > E`, executar imediatamente `player.seekTo(S)` (pulando o silêncio/trecho descartado!);
     4. Continuar tocando até `minOf(totalDurationMs, S + 4_000L)` e chamar `player.pause()`.
   * Resultado: o usuário ouve em 7 segundos exatamente como ficará o final da música anterior seguido da entrada da próxima música, com custo zero de CPU/disco!
2. **Detecção Assistida de Silêncio (`FFmpeg silencedetect`) e Alinhamento Sequencial Guiado por Durações:**
   * Comando executado no arquivo local:
     `ffmpeg -hide_banner -nostats -i "<inputPath>" -af silencedetect=noise=-35dB:d=0.4 -f null -`
   * Fazer parse das linhas `silence_start: <sec>` e `silence_end: <sec>`.
   * **Modo Direto (`SlicingTimeline.snapToSilences`, tolerância padrão `±5s`):** Usado quando as minutagens já vêm de timestamps absolutos do vídeo (Capítulos/Descrição/Comentários). Ao encaixar uma fronteira no intervalo `[sStart, sEnd]`, posicionar `prev.endMs = minOf(sEnd, sStart + 150L)` (preserva *decay* natural de 150ms) e `next.startMs = maxOf(sStart, sEnd - 100L)` (evita comer o ataque da primeira nota).
   * **Modo Sequencial Guiado por Durações (`SlicingTimeline.snapToSilencesGuidedByDurations`, tolerância padrão `±12s`):** Acionado automaticamente quando `timeline.hasReferenceDurations == true` (`MUSICBRAINZ`) para impedir que vinhetas ou pausas extras entre faixas acumulem *drift* além da janela de busca:
     1. Ancorar `cursorStartMs` da Faixa `0` (encaixando em silêncio inicial ancorado em `0ms` até `leadingToleranceMs = 10s`, se existir; caso contrário manter `segments[0].startMs`).
     2. Para cada faixa `i` (`0 until lastIndex`), usando `d_i = segments[i].referenceDurationMs ?: segments[i].durationMs`:
        * Calcular `predictedEndMs = cursorStartMs + d_i`;
        * Buscar o melhor intervalo de silêncio dentro de `[predictedEndMs - toleranceMs, predictedEndMs + toleranceMs]` que respeite a duração mínima da faixa atual e deixe margem mínima para as faixas restantes antes de `totalDurationMs`;
        * **Se encontrar silêncio:** definir `end_i = minOf(sEnd, sStart + 150L)` e atualizar a próxima âncora **`cursorStartMs = maxOf(sStart, sEnd - 100L)`** (zerando o drift acumulado para a Faixa `i + 1`!);
        * **Se não encontrar silêncio (transição *gapless*/medley):** manter `end_i = predictedEndMs` (limitado com segurança) e avançar `cursorStartMs = end_i` sem quebrar a continuidade.
     3. Na última faixa (`lastIndex`), ajustar `end` ao silêncio final próximo de `cursorStartMs + d_{N-1}` / `totalDurationMs` (com `+150ms` de *decay*), garantindo `end <= totalDurationMs`.
3. **Exportação Rápida sem Perda (`Stream Copy`) + Escrita Segura no SAF:**
   * O `FFmpeg` nativo opera melhor sobre caminhos POSIX locais (`cacheDir/slice_work/`) do que sobre descritores SAF diretos ao gravar containers MP4/M4A (`-movflags +faststart` exige *seek* de escrita no cabeçalho).
   * **Fluxo de Escrita:** Gerar cada faixa fatiada em `context.cacheDir/slices/track_XX.<ext>` com `-ss <start> -to <end> -i <source> ... -c:a copy` (ou conversão apenas se o usuário solicitou MP3), embutir metadados (`-metadata title=...`, `-metadata artist=...`, `-metadata album=...`, `-metadata track=i/N`) e capa, copiar via stream bufferizado para o `DocumentFile` final na subpasta SAF escolhida, calcular o *Fast Content Hash*, registrar no `Room` e apagar o temporário de `cacheDir`.
4. **Edição Direta Atômica de Segmentos e Inserção Manual sem Clamp Silencioso (`RN-C07`):**
   * **Por que `setStart` seguido de `setEnd` falha em produção:** Em tracklists contíguas (`prev.endMs == current.startMs` e `current.endMs == next.startMs`, caso padrão de YouTube e MusicBrainz), `setStart(..., cascade = false)` trava `newStart` em `prev.endMs` e `setEnd(..., cascade = false)` trava `newEnd` em `next.startMs`, retornando `this` silenciosamente; além disso, chamar `setStart` antes de `setEnd` trunca qualquer deslocamento em que `newStart >= oldEnd` no valor `oldEnd - 100ms` (mesmo sem vizinho à direita).
   * **Contrato Obrigatório em `SlicingTimeline` (`domain/` puro):**
     * **`editSegment(index, newTitle, newStartMs, newEndMs, boundaryMode, minSegmentDurationMs): AppResult<SegmentEditOutcome, DomainError.InvalidInput>`:**
       1. Valida atomicamente `newStartMs >= 0`, `newEndMs > newStartMs`, `newEndMs - newStartMs >= minDuration`, e `newEndMs <= totalDurationMs`.
       2. Em **`ADJUST_ADJACENT`** (padrão quando `cascade == false`):
          * Se `index > 0 && newStartMs < prev.endMs`: exige `newStartMs >= prev.startMs + effectiveMinDuration(prev)`; ajusta `prev.endMs = newStartMs` (senão retorna `AppResult.Failure` explicando o limite da faixa anterior).
          * Se `index < lastIndex && newEndMs > next.startMs`: exige `newEndMs <= next.endMs - effectiveMinDuration(next)`; ajusta `next.startMs = newEndMs` (senão retorna `AppResult.Failure` explicando o limite da próxima faixa).
          * Encurtamentos (`newStartMs > oldStartMs` ou `newEndMs < oldEndMs`) preservam o hiato intacto (`RN-C03`).
       3. Em **`CASCADE_FOLLOWING`** (padrão quando `cascade == true`):
          * Aplica a mesma regra de ajuste/validação para `newStartMs` frente à faixa anterior (`index - 1`).
          * Calcula `deltaEnd = newEndMs - oldEndMs` e, se `index < lastIndex && deltaEnd != 0L`, desloca `segments[index + 1 .. lastIndex]` por `deltaEnd`: exige que `last.startMs + deltaEnd + effectiveMinDuration(last) <= totalDurationMs` (clampando apenas `endMs` da última faixa em `totalDurationMs` se necessário; se não couber, retorna `AppResult.Failure` indicando o excesso em segundos). Como `next.startMs >= oldEndMs`, garante-se automaticamente `next.startMs + deltaEnd >= newEndMs`, preservando todos os hiatos posteriores.
       4. Em **`STRICT_NO_OVERLAP`**: recusa qualquer colisão com `prev.endMs` ou `next.startMs` com erro explícito.
     * **`insertSegment(title, startMs, endMs, minSegmentDurationMs): AppResult<SlicingTimeline, DomainError.InvalidInput>`:** valida limites e recusa sobreposição com qualquer faixa existente (`startMs < existing.endMs && endMs > existing.startMs`), inserindo na ordem cronológica com ID único e preservando IDs/`referenceDurationMs` das demais faixas (substituindo o uso de `fromTimeSegments` na inserção manual, que descartava silenciosamente por `distinctBy { it.startMs }`).
   * **Normalização de Timestamps e Feedback na UI:**
     * `TimeFormatters.parseToMillis` deve aceitar tanto vírgula quanto ponto como separador decimal (`01:23,5` e `01:23.5`), preservando retrocompatibilidade total.
     * `SlicingStudioViewModel.onConfirmSegmentEditor` **só fecha** `SegmentEditorDialog` quando `editSegment`/`insertSegment` retornar `AppResult.Success`; em `AppResult.Failure`, mantém o diálogo aberto exibindo `validationError` em vermelho. Em ajustes rápidos (`onAdjustSegmentStart`/`onAdjustSegmentEnd`) sem cascata, se o valor bater no limite adjacente sem produzir mudança, exibir snackbar discreto indicando o limite da faixa vizinha.

---

## ADR-05: Player Unificado (Áudio + Vídeo em Background) e Foreground Services (Android 13–16)

### Contexto
O Android 14, 15 e 16 impõem regras rígidas para *Foreground Services* e notificações de mídia, e vídeos musicais/aulas não devem parar o áudio quando o usuário apaga a tela para economizar bateria na rua.

### Decisão Obrigatória
1. **Media3 `MediaSessionService` Único para Áudio e Vídeo:**
   * Um único `ExoPlayer` gerenciado dentro de `PlaybackService : MediaSessionService()` toca tanto arquivos `AUDIO` quanto `VIDEO`.
   * Quando a tela do Player é minimizada ou a tela do aparelho é bloqueada durante um `VIDEO`: a `PlayerView` da UI apenas se desanexa (`playerView.player = null` no `DisposableEffect`), permitindo que o `ExoPlayer` desative o renderizador de superfície de vídeo e **mantenha o stream de áudio tocando continuamente em segundo plano** com controles completos na tela de bloqueio!
2. **Escopos de Reprodução (`PlayScopeUseCase`):**
   * *Tocar Tudo:* Query `SELECT * FROM media_items WHERE isMissing = 0` (com filtro opcional `mediaType`).
   * *Tocar Pasta Geral Isolada:* Query `WHERE relativePath = '' AND isMissing = 0`.
   * *Tocar Subpasta Isolada:* Query `WHERE relativePath = :folderPath AND isMissing = 0` (ou `WHERE (relativePath = :folderPath OR relativePath LIKE :folderPath || '/%')` quando o usuário escolher *"Incluir subpastas internas"*).
   * *Tocar Playlist:* Join `playlist_entries INNER JOIN media_items ORDER BY positionIndex ASC`.
3. **Permissões e Tipos de Foreground Service no `AndroidManifest.xml` (Target SDK 36):**
   * Declarar explicitamente:
     * `PlaybackService` → `android:foregroundServiceType="mediaPlayback"`
     * `SystemForegroundService` (WorkManager para Downloads) → `android:foregroundServiceType="dataSync"`
     * `SystemForegroundService` (WorkManager para Fatiamento FFmpeg) → `android:foregroundServiceType="mediaProcessing"`
   * Implementar tratamento gracioso de `onTimeout()` nos serviços/workers para conformidade estrita com Android 15 e Android 16.
4. **Drenagem Serial da Fila de Downloads (`Serial Queue Drain Worker`):**
   * Todos os downloads (unitários ou lotes de playlists) são persistidos como linhas individuais em `download_tasks`, mas drenados por **um único trabalho serial no `WorkManager`** (`UNIQUE_QUEUE_WORK_NAME = "tunevault_download_serial_queue"`).
   * O worker obtém a próxima tarefa `QUEUED` via `getNextQueuedTask()` (`ORDER BY createdAtEpochMs ASC, trackNumber ASC`), executa **1 processo `yt-dlp` por vez** com intervalo anti-throttle (`~1,2s`) entre faixas consecutivas, isola falhas individuais (marcando apenas aquela tarefa como `FAILED` sem cancelar o restante da fila) e continua até esvaziar a fila.
   * Ao atingir `STOP_REASON_FOREGROUND_SERVICE_TIMEOUT` / `dataSync` timeout no Android 15/16, cada faixa já concluída mantém checkpoint persistido no `Room` e o worker re-enfileira continuação limpa para as tarefas `QUEUED` restantes.

---

## ADR-06: Observabilidade Local (Ring-Buffer `diagnostic_logs` no Room v3) e Pipeline de Baixa Latência (`oEmbed` Progressivo, Pré-Aquecimento Nativo e Sticky `player_client`)

### Contexto
Em dispositivos reais (Android 13–16), dois problemas degradam a experiência de um APK pessoal baseado em binários nativos:
1. **Opacidade de Falhas em Background/Lotes:** Erros do `yt-dlp` (`HTTP 403`, bloqueio SABR, falha de extração JS `nsig`, playlist restrita), `FFmpeg` ou `SAF` costumam ter a causa-raiz nas últimas linhas do `stderr`. Truncar mensagens em 1 linha na UI (ou sobrescrevê-las ao tentar novamente) impede diagnosticar o que falhou e em qual estágio/cliente.
2. **Alta Latência de Cold-Start e Inspeção Dupla:** No `youtubedl-android`, cada invocação inicia um processo Linux do Python 3 + importa o zipapp do `yt-dlp` (`2s–5s` em ARM antes do primeiro byte de rede). Em fluxos de vídeo único, o usuário esperava `5s–9s` para ver título/capa/sugestão de pasta na inspeção e depois sofria um segundo boot Python no download (muitas vezes disputando CPU com uma inspeção ainda aberta, além de repetir tentativas `Stage 0 -> HTTP 403 -> Fallback` do zero em cada faixa de uma playlist e abrir IPC extra do `MediaMetadataRetriever` sobre SAF).

### Decisão Obrigatória

#### Parte A — Observabilidade Local Não-Bloqueante (`Room v2 -> v3`, `RN-F03`)
1. **Migração Não-Destrutiva `MIGRATION_2_3` e Poda Circular (`Ring-Buffer MAX = 200`):**
   * Evoluir `TuneVaultDatabase` para `version = 3` (`exportSchema = true` gerando `3.json`), registrando `MIGRATION_2_3` em `DatabaseModule`:
     ```sql
     CREATE TABLE IF NOT EXISTS `diagnostic_logs` (
         `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
         `timestampEpochMs` INTEGER NOT NULL,
         `severity` TEXT NOT NULL,
         `category` TEXT NOT NULL,
         `operation` TEXT NOT NULL,
         `summaryMessage` TEXT NOT NULL,
         `technicalDetails` TEXT NOT NULL,
         `targetUrlOrPath` TEXT,
         `contextTitle` TEXT,
         `taskId` TEXT,
         `batchId` TEXT,
         `stageOrAttempt` TEXT,
         `extractorVersion` TEXT,
         `appVersion` TEXT NOT NULL
     );
     CREATE INDEX IF NOT EXISTS `index_diagnostic_logs_timestampEpochMs` ON `diagnostic_logs` (`timestampEpochMs`);
     CREATE INDEX IF NOT EXISTS `index_diagnostic_logs_taskId` ON `diagnostic_logs` (`taskId`);
     CREATE INDEX IF NOT EXISTS `index_diagnostic_logs_batchId` ON `diagnostic_logs` (`batchId`);
     ```
   * **Algoritmo de Poda Atômica no DAO (`@Transaction insertAndPrune`):** A cada inserção, executar imediatamente:
     ```sql
     DELETE FROM diagnostic_logs
     WHERE id NOT IN (
         SELECT id FROM diagnostic_logs
         ORDER BY timestampEpochMs DESC, id DESC
         LIMIT :maxEntries
     )
     ```
     com `maxEntries = 200`. Custo `< 0,2 ms` no SQLite e garantia matemática de zero crescimento infinito do banco.
2. **Algoritmo `Head + Tail` e Sanitização Pura (`DiagnosticPayloadSanitizer` em `domain/util/`):**
   * Logs brutos de `yt-dlp` e `FFmpeg` trazem contexto de comando/versão no topo e a causa-raiz (`ERROR:` / traceback Python / código do muxer) **no final**. É **proibido** usar `.take(N)` simples!
   * **Regra `Head + Tail` (`MAX_TECHNICAL_CHARS = 8_192`):**
     * Se `raw.length <= 8_192` → manter integralmente (normalizando `\r\n` para `\n` e aparando espaços extremos).
     * Se `raw.length > 8_192` → preservar `HEAD_CHARS = 1_536` + `"\n... [truncados ${omitted} caracteres] ...\n"` + `TAIL_CHARS = 6_400`, garantindo que o `CursorWindow` do Android (2 MB) jamais estoure e que o `ERROR:` final esteja 100% íntegro.
   * **Sanitização de Caminhos/URIs:** Remover tokens sensíveis de query (`key=`, `token=`, `auth=`) caso apareçam em URLs arbitrárias, mantendo intactos URLs canônicos do YouTube (`v=`, `list=`), códigos HTTP, header `X-RateLimit-Zone`, estágios de `player_client` e caminhos relativos SAF.
3. **Invariante `NonCancellable` e Nunca-Lançadora (`RoomDiagnosticLogger`):**
   * `DiagnosticLogger.record(...)` **deve** executar dentro de `withContext(NonCancellable + dispatchers.io) { runCatching { ... } }`:
     1. Sobrevive ao cancelamento de corrotina quando um worker ou requisição falha/sofre timeout;
     2. **Jamais** propaga exceção de I/O/SQLite para o fluxo de negócio;
     3. Ignora cancelamentos explícitos solicitados pelo usuário (`DownloadProgress.Cancelled` / `YoutubeDL.CanceledException`), registrando apenas falhas reais (`ERROR`) e fallbacks degradados relevantes (`WARNING`, ex.: falha no remux FFmpeg contornada pelo arquivo bruto).
   * Prover `object NoOpDiagnosticLogger : DiagnosticLogger` como valor default nos construtores de UseCases/Adapters para manter retrocompatibilidade total em suítes de teste existentes.
4. **Correlação Direta na UI (`DownloadScreen` + `SettingsScreen`):**
   * No `YtDlpExtractorAdapter.download(request)`, `request.processId` já corresponde ao `task.id`: gravar `taskId = request.processId` no `DiagnosticLogEntry` registrando no campo `stageOrAttempt` a trilha consolidada de todos os estágios tentados antes da falha final (ex.: `"Stage0(default): HTTP 403 -> StageB(android_vr,web_safari,web_embedded): HTTP 403 -> StageC(web_safari,mweb,tv): Requested format not available"`).
   * No `BatchDownloadCard` (mesmo **recolhido**), se `batch.failedCount > 0`, exibir resumo visível do erro agregado das faixas falhas + botão **`Ver diagnóstico`** (abrindo `DiagnosticDetailDialog` com busca por `taskId`/`batchId`, fallback para `task.errorMessage` e botão **`📋 Copiar diagnóstico`**).

#### Parte B — Pipeline de Baixa Latência para Inspeção e Download (`RN-A02`)
1. **Pré-Aquecimento Assíncrono dos Binários Nativos (`TuneVaultApp.onCreate`):**
   * Disparar em `CoroutineScope(SupervisorJob() + dispatchers.io)` uma chamada silenciosa a `nativeBinaryInitializer.ensureInitialized()` logo na abertura do processo.
   * Como `NativeBinaryInitializer` já serializa a extração/verificação via `initMutex` + `@Volatile cachedEnv`, qualquer chamada concorrente vinda de `ShareReceiverActivity` apenas aguarda o `Mutex` já em progresso (zero risco de corrida na extração dos `.zip.so`, economizando `1,5s–3,5s` na primeira ação do usuário).
2. **Inspeção Progressiva em 2 Estágios para Vídeos Únicos (`Fast oEmbed` ~250 ms + Enriquecimento `yt-dlp`):**
   * **Proibido usar `--load-info-json` no download:** URLs assinadas de stream do YouTube (`googlevideo.com`) e manifestos SABR dependem do contexto fresco de `player_client`/IP e quebram com `--download-sections` ou seletores `-x` quando recicladas de um dump anterior.
   * **Estágio Rápido (`KtorYoutubeQuickPreviewClient` via `HttpClient(CIO)`):**
     * Consultar `https://www.youtube.com/oembed?url=<encodedCanonicalWatchUrl>&format=json` com timeout curto (`connect = 2.000 ms`, `request = 2.500 ms`).
     * Mapear `title`, `author_name` (`uploader`) e `thumbnail_url` para `VideoQuickPreview` -> `VideoInfo(..., isPartialPreview = true)`.
   * **Invariante de Fusão Monotônica no `DownloadConfigController`:**
     1. Consultar primeiro o `InspectionMetadataCache` em memória (`TTL = 10 min`, `LRU max = 50`): se existir `VideoInfo` completo (`!isPartialPreview`), aplicar em **`0 ms`** sem abrir rede nem Python!
     2. Caso contrário, disparar em paralelo `quickPreview` (Ktor) e `fullInspect` (`yt-dlp --dump-single-json`):
        * Se `quickPreview` terminar enquanto `state.videoInfo == null`: preencher imediatamente `videoInfo` (`isPartialPreview = true`) e manter `isRefiningMetadata = true` (`isInspecting = false` para destravar título real, capa e chip **`✨ Sugerir: Artista / Álbum`** em `~250 ms`!).
        * **Guarda Monotônica Estrita:** Se `fullInspect` terminar *antes* de `quickPreview`, o retorno tardio de `quickPreview` **jamais** pode sobrescrever um `VideoInfo` onde `isPartialPreview == false`!
        * Quando `fullInspect` concluir com sucesso: substituir por `VideoInfo` completo (`isPartialPreview = false`), popular `durationMs`, `availableHeights` e `chapters`, salvar no `InspectionMetadataCache` e ajustar `selectedVideoQuality` somente se `!userChangedVideoQuality`.
        * Se `fullInspect` falhar *após* `quickPreview` ter sucedido: **preservar** o `videoInfo` parcial (limpando `isRefiningMetadata = false` sem apagar título/capa/sugestão já exibidos), permitindo ao usuário baixar normalmente!
3. **Cancelamento Imediato de Processos Python de Inspeção Órfãos:**
   * **No início exato de `DownloadConfigController.enqueue()`** e ao fechar o sheet (`onDismissConfigSheet()` em single-pane / `ShareReceiverActivity` dismiss), cancelar imediatamente `inspectJob` e `inspectPlaylistJob`.
   * Como `YtDlpExtractorAdapter` intercepta `CancellationException` e invoca `engine.destroyProcessById(processId)`, o processo Python de inspeção morre instantaneamente, entregando 100% da CPU/RAM ao `DownloadWorker`.
4. **Cache Sticky do Último `player_client` Funcional (`WorkingPlayerClientCache`, `TTL = 30 min`) e Marcadores Expandidos:**
   * Expandir `RECOVERABLE_MARKERS` em `YtDlpExtractorAdapter` para cobrir também falhas de extrator defasado/desafio JS: `"nsig extraction failed"`, `"signature extraction failed"`, `"failed to extract any player response"`, `"unable to extract"`, `"http error 429"`, `"sign in to confirm"`, `"not a bot"`.
   * Manter em `YtDlpExtractorAdapter` um `WorkingPlayerClientCache` (`TTL = 30 min`, injetando `clock: () -> Long`):
     * Se `preferredClientOverride != null` (não expirado), a **1ª tentativa** de `fetchVideoInfo`, `fetchPlaylistInfo` e `download` já usa `preferredClientOverride` diretamente — evitando que as faixas `2..N` de uma playlist repitam falhas `HTTP 403` de `5s–8s` cada no cliente default!
     * Se uma tentativa usando `preferredClientOverride != null` falhar com erro recuperável, invalidar imediatamente o cache (`clear()`) e executar a escada completa (`default null -> auto-update OTA -> FALLBACK_CLIENTS_PRIMARY -> FALLBACK_CLIENTS_SECONDARY`).
     * Sempre que `FALLBACK_CLIENTS_PRIMARY` ou `FALLBACK_CLIENTS_SECONDARY` suceder, gravá-lo no `WorkingPlayerClientCache`; sempre que um OTA update instalar binário novo (`updated == true`), limpar o cache para revalidar o cliente default novo.
5. **Aceleração de Download de Fragmentos e Finalização SAF:**
   * Adicionar `--concurrent-fragments 4` em `YtDlpRequestBuilder.buildDownloadRequest` (acelera streams DASH/HLS fragmentados em `2x–3x` sem dependências extras; no-op seguro em streams contínuos).
   * Em `RunDownloadTaskUseCase.finalizeLibraryMedia`: pular `storageGateway.extractLocalMetadata(safEntry.documentUri)` quando `info != null && (result.durationMs > 0L || info.durationMs > 0L)` (elimina `300–900 ms` de Binder IPC do `MediaMetadataRetriever` sobre SAF por faixa quando o `.info.json` e a duração local já forneceram todos os metadados).
   * Em `DrainDownloadQueueUseCase`: reduzir `DEFAULT_INTER_TASK_DELAY_MS` para `650L` (o boot do processo + escrita SAF já impõe espaçamento natural `> 2s`) e aplicar o delay **apenas** após tarefas que efetivamente executaram chamada ao extrator (nunca após itens pulados/cancelados antes de iniciar).

---

## ADR-07: Pipeline de Fidelidade Máxima de Áudio — Seletores Anti-Degradação (`yt-dlp`), Escada FFmpeg *Lossless-First*, Tags Vorbis Stream-Level e Telemetria Zero-IPC (`Room v4`)

### Contexto e Diagnóstico das Causas-Raiz de Perda de Qualidade
Auditorias no pipeline de **Playlists**, **Álbum Completo** e **Fatias** revelaram 5 mecanismos silenciosos de degradação acústica que explicam por que arquivos baixados podiam soar abafados, metálicos ou com baixa faixa dinâmica:
1. **Teto Artificial do Padrão `M4A` (`128 kbps AAC` vs `Opus ~160 kbps VBR`):** Sem cookies de conta YouTube Premium, o melhor stream `ext=m4a` do YouTube é `itag 140` (`AAC-LC ~128 kbps`), enquanto o melhor áudio real do YouTube gratuito é **`itag 251` (`Opus ~140–160 kbps VBR, 48 kHz`)**, cuja qualidade perceptual equivale a `~192–256 kbps AAC/MP3`. Forçar `M4A` como padrão descartava sistematicamente o `Opus 251`.
2. **Armadilha de `48 kbps` (`itag 139` / HLS `233`) e Compressão Dinâmica (`-drc`):** O seletor legado `bestaudio[ext=m4a]/bestaudio/best` aceitava *qualquer* `ext=m4a`. Quando `itag 140` sofria bloqueio SABR/PO-Token, o filtro casava com **`itag 139` (`HE-AAC 48 kbps`, que também possui `ext=m4a`!)** ou variantes **`140-drc` / `251-drc`** (*Dynamic Range Compression* — som achatado) em vez de subir para o `Opus 251` limpo.
3. **Transcodificação Silenciosa em Qualidade Média (`--audio-quality 5` default) e Sticky Client Degradado:** Em `M4A` e `OPUS`, a ausência de `--audio-quality 0` fazia qualquer fallback de container acionar o `FFmpegExtractAudioPP` na qualidade default `5` do `yt-dlp` (lossy→lossy degradado). Além disso, clientes de contingência (`web_embedded` entregando apenas `itag 18` `96 kbps AAC`) podiam ser promovidos ao `WorkingPlayerClientCache`, contaminando as faixas seguintes de uma playlist.
4. **Bug Crítico nas Fatias — WebP Salvo como `.jpg` Disparando Re-encode Silencioso do Álbum Inteiro:** Em `AlbumSliceWorker.resolveOfflineCoverArt` e `FfmpegAudioSlicerAdapter.resolveCoverArtFile`, capas remotas (frequentemente `image/webp` do YouTube) eram gravadas com extensão fixa `.jpg`. O `FfmpegCommandBuilder` via `.jpg` e passava `-c:v copy`; o muxer MP4/M4A (`ipod`) falhava (`muxer does not support codec webp`), e `executeSliceWithFallback` pulava imediatamente para **`forceReencode = true`** (e mesmo na 3ª tentativa sem capa mantinha `forceReencode = true` em `aac 192k` / `mp3 -q:a 2`), re-comprimindo todas as faixas sem nenhum aviso!
5. **Tags Ogg/Opus Ignoradas em Nível de Stream e Ponto Cego de Telemetria:** No muxer Ogg/Opus do `FFmpeg`, tags residem no **stream de áudio (`0:a:0`)**, não no container global. Passar apenas `-metadata title=...` durante `-c copy` permitia que a tag original do stream (`title="Full Album Video"`) sobrevivesse nas fatias/playlists `.opus`. Por fim, o banco não registrava codec nem bitrate reais, impedindo auditar quais faixas estavam em `160k`, `128k`, `96k` ou `48k`.

### Decisão Obrigatória

#### Parte A — Extração `yt-dlp` de Fidelidade Nativa, Seletores Multi-Tier e Guarda de Sticky Client (`Sessão 20`)
1. **Evolução Retrocompatível de `AudioFormat` (`AUTO` como Novo Padrão):**
   * Definir `AudioFormat` em `domain/model/DomainEnums.kt`:
     * `AUTO(extension = "auto", label = "Melhor Nativo", shortHint = "Opus ~160k / AAC 128k • Sem re-encode", isExplicitTargetContainer = false)`
     * `OPUS(extension = "opus", label = "Opus", shortHint = "~160 kbps VBR • Alta eficiência")`
     * `M4A(extension = "m4a", label = "M4A / AAC", shortHint = "128 kbps AAC • Alta compatibilidade")`
     * `MP3(extension = "mp3", label = "MP3", shortHint = "VBR V0 (~245 kbps) • Convertido")`
     * Expor `AudioFormat.explicitFormats` (`OPUS`, `M4A`, `MP3`) para uso exclusivo no `SliceExportDialog` (onde `outputFormat == null` já representa `"Sem perda (Copy)"`, evitando duplicar chips equivalentes).
     * Em `FfmpegCommandBuilder.resolveOutputSpec(sourceFilePath, requestedFormat)`: tratar `requestedFormat == null || requestedFormat == AudioFormat.AUTO` na mesma ramificação *lossless* baseada na extensão do arquivo-fonte.
     * Alterar o fallback default (quando o usuário ainda não gravou preferência explícita no DataStore) para **`AudioFormat.AUTO`** em `UserPreferencesDataStore`, `UserPreferences`, `DownloadRequest`, `EnqueueDownloadParams`, `EnqueuePlaylistBatchParams`, `DownloadConfigState` e `SettingsUiState`. Qualquer preferência explícita já salva (`"M4A"`, `"OPUS"`, `"MP3"`) continua resolvida intacta.
2. **Matriz Determinística de Seletores Multi-Tier (`YtDlpRequestBuilder`) — Cuidado Crítico com HLS `abr == null`:**
   * **Armadilha proibida:** Em manifestos HLS (`web_safari` / `mweb`), o YouTube omite `BANDWIDTH` nas tags `#EXT-X-MEDIA:TYPE=AUDIO`, fazendo o `yt-dlp` preencher `abr = None` tanto para `itag 234` (`128 kbps AAC` de alta qualidade) quanto para `itag 233` (`48 kbps HE-AAC`). Portanto, usar **apenas** `[abr>=96]` descartaria indevidamente o `itag 234` (`128k HLS`) e cairia em `itag 18` (`96k`)!
   * **Solução Obrigatória (Seletores em Camadas com Filtro Explícito Anti-`139`/`233` e Anti-`-drc`):**
     * Definir constantes legíveis em `YtDlpRequestBuilder`:
       * `NO_LOW_OR_DRC = "[format_id!=139][format_id!*=139-][format_id!=233][format_id!*=233-][format_id!*=-drc]"`
     * **`AudioFormat.AUTO` (*Melhor Nativo — Zero Transcodificação*):**
       * `-f`: `"bestaudio[acodec=opus][abr>=96][format_id!*=-drc]/bestaudio[ext=m4a][abr>=96][format_id!*=-drc]/bestaudio[acodec=opus]$NO_LOW_OR_DRC/bestaudio[ext=m4a]$NO_LOW_OR_DRC/bestaudio$NO_LOW_OR_DRC/bestaudio/best"`
       * Pós-processamento: `-x`, `--audio-format`, `"best"`, `--audio-quality`, `"0"`. *(No `yt-dlp`, `--audio-format best` faz remux `-c:a copy` direto para `.opus` quando vier Opus ou `.m4a` quando vier AAC — **0% de re-encode lossy→lossy**!)*
     * **`AudioFormat.OPUS`:**
       * `-f`: mesmo seletor multi-tier de `AUTO` (prioriza Opus limpo `≥ 96k`, evitando `139`/`233`/`-drc`).
       * Pós-processamento: `-x`, `--audio-format`, `"opus"`, `--audio-quality`, `"0"`.
     * **`AudioFormat.M4A`:**
       * `-f`: `"bestaudio[ext=m4a][abr>=96][format_id!*=-drc]/bestaudio[ext=m4a]$NO_LOW_OR_DRC/bestaudio[acodec=opus][abr>=96][format_id!*=-drc]/bestaudio$NO_LOW_OR_DRC/bestaudio/best"` *(Pega `itag 140` DASH 128k ou `itag 234` HLS 128k nativos sem re-encode; se o YouTube só tiver `139` 48k em M4A, rejeita os 48k, baixa `Opus 251` 160k e converte na qualidade máxima `0`!)*
       * Pós-processamento: `-x`, `--audio-format`, `"m4a"`, `--audio-quality`, `"0"`.
     * **`AudioFormat.MP3`:**
       * `-f`: mesmo seletor multi-tier de `AUTO` (parte sempre do melhor stream limpo não-DRC `Opus 251` ou `AAC 140`).
       * Pós-processamento: `-x`, `--audio-format`, `"mp3"`, `--audio-quality`, `"0"`.
     * **`DownloadMode.VIDEO` (`configureVideoOptions`):**
       * `-f`: `"bestvideo[height<=$height][ext=mp4]+bestaudio[ext=m4a][abr>=96][format_id!*=-drc]/bestvideo[height<=$height][ext=mp4]+bestaudio[ext=m4a]$NO_LOW_OR_DRC/bestvideo[height<=$height]+bestaudio$NO_LOW_OR_DRC/bestvideo[height<=$height]+bestaudio/best[height<=$height]/best"`
     * **Regra para `--download-sections` (Recorte Rápido):** **Jamais** adicionar `--force-keyframes-at-cuts` em modos de áudio (`SINGLE_AUDIO`), garantindo que o recorte de trechos continue operando via stream copy rápido (`~20 ms` de granularidade de frame sem re-encode).
3. **Probe Local Zero-IPC de Codec e Bitrate (`YtDlpExtractorAdapter` + `YtDlpDtos`):**
   * Estender `YtDlpVideoInfoDto` (leitura do `.info.json` já gravado por `--write-info-json`) para capturar os campos opcionais do stream selecionado: `acodec: String? = null`, `abr: Double? = null`, `tbr: Double? = null`, `asr: Int? = null`, `@SerialName("format_id") val formatId: String? = null` (expondo-os em `VideoInfo` ou DTO interno de download).
   * Em `YtDlpExtractorAdapter`: substituir `extractDurationMs(downloadedFile)` por `probeLocalMediaFile(downloadedFile)` usando **a mesma instância única** de `MediaMetadataRetriever(downloadedFile.absolutePath)` (POSIX local, **zero SAF Binder IPC**) para ler simultaneamente `METADATA_KEY_DURATION` e `METADATA_KEY_BITRATE` (dividindo bits/s por `1_000` arredondado, aceitando apenas valores em `16..5_000 kbps`).
   * **Ordem de Resolução Determinística do `AudioStreamProbe` Final:**
     1. **`audioCodec` canônico (`OPUS`, `AAC`, `HE-AAC`, `MP3`, `FLAC`, `PCM`):**
        * Se a extensão final do arquivo baixado divergir do `acodec` do `.info.json` por conversão pós-download (ex.: `.mp3` final a partir de `opus`, ou `.m4a` final a partir de `opus`), derivar o codec final pela extensão (`mp3 -> "MP3"`, `m4a/aac -> "AAC"`, `opus/ogg -> "OPUS"`, `flac -> "FLAC"`, `wav -> "PCM"`) e marcar `wasReencoded = true`.
        * Caso contrário (`wasReencoded = false`), mapear `acodec` do `.info.json`: `mp4a.40.5` / `mp4a.40.29` (ou `formatId` `139`/`233`) -> `"HE-AAC"`; `mp4a*` / `aac*` -> `"AAC"`; `opus*` -> `"OPUS"`; `vorbis*` -> `"VORBIS"`; `mp3*` / `mp4a.69` / `mp4a.6B` -> `"MP3"`; fallback pela extensão final do arquivo.
     2. **`audioBitrateKbps`:**
        * Se `wasReencoded == true` ou `mediaType == MediaType.AUDIO`: priorizar `retrieverBitrateKbps` (mede o arquivo final real sem inflar pela capa embutida); se `null` e `!wasReencoded`, usar `info.abr` (ou `info.tbr` quando `vcodec == "none"`).
        * Se `mediaType == MediaType.VIDEO`: priorizar `info.abr` (pois `METADATA_KEY_BITRATE` em `.mp4` de vídeo retorna a soma `vídeo + áudio`!), nunca usando o bitrate total do container de vídeo como bitrate de áudio.
        * **Fallback Matemático Seguro (Anti-Inflação por Capa):** Somente quando `audioBitrateKbps` continuar `null`, `mediaType == MediaType.AUDIO`, `durationMs >= 1_000L` e a extensão pertencer a containers **sem stream de vídeo de capa** (`opus`, `ogg`, `wav`, `aac` — ou quando comprovadamente sem capa), calcular `((fileSizeBytes * 8L) / durationMs).toInt()` validado na faixa `16..5_000`.
4. **Guarda Anti-Envenenamento no `WorkingPlayerClientCache` e Log de Degradação:**
   * Quando um download concluir com qualidade classificada como **`AudioQualityTier.LOW`** (`audioBitrateKbps < 96` ou `audioCodec == "HE-AAC"` ou `sourceFormatId` contendo `139`, `233`, `18` ou `-drc`):
     1. **Não promover** o `clientsOverride` usado ao `WorkingPlayerClientCache` (e, se veio de um cliente sticky em cache, invalidá-lo com `clear()`), impedindo que um cliente restrito degrade as demais faixas de uma playlist!
     2. Registrar `DiagnosticSeverity.WARNING` no `DiagnosticLogger` (`category = DOWNLOAD_EXTRACTOR`, `operation = "download_low_quality_fallback"`) detalhando `codec`, `kbps`, `format_id` e `player_client` para auditoria transparente em *Ajustes*.

#### Parte B — Motor `FFmpeg` *Lossless-First*: Sniffer de Capa por *Magic Bytes*, Escada de 4 Estágios, Tags Stream-Level Opus e Guarda SAF (`Sessão 20`)
1. **Detecção Real de Imagem por *Magic Bytes* (`ImageFormatSniffer`):**
   * Criar utilitário puro na JVM (`data/media/ffmpeg/ImageFormatSniffer.kt`) que inspeciona os primeiros `12 bytes` de um `ByteArray` ou `File`:
     * `FF D8 FF` → `"jpg"`
     * `89 50 4E 47 0D 0A 1A 0A` → `"png"`
     * `52 49 46 46` (`"RIFF"`) em `0..3` + `57 45 42 50` (`"WEBP"`) em `8..11` → `"webp"`
     * Fallback → extensão da URL/caminho ou `"jpg"`.
   * Aplicar `ImageFormatSniffer` em `AlbumSliceWorker.resolveOfflineCoverArt`, `DownloadWorker.persistThumbnailIfAvailable` (se necessário) e `FfmpegAudioSlicerAdapter.resolveCoverArtFile` (inclusive quando `coverArtPath` já é um arquivo local em disco cujo conteúdo real seja WebP salvo anteriormente com sufixo `.jpg`!): `FfmpegCommandBuilder` deve decidir `-c:v copy` (apenas para `jpg`/`png` reais) vs `-c:v mjpeg` (para `webp` ou desconhecido) com base no formato real detectado, **eliminando na raiz a falha do muxer `ipod`/`mp3`**.
2. **Escada de Fallback *Lossless-First* em 4 Estágios (`FfmpegAudioSlicerAdapter.executeSliceWithFallback`):**
   * Quando `canCopyInitially == true`, é **proibido** pular para `forceReencode = true` antes de testar a cópia pura do áudio sem capa! A ordem estrita de execução deve ser:
     * **Estágio 1 (Ideal):** `forceReencode = false`, `coverArtPath = resolvedCover` *(áudio 100% original + capa embutida no container)*.
     * **Estágio 2 (Preservação Inegociável do Áudio — somente se `resolvedCover != null` e `supportsEmbeddedCoverStream`):** `forceReencode = false`, `coverArtPath = null` *(mantém `-c:a copy` 100% lossless descartando apenas o stream de vídeo da capa; registra `DiagnosticSeverity.WARNING` em `FFMPEG_PROCESSING` — a capa permanece visível normalmente no app e na notificação Media3 via `MediaItem.thumbnailPath`)*.
     * **Estágio 3 (Contingência de Pacotes Corrompidos):** `forceReencode = true`, `coverArtPath = resolvedCover` *(acionado apenas se o próprio demux/mux `-c:a copy` do áudio falhou; registra `DiagnosticSeverity.WARNING`)*.
     * **Estágio 4 (Último Recurso):** `forceReencode = true`, `coverArtPath = null` *(somente se Estágio 3 falhou e havia capa)*.
   * Quando `canCopyInitially == false` (usuário pediu conversão explícita, ex.: `.opus -> .mp3`): executa Estágio 3 → Estágio 4.
3. **Higiene de Timestamps, Perfis de Re-encode Transparentes e Tags Stream-Level Ogg/Opus (`FfmpegCommandBuilder`):**
   * Em `buildTrackSliceArgs`:
     * Quando `effectiveStreamCopy == true`, adicionar `-avoid_negative_ts`, `"make_zero"` antes do arquivo de saída (evita DTS/PTS negativos em fronteiras de corte `-ss`/`-to`).
     * Quando `effectiveStreamCopy == false` (re-encode explícito ou Estágio 3/4):
       * `"mp3"` → `-c:a libmp3lame -q:a 0` *(VBR V0 ~245 kbps, substituindo `-q:a 2`)*;
       * `"opus"`, `"ogg"` → `-c:a libopus -b:a 160k`;
       * `"m4a"` (e fallback AAC) → `-c:a aac -b:a 256k` *(substituindo `192k` para compensar perda geracional no encoder `lavc aac`)*.
   * **Tags Vorbis Stream-Level Obrigatórias para `.opus` e `.ogg`:**
     * Tanto em `buildTrackSliceArgs` (Fatias) quanto em `buildMetadataRemuxArgs` (Playlists com numeração/tags), sempre que a extensão de saída for `"opus"` ou `"ogg"`, emitir **além** de `-metadata <chave>=<valor>` também **`-metadata:s:a:0 <chave>=<valor>`** para `title`, `artist`, `album_artist`, `album` e `track`. Isso sobrescreve as tags herdadas do stream `0:a:0` do vídeo/álbum original sem apagar `METADATA_BLOCK_PICTURE` existente!
4. **Guarda Defensiva SAF contra Dupla Extensão `.opus.ogg` em OEMs (`SafStorageManager.copyLocalFileToSaf`):**
   * Em `MimeTypeMap` de algumas ROMs Android (Samsung/Xiaomi), `audio/opus` ou `audio/ogg` pode levar o `ExternalStorageProvider` a criar `"01 - Faixa.opus.ogg"`. Logo após gravar e fechar o `OutputStream` em `copyLocalFileToSaf`, se `createdDoc.name` divergir de `safeFileName` por sufixo duplicado (ex.: `safeFileName` termina em `.opus` e `createdDoc.name` termina em `.opus.ogg`), executar tentativa *best-effort* (`runCatching`) de `DocumentsContract.renameDocument(contentResolver, createdDoc.uri, safeFileName)` (atualizando `actualDocUri` e `actualFileName` caso retorne nova `Uri`), garantindo extensão `.opus` limpa sem jamais falhar a cópia caso o provedor recuse o rename.

#### Parte C — Classificação Psicoacústica Pura, Persistência `Room v4`, Auditoria Retroativa `O(1)`-Safe e Transparência na UI (`Sessão 21`)
1. **Classificador Puro de Fidelidade (`AudioQualityClassifier` em `domain/util/`):**
   * `domain/` 100% Kotlin puro, reconhecendo a eficiência superior do codec Opus frente a AAC-LC e MP3:
     * **`AudioQualityTier.LOW`:** `codec == "HE-AAC"` **ou** (`bitrateKbps != null && bitrateKbps < 96`).
     * **`AudioQualityTier.HIGH`:** `codec in setOf("FLAC", "PCM", "WAV", "ALAC")` **ou** (`codec == "OPUS" && bitrateKbps >= 128`) **ou** (`codec in setOf("AAC", "MP3", "VORBIS") && bitrateKbps >= 192`).
     * **`AudioQualityTier.STANDARD`:** `bitrateKbps != null && bitrateKbps >= 96` que não se enquadre em `HIGH` (ex.: `AAC 128 kbps` `itag 140`, `OPUS 100–127 kbps`, `MP3 128–191 kbps`).
     * **`AudioQualityTier.UNKNOWN`:** `codec == null && bitrateKbps == null`.
   * Formatação compacta padronizada (`formatBadge(codec, bitrateKbps, tier)`): ex.: `"OPUS 156k"`, `"AAC 128k"`, `"FLAC 920k"`, `"⚠️ HE-AAC 48k"` ou `"⚠️ AAC 64k"` quando `tier == LOW`.
2. **Migração Não-Destrutiva `Room v3 -> v4` (`MIGRATION_3_4`):**
   * Evoluir `TuneVaultDatabase` de `version = 3` (pós-Sessão 18) para `version = 4` (`exportSchema = true`, gerando `4.json`):
     ```sql
     ALTER TABLE `media_items` ADD COLUMN `audioCodec` TEXT;
     ALTER TABLE `media_items` ADD COLUMN `audioBitrateKbps` INTEGER;
     ```
   * Adicionar em `MediaItemDao`:
     * `suspend fun getItemsMissingAudioQuality(limit: Int): List<MediaItemEntity>` (`SELECT * FROM media_items WHERE isMissing = 0 AND audioBitrateKbps IS NULL AND audioCodec IS NULL ORDER BY createdAtEpochMs DESC LIMIT :limit`);
     * `suspend fun countItemsMissingAudioQuality(): Int` e `fun observeMissingAudioQualityCount(): Flow<Int>`;
     * `suspend fun updateAudioQuality(mediaId: Long, audioCodec: String?, audioBitrateKbps: Int?)`.
3. **Invariante Crítica de Eficiência SAF (Preservação Estrita do Fast-Path `< 300 ms` do `ADR-02`):**
   * **PROIBIDO** invocar `storageGateway.extractLocalMetadata` dentro do **Passo 2 (*Fast-Path Inalterados*)** de `LibraryAutoHealScanner.scanAndReconcile()`! Abrir `MediaMetadataRetriever` via SAF Binder IPC para centenas de músicas inalteradas degradaria a varredura de `< 300 ms` para dezenas de segundos e quebraria o contrato `metadataCallCount == 0` em `LibraryAutoHealScannerTest`.
   * **Estratégia Dual de População Sem Gargalo:**
     1. **Caminho Quente (0 ms extra):** Novos downloads (`RunDownloadTaskUseCase` via `DownloadResult.audioProbe`), novas fatias (`SliceAlbumUseCase` via `SlicedTrackOutput.audioProbe`) e arquivos inéditos descobertos no Passo 4 do `LibraryAutoHealScanner` (onde `extractLocalMetadata` já é chamado) gravam `audioCodec` e `audioBitrateKbps` imediatamente no `upsert`.
     2. **Auditoria Retroativa do Acervo Legado (`AuditLibraryAudioQualityUseCase` + Enriquecimento Lazy):**
        * Em `SafStorageManager.extractLocalMetadata(documentUri)`: aproveitar o `MediaMetadataRetriever` já aberto para extrair também `METADATA_KEY_BITRATE` (`kbps` em `16..5_000`) e `METADATA_KEY_MIMETYPE`, derivando `audioCodec` + fallback matemático seguro `((fileSizeBytes * 8L) / durationMs)` apenas para `.opus`/`.ogg`/`.wav`/`.aac` quando o retriever omitir bitrate em VBR. *(Importante: para arquivos `VIDEO`, onde `METADATA_KEY_BITRATE` retorna vídeo+áudio somados, gravar apenas `audioCodec` derivado ou `null` para `audioBitrateKbps` no fallback SAF, evitando exibir `2500 kbps` como se fosse áudio!)*
        * `AuditLibraryAudioQualityUseCase`: processa `getItemsMissingAudioQuality(limit)` item a item em `dispatchers.io`, emitindo progresso `Flow<AudioQualityAuditProgress>` (cooperativo com `ensureActive()` para cancelamento imediato), gravando `updateAudioQuality(...)` (ou marcando codec pelo container quando o bitrate não puder ser lido para não reprocessar infinitamente) e retornando `AudioQualityAuditReport`.
        * *Lazy Probe Unitário:* Quando o usuário iniciar a reprodução de um `MediaItem` (`AUDIO`) cujo `audioCodec == null && audioBitrateKbps == null` (ou abri-lo no `SlicingStudioViewModel`), disparar em background não-bloqueante a inspeção daquele único arquivo (`~25 ms`) atualizando o `Room` reativamente.
4. **Diretrizes de UI Adaptativa sem Poluição Visual (Phone `< 600dp` vs Tablet `≥ 840dp`):**
   * **`LibraryScreen` & `MediaItemRow`:**
     * Quando `tier` for `HIGH` ou `STANDARD`: incluir rótulo enxuto (`OPUS 156k`, `AAC 128k`) diretamente em `subtitleParts` (zero pills extras competindo com o título no celular).
     * Quando `tier == AudioQualityTier.LOW`: exibir `TuneVaultBadgePill` de alerta (`⚠️ 48 kbps` / `⚠️ HE-AAC`) e exibir na barra de filtros da Biblioteca o chip condicional **`⚠️ Baixa qualidade (N)`** (oculto quando `N == 0`), permitindo filtrar em 1 toque playlists, álbuns ou fatias antigos que sofreram fallback degradado.
   * **`ExpandedPlayerScreen` & `SlicingStudioScreen`:** Exibir badge técnico completo (`OPUS • 156 kbps` ou alerta `⚠️ Qualidade baixa • 48 kbps`) abaixo do artista/álbum no Player Expandido e no cabeçalho do arquivo-fonte aberto no Estúdio.
   * **`DownloadConfigSheetContent` & `SettingsScreen`:** Exibir `format.shortHint` abaixo do seletor de `AudioFormat` e adicionar em `SettingsScreen` o card compacto **"Qualidade e Auditoria de Áudio"** (mostrando quantos itens ainda não foram auditados, botão **"Auditar Acervo Existente"** com progresso e resumo `Alta/Padrão` vs `Baixa < 96 kbps`).
