# Arquitetura

## Visão geral

```
┌──────────────────────────────────────────────────────────────────────┐
│ app (Android, telas em código)          cli `fitking` (terminal)     │
│  questionário só de toque, Hoje,          + coach (IA local de        │
│  Semana, Treino, Progresso, Mais          conversa, só na CLI)        │
└──────────────┬───────────────────────────────────────────────────────┘
               │ casos de uso
        ┌──────▼───────────────────────────────────────────────────────┐
        │ appcore — lógica do app sem Android (testada na JVM)         │
        │  Questionnaire → UserProfile · FitKing (programa, semana,    │
        │  treino perdido, autorregulação, execução, PRs, XP, água…)   │
        │  UserRepository (user.db) · Codec (JSON de sessões)          │
        └──────┬───────────────────────────────────────────────────────┘
               │ chama motores (nunca prescreve por conta própria)
        ┌──────▼───────────────────────────────────────────────────────┐
        │ core — domínio puro (sem IO)                                 │
        │  SafetyScreening → ProgramGenerator → SessionFitter/Adapter │
        │  SubstitutionEngine · ProgressionEngine · VolumePlanner     │
        │  WeekScheduler · Recovery · Analytics · Nutrition · …       │
        │  WhyService (recomendação → regra → evidência → fonte)      │
        └──────▲───────────────────────────────────────▲───────────────┘
               │ KnowledgeBase (somente leitura)       │ perfil, histórico
        ┌──────┴───────────────┐               ┌───────┴──────────────┐
        │ fitness.db (SQLite)  │               │ user.db (SQLite)     │
        │ conhecimento, gerado │               │ dados pessoais, só   │
        │ de JSON, nos assets  │               │ no aparelho          │
        └──────────────────────┘               └──────────────────────┘
        acesso via SqlDatabase: JDBC (JVM) · SQLiteDatabase (Android)
```

## Módulos Gradle

| Módulo | Depende de | Roda em | Responsabilidade |
|---|---|---|---|
| `core` | — | JVM, Android | Modelos e motores determinísticos. Nenhuma dependência externa. |
| `knowledge` | `core`, kotlinx-serialization, sqlite-jdbc (só JVM) | JVM, Android | Seeds JSON → `fitness.db`; `KnowledgeReader` (banco → `KnowledgeBase`) sobre `SqlDatabase`; schema do `user.db`; validação de integridade. |
| `appcore` | `knowledge` | JVM, Android | Perfil opcional (questionário), `UserRepository` (user.db), casos de uso do app (`FitKing`), leitor de ficha (`PlanText`), catálogo por grupo muscular (`ExerciseCatalog`). |
| `app` | `appcore`, `android.jar` (compileOnly) | Android 8+ | Telas, `AndroidSqlDatabase`, montagem do APK sem AGP. |
| `coach` | `core`, kotlinx-serialization | JVM | IA local de conversa (CLI). |
| `cli` | `knowledge`, `coach` | JVM | Ferramenta de terminal. |

## App Android

- **Dados**: na primeira abertura de cada versão do APK, `assets/fitness.db` é copiado e aberto só para leitura; o `user.db` é criado com `assets/user.sql` e versionado por `PRAGMA user_version` (`UserDb.migrate`: banco novo recebe o esquema atual; banco antigo recebe só os passos que faltam — v2 acrescenta `programs.priorities`; v3 acrescenta origem/nome/autor/notas dos planos, `program_exercises.superset` e as tabelas `custom_exercises`, `exercise_notes`, `coach_students`, `coach_plans` e `coach_reports`; v4 acrescenta `program_exercises.label` (nome do exercício como está na ficha) e `program_sessions.notes` (cardio e recados do dia) —, tudo numa transação, inclusive o `user_version`). Programa ativo em `programs/program_sessions/program_exercises`; replanejamentos de uma semana (treino perdido) em `week_plans`; o treino em andamento guarda a sessão do dia em `workouts.plan_json` e cada série em `workout_sets` assim que é registrada (dá para retomar).
- **Planos próprios** (`appcore/Plans.kt`): o plano que a pessoa monta, cola ou recebe é um `PlanDraft` (dias → itens com séries, repetições ou tempo, RIR, descanso, bi-set, observação) convertido no mesmo `Program` que o motor gera (`Plans.toProgram`, com uma divisão sintética), então Hoje, Semana, Treino, progressão e troca funcionam igual. Vários planos ficam em `programs` (coluna `source`: `engine`, `custom`, `imported`) e um é o ativo. Com plano próprio em uso o app **não regera nem troca exercícios** sozinho: `Plans.review` só compara volume com as faixas da regra e o tempo do dia, e as trocas manuais mantêm a prescrição do plano. Ficha colada: `PlanText` (texto livre em qualquer formato → rascunho com o nome exato de cada exercício guardado como rótulo, ligado a um exercício do banco pelo nome — correspondência estrita — ou por palpite do tipo de movimento e do equipamento citado, marcado para a pessoa conferir; observações e cardio do dia em `PlannedSession.notes`). O rótulo é o `name` do `Exercise` dentro do `PlannedExercise` (`Plans.labeled`), então Hoje, Treino e relatórios mostram o nome da ficha sem tocar no banco. Perfil opcional: começar cria só o usuário (`FitKing.start`, preferência `profile_pending`); `hasProfile()` diz se o questionário foi respondido. A UI não chama o motor: `submit`, `regenerate`, `reportPain` e `engineDraft` ficam para a CLI e os testes. Modelos prontos: `PlanTemplates` (estruturas fixas escolhidas pela pessoa, não prescrição gerada). Exercícios personalizados: `CustomExercises` (tabela `custom_exercises`, somados ao `KnowledgeBase` ao abrir o app; criar um pede `reloadFit`).
- **Compartilhar sem servidor** (`appcore/ShareCodes.kt`): plano (`FK1P:`) e relatório do aluno (`FK1R:`) são JSON comprimido (`Deflater`) em Base64 URL dentro de uma mensagem legível; vão por qualquer app de mensagem e voltam pelo "Compartilhar" do Android (`ACTION_SEND text/plain`) ou colando. O JSON leva `"v"`; mudança incompatível de formato pede um prefixo novo (`FK2P:`), e o app continua lendo os antigos. O plano leva os exercícios personalizados que usa; exercício desconhecido é casado pelo nome.
- **Só hoje** (`appcore/TodayAdjust.kt`): "outro lugar" e "dor hoje" ficam em preferências do dia (`place:<data>`, `pain:<data>`) e trocam, na sessão de hoje, os exercícios que não servem pelo substituto do `SubstitutionEngine`, mantendo séries e repetições; o plano salvo não muda. `WorkoutFlow` decide a ordem do bi-set (alterna dentro do bloco, descanso no fim da volta).
- **Dados para fora e para dentro**: `WorkoutCsv` (importa Strong, Hevy e planilha, exporta no formato do Strong; deduplica pelo horário de início), `UserRepository.exportJson/restoreJson` (cópia completa; a restauração apaga e reinsere tabela por tabela, só nas colunas que existem nesta versão) e `Analytics` (calendário, relatório do período, exercícios registrados, cronômetro de intervalos). Arquivos via `ACTION_OPEN_DOCUMENT`/`ACTION_CREATE_DOCUMENT`, sem permissão de armazenamento.
- **Telas**: `MainActivity` com pilha de telas e barra inferior (Hoje, Semana, Progresso, Mais). Cada `Screen` reconstrói sua UI a partir do estado; trabalho pesado (gerar programa, simular) roda fora da thread de UI. Peças visuais em `app/ui/Kit.kt` (cartão de destaque, pílulas, linhas de lista com miniatura, seção recolhível que abre no lugar sem redesenhar, controle segmentado, quadrinhos de número) e `app/screens/Rows.kt` (linha de exercício com miniatura ou foto própria, etiquetas curtas dos motivos de troca). A folha de baixo (`MainActivity.sheet`) é um `Dialog` próprio que desliza de baixo. `DragList` reordena segurando e arrastando (toque longo no item ou toque na alça ≡; vizinhos abrem espaço; rola perto da borda; ações "Mover para cima/baixo" no leitor de tela) e só avisa `onMove(de, para)` depois do toque, para a tela atualizar o modelo e redesenhar.
- **Foto própria por exercício**: `FitKing.setExercisePhoto` guarda o caminho na preferência `exercise_photo:<id>`; o arquivo (reduzido a ~1080 px, JPEG) fica em `filesDir/exercise_photos/` e aparece no lugar da ilustração nas listas e no exercício (`ExercisePhotos`, cache LRU). "Apagar todos os meus dados" apaga os arquivos.
- **Movimento** (`app/ui/Motion.kt`): só a navegação anima a tela inteira (empilhar entra da direita, voltar da esquerda, troca de aba com fade cruzado, página do questionário na direção certa, blocos em cascata); um `refresh()` comum só dá retorno no que foi tocado (mola, "pop" do chip selecionado, número do stepper, barra que mudou). Tudo em 150–350 ms, desligado pela preferência do sistema "remover animações" e pelo interruptor `Motion.enabled` (os testes de UI desligam; `MotionTest` liga e confere os estados inicial e final).
- **Ilustrações** (`app/figure`): figuras 2D próprias (poses com quadros-chave e acessórios) desenhadas em `ExerciseFigureView`; `FigureMapping` liga cada exercício a um movimento (mapa explícito por id + regras por nome e padrão para exercícios futuros). Exercício novo no banco → conferir o mapa e as folhas de contato (`-Pscreenshots`, `figuras_*.png`).
- **Lembretes** (`app/notify` + `appcore/Reminders.kt`): `AlarmManager` sempre inexato (`setAndAllowWhileIdle`); com o horário longe, o alarme é uma passagem que só reagenda mais perto (`ReminderPlanner.alarmAt`: o atraso do inexato cresce com a antecedência, 75% dela no Android 8–11), então o aviso chega no máximo uns 15 min depois → receiver carrega o app, `ReminderPlanner` decide se faz sentido avisar naquela hora (treino não feito; o lembrete de água continua no planejador, mas `Reminders.settings` o desliga no app desde a 0.5.0; janela pelo horário marcado com tolerância de 20 min para o alarme atrasado) e reagenda; reagenda também após reiniciar, atualizar ou mudar a hora. Notificação que perdeu o motivo (treino feito ou trocado para outro dia, água em dia, sequência garantida, outro dia, dados apagados) sai da barra (`ReminderPlanner.stillRelevant`, ao sair/voltar ao app e a cada disparo) e todas somem à meia-noite. Categoria "Lembretes" desligada no Android é detectada pelo canal. Canal e builder do Android 8+ por reflexão (compila na API 23).
- **Semana** (`appcore/WeekReorder.kt`): trocar dias e fazer hoje o treino de outro dia gravam um replanejamento da semana (`week_plans`) ou alteram o programa base (troca permanente); cada sessão é reajustada ao tempo do novo dia (protegendo a região priorizada, como o gerador). As opções de treino perdido gravam pelo mesmo caminho, sem apagar trocas anteriores (e, se o treino de hoje já foi feito, valem de amanhã em diante); nada muda a semana enquanto houver treino em andamento no dia (ou com a sessão) afetado; trocar dias e "Fazer hoje" devolvem um "Desfazer" (as opções A–D não têm); "Começar treino" só retoma em silêncio o mesmo treino aberto nesta semana — outro (ou de outra semana) pede antes para retomar ou descartar. Semanas que passaram são só consulta: a troca permanente mantém o que elas mostravam.
- **Build do APK**: ver [ADR 0004](adr/0004-apk-sem-agp.md) — Kotlin → ProGuard (backport) → dx → aapt2 → zipalign → apksigner, com checagem de API do Android 8.

## Fluxo de geração do programa (`ProgramGenerator`)

Pipeline determinístico — mesma entrada, mesmo programa:

1. **Triagem** (`SafetyScreening`): red flag → `ProgramResult.Refused`; dor/condição → `CAUTION` com restrições.
2. **Dias**: dias com tempo ≥ mínimo, limitados por nível; se sobram dias, escolhe a combinação que evita dias consecutivos.
3. **Divisão**: template do banco por nº de dias, nível e foco (`split_templates`); preferência do usuário respeitada quando compatível.
4. **Exercícios por slot** (`ExerciseSelector`): elegibilidade (equipamento, nível, dor relatada, exclusões) e pontuação explicável (papel do slot, curadoria `staple`, dificuldade por nível, variedade na semana, favoritos, histórico).
5. **Distribuição na semana** (`WeekScheduler`): busca exaustiva minimizando sobreposição muscular em dias seguidos, conflito com esportes (ex.: perna pesada colada ao kickboxing) e sessões maiores que o tempo do dia. Conflitos inevitáveis viram aviso.
6. **Tempo do dia** (`SessionFitter`): corta primeiro o que é redundante (músculo já trabalhado *diretamente*), depois descanso, séries de acessórios, secundários… Cada corte tem motivo.
7. **Volume semanal** (`VolumePlanner`): aproxima cada músculo da meta (contagem fracionada: direta 1,0, indireta 0,5), respeitando tempo e teto; completa músculos sem trabalho direto; remove excesso.
   Com **prioridade por região** (regra `priority.region`, metas em `VolumeTargets`): a região escolhida tem meta e teto maiores; o resto tem meta e teto de manutenção (o excesso é cortado antes de somar, para liberar tempo); os déficits da prioridade vêm primeiro, inclusive de séries *focadas* (curadoria `focus` do exercício: a elevação pélvica foca glúteos, o agachamento foca quadríceps); sem tempo livre, séries passam no mesmo dia de músculos já na meta para a prioridade. Depois, `ensureFrequency` leva a região a mais sessões (inferiores 3× com 3+ dias) e a ordem coloca os exercícios com foco na região no começo, sem acessório antes de composto. O `SessionFitter` recebe os músculos priorizados e não corta esses exercícios primeiro.
8. **Explicações e avisos**: cada etapa emite `Explanation` com proveniência e `RuleId`.
9. **Objetivo × treino** (`GoalAlignment`): confere o programa gerado (frequência, séries focadas por músculo, nenhum músculo da região abaixo do mínimo, fatia das séries da metade do corpo, ordem) e guarda o resultado em `Program.goalCheck`; o app recalcula ao vivo depois de trocas.

## Regras no banco, não no código

Os parâmetros (metas de volume, faixas de repetição, RIR, descanso, incrementos de carga, pesos do índice de recuperação, etc.) estão na tabela `rules` (`params_json`) e são convertidos para tipos em `RuleSet` por `RuleSetParser`. Cada regra declara sua **base** (`EVIDENCE`, `HEURISTIC`, `CONVENTION`), justificativa e afirmações vinculadas. Mudar uma regra = editar o JSON, rodar os testes e o validador.

## Os dois bancos

- **`fitness.db`** (conhecimento): gerado a partir de `knowledge/src/main/resources/knowledge/*.json` por `./gradlew :knowledge:buildKnowledgeDb` e empacotado no APK. Somente leitura em runtime. Schema: `knowledge/src/main/resources/schema/knowledge.sql` (com `CHECK`s, chaves estrangeiras e visões de auditoria como `v_rule_evidence` e `v_conflicting_claims`).
- **`user.db`** (pessoal): schema em `knowledge/src/main/resources/schema/user.sql` — perfil, consentimentos, disponibilidade, limitações, medidas, fotos, programas (do motor e próprios), exercícios personalizados, anotações por exercício, alunos/planos/relatórios do modo personal, treinos e séries realizadas, refeições, água, sono, cardio, PRs, `recommendation_log` (que regra e que versão do conhecimento geraram cada recomendação) e conversas com a IA (só com consentimento). `ON DELETE CASCADE` implementa "apagar meus dados".

Ver [ADR 0002](adr/0002-dois-bancos-sqlite.md).

## Testes

| Suíte | O que garante |
|---|---|
| `core` (68) | Motores contra uma base mínima fixa: determinismo, equipamento, nível, teto de volume, tempo, segurança, progressão, PRs, tendências, ferramentas. |
| `knowledge` (532) | Integridade do banco real, cadeia de evidências, visões SQL, `CHECK`s, cascata do `user.db` **216 cenários de perfil** (6 ambientes × 3 níveis × 4 frequências × 3 objetivos) e **~300 cenários de prioridade por região** testados por propriedades. |
| `appcore` (215) | Fluxo do app sobre SQLite em memória: leitor de ficha com o treino real de um usuário (dias, nomes exatos, séries em várias formas, técnicas, cardio, palpites), catálogo por grupo muscular, migração v3 → v4 com dados; questionário → programa salvo e recarregado idêntico, triagem, dor, semana e treino perdido, treino → progressão → PR, retomar treino, pouco tempo/prontidão, troca, água/corpo/sono/comida/cardio, exportar e apagar dados, simulador; planos próprios (editar no lugar, ficha em texto, modelos, exercícios personalizados), códigos de compartilhamento de ida e volta, modo personal, migração v2 → v3 com dados, outro lugar e dor só hoje, bi-set, CSV (Strong, Hevy, planilha; sem duplicar), cópia de segurança restaurada idêntica, calendário e relatório do mês, cronômetro de intervalos; **90 combinações de respostas** do questionário. |
| `app` (91 + capturas) | Robolectric roda a Activity real: começo sem questionário colando o treino real até o treino concluído (conferir palpite, trocar pelo catálogo, cardio do dia, perfil opcional depois), telas sem perfil, catálogo por grupo muscular, arrastar dias e exercícios no editor (alça ≡ e ação do leitor de tela), plano de um modelo até a Home, ficha colada com exercício escolhido na lista, personal cadastra aluno e manda o código, código recebido vira o plano em uso, relatório recebido por código guardado pelo personal, outro lugar e dor só hoje, bi-set no treino, CSV pelo seletor de arquivos; perfil só com toques, todas as abas e telas de Mais, treino perdido A–D, triagem com alerta, ver/trocar dias da semana, lembretes (alarme, notificação, reinício), figuras nas telas e animações (estados inicial e final). O fluxo completo também roda sobre o **SQLite do Android** (`AndroidSqlDatabase`), e o conhecimento lido por ele é comparado com o lido via JDBC. `-Pscreenshots` gera PNGs das telas. |
| `coach` (26) | Diálogos de várias trocas, segurança, cada intenção, e avaliação do entendimento em conjuntos de desenvolvimento e de teste. |
| `cli` (2) | Fumaça de ponta a ponta. |
