# 05 — Retrospectiva de Engenharia Agêntica: O Que Funcionou, Gargalos de Escala e Arquitetura de Contexto `O(1)`

**Português** | [English](05-agentic-engineering-retrospective.en.md) · [← Voltar ao README principal](../README.md)

> [!IMPORTANT]
> **Por que os arquivos originais (`AGENTS.md`, `SESSION_PROMPTS.md` e `docs/01..04`) foram preservados sem refatoração retroativa?**
> Este documento analisa criticamente a metodologia de desenvolvimento assistido por IA usada para construir o **TuneVault** ao longo de **23 sessões**. Optamos deliberadamente por **não reescrever nem fragmentar retroativamente** os artefatos originais após a entrega: mantê-los intactos preserva 100% da rastreabilidade com os commits do Git e mostra, com transparência, tanto os acertos que sustentaram um projeto de **~59,8 mil linhas de Kotlin** sem degradação arquitetural quanto os gargalos reais de consumo de tokens que surgiram conforme o sistema cresceu — e como redesenhar a engenharia de contexto para escalar em `O(1)`.

---

## 1. Visão Geral e Resultados Empíricos do Projeto

O **TuneVault** foi desenvolvido sob uma abordagem ***Spec-Driven Agentic Engineering***: nenhuma funcionalidade complexa foi pedida em prompts abertos (*"crie um player"* ou *"adicione suporte a dublagens"*). Em vez disso, cada evolução passou primeiro por especificação formal de regras de negócio (`RN-*`), contratos puros de domínio e *Architecture Decision Records* (`ADR-01` a `ADR-08`), seguida por sessões de execução isoladas com portão obrigatório de compilação, lint e testes.

### 1.1. Fotografia Quantitativa do Código Entregue (Fim da Sessão 23)

| Camada / Escopo | Arquivos Kotlin | Linhas de Código | Papel e Invariante Verificada |
| :--- | ---: | ---: | :--- |
| `domain/` (Domínio Puro) | 51 | 6.507 | **0 imports Android/framework** (média enxuta de `127` linhas/arquivo) |
| `data/` (Room v5, SAF, Ktor, `yt-dlp`, `FFmpeg`) | 50 | 10.106 | 8 tabelas SQLite, migrações não-destrutivas `1→5`, *Auto-Healing* `O(1)` |
| `presentation/` (Compose Material 3 Adaptive) | 36 | 21.825 | UDF (`StateFlow<UiState>`), layouts adaptativos Phone `<600dp` e Tablet `≥840dp` |
| `playback/` (`Media3` / `ExoPlayer`) | 7 | 2.000 | `MediaSessionService`, vídeo-como-áudio em background e troca multi-áudio ao vivo |
| `core/` + raiz (`Hilt`, `AppResult`, `Theme`) | 18 | 1.399 | Tratamento explícito de erros sem `try/catch` silenciosos |
| `worker/` (`WorkManager` Android 13–16) | 5 | 1.013 | Fila serial resiliente a timeouts `dataSync` / `mediaProcessing` |
| **Subtotal — Código de Produção (`src/main`)** | **167** | **42.850** | `assembleDebug` + `lintDebug` limpos (`0` erros) |
| **Código de Testes Unitários (`src/test`)** | **50** | **16.931** | **49 suítes / 326 testes unitários** (`100%` aprovados) |
| **Total Geral Kotlin** | **217** | **59.781** | Entregue ao longo de **23 sessões delimitadas** |

---

## 2. O Que Funcionou Muito Bem (Pontos Fortes da Metodologia)

Cinco decisões metodológicas foram determinantes para evitar a "deriva arquitetural" (*architectural drift*) comum quando agentes geram grandes volumes de código:

1. **Constituição Técnica Sempre Carregada e Enxuta ([`AGENTS.md`](../AGENTS.md) — `37` linhas / `~1.145` tokens):**
   - Travou desde o primeiro turno as regras que um LLM jamais pode "negociar" para fazer um teste passar rápido: proibição absoluta de `android.*` em `domain/`, proibição de `BaseViewModel`, uso exclusivo do fork ativo `junkfood02/youtubedl-android`, alinhamento de 16 KB (`arm64-v8a`) e sintaxe de shell compatível com **Windows PowerShell 5.1** (evitando falhas repetidas com `&&` ou comandos POSIX).
2. **Especificação Antes da Codificação (*ADR-First* em [`docs/03-technical-adrs.md`](03-technical-adrs.md)):**
   - Problemas sutis — como o `itag 234` HLS omitindo `abr` no YouTube (`ADR-07`), tags Ogg/Opus gravadas em nível de stream `0:a:0` no `FFmpeg` (`ADR-07`), truncamento `Head + Tail` para preservar o `ERROR:` final de logs (`ADR-06`) e limpeza de `TrackSelectionOverride` entre itens da fila do `Media3` (`ADR-08`) — foram resolvidos no desenho arquitetural *antes* da escrita de código, evitando dezenas de ciclos caros de tentativa e erro.
3. **Isolamento `1 Novo Chat por Sessão` + `Handoff Notes`:**
   - Zerou o acúmulo de logs de compilação antigos (*context rot*) entre sessões e forçou a passagem explícita de contexto em no máximo 3 notas objetivas no topo do plano.
4. **Evolução Tática nas Sessões Finais (*Carbon-Spec → Light-Exec*):**
   - A partir da Fase 5 (Sessões `12–23`), percebemos na prática que usar modelos pesados de raciocínio para *tudo* era desperdício quando o contrato já estava fechado. Separar **especificação profunda (ADRs)** de **execução guiada por contrato estrito** — combinada com **valores default retrocompatíveis** em interfaces/DTOs (evitando quebrar fakes nas 49 suítes de teste) e **checkpoints Gradle intermediários** — reduziu drasticamente erros em cascata.
5. **Portão Determinístico de Verificação:**
   - Nenhuma sessão pôde ser marcada como `[x]` sem `testDebugUnitTest`, `lintDebug` e `assembleDebug` verdes.

---

## 3. O Que Aprendemos na Escala: Diagnóstico do Gargalo de Contexto e Tokens

A principal lição aprendida ao levar o projeto do MVP inicial (Sessões `01–11`) até um sistema maduro (Sessão `23`, quase 60 mil linhas) foi clara: **uma estrutura documental que funciona muito bem para 10 sessões passa a cobrar um "imposto invisível de tokens" crescente (`O(S)`) se não for projetada desde o início para custo de contexto constante (`O(1)`).**

### 3.1. Por Que Contexto Desnecessário Custa Tão Caro em Fluxos Agênticos?

Em agentes de código baseados em *tool-calling*, uma sessão não é uma única chamada de LLM. Uma sessão típica de implementação envolve `T ≈ 15 a 25` turnos (leituras de docs, buscas, leituras de `.kt`, edições em lote, compilação Gradle, leitura de falha de teste, correção e revalidação). Como **toda nova rodada reenvia o histórico acumulado da conversa**, um excesso de contexto carregado nos turnos iniciais sofre efeito multiplicador:

$$\text{Tokens Faturados de Entrada} \approx \sum_{t=1}^{T} \text{Contexto Acumulado}_t$$

Na prática: **carregar `35.000` tokens desnecessários no Turno 1 de uma sessão de 20 turnos não desperdiça `35.000` tokens — desperdiça cerca de `600.000 a 700.000` *input tokens* ao longo daquela única sessão** (mesmo com *prompt caching*, ainda degrada latência, ocupa janela útil de atenção e acelera o consumo de cota/limites de requisição).

### 3.2. Telemetria Real dos Artefatos de Documentação (Estado na Sessão 23)

*(Estimativa padronizada: `1 token ≈ 3,8 bytes` em texto misto Português + código Kotlin/SQL).*

| Arquivo | Tamanho (Bytes) | Linhas | Tokens Est. | Quando deveria ser lido vs. O que ocorria na prática |
| :--- | ---: | ---: | ---: | :--- |
| [`AGENTS.md`](../AGENTS.md) | 4.350 B | 37 | **~1.145** | Carregado automaticamente em toda sessão (já enxuto, mas com ~250 tokens enxugáveis). |
| [`docs/02-architecture-and-oop.md`](02-architecture-and-oop.md) | 29.133 B | 550 | **~7.667** | Apenas a seção/tabela relevante; leitura integral puxa contratos de outros módulos. |
| [`docs/01-product-and-ux.md`](01-product-and-ux.md) | 41.980 B | 305 | **~11.047** | Apenas 1 ou 2 regras `RN-*`; leitura integral carrega wireframes e todos os 6 módulos. |
| [`SESSION_PROMPTS.md`](../SESSION_PROMPTS.md) | 57.306 B | 585 | **~15.081** | **Nunca pelo agente** (insumo exclusivo do operador humano), porém estava listado no `AGENTS.md`. |
| [`docs/03-technical-adrs.md`](03-technical-adrs.md) | 85.439 B | 553 | **~22.484** | Apenas 1 ADR por sessão (`~0,5k` a `~6,7k` tok), mas concentrava todos os 8 ADRs num só arquivo. |
| [`docs/04-agentic-task-plan.md`](04-agentic-task-plan.md) | 105.573 B | 691 | **~27.782** | Apenas o topo (*Handoff*) + 1 ficha ativa (`~1,5k` tok), mas acumulou 23 fichas históricas completas. |
| **Total em Markdown** | **323.781 B** | **2.721** | **~85.206** | **Risco de `40k–65k` tokens lidos logo na abertura quando não fatiado por linhas.** |

#### Distribuição Assimétrica Dentro de `docs/03-technical-adrs.md`

| ADR | Linhas | Bytes | Tokens Est. | Observação de Escala |
| :--- | :---: | ---: | ---: | :--- |
| `ADR-01` (Gradle / Binários 16 KB) | `7..31` (25) | 1.873 B | ~493 | Especificação inicial enxuta |
| `ADR-02` (SAF + Fast Hash + Auto-Heal) | `32..75` (44) | 6.251 B | ~1.645 | Especificação inicial enxuta |
| `ADR-03` (YouTube + MusicBrainz) | `76..126` (51) | 9.492 B | ~2.498 | Expandido nas Sessões 12–15 |
| `ADR-04` (Estúdio + `silencedetect`) | `127..175` (49) | 8.123 B | ~2.138 | Expandido nas Sessões 14 e 17 |
| `ADR-05` (Media3 + Foreground Services) | `176..202` (27) | 3.113 B | ~819 | Especificação inicial enxuta |
| `ADR-06` (Observabilidade + Baixa Latência) | `203..293` (91) | 11.685 B | ~3.075 | Adicionado nas Sessões 18–19 |
| `ADR-07` (Fidelidade de Áudio + Telemetria) | `294..413` (120) | 21.718 B | **~5.715** | Adicionado nas Sessões 20–21 *(ponto onde estoura 46 KB acumulados)* |
| `ADR-08` (Multi-Áudio `yt-dlp` + `Media3`) | `414..553` (140) | 25.413 B | **~6.688** | Adicionado nas Sessões 22–23 *(invisível numa leitura simples sem offset!)* |

### 3.3. Os 5 Problemas Estruturais Identificados na Metodologia Atual

```mermaid
flowchart TD
    A["Sessão 01-11 (MVP): Docs = ~18k tok"] --> B["Sessões 12-23 (Evolução): Docs crescem para ~85k tok"]
    B --> C["Problema 1: Plano vivo acumula 22 sessões mortas (~27,8k tok)"]
    B --> D["Problema 2: 03-technical-adrs.md atinge 85,4 KB (553 linhas)"]
    D --> E["Truncamento silencioso em 46.080 bytes no meio do ADR-07 -> Turno extra com ByteOffset"]
    B --> F["Problema 3: SESSION_PROMPTS.md (~15,1k tok) exposto no mapa do agente"]
    B --> G["Problema 4: Hotspots Kotlin em presentation/ e data/ atingem 1.400 a 2.490 linhas (~17k-27k tok)"]
    C & E & F & G --> H["Efeito Multiplicador: +35k a +60k tok no Turno 1-3 = +700k a +1,2M input tokens reenviados em 20 turnos"]
```

1. **Acúmulo `O(S)` de Memória Morta nos Arquivos Vivos (`04-agentic-task-plan.md` e `03-technical-adrs.md`):**
   - No MVP (até a Sessão 11), `03` e `04` somavam menos de `16k` tokens. Na Sessão 23, somavam **`50.266` tokens**. Para implementar a troca de faixa de áudio no `Media3` (Sessão 23), o agente só precisava de `~1.200` tokens de *Handoff/Ficha 23* e `~3.200` tokens da *Parte B do `ADR-08`* (`~4,4k` tokens no total), mas os dois arquivos continham **`~45,8k` tokens de histórico irrelevante** para aquela tarefa.
2. **A Armadilha Oculta do Limite de Bytes (`46.080 B`) vs. Limite de Linhas (`800 linhas`):**
   - Ferramentas de leitura de arquivos de agentes modernos aplicam dois tetos simultâneos por chamada: **`800` linhas OU `46.080` bytes**.
   - Como `docs/03-technical-adrs.md` tem apenas `553` linhas (abaixo de 800!), ele aparenta caber inteiro em uma leitura — mas seus parágrafos densos somam **`85.439` bytes**. Qualquer leitura sem `StartLine`/`EndLine` truncava silenciosamente no byte `46.080` (exatamente no meio do `ADR-07`), obrigando o agente a gastar um turno extra com `ByteOffset=46080` apenas para enxergar o `ADR-08`.
3. **Exposição de Artefato Exclusivo do Operador Humano (`SESSION_PROMPTS.md`):**
   - Listar `SESSION_PROMPTS.md` (`~15.081` tokens) na Seção 4 do `AGENTS.md` cria risco de um agente autônomo abrir o arquivo buscando contexto adicional, quando na verdade ele contém apenas os textos que o desenvolvedor humano copia e cola na abertura do chat.
4. **Assimetria de Granularidade entre `domain/` e *Hotspots* de `presentation/` / `data/`:**
   - Enquanto `domain/` manteve excelente modularidade (`51` arquivos, média de `127` linhas), alguns arquivos de estado de UI e integração cresceram muito:
     - `SlicingStudioViewModel.kt`: **2.490 linhas** (`103,4 KB` / `~27.215` tokens)
     - `StudioComponents.kt`: **1.934 linhas** (`88,0 KB` / `~23.146` tokens)
     - `DownloadConfigController.kt`: **1.673 linhas** (`73,2 KB` / `~19.251` tokens)
     - `SlicingStudioScreen.kt`: **1.574 linhas** (`72,1 KB` / `~18.964` tokens)
     - `YtDlpExtractorAdapter.kt`: **1.444 linhas** (`63,7 KB` / `~16.759` tokens)
   - Embora tenhamos mitigado isso nas sessões finais exigindo **leitura cirúrgica por faixa de linhas** nos prompts, arquivos de `2.000+` linhas exigem múltiplas buscas (`grep`) antes de cada edição e aumentam o custo cognitivo e de tokens.
5. **Defasagem de Invariantes Pós-Greenfield no `AGENTS.md`:**
   - O `AGENTS.md` foi escrito na Sessão 01 e permaneceu estático enquanto o sistema amadurecia. Duas regras que economizam muito retrabalho hoje — **(a)** obrigatoriedade de `MIGRATION_X_Y` não-destrutiva + validação do schema JSON do `Room` (`app/schemas/`) e **(b)** evolução retrocompatível de contratos com *defaults* seguros para não quebrar fakes em 49 suítes de teste — acabaram ficando registradas em `docs/04` e nos prompts, mas não na constituição principal `AGENTS.md`.

---

## 4. Avaliação de Opções de Desenho para Economia de Tokens Independente de Escala

Para resolver esses problemas em evoluções futuras ou novos projetos, avaliamos **quatro arquiteturas de gestão de contexto agêntico**, comparando economia real de tokens, efeitos colaterais e cenários ideais.

### Visão Comparativa Rápida (Simulação para uma Sessão Típica de Feature — 20 Turnos)

| Critério | Baseline Ingênuo (Sem fatiamento) | Opção 1: Disciplina Cirúrgica *In-Place* | Opção 2: *Hot/Cold Tiering* + ADRs Modulares | Opção 3: Multi-Módulo + `AGENTS.md` Aninhados + Teto de LOC | Opção 4: Recuperação Dinâmica via MCP / RAG Local |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Tokens de Docs nos Turnos 1–2** | `~45k – 65k` tok | `~7k – 11k` tok *(depende do agente)* | **`~3,8k – 6,5k` tok *(determinístico)*** | **`~3,0k – 5,5k` tok *(determinístico)*** | `~2,0k – 4,0k` tok *(sob consulta)* |
| **Tokens de Código (`.kt`) Lidos** | `~35k – 65k` tok | `~15k – 25k` tok *(via ranges)* | `~15k – 25k` tok *(via ranges)* | **`~8k – 14k` tok *(arquivos `<= 500` LOC)*** | `~8k – 15k` tok |
| **Economia Acumulada em 20 Turnos** | *Referência (0%)* | `~500k – 800k` input tok (`~55–65%`) | **`~750k – 1,05M` input tok (`~75–85%`)** | **`~950k – 1,35M` input tok (`~85–92%`)** | `~850k – 1,2M` input tok *(porém +turnos)* |
| **Complexidade de Manutenção** | Nenhuma | Muito baixa | **Baixa** | Média a Alta | Alta (infra extra) |
| **Risco de Colateralidade** | Custo explode com `O(S)` | Agente errar linha e ler tudo | Quebra de links se mal feita *(mitigável)* | Overhead Gradle + suporte desigual em IDEs | *Retrieval miss* omitir regra crítica |

---

### Opção 1 — Governança Cirúrgica *In-Place* (Disciplina de Leitura sem Reestruturar Arquivos)

Mantém `docs/01..04` como arquivos únicos, mas enxuga o `AGENTS.md` (`~850` tokens), remove `SESSION_PROMPTS.md` do mapa do agente e institucionaliza no `AGENTS.md` três regras operacionais: **(1)** busca prévia obrigatória (`grep` por `## ADR-0X`, `RN-XX` ou nome de método) antes de `read_file`; **(2)** leitura estrita por `StartLine..EndLine` em qualquer arquivo `> 250` linhas; **(3)** checkpoints intermediários `.\gradlew.bat testDebugUnitTest --tests <Suite>` antes da bateria completa.

- **Vantagens reais:**
  - Zero movimentação de arquivos: `git blame` e todos os links históricos permanecem 100% intactos.
  - Navegação humana simples (apenas 4 documentos sequenciais em `docs/`).
- **Desvantagens e colateralidades:**
  - **Economia probabilística, não estrutural:** depende de 100% de obediência do modelo em todas as chamadas. Basta uma chamada `read_file` sem `EndLine` num arquivo de 85 KB para injetar `~12k` tokens de uma vez no histórico da sessão.
  - Não elimina o crescimento físico contínuo de `04-agentic-task-plan.md` a cada nova sessão.
- **Cenário ideal:** MVPs e projetos de curto/médio alcance (até `~12–15` sessões ou `< 25k` linhas de código) com equipe individual.

---

### Opção 2 — Arquitetura *Hot / Shard / Cold* com Índice Preservador (`O(1)` Documental) ⭐ *Melhor Custo-Benefício para Evolução deste Porte*

Separa fisicamente a documentação em **três camadas térmicas de memória**, garantindo que os arquivos lidos por padrão tenham **tamanho constante `O(1)`** mesmo que o projeto chegue a 100 sessões:

```mermaid
flowchart LR
    subgraph HOT["1. Hot Memory — Tamanho Constante O(1) (~2,3k tok)"]
        A1["AGENTS.md (~800 tok): Invariantes + Regras de Token Budget"]
        A2["docs/04-agentic-task-plan.md (~1.500 tok): Snapshot Baseline + Handoff Ativo + Sessão Atual"]
    end
    subgraph SHARD["2. On-Demand Shards — 1 Leitura Sem Truncar (~0,5k a 6,7k tok)"]
        B1["docs/03-technical-adrs.md (~600 tok): Tabela-Índice Canônica"]
        B2["docs/adrs/ADR-01..08.md: Carrega APENAS o ADR da tarefa"]
        B3["docs/01 e 02: Leitura por âncora RN-* / Seção"]
    end
    subgraph COLD["3. Cold Archive — 0 Tokens para o Agente"]
        C1["docs/archive/task-plan-01-23.md"]
        C2["docs/archive/session-prompts-01-23.md"]
        C3["SESSION_PROMPTS.md raiz (~60 linhas): Apenas Template Vivo Humano"]
    end
    HOT --> SHARD
    SHARD -. "Consulta humana / auditoria histórica" .-> COLD
```

- **Como evita as colateralidades clássicas de fragmentação:**
  - **Preservação de `docs/03-technical-adrs.md` como Índice Canônico (~45 linhas / ~600 tokens):** em vez de apagar o arquivo `03` (o que quebraria a sequência `01..04` e links em commits/fichas antigas), ele vira uma tabela enxuta apontando para `docs/adrs/ADR-01.md` .. `ADR-08.md`. Isso também permite remover do `AGENTS.md` a lista descritiva longa de todos os ADRs.
  - **Prevenção de "amnésia de baseline" no `04-agentic-task-plan.md`:** ao mover as fichas `01–23` concluídas para `docs/archive/`, o topo do `04` mantém um bloco fixo de 10 linhas (*Baseline Atual: Room v5, ADR-01..08, 49 suítes/326 testes, política Carbon-Spec → Light-Exec*) para que uma futura `Sessão 24` nunca perca o contexto global.
  - **Fim do truncamento de 46 KB:** cada ADR individual (`1,8 KB` a `25,4 KB`) cabe folgado em uma única chamada de leitura.
- **Vantagens reais:**
  - **Economia determinística de `~80–88%` em docs** (`~51k` tokens → `~4,5k–6,5k` tokens), poupando **`~750k a 1M+` input tokens reenviados** numa sessão de 20 turnos — independentemente de o agente lembrar ou não de passar `StartLine`/`EndLine`.
  - Mantém 100% da documentação histórica no repositório para avaliação humana de portfólio.
- **Desvantagens e colateralidades:**
  - Ao extrair `ADR-01..08` para arquivos novos, o `git log --follow` padrão perde o vínculo automático de rename porque nenhum ADR isolado supera 50% dos bytes do monolito original (mitigável registrando commit/sessão de origem no cabeçalho de cada ADR).
  - Exige um passo rápido de "arquivar ficha concluída" ao encerrar cada ciclo/fase, e por si só ainda não reduz arquivos `.kt` de `2.000+` linhas.
- **Cenário ideal:** Aplicações de produto contínuo (`15 a 100+` sessões, `25k a 100k` LOC) em módulo único ou poucos módulos — exatamente o estágio atual do TuneVault caso entre em uma Fase 6 de novas funcionalidades.

---

### Opção 3 — Modularização Física de Código + `AGENTS.md` Hierárquicos + Teto Rígido de LOC

Combina a **Opção 2** com decomposição física do código-fonte: quebra o projeto Gradle em sub-módulos (`:core`, `:domain`, `:data:db`, `:data:youtube`, `:playback`, `:feature:download`, `:feature:studio`, `:feature:library`), impõe um teto arquitetural de **`<= 500–600` linhas por arquivo `.kt`** (extraindo sub-*state holders*, *delegates* e componentes Compose menores de `SlicingStudioViewModel` e `StudioComponents`) e distribui regras específicas em `AGENTS.md` locais por módulo, deixando o `AGENTS.md` raiz com apenas `~450` tokens.

- **Vantagens reais:**
  - **Ataca simultaneamente o gargalo de docs e o gargalo de código-fonte:** nenhuma leitura de classe injeta `20k–27k` tokens na janela; builds incrementais e `--tests` rodam apenas no módulo afetado (muito mais rápidos); permite rodar múltiplos agentes em paralelo (*subagents/worktrees*) em features diferentes quase sem conflito de merge.
- **Desvantagens e colateralidades:**
  - **Custo não trivial de engenharia de build:** configurar e manter *convention plugins*, grafo Hilt multi-módulo e fronteiras `internal` para um app pessoal de 1 desenvolvedor gera boilerplate real e aumenta o tempo de configuração inicial do Gradle.
  - **Portabilidade irregular de `AGENTS.md` aninhados:** ferramentas diferentes (Antigravity, Claude Code, Codex, Cursor) possuem regras distintas sobre quando e como carregam arquivos `AGENTS.md` em subpastas, podendo causar omissão silenciosa de uma regra se o agente editar um arquivo a partir do diretório raiz.
- **Cenário ideal:** Sistemas médios/grandes (`> 80k–100k` LOC), times com múltiplos engenheiros ou fluxos com enxames de agentes paralelos editando features simultaneamente.

---

### Opção 4 — Recuperação Dinâmica de Especificações via Servidor MCP / RAG Local

Substitui a leitura direta de arquivos Markdown grandes por um servidor MCP local (ou ferramenta CLI indexada) que expõe consultas granulares como `get_adr_section("ADR-07", "B.2")`, `get_business_rule("RN-E05")` ou `find_invariants_for_package("playback")`, retornando apenas os `300–800` tokens exatos do trecho solicitado.

- **Vantagens reais:**
  - Menor volume bruto de tokens injetados por consulta, mesmo se o projeto tiver centenas de ADRs e milhares de regras de negócio.
- **Desvantagens e colateralidades:**
  - **Fricção operacional e quebra do `git clone` zero-config:** exige manter um índice/servidor local sincronizado a cada edição de doc.
  - **Risco alto de *Retrieval Miss* (Falso Negativo Semântico):** em especificações densas com invariantes cruzadas (ex.: uma nota de rodapé no `ADR-07` proibindo `--force-keyframes-at-cuts` ou alertando sobre bitrate de container `.mp4`), uma busca por similaridade pode retornar o algoritmo principal e omitir a restrição vizinha — gerando um bug sutil que custa 10 turnos de debug (anulando toda a economia do RAG!).
  - Cada tool-call extra de busca adiciona latência e um novo reenvio do histórico da conversa.
- **Cenário ideal:** Monorepos corporativos massivos (`> 500k` LOC, dezenas de serviços e centenas de documentos de arquitetura), onde mesmo índices modulares já não cabem confortavelmente.

---

## 5. Síntese: O Que Levar para o Próximo Ciclo (Blueprint `O(1)`)

A experiência real no **TuneVault** mostrou que **engenharia agêntica eficaz é engenharia de gestão de estado e orçamento de contexto**:

1. **Comece enxuto, mas projete para `O(1)` desde a Sessão 01:** um `AGENTS.md` de `~800–1.100` tokens com regras agnósticas de ferramenta + 1 arquivo por ADR (`docs/adrs/ADR-XX.md`) indexados por uma tabela leve evita tanto a deriva arquitetural quanto o teto oculto de `46 KB` das ferramentas de leitura.
2. **Separe artefatos de *Humano* vs. *Memória Quente do Agente* vs. *Arquivo Frio*:** prompts históricos (`SESSION_PROMPTS.md`) e fichas de sessões concluídas são valiosos para auditoria humana e portfólio, mas devem sair do caminho padrão de leitura do agente assim que marcados como `[x]`.
3. **Atualize a constituição conforme o sistema amadurece:** quando o projeto sai do *greenfield* e ganha banco em produção (`Room` com migrações) e dezenas de suítes de teste, promova invariantes de manutenção (migrações não-destrutivas e evolução retrocompatível de contratos com *defaults*) diretamente para o `AGENTS.md`.
4. **Monitore *hotspots* de linhas de código como métrica de custo de tokens:** no mundo assistido por IA, um `ViewModel` ou `Composable` de `2.000+` linhas não é apenas um *code smell* de coesão — é um multiplicador direto de custo financeiro e latência a cada turno de manutenção.
5. **Mantenha a assimetria *Spec Pesada → Execução Leve + Verificação Determinística*:** investir tokens de raciocínio profundo uma única vez para travar invariantes no ADR e delegar a codificação a sessões curtas validadas por `--tests` + lint continua sendo a alavanca de maior retorno sobre qualidade e custo.
