# Pesquisa: o que os apps de treino oferecem e o que entrou no FitKingIA 0.3.0

Pesquisa feita em dezembro de 2026 para a versão 0.3.0, que muda o centro do app: **o treino é seu** (montado por você, colado do personal ou de um modelo) e o motor de regras passa a ser opcional. Tudo continua **sem internet e sem conta**.

**Como foi feita.** Busca na web sobre os apps de registro de treino mais citados (Hevy, Strong, JEFIT, FitNotes, Alpha Progression, Fitbod, Boostcamp, Liftosaur, Setgraph, Trainerize). Parte dos sites dos fabricantes e fóruns ficou bloqueada pela rede da sessão; nesses casos a informação veio de trechos de busca, páginas de loja e central de ajuda. Os cabeçalhos CSV foram conferidos em arquivos de exemplo e importadores de código aberto. As fontes estão no fim; nada aqui é afirmação de saúde (isso continua em [EVIDENCIAS.md](EVIDENCIAS.md)).

Legenda: **P0** = todos os líderes têm · **P1** = diferencial forte · **P2** = extra.

## O que entrou na 0.3.0

| Achado da pesquisa | Prioridade | Como ficou no FitKingIA |
|---|---|---|
| Rotinas próprias, reutilizáveis, com dias e exercícios editáveis [4][13][17] | P0 | **Meus treinos**: montar do zero, editar dias (nome, dia da semana, ordem, duplicar), exercícios (séries, faixa de repetições ou tempo, RIR, descanso, observação). Vários planos salvos; um em uso. O app **não troca** o que você montou: só analisa (volume por músculo, tempo do dia) e avisa. |
| Exercícios personalizados [13][14] | P0 | Criar exercício com tipo de movimento, músculos, mecânica, carga e equipamento; fica só no aparelho e vai junto no código ao mandar um plano. |
| Supersérie / bi-set: descanso só no fim do grupo [12][17][20] | P0 | Letra A–D no exercício; no treino o app alterna entre os exercícios do bloco e só descansa ao fim da volta. |
| Nota fixada no exercício [3][4][15] e ajustes de aparelho (banco, pino, pegada) [23][25] | P0 / P1 | "📝 Anotar ajuste do aparelho" no treino: a anotação aparece sempre que o exercício volta. |
| Coluna "última vez" [3][13][14] | P0 | "Última vez (dd/mm): carga × repetições" em cada exercício do treino e histórico de 30 registros. |
| Editor por texto [14] | P1 | **Colar a ficha** (WhatsApp, bloco de notas, foto transcrita): "Supino reto 4x10", "Crucifixo 3x12-15 descanso 60s", "Tríceps corda + francês 3x12" (bi-set), "Prancha 3x40s". O que não for reconhecido você escolhe na lista. |
| Modelos de programa prontos [18][27] | P1 | 7 modelos genéricos (corpo inteiro A/B/C, força com barra A/B, superior/inferior 4×, empurrar/puxar/pernas 3×, foco em glúteos 4×, só halteres, em casa sem equipamento). Sem nomes de programas comerciais. |
| Personal ↔ aluno, inclusive sem internet (Trainerize não registra offline — pedido antigo [23]) [10][23] | P1 | **Modo personal**: alunos, planos por aluno, envio por mensagem (código `FK1P:`) e **relatório do aluno** de volta (código `FK1R:`) com adesão, séries e evolução das cargas. O código vai por qualquer app de mensagem; o FitKingIA recebe pelo "Compartilhar" do Android ou colando. |
| Trocar o equipamento só da sessão [15][16] | P0 | **"📍 Outro lugar"** na Hoje: escolhe o local de hoje e os exercícios sem equipamento viram o substituto mais parecido, com as mesmas séries e repetições. O plano não muda. |
| Dor: tirar o movimento e oferecer substituto, sem diagnosticar [15][16] | P1 | **"🤕 Dor hoje"**: articulação e intensidade; só o treino do dia muda. |
| Pouco tempo [16] e cansaço [16] | P0 / P1 | Já existiam ("⚡ Pouco tempo", "🙂 Como estou") e agora valem também para o seu plano. |
| Calendário e relatório mensal [8] | P1 | **Calendário** (17 semanas, intensidade pelo número de séries) em Progresso e **Relatório do mês**: treinos, dias, séries, volume, tempo, recordes, séries por músculo e exercícios mais feitos, com a diferença para o mês anterior. |
| Timers EMOM/AMRAP/Tabata [17] | P1 | **Cronômetro de intervalos** com bipe nas trocas e tela sempre ligada enquanto roda. |
| Importar CSV de outros apps [11][29] | P0 | **Importar histórico** (Strong, Hevy, planilha em português): reconhece as colunas pelo nome, separador `,` ou `;`, libras → kg, RPE → RIR, aquecimento, exercício por tempo. Nomes que o app não reconhece você escolhe. Reimportar o mesmo arquivo não duplica (treino identificado pelo horário de início) [30]. |
| Exportar e backup [22] | P0 | **Exportar CSV** no formato do Strong (abre em outros apps e planilhas) e **cópia de segurança** completa (JSON) com **restauração** — salvos onde você escolher (Drive, computador, pasta). |
| Começar rápido | — | Primeira abertura com caminhos: "Já tenho meu treino", "Meu personal me mandou um treino" e "Sou personal". Na 0.4.0 nenhum pede questionário: o perfil (triagem de segurança, peso, dias) é opcional, em Mais → Perfil e dados, e o caminho "Quero que o app monte" saiu. |

## O que ficou para depois (e por quê)

| Ideia | Por que não agora |
|---|---|
| **QR code** | Um QR comporta no máximo 2.953 bytes [28] (cabe uma rotina comprimida), mas o Android não lê QR sem biblioteca externa. O código em texto já vai por qualquer mensagem. |
| **Tipos de série** (drop, falha) e alvo por série | Hoje há aquecimento × série válida. Os demais pedem mudança no registro e nos recordes. |
| **Regras de progressão por exercício** (linear, dupla, "falhou 3× → −10%") [14] | O app usa a dupla progressão do motor para todos; tornar configurável exige parâmetros no `rules.json` e no `core`. |
| **Inventário de anilhas e halteres por academia** [14][15][22] | A calculadora usa a barra configurada; falta o inventário por local para arredondar as sugestões. |
| **Voz** (falar o descanso e a próxima carga) | Depende de voz pt-BR instalada no aparelho; registrar série por voz offline depende do reconhecimento do aparelho [32]. |
| **Detecção de platô** e **mapa muscular desenhado** [8][15][19] | Os dados já existem (1RM estimado, séries por músculo); falta a regra e o desenho. |
| **Modelos como conteúdo do banco de conhecimento** | Os modelos estão em `appcore/PlanTemplates.kt` como estruturas fixas que a pessoa escolhe e edita. O passo seguinte é levá-los para seeds do `knowledge` com `basis` e fonte. |

## Formatos de CSV aceitos

**Strong** (uma linha por série) [29]:
```
Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes,RPE
```
`Set Order` pode ser número, `W` (aquecimento), `D`/`F`, ou as pseudo-linhas `Rest Timer`/`Note` (ignoradas). Há variantes com `;` e cabeçalhos antigos (`Weight (kg)`, `Duration (sec)`); o app procura as colunas pelo nome.

**Hevy** (uma linha por série) [29]:
```
"title","start_time","end_time","description","exercise_title","superset_id","exercise_notes","set_index","set_type","weight_kg","reps","distance_km","duration_seconds","rpe"
```
`set_type` = `normal`, `warmup`, `failure` ou `dropset`; em libras as colunas viram `weight_lbs`/`distance_miles`; as datas variam com o idioma ("8 Jun 2026, 20:13").

**Planilha própria**: colunas `data`, `treino`, `exercício`, `carga` (ou `peso`), `repetições`, e opcionalmente `rir`/`rpe` e `segundos`.

O FitKingIA **exporta** no formato do Strong, que outros apps já importam [11].

## Fontes

[3] https://help.hevyapp.com/hc/en-us/articles/34105442929943 · https://help.hevyapp.com/hc/en-us/articles/36011896355479
[4] https://help.hevyapp.com/hc/en-us/sections/33074440208151-Routines-Workouts-Exercises
[8] https://help.hevyapp.com/hc/en-us/articles/35702030346903
[10] https://www.hevyapp.com/features/share-folders-routines/ · https://help.hevyapp.com/hc/en-us/articles/34953501503895
[11] https://help.hevyapp.com/hc/en-us/articles/38001424401943
[12] https://help.hevyapp.com/hc/en-us/articles/35650286563095
[13] https://apps.apple.com/app/id464254577
[14] https://github.com/astashov/liftosaur · https://www.liftosaur.com/doc/liftoscript
[15] https://alphaprogression.com/en/blog/alpha-progression-guide · https://alphaprogression.com/en/glossary/gym-profile
[16] https://help.fitbod.me/hc/en-us/articles/38318585683991 · https://fitbod.me/blog/your-gym-profile/
[17] https://play.google.com/store/apps/details?id=je.fit
[18] https://boostcamp.app/best/nsuns · https://boostcamp.app/best/gzcl
[19] https://apps.apple.com/app/id650113307
[20] https://apps.apple.com/app/id1209781676
[22] https://apps.apple.com/app/id1538896016 · https://github.com/LiamMorrow/LiftLog/blob/main/app/src/services/csv-import/fitnotes-csv.spec.ts
[23] https://www.trainerize.com/blog/trainerize-update-new-master-libraries · https://ideas.abcfitness.com/forums/167887-coach-trainer-abc-trainerize/suggestions/41028577-offline-working-app · https://ideas.abcfitness.com/forums/167887-coach-trainer-abc-trainerize/suggestions/46906420-consolidate-all-requests-for-seat-settings
[25] https://support.perfectgym.com/hc/en-001/articles/27571296673041-How-to-add-device-settings-to-exercises-of-a-training-plan
[27] https://thefitness.wiki/routines/strength-training-muscle-building/
[28] https://www.keyence.com/ss/products/auto_id/codereader/basic_2d/qr.jsp
[29] Strong: https://github.com/shreybirmiwal/strong-stats/blob/main/strong.csv · https://github.com/radupana/openweight/blob/main/docs/migrate/strong.md — Hevy: https://github.com/TonyTromp/HevyConnect/blob/main/workouts.csv · https://github.com/radupana/openweight/blob/main/tools/converters/src/parsers/hevy.ts
[30] https://github.com/matanabudy/workout-data-sync
[32] https://play.google.com/store/apps/details?id=app.repvoice

A numeração segue o levantamento original (as referências não citadas aqui foram omitidas).
