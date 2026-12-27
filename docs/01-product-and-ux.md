# 01 — Especificação de Produto, Regras de Negócio e UI/UX

> **Propósito deste documento:** Fonte da verdade funcional e visual da aplicação para desenvolvedores e agentes de IA. Define **o que** o sistema faz, as regras de negócio de cada módulo e **como** a interface se adapta entre smartphones e tablets (Android 13 ao 16).

---

## 1. Visão Geral e Plataforma-Alvo

Aplicação Android pessoal, **Offline-First**, projetada para baixar vídeos e músicas do YouTube enquanto há conexão Wi-Fi, fatiar álbuns/compilações com precisão assistida por fontes oficiais e comunitárias, organizar mídias em pastas físicas reais e playlists lógicas, e reproduzir tudo offline sem depender de dados móveis.

### 1.1. Matriz de Compatibilidade de Dispositivos e SO

| Parâmetro               | Definição Técnica                                          | Justificativa Prática                                                                                                      |
| :---------------------- | :--------------------------------------------------------- | :------------------------------------------------------------------------------------------------------------------------- |
| **SDK Mínimo / Alvo**   | `minSdk = 29` (Android 10) / `targetSdk = 36` (Android 16) | Cobertura total e nativa para **Android 13** (Samsung M52), **Android 15** (Redmi Pad 11") e **Android 16**                |
| **Arquitetura Nativa**  | `arm64-v8a` (com alinhamento ELF de **16 KB**)             | Compatível com Snapdragon 778G (M52), Redmi Pad 11" e exigência de página de 16 KB do Android 15/16, mantendo o APK enxuto |
| **Orientação e Janela** | _Edge-to-Edge_ + Livre redimensionamento                   | Atende à obrigatoriedade do Android 15/16 de não travar orientação em telas grandes (`≥ 600dp`)                            |
| **Distribuição**        | APK pessoal (_Sideloading_ local / ADB)                    | Sem restrições da Play Store; auto-atualização interna do binário `yt-dlp` via rede                                        |

---

## 2. Módulos Funcionais e Regras de Negócio (RN)

### Módulo A — Captura e Download (Vídeo & Música)

- **RN-A01 (Pontos de Entrada — Firefox, Navegadores e Colagem Direta):** O usuário pode iniciar um download colando uma URL dentro do app **ou** usando o menu nativo **"Compartilhar"** do Android (`Intent.ACTION_SEND` com `text/plain`) diretamente a partir do **Firefox** (tanto pelo menu/barra de endereços do Firefox quanto pelo botão _Compartilhar_ de dentro da página web `m.youtube.com`), de outros navegadores ou do app do YouTube.
  - _Tipos de URL Aceitos:_ Links de vídeos/faixas únicas (`watch?v=`, `youtu.be/`, `/shorts/`, `/live/`, `/embed/`), **links diretos de playlists ou álbuns oficiais** (`youtube.com/playlist?list=PL...`, `list=OLAK5uy_...`, `music.youtube.com/playlist?list=...`) e **links de faixas abertas dentro de playlists** (`watch?v=ID&list=...`). Mixes automáticos e listas pessoais efêmeras (`list=RD*` em `/watch`, `WL`, `LL`, `LM`) continuam sendo descartados automaticamente.
  - _UX Rápida sem Sair do Firefox:_ Ao receber um compartilhamento externo, o app pode abrir um _Bottom Sheet_ translúcido rápido (`ShareReceiverActivity`) sobre o próprio navegador: o usuário escolhe modo/pasta, confirma o download em segundo plano e continua navegando na aba do Firefox imediatamente.
- **RN-A02 (Inspeção Prévia Progressiva de Baixa Latência):** Antes de baixar, o app consulta os metadados do link de forma **progressiva** (para vídeos únicos, exibe prévia instantânea em `~200–350 ms` via HTTP leve `oEmbed` com título, canal/artista, capa e sugestão de pasta `Artista/Álbum`, liberando confirmação imediata enquanto `yt-dlp` enriquece em background duração exata, resoluções e capítulos nativos; ao confirmar ou fechar o painel, qualquer inspeção Python ainda em voo é abortada imediatamente para não disputar CPU com o download) e apresenta 3 modos de ação para vídeos únicos — ou o fluxo automático de **Playlist / Álbum Multi-Faixa** quando aplicável:
  1. **Vídeo:** Escolha de resolução (ex: `1080p`, `720p`, `480p`, `360p`), mesclagem automática de vídeo + áudio limpo (bloqueando trilhas degradadas de 48 kbps e variantes `-drc`) em container `.mp4`/`.mkv`.
  2. **Música / Faixa Única:** Extração priorizando **fidelidade máxima sem re-encode (*Lossless Stream Extraction*)** através do formato padrão **`Melhor Nativo`** (baixa diretamente `Opus ~140–160 kbps VBR` em `.opus` ou `AAC 128 kbps` em `.m4a`, sem jamais transcodificar lossy→lossy e bloqueando streams de baixa taxa `48 kbps` `itag 139`/`233` e faixas com compressão dinâmica `-drc`), mantendo opções explícitas de `Opus`, `M4A/AAC` (protegido com `--audio-quality 0`) e `MP3 (VBR V0)`, embutindo metadados e capa. Inclui opção de **Recorte Rápido** (`início` e `fim`) via cópia de stream sem re-encodar o áudio.
  3. **Álbum / Compilação (Baixar & Fatiar):** Baixa o áudio completo na máxima qualidade nativa disponível (mesma proteção anti-48k/anti-DRC e zero transcodificação desnecessária) como arquivo-fonte temporário/bruto e encaminha para o **Estúdio de Fatiamento** (Módulo C).
  4. **Playlist / Álbum Multi-Faixa (Detecção Automática):** Acionado automaticamente em links `/playlist?list=...` ou por alternância rápida (**"Apenas esta faixa"** vs **"Playlist / Álbum completo"**) em links `watch?v=ID&list=...`:
     - Realiza inspeção leve em chamada única (`--flat-playlist`, sem resolver streams individuais), exibindo capa, título do álbum/playlist e artista/canal (editáveis para gravação de tags limpas), quantidade de faixas e duração total.
     - Exibe **checklist de faixas** (todas marcadas por padrão; vídeos privados/removidos ficam desabilitados e faixas cujo `sourceYoutubeId` já exista na biblioteca recebem o selo _"Já na biblioteca"_, desmarcadas por padrão e re-marcáveis manualmente).
     - Permite escolher entre **Música (Áudio)** ou **Vídeo** (ocultando _Álbum para Fatiar_ e _Recorte Rápido_), oferece **"Criar playlist local com o nome do álbum"** (cria **1 única playlist** no banco para o lote) e **"Numerar faixas (`01 - Título`…) e aplicar metadados de álbum"**.
  5. **Seleção Curada de Faixas de Áudio e Dublagens Multi-Idioma (Zero Download Cego):** Quando a inspeção de metadados de um vídeo único detectar **2 ou mais faixas de áudio/idiomas distintos** (ex.: áudio original + dublagens humanas, dublagens automáticas por IA ou faixa de áudio descritivo):
     - **Invisível para Vídeos Comuns (~95% dos casos):** Se o vídeo possuir apenas 1 faixa de áudio, nenhum controle extra aparece na tela (zero poluição visual tanto no app quanto no overlay rápido do Firefox).
     - **Curadoria Explícita pelo Usuário (Nunca Baixar Tudo Cegamente):** A faixa **`Original`** inicia pré-selecionada por padrão (`0 MB` extras). Jamais se baixa automaticamente todas as dublagens disponíveis (um vídeo popular pode ter 15+ idiomas); o usuário escolhe explicitamente quais idiomas deseja trazer para o dispositivo, com sinalização clara no chip quando uma trilha for **`(IA)`** (*Auto-dublado*) ou **`(Descritivo)`** e com o idioma **Português** posicionado logo ao lado do **Original** para acesso imediato. Em vídeos com muitos idiomas (`> 6`), exibe os principais + selecionados em destaque e agrupa o restante sob um chip expansível **`+N idiomas`** para não empurrar o botão *Baixar* para fora da tela em celulares.
     - **Comportamento por Modo:**
       - **Música (`SINGLE_AUDIO`) e Álbum (`ALBUM_TO_SLICE`):** Seleção única (*1 idioma por arquivo*) — tocar em outro idioma substitui a seleção atual em 1 toque.
       - **Vídeo (`VIDEO`):** Seleção múltipla controlada (`1..K` idiomas escolhidos, mantendo sempre no mínimo `1` marcado) — o usuário pode baixar **apenas 1 idioma** específico (ex.: só *Português*) **ou** marcar `2+` idiomas (ex.: *Original + Português*) para gerar um único vídeo **Multi-Áudio** (`.mp4`, com fallback automático `.mkv` se necessário) pronto para alternância offline no player (`RN-E05`).
- **RN-A03 (Destino Físico e Lógico no Download — Criação Diferida de Pastas):** Na confirmação do download (assim como na exportação do Estúdio de Fatiamento), o usuário escolhe:
  - **Pasta de destino via Seletor/Navegador Hierárquico (`FolderBrowser`):** exibe _breadcrumbs_ (`Pasta Geral › Banda › Álbum`), permite **entrar** em uma pasta existente (ex.: abrir a pasta da banda) e tocar em **`[+ Nova Pasta aqui]`** para definir a pasta do álbum dentro dela (sem exigir digitar `/`, mas mantendo suporte a caminhos compostos `Banda/Álbum`). Oferece ainda atalho de 1 toque **`✨ Sugerir: Artista / Álbum`** quando os metadados estiverem disponíveis (vídeo, playlist ou MusicBrainz) e menu rápido `⋮` para criar subpasta, renomear ou excluir pastas sem sair do fluxo;
  - **Criação Diferida (_Lazy/Virtual_) de Subpastas SAF:** Durante a configuração de Download e na exportação do Estúdio, novas pastas criadas ou sugeridas ficam apenas **preparadas em memória (_staged_)** — **nenhum diretório físico é criado no disco antes da hora**. A pasta real só é criada no SAF no final do processo, no momento exato de gravar o arquivo concluído (`copyLocalFileToSaf`), evitando pastas vazias órfãs caso o usuário erre a digitação, feche o painel ou cancele o download. Pastas virtuais ainda não materializadas podem ser renomeadas/excluídas instantaneamente dentro do seletor. *(Na aba `Pastas` da Biblioteca, a criação continua física e imediata.)*
  - **Vínculo opcional a Playlist:** Adicionar automaticamente o item (ou as faixas geradas no lote) a uma playlist existente ou criar uma nova playlist com o nome do álbum/vídeo.
- **RN-A04 (Fila Serial Resiliente e Reconfiguração de Cancelados):**
  - **Execução Serial (`1 download ativo por vez`):** Downloads rodam em fila sequencial persistida em segundo plano com notificação de progresso (cancelar, retomar em falhas de rede), respeitando os tipos de _Foreground Service_ do Android 13–16 (`dataSync` / `mediaProcessing`). A execução serial preserva a ordem exata das faixas na playlist local, evita picos de RAM/CPU e reduz bloqueios `HTTP 429/403` do YouTube.
  - **Agrupamento de Lotes, Falha Isolada e Diagnóstico Visível:** Tarefas originadas de uma mesma playlist aparecem agrupadas na fila em um card expansível (`X/N concluídas`, _"Cancelar lote"_ e _"Tentar falhas novamente"_). Se uma faixa falhar (ex.: bloqueio regional ou `HTTP 403`), apenas ela é marcada como `Falhou` e o restante do lote prossegue normalmente. Mesmo com o card de lote **recolhido**, qualquer falha exibe imediatamente um resumo legível do erro e ação **`Ver diagnóstico`** (abrindo o detalhe técnico completo sem truncamento em 1 linha, com cópia em 1 toque).
  - **Reconfiguração Rápida de Downloads Cancelados:** Tocar em um card `Cancelado` (ou na ação explícita **`✏️ Editar e baixar`** em itens/lotes cancelados) reabre o painel de configuração com o link original preenchido (`sourcePlaylistUrl` ou `youtubeUrl`), restaura os parâmetros anteriores (modo, pasta — inclusive virtual —, playlist, qualidade/formato e recorte) e **inicia a análise automaticamente** para rápida correção (ex.: erro de digitação no nome da pasta). Ao confirmar o novo envio, o registro `Cancelado` anterior é removido automaticamente da fila.
- **RN-A05 (Cache Automático de Descrição e Capítulos Nativos):** Em **todo** download (vídeo, música ou podcast), o app salva automaticamente no banco local o texto bruto da `description` do YouTube (~2–5 KB) e, se existirem `chapters` nativos, já registra o índice clicável do arquivo sem exigir ação manual. Isso permite extrair minutagens da descrição mesmo **100% offline** na rua.

---

### Módulo B — Motor de Descoberta de Minutagens (Tracklist Discovery)

Para álbuns completos, shows (_setlists_) e coletâneas em um único vídeo, o app oferece 4 fontes para popular automaticamente a lista de faixas e tempos:

- **RN-B01 (Fonte 1 — Capítulos e Descrição do YouTube):**
  - Se o vídeo possuir `chapters` nativos nos metadados, eles são carregados imediatamente como sugestão padrão.
  - Caso contrário (ou sob escolha do usuário), o _Timestamp Parser_ analisa a `description` do vídeo reconhecendo formatos variados (`00:00`, `0:00:00`, `[03:45]`, `01. Faixa - 03:45`, `03:45 Faixa`).
- **RN-B02 (Fonte 2 — Top Comentários e Comentário Fixado):**
  - Sob comando do usuário (_"Buscar nos Comentários"_), o app consulta apenas o comentário fixado + os ~25–30 comentários mais relevantes do vídeo (evitando download lento de milhares de comentários).
  - Filtra apenas comentários que contenham **2 ou mais timestamps válidos em ordem crescente**, exibindo quem comentou e quantas faixas foram detectadas para importação em 1 toque.
- **RN-B03 (Fonte 3 — Base Oficial MusicBrainz + Cover Art Archive — Geração por Sequência + Duração):**
  - **Premissa de Domínio:** A base do MusicBrainz fornece **sequência de faixas (`position`) + duração individual (`length` em ms)**, e **não** timestamps prontos do áudio corrido do YouTube (que frequentemente inclui vinheta inicial, pausas extras entre faixas, silêncio de virada de vinil ou pequenas diferenças de velocidade).
  - **Etapa 1 (Busca Leve em 1 Requisição):** Pesquisa por `Artista` e `Álbum` (pré-preenchidos a partir do título do vídeo e editáveis), listando as edições oficiais (_Releases_: ano, país, mídia CD/Digital/Vinil, quantidade de faixas e capa quadrada do Cover Art Archive) sem pré-carregar todas as tracklists antes da escolha.
  - **Etapa 2 (Inspeção por Disco, Tolerância a 1 Duração Ausente e Diagnóstico `Δ Duração`):**
    - Filtra automaticamente mídias e faixas não-áudio de edições combo (ex.: `DVD`, `DVD-Video`, `Blu-ray`, `CD-ROM`, `VCD`, `data-track` ou `recording.video == true`).
    - Em edições **Multi-Disco de áudio** (ex.: `2xCD Deluxe`, `2xVinyl`), apresenta opções de escopo no diálogo (**`Disco 1`**, **`Disco 2`**, ..., **`Todos os discos`**) exibindo a duração total de cada opção frente ao áudio local e destacando automaticamente (`★ Melhor encaixe`) a opção com menor divergência `|somaMB - audioDurationMs|`.
    - **Inferência de 1 faixa sem duração:** Se faltar `length` em **apenas 1 faixa** (especialmente a última) e a duração real do áudio local for conhecida e suficiente (`audioDurationMs > somaConhecidas + duraçãoMínima`), o app infere a duração restante por diferença, marca a faixa como **estimada (`~`)** e permite a importação com aviso claro, rejeitando apenas edições com 2+ faixas sem duração (ou sem áudio local de referência).
    - Exibe o comparativo `Áudio local vs Soma MusicBrainz (Δ)` e oferece aplicar a **capa quadrada oficial do álbum** em substituição à miniatura 16:9 do YouTube.
  - Trata automaticamente respostas `HTTP 503`/`429` com retry/backoff transparente e diagnóstico claro (`global` vs `per-ip`/CGNAT).
- **RN-B04 (Fonte 4 — Colagem Livre / Edição Manual):**
  - Permite colar texto copiado de qualquer fonte externa (Wikipedia, Discogs, Setlist.fm) aplicando o mesmo _Timestamp Parser_, além de adicionar, remover, unir ou dividir faixas manualmente.

---

### Módulo C — Estúdio de Fatiamento e Pré-Escuta (Audio Slicing Studio)

Ambiente para validar e ajustar cirurgicamente as minutagens contra o áudio real do vídeo antes de gerar os arquivos recortados.

- **RN-C01 (Pré-Escuta Local com Latência Zero):** O arquivo-fonte baixado (ou qualquer arquivo local já salvo na biblioteca) é carregado no player local (`ExoPlayer`), garantindo busca (_seek_) instantânea com precisão de milissegundos.
- **RN-C02 (Teste Rápido de Transição e Fronteiras):**
  - Cada faixa possui ações de audição rápida: **"Ouvir Início"** (primeiros 4s da faixa), **"Ouvir Fim"** (últimos 4s da faixa) e **"Testar Transição (`⇄`)"** entre a Faixa `i` e a Faixa `i+1`.
  - O _Testar Transição_ toca os **últimos 3 segundos da Faixa `i`** e salta imediatamente para os **primeiros 4 segundos da Faixa `i+1`** (pulando o intervalo descartado entre elas), permitindo validar se há corte brusco de música ou sobra da faixa vizinha.
- **RN-C03 (Início e Fim Desvinculados — Remoção de Silêncios/Vinhetas):**
  - Cada faixa `i` possui `startMs` e `endMs` próprios (`0 <= startMs < endMs <= totalDurationMs`).
  - É permitido haver um **hiato (_gap_)** entre `endMs` da Faixa `i` e `startMs` da Faixa `i+1` — esse intervalo intermediário (silêncio longo, chiado, aplausos ou fala) é simplesmente descartado na exportação.
- **RN-C04 (Offset em Cascata, Ancoragem no Cursor e Calibração de Sequência + Duração):**
  - Botões de ajuste rápido (`-1.0s`, `-0.1s`, `+0.1s`, `+1.0s` + edição direta) contam com a chave **"Propagar para faixas seguintes"**.
  - Quando ativa ao ajustar a Faixa `k` em `Δt` (ex: `+3.5s` porque o vídeo tem uma vinheta inicial), todas as faixas da `k` até a última (`N`) são deslocadas em `Δt`, preservando intactas as faixas `1 .. k-1` já auditadas.
  - **Auto-ativação e Proteção de EOF para Fontes de Duração (`MUSICBRAINZ`):**
    - Ao importar uma tracklist gerada por durações (`MUSICBRAINZ`), a chave **"Propagar em Cascata"** é ativada automaticamente (`true`) para que o ajuste do início da Faixa 1 desloque o álbum inteiro em vez de encurtar a faixa.
    - A duração total da timeline **nunca** é esticada artificialmente além da duração real do arquivo de áudio local (`audioDurationMs`): caso a soma oficial exceda o áudio real, as faixas são encaixadas proporcionalmente dentro de `[0, audioDurationMs]` (preservando `referenceDurationMs` oficial de cada faixa) com alerta explícito de excesso (`⚠️ Soma oficial excede o áudio em +Xs`).
  - **Ancoragem Rápida no Cursor (`📍 Início aqui`):** Cada faixa oferece ação de 1 toque para definir seu `startMs` exatamente na posição atual do player de pré-escuta (`playheadMs`), respeitando a propagação em cascata para reancorar rapidamente o restante do álbum durante a audição.
  - **Barra/Painel de Calibração MusicBrainz no Estúdio:** Quando a origem ativa possuir durações de referência (`MUSICBRAINZ`), exibe resumo `Áudio: MM:SS vs Oficial: MM:SS (Δ)` e ações rápidas de recalibração em lote (reversíveis via `Desfazer`):
    1. **Offset Inicial + Pausa Padrão entre Faixas (`introOffset` + `interTrackGap`):** recalcula as minutagens somando as durações oficiais com o atraso inicial e o intervalo fixo entre músicas;
    2. **Ajuste Proporcional ao Áudio (_Scale/Fit to Audio_):** redistribui proporcionalmente as durações oficiais sobre a janela útil do áudio (ideal para rips de vinil/fita/PAL com `1%–4%` de variação de velocidade).
- **RN-C05 (Encaixe Assistido em Silêncios — _Auto-Snap_ Direto e Sequencial Guiado por Durações):**
  - Ação opcional _"Alinhar aos silêncios"_: executa detecção local de silêncio via `FFmpeg` (`silencedetect`), preserva decaimento natural (`+150ms`) e ataque (`-100ms`), e possui botão **"Desfazer"** imediato.
  - Opera automaticamente no modo ideal conforme a natureza da tracklist:
    - **Modo Direto (timestamps absolutos — YT Capítulos/Descrição/Comentários/Manual):** ajusta cada fronteira independentemente dentro de `±5s`.
    - **Modo Sequencial Guiado por Durações (*Duration-Guided Anchored Snap* — `MUSICBRAINZ`):** ancora o início real da Faixa 1, prevê o fim de cada Faixa `i` como `inícioReal[i] + duraçãoOficial[i]`, encaixa no vale de silêncio local (janela ampliada, ex.: `±12s`) e usa o início real resultante da Faixa `i+1` como nova âncora para a faixa seguinte — eliminando o erro acumulado (*cumulative drift*) ao longo do álbum e mantendo transições contínuas (*gapless*) intactas quando não há silêncio entre duas músicas.
- **RN-C06 (Exportação *Lossless-First*, Proteção contra Re-encode por Capa e Metadados Stream-Level):**
  - Ao confirmar **"Fatiar e Salvar"**, o motor corta todas as faixas em lote priorizando estritamente `-c:a copy` (zero perda geracional e alta velocidade).
  - **Isolamento de Falhas de Capa:** Se o embutimento do stream de capa no container falhar (ex.: miniatura WebP ou incompatibilidade do muxer), o motor faz fallback para **`-c:a copy` sem stream de vídeo embutido** (preservando 100% da qualidade original do áudio e mantendo a capa visível no app/notificação via `thumbnailPath` local), recorrendo a re-encode de áudio (`MP3 VBR V0`, `AAC 256 kbps` ou `Opus 160 kbps`) **exclusivamente** quando o usuário solicitar conversão explícita de formato ou quando os pacotes brutos de origem impedirem cópia direta.
  - Grava tags completas (`Title`, `Artist`, `Album`, `TrackNumber`, `CoverArt` — incluindo comentários Vorbis em nível de stream para `.opus`/`.ogg`, evitando que o título do álbum completo sobrescreva o nome das faixas), indexa no banco com codec/bitrate reais e oferece excluir o arquivo bruto original.
- **RN-C07 (Edição Manual Atômica de Faixas/Tópicos e Inserção sem Clamp Silencioso):**
  - Ao tocar em **Editar (`✏️`)** ou diretamente no timestamp de um card de faixa (`SegmentEditorDialog`), o usuário pode alterar título, `Início` e `Fim` de forma **atômica** (incluindo deslocar a faixa inteira para frente/trás mesmo quando `novoInício >= fimAntigo` ou `novoFim <= inícioAntigo`, e aceitando vírgula ou ponto decimal como `01:23,5` / `01:23.5`), além de contar com atalhos rápidos **`📍 Usar cursor`** para preencher `Início` ou `Fim` com a posição atual da pré-escuta.
  - O diálogo exibe o contexto das fronteiras vizinhas (fim da faixa anterior, início da próxima faixa e duração do áudio) e uma chave explícita **"Propagar fim para faixas seguintes"** (inicializada pelo estado atual de *Propagar em Cascata*):
    1. **Sem Cascata (Ajuste Adjacente — padrão para edições pontuais):** se o novo `Início` avançar sobre o fim da faixa anterior ou o novo `Fim` avançar sobre o início da próxima faixa, a fronteira compartilhada da faixa adjacente é ajustada automaticamente (respeitando duração mínima da faixa vizinha); quando o usuário encurta a faixa, o hiato resultante é preservado (`RN-C03`).
    2. **Com Cascata ativa:** desloca todas as faixas seguintes (`i + 1 .. N`) pelo mesmo delta aplicado ao `Fim` (preservando os hiatos/durações subsequentes), ajustando a fronteira anterior apenas se o `Início` recuar sobre a faixa `i - 1`.
  - **Zero falhas silenciosas:** se a edição invadir completamente uma faixa vizinha, ficar menor que a duração mínima (`0.1s`) ou ultrapassar o fim do áudio sem espaço para propagar, o diálogo **permanece aberto** exibindo o erro exato em vermelho (nunca fecha fingindo ter salvo). Da mesma forma, ao clicar em botões de ajuste rápido (`-1s`, `-.1s`, `+.1s`, `+1s`) nos cards sem cascata e encostar no limite da faixa vizinha, o app exibe um aviso breve orientando a ativar *Propagar em Cascata* ou usar *Editar*.
  - **Inserção manual de nova faixa (`+ Faixa`):** valida colisões contra faixas existentes, insere na posição cronológica correta preservando IDs e `referenceDurationMs` das demais faixas e exibe erro explícito no diálogo em caso de sobreposição (nunca descarta nem trunca silenciosamente).

---

### Módulo D — Sistema de Pastas Reais (SAF), Playlists e Auto-Healing

- **RN-D01 (Pasta Pública Acessível pelo Sistema):**
  - No primeiro uso, o usuário escolhe uma **Pasta Raiz Pública** via _Storage Access Framework_ (ex: `Music/TuneVault`), nunca ficando preso em `Android/data` (que é bloqueada pelos gerenciadores nativos no Android 13–16). O usuário também pode vincular pastas externas adicionais como "Pastas Monitoradas".
- **RN-D02 (Pasta Geral, Subpastas e Gestão Completa de Pastas):**
  - Arquivos salvos sem subpasta ficam na **Pasta Geral** (raiz).
  - Subpastas criadas no app (suportando múltiplos níveis, ex.: `Ambient/Open Archive/Live Session`) são diretórios reais no armazenamento do dispositivo.
  - Tanto na aba _Pastas_ da Biblioteca quanto no Seletor Hierárquico (`RN-A03`), o usuário conta com _breadcrumbs_ (`Pasta Geral › Banda › Álbum`) e menu `⋮` em cada subpasta para:
    - **`+ Criar subpasta aqui`:** cria diretamente no nível aberto (sem exigir digitar `/`);
    - **`✏️ Renomear`:** renomeia o diretório real no SAF preservando **100% das Playlists e Capítulos** (via reconciliação/_Auto-Healing_) e atualizando rascunhos/tarefas pendentes;
    - **`🗑️ Excluir` (com proteção contra perda acidental):**
      - **Pasta vazia:** confirmação rápida em 1 toque e remoção imediata do diretório SAF.
      - **Pasta com arquivos ou subpastas:** alerta explícito exibindo a contagem real (_"X arquivos e Y subpastas"_), permitindo escolher entre **"Mover conteúdo para a pasta pai e excluir apenas a pasta"** (preservando mídias, playlists e capítulos) ou **"Excluir pasta e todo o conteúdo"**.
  - A **Pasta Geral** (raiz SAF) é protegida contra renomeação e exclusão.
- **RN-D03 (Playlists Lógicas Independentes):**
  - Playlists vivem no banco de dados local (`Room`), podendo combinar mídias da Pasta Geral e de quaisquer Subpastas, com ordenação manual (_drag-and-drop_), adição/remoção sem duplicar nem apagar o arquivo físico.
- **RN-D04 (Reconciliação Automática de Referências — _Auto-Healing_):**
  - Todo arquivo registrado armazena uma **Impressão Digital Rápida (_Content Fingerprint_)**: `tamanho exato em bytes + hash parcial (primeiros 64 KB + últimos 64 KB)`.
  - Se o usuário usar o gerenciador de arquivos nativo do Samsung/Xiaomi ou o PC via USB para **recortar, mover para outra subpasta ou renomear arquivos**, o _Scanner de Biblioteca_ (acionado ao abrir o app, manualmente em 1 toque ou ao detectar caminho ausente) localiza o arquivo no novo endereço pelo _Content Fingerprint_ e **atualiza o caminho no banco preservando 100% das Playlists e metadados**.
  - Arquivos de áudio/vídeo novos colocados manualmente pelo usuário dentro da pasta do app também são indexados automaticamente.

---

### Módulo E — Player Offline Unificado (Áudio & Vídeo)

- **RN-E01 (Escopos de Reprodução Obrigatórios):**
  1. **Tocar Tudo:** Reproduz todo o acervo baixado pelo app (com filtro rápido: _Tudo_, _Só Músicas_ ou _Só Vídeos_, em ordem ou _Shuffle_).
  2. **Tocar Pasta / Subpasta Isoladamente:** Permite tocar **apenas a Pasta Geral**, **apenas uma Subpasta específica** (sem misturar com o resto), ou **Subpasta incluindo suas subpastas filhas**.
  3. **Tocar Playlist Isoladamente:** Reproduz exclusivamente a sequência da playlist selecionada.
- **RN-E02 (Experiência Background e Vídeo-como-Áudio):**
  - Reprodução contínua com tela desligada via `MediaSessionService`, exibindo capa, barra de progresso e botões na tela de bloqueio/notificação e fones Bluetooth.
  - **Áudio em Background para Vídeos:** Vídeos musicais, shows ou aulas continuam reproduzindo o áudio normalmente quando o usuário bloqueia a tela ou minimiza o app (com suporte opcional a _Picture-in-Picture_ quando quiser manter o vídeo flutuando).
- **RN-E03 (Controles Essenciais de Player):** Fila dinâmica (_"Tocar a seguir"_, _"Adicionar à fila"_, reordenar fila), _Shuffle_, _Repeat_ (Desligado / Lista / Uma mídia), velocidade (`0.5x`–`2.0x`), _Sleep Timer_, busca rápida dentro da biblioteca offline e **retomada automática de posição** para podcasts/vídeos longos.
- **RN-E04 (Índice Clicável de Tópicos/Capítulos e Marcadores no Player):**
  - Além de fatiar álbuns em vários arquivos, qualquer mídia longa mantida como **arquivo único** (podcasts, aulas, palestras, shows completos) pode ter um **Índice Clicável de Tópicos/Capítulos** armazenado apenas no banco de dados (zero espaço extra e zero reprocessamento de arquivo).
  - **Como popular o Índice:** (1) Automaticamente via `chapters` nativos no download; (2) Em 1 toque via _"Extrair da Descrição"_ (funciona offline usando a descrição cacheada em `RN-A05`) ou _"Importar de Comentários"_ (quando online), reutilizando o mesmo motor do Módulo B; (3) Manualmente pelo botão **`[+ Marcar momento atual]`**, que captura o segundo exato que está tocando para o usuário nomear na hora ou depois.
  - **Interação e Gestão:** Tocar em um tópico salta instantaneamente (`seek`) para aquela minutagem; o tópico em execução fica destacado na lista e na barra de progresso. Cada item permite **Editar (`✏️` título e tempo)** e **Excluir (`🗑️`)** individualmente.
  - **Não poluição das listas:** Na lista da Biblioteca/Playlists, os tópicos **não** expandem a lista principal; exibe-se apenas um selo discreto (ex: `📑 8 tópicos`) ao lado da duração. Toda a navegação e edição do índice vive em uma aba dedicada dentro do **Player Expandido**.
- **RN-E05 (Alternância Offline de Faixa de Áudio / Dublagem em Tempo Real):**
  - Sempre que a mídia local em reprodução contiver **2 ou mais trilhas de áudio embutidas** no container (seja um vídeo multi-áudio baixado pelo TuneVault em `RN-A02.5` ou qualquer arquivo `.mp4`/`.mkv` *Dual-Audio* copiado manualmente para a pasta SAF), o **Player Expandido** exibe automaticamente um botão compacto de idioma (`🌐` + código/rótulo curto da faixa ativa, ex.: `PT-BR`, `EN`) na barra de controles secundários (permanecendo totalmente oculto em mídias de faixa única).
  - Tocar no botão abre a folha **`Faixa de áudio`**, listando cada trilha com nome amigável em português (convertendo códigos ISO/BCP-47 como `por`/`pt-BR` e ignorando rótulos técnicos inúteis de container como `"SoundHandler"`), codec/canais quando disponíveis e marcação da faixa em uso.
  - A troca ocorre **em tempo real e sem reiniciar a posição do vídeo (`positionMs` intacto)**, funcionando tanto com vídeo visível na tela quanto em reprodução com tela bloqueada/background, sem contaminar o próximo item da fila de reprodução.

---

### Módulo F — Manutenção Offline/Online e Observabilidade

- **RN-F01 (Auto-Update do Extrator):** Botão em _Ajustes_ para atualizar o binário interno do `yt-dlp` via Wi-Fi sem precisar recompilar o APK quando o YouTube mudar sua API interna.
- **RN-F02 (Diagnóstico de Armazenamento):** Botão _"Escanear e Reconciliar Agora"_ exibindo resumo claro (ex: `3 novos importados, 5 movidos e reconciliados nas playlists, 0 ausentes`).
- **RN-F03 (Registro Persistente de Erros e Diagnóstico Técnico):** O app mantém localmente um histórico circular limitado (últimos `200` eventos em *ring-buffer* no banco local) registrando falhas e alertas relevantes de extração/inspeção do YouTube (`yt-dlp`), pós-processamento `FFmpeg`, escrita/permissão `SAF`, varredura de biblioteca e consultas `MusicBrainz`.
  - Cada registro preserva data/hora, categoria, operação/estágio tentado (ex.: qual `player_client` falhou), URL ou caminho relativo, título/lote associado, versão instalada do `yt-dlp` e **saída técnica completa (`stderr`/exceção)** sem truncar o final do erro.
  - Em _Ajustes_ (e diretamente a partir de qualquer item/lote com falha na fila de Downloads), o usuário pode filtrar por categoria, inspecionar o erro completo, **copiar o relatório de diagnóstico** para a área de transferência em 1 toque e limpar o histórico quando desejar.
- **RN-F04 (Transparência de Fidelidade e Auditoria de Qualidade de Áudio do Acervo):**
  - Todo item baixado (faixa avulsa, playlist, vídeo ou álbum completo), fatiado no Estúdio ou importado via varredura registra seu **codec real** (`OPUS`, `AAC`, `HE-AAC`, `MP3`, `FLAC`, `PCM`) e **bitrate efetivo em kbps** (ex.: `OPUS • 156 kbps`, `AAC • 128 kbps`).
  - **Sinalização Discreta sem Poluição Visual:** Faixas com qualidade normal/alta exibem o rótulo técnico compacto no subtítulo/player (`OPUS 156k`, `AAC 128k`); faixas degradadas (`< 96 kbps` ou `HE-AAC` de baixa taxa, como antigos downloads que caíram em `itag 139` `48 kbps` ou `itag 18` `96 kbps`) recebem destaque visual de alerta (`⚠️ 48 kbps`) e habilitam um chip de filtro rápido **`⚠️ Baixa qualidade`** na Biblioteca para fácil localização e eventual re-download.
  - **Auditoria Retroativa do Acervo Existente:** Em _Ajustes_, o usuário dispõe da ação **"Auditar Qualidade do Acervo"** para inspecionar em segundo plano arquivos legados já baixados antes da telemetria existir (sem degradar a velocidade `O(1)` do *Auto-Healing* normal), apresentando um resumo claro (`Alta/Padrão` vs `Baixa qualidade < 96 kbps`).

---

## 3. Design de UI e UX Adaptativa (Phone vs. Tablet 11")

A interface utiliza **Material 3 Adaptive (Jetpack Compose)** com tema escuro/claro dinâmico (_Material You_ no Android 13–16), priorizando operação com uma mão no celular e aproveitamento de duas colunas no tablet.

### 3.1. Arquitetura de Navegação (4 Destinos Principais + Mini-Player)

1. **Biblioteca:** Acervo offline dividido em 3 filtros/abas superiores: **`Tudo`** | **`Pastas`** | **`Playlists`** (+ busca local instantânea e chips `Todos / Áudio / Vídeo`).
2. **Baixar:** Campo de link (com botão _Colar da Área de Transferência_), pré-visualização do vídeo/álbum e fila de downloads ativos/concluídos.
3. **Estúdio:** Projetos de fatiamento pendentes ou abertura de qualquer áudio longo já baixado para recortar em faixas.
4. **Ajustes:** Pasta raiz SAF, pastas monitoradas, botão de reconciliação, padrões de qualidade e atualização do `yt-dlp`.

- **Mini-Player Persistente:** Sempre visível acima da barra inferior (no celular) ou fixo no rodapé/painel lateral (no tablet) quando há mídia ativa; deslizar ou tocar expande o **Player Completo** (com vídeo embutido quando a mídia atual for vídeo).

---

### 3.2. Wireframe Estrutural — Smartphone (`Compact < 600dp` — Ex: Samsung M52 em Retrato)

```text
+------------------------------------------+
|  Biblioteca                     [🔍] [⟳] |
|  ( Tudo )   [ Pastas ]   [ Playlists ]   |
|  Chips: [Todos] [🎵 Músicas] [🎬 Vídeos] |
+------------------------------------------+
|  📁 Pasta Geral (14 itens)          [▶]  |
|  📁 Ambient / Open Archive (2 sets) [▶]  |
|  📁 Shows Ao Vivo (4 vídeos)        [▶]  |
|  📁 Podcasts & Aulas (9 itens)      [▶]  |
|                                    [+]   |
|                                          |
+------------------------------------------+
| [Capa] Nocturne - Open Archive [⏮][⏸][⏭] |  <-- Mini-Player persistente
+------------------------------------------+
|  [📚 Bibl.] [⬇ Baixar] [✂ Estúdio] [⚙]   |  <-- NavigationBar inferior
+------------------------------------------+
```

- **Botão `[▶]` direto em cada Pasta e Playlist:** Permite iniciar a reprodução isolada daquela subpasta ou playlist com 1 único toque, sem nem precisar entrar nela.

---

### 3.3. Wireframe Estrutural — Tablet 11" (`Expanded ≥ 840dp` — Ex: Redmi Pad 11" em Paisagem)

No tablet (Android 15/16), a `NavigationBar` inferior transforma-se automaticamente em **`NavigationRail`** à esquerda e as telas principais adotam layout **Two-Pane (Lista + Detalhe)**:

#### A) Tela de Biblioteca + Player no Tablet:

```text
+------+-------------------------------+------------------------------------+
|      | Biblioteca          [🔍] [⟳]  | 📁 Ambient / Open Archive / Live   |
| [📚] | [Tudo] [Pastas*] [Playlists]  | [▶ Tocar Pasta] [🔀 Aleatório]     |
| Bibl.|-------------------------------|------------------------------------|
|      | 📁 Pasta Geral           (14) | 01. Opening Theme            01:08 |
| [⬇]  | 📂 Ambient                    | 02. Horizon                  02:49 |
| Baix.|   ┣ 📁 Open Archive *    (19) | 03. Drift                    03:35 |
|      |   ┗ 📁 Acoustic CC       (12) | 04. Nocturne (Tocando 🔊)    06:53 |
| [✂]  | 📁 Palestras & Aulas      (4) | 05. Interlude                04:44 |
| Estú.| 📁 Podcasts & Aulas       (9) |------------------------------------|
|      |                               | [Capa/Vídeo] 04. Nocturne          |
| [⚙]  | [+ Nova Subpasta]             | ━━━●━━━━━━━━━━ 02:14 / 06:53       |
| Ajus.|                               |    [🔀]  [⏮]   [⏸]   [⏭]  [🔁]     |
+------+-------------------------------+------------------------------------+
```

#### B) Tela do Estúdio de Fatiamento no Tablet (e em Abas/Scroll Vertical no Celular):

```text
+------+-------------------------------+------------------------------------+
|      | ✂ Estúdio: Open Session (CC)  | Tracklist (10 faixas)              |
| [📚] |-------------------------------| Importar: [YT Desc] [💬 Com.] [🎵MB]|
|      | [   Prévia Áudio Local   ]    | [🪄 Alinhar aos Silêncios] [↩]     |
| [⬇]  | ━━━━━|━━━━●━━|━━━━|━━━━━━     |------------------------------------|
|      | 03:41.2 / 42:58.0   [⏸]       | #01 Opening Theme                  |
| [✂]* |                               |   Início: 00:03.5 [-.1][+.1] [▶In] |
|      | Testando virada #02 -> #03    |   Fim:    01:11.0 [-.1][+.1] [▶Fim]|
| [⚙]  | [⇄ Ouvir Transição (-3s/+4s)] |         [⇄ Testar Transição #1→#2] |
|      |                               | #02 Horizon                        |
|      | [x] Propagar ajuste (Cascata) |   Início: 01:11.2 [-.1][+.1]       |
|      | Offset rápido: [-1s] [+1s]    |   Fim:    03:59.8 [-.1][+.1]       |
|      |-------------------------------|------------------------------------|
|      | Destino: 📁 Open Archive      | [x] Criar Playlist  [✂ FATIAR (10)]|
+------+-------------------------------+------------------------------------+
```

_(No smartphone em retrato, o Player de Pré-Escuta + chave "Propagar em Cascata" ficam fixos/compactos no topo da tela enquanto a lista de faixas e botões `[⇄ Testar Transição]` rolam confortavelmente logo abaixo)._

---

### 3.4. Wireframe Estrutural — Player Expandido com Aba de Índice Clicável (Podcasts / Vídeos Longos)

Para manter as listas de Pastas e Playlists limpas, o índice de temas vive dentro do próprio **Player Expandido**, alternando com a Fila de Reprodução:

```text
+------------------------------------------+
|  ⌄ Minimizar      Podcast TI #142   [⋮]  |
|------------------------------------------|
|        [ Vídeo ou Capa do Episódio ]     |
|                                          |
|  Episódio #142 - Arquitetura Mobile      |
|  📑 Tema atual: Clean Architecture       |
|  ━━━|━━━━━━●━━|━━━━━━|━━━━━━━━━          | <-- Marcadores visuais na barra
|  00:42:15                     02:18:40   |
|  [1.0x] [🌐 PT-BR] [⏮ 15s] [⏸] [15s ⏭]  | <-- [🌐] só aparece se houver 2+ áudios
|------------------------------------------|
|  [ Fila (Próximas) ]  ( 📑 Índice (5)* ) | <-- Aba dedicada no Player
|------------------------------------------|
|  [+ Marcar 00:42:15]  [🪄 Da Descrição]  | <-- Criação rápida + Extração offline
|  00:00:00  Introdução e Avisos    [✏️][🗑️]|
|  00:12:30  Mercado Mobile         [✏️][🗑️]|
|  00:38:00 🔊 Clean Architecture   [✏️][🗑️]| <-- Tópico atual destacado
|  01:15:45  Testes e Performance   [✏️][🗑️]|
|  01:52:10  Perguntas Finais       [✏️][🗑️]|
+------------------------------------------+
```

_(No Tablet 11" em paisagem, o vídeo/capa e controles ficam no painel esquerdo do Player Expandido, enquanto as abas `[Fila]` e `[📑 Índice]` ocupam todo o painel direito com folga)._

---

## 4. Fluxos Principais de Experiência do Usuário (UX Flows)

1. **Fluxo Rápido (1 Vídeo ou 1 Música antes de sair de casa):**
   - No app do YouTube → _Compartilhar_ → Escolhe nosso App → Abre _Bottom Sheet_ já com título/capa carregados → Escolhe `[🎵 Música]` ou `[🎬 Vídeo 720p]`, seleciona a subpasta (ex: `Para Ouvir na Rua`) → Toca em **Baixar** (volta a navegar no YouTube enquanto baixa em background).
2. **Fluxo Álbum Completo / Show (Baixar + Ajustar + Fatiar):**
   - Cola link ou compartilha vídeo de álbum → Escolhe `[✂ Álbum / Fatiar]` → Enquanto o áudio base baixa, já pode buscar a tracklist em `[YT Desc]`, `[💬 Comentários]` ou `[🎵 MusicBrainz]` (e selecionar a capa oficial) → Áudio pronto: toca em `[⇄ Testar Transição]` na Faixa 1→2; percebe 3,5s de vinheta no início → Ativa `[x] Propagar ajuste`, soma `+3.5s` na Faixa 1 → Testa mais 2 transições (ou clica em `[🪄 Alinhar aos Silêncios]`) → Toca em `[✂ Fatiar]` → Em segundos, as 10 músicas estão salvas na subpasta com capa, tags e playlist criada!
3. **Fluxo Offline na Rua (Sem Dados Móveis):**
   - Abre o app → Aba _Pastas_ ou _Playlists_ → Toca `[▶]` ao lado da subpasta ou playlist desejada (ou _Tocar Tudo_) → Bloqueia a tela e guarda no bolso; controla tudo pelo fone ou tela de bloqueio (inclusive áudio de vídeos baixados).
4. **Fluxo Reorganização pelo Gerenciador de Arquivos do Android:**
   - Usuário abre o app _Meus Arquivos_ da Samsung (ou Xiaomi), cria pastas novas, recorta e move 30 músicas de lugar → Ao reabrir nosso app, o _Auto-Healing_ reconcilia as 30 músicas em milissegundos via _Content Fingerprint_, refletindo as novas subpastas na aba _Pastas_ e mantendo todas as _Playlists_ funcionando sem links quebrados.
