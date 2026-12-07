# Visão e status das funcionalidades

O FitKingIA é um **sistema de apoio à decisão** para treino, composição corporal, nutrição, hidratação e recuperação: um app Android guiado por alternativas, sete motores determinísticos e um banco de conhecimento com evidências.

Desde a 0.3.0 o centro é **o treino da pessoa**: montado por ela, colado do personal ou de um modelo. Na 0.4.0 o app deixou de montar treino: começa sem questionário (perfil opcional), lê a ficha colada em qualquer formato com os nomes exatos e oferece um catálogo por grupo muscular; o motor de regras fica na CLI e nas análises, e o plano em uso só recebe avisos, nunca troca de exercício. O que entrou veio de uma [pesquisa sobre os apps de treino mais usados](PESQUISA_APPS.md).

Legenda: ✅ implementado e testado · 🟡 parcial (domínio/banco prontos, falta interface ou expansão) · ⬜ planejado

## Mais simples (0.5.0)

| Área | Status | Onde |
|---|---|---|
| **Visual novo**: cartão do treino de hoje, pílulas de ajuste, listas com miniatura, seções recolhíveis, folha de baixo, Progresso em abas | ✅ | `app/ui/Kit.kt`, `HomeScreen`, `ProgressScreen` |
| **Troca recomendada** (mais parecidos primeiro) no plano, no dia, no treino e na ficha colada | ✅ | `SubstitutionEngine`, `ReplaceExerciseScreen`, `SwapScreen` |
| **Catálogo com seleção múltipla** ao montar um dia | ✅ | `ExercisePickerScreen` |
| **Segurar e arrastar** dias e exercícios (com ações de acessibilidade) | ✅ | `app/ui/DragList.kt` |
| **Foto própria** por exercício (no lugar da ilustração) | ✅ | `FitKing.exercisePhoto`, `app/screens/Rows.kt` |
| Ferramentas/anilhas, mobilidade, cardio, sono, água, nutrição, cronômetro, relatório do aluno | removidos do app na 0.5.0 — motores seguem no `core`/CLI | `core/tools`, `core/nutrition`… |

## Ficha colada e catálogo (0.4.0)

| Área | Status | Onde |
|---|---|---|
| **Começo sem questionário**: treino próprio, treino do personal, personal; perfil opcional (triagem, metas de água e energia) em Mais → Perfil | ✅ | `StartScreen`, `FitKing.start`, `QuestionnaireScreen` |
| **Ficha colada em qualquer formato**: dias da semana ou letras, nomes exatos, séries/repetições em várias formas, descanso, falha, RPE, bi/tri-set, técnicas, cardio do dia; ligação ao banco por nome ou palpite do movimento (marcado para conferir) | ✅ | `appcore/PlanText.kt`, `PastePlanScreen`, `PasteItemScreen` |
| **Nome da ficha × exercício do app** (rótulo guardado no `user.db` v4) e **reordenar** dias e exercícios no editor | ✅ | `Plans.labeled`, `PlanEditorScreen` |
| **Catálogo por grupo muscular** com figura, para que serve (dados do banco) e como fazer | ✅ | `appcore/ExerciseCatalog.kt`, `ExercisePickerScreen`, `ExerciseInfoScreen` |
| **Cardio do dia** na Hoje, no dia e no treino, com registro pré-preenchido | ✅ | `PlanText.cardioPrefill`, `dayNotes` |
| App monta o treino (questionário completo, "Gerado pelo app", simulador, refazer programa) | removido da interface na 0.4.0 — motor segue na CLI | `core/program`, `cli` |

## Plano próprio, personal e caderno de treino (0.3.0)

| Área | Status | Onde |
|---|---|---|
| **Começo por caminhos** (0.3.0; na 0.4.0 sem questionário) | ✅ | `StartScreen` |
| **Meus treinos**: vários planos, um em uso; montar do zero, editar dias e exercícios (séries, repetições ou tempo, RIR, descanso, bi-set, observação); análise de volume e tempo sem mudar o plano | ✅ | `appcore/Plans.kt`, `PlanScreens.kt` |
| **Ficha colada em texto** ("Supino 4x10", "A + B 3x12", "Prancha 3x40s"), com escolha do que não foi reconhecido | ✅ | `appcore/PlanText.kt`, `PastePlanScreen` |
| **Modelos prontos** (7, genéricos, editáveis) | ✅ · ⬜ mover para seeds do `knowledge` com `basis` e fonte | `appcore/PlanTemplates.kt` |
| **Exercícios personalizados** (vão junto no código do plano) | ✅ | `appcore/CustomExercises.kt`, `CustomExerciseScreen` |
| **Códigos de compartilhamento** sem servidor: plano (`FK1P:`) e relatório do aluno (`FK1R:`), recebidos pelo "Compartilhar" ou colando | ✅ · ⬜ QR | `appcore/ShareCodes.kt` |
| **Modo personal**: alunos, planos por aluno, envio, relatórios com adesão e evolução das cargas | ✅ | `CoachScreens.kt` |
| **Só hoje**: outro lugar (outro equipamento) e dor (articulação + intensidade) trocam exercícios mantendo séries e repetições | ✅ | `appcore/TodayAdjust.kt`, `HomeScreen` |
| **Bi-set/supersérie**: alterna os exercícios do bloco, descanso no fim da volta | ✅ | `WorkoutFlow`, `WorkoutScreen` |
| **Anotação fixa por exercício** (ajuste do aparelho) e "última vez" | ✅ | `exercise_notes`, `WorkoutScreen` |
| **Calendário** (17 semanas) e **relatório do mês** com diferença para o mês anterior | ✅ | `appcore/Analytics.kt`, `MonthReportScreen` |
| **CSV**: importar (Strong, Hevy, planilha) e exportar no formato do Strong | ✅ | `appcore/WorkoutCsv.kt`, `DataScreen` |
| **Cópia de segurança** completa e restauração | ✅ | `UserRepository.exportJson/restoreJson` |
| **Cronômetro de intervalos** (EMOM, Tabata, AMRAP, intervalos) | ✅ no `appcore` · fora do app desde a 0.5.0 | `IntervalTimer` |
| Tipos de série (drop, falha), progressão configurável por exercício, inventário de anilhas por academia, voz, platô | ⬜ | ver [PESQUISA_APPS.md](PESQUISA_APPS.md) |

## Motores

| Área | Status | Onde |
|---|---|---|
| **Perfil & avaliação**: dados, objetivos (composição, performance, saúde), região a priorizar, experiência, ambiente, equipamentos, disponibilidade por dia, esportes, limitações | ✅ questionário de 20 passos só por toque | `appcore/Questionnaire.kt`, `QuestionnaireScreen` |
| **Prioridade por região** (glúteos, pernas, costas, peito, ombros, braços, abdômen; até 2): metas maiores para a região, manutenção para o resto, frequência mínima (inferiores 3× com 3+ dias), exercícios com foco na região no começo do treino; modelos com ênfase em glúteos (2–6 dias) e em pernas/coxas (3–5 dias) | ✅ | regra `priority.region`, `VolumeTargets`, `VolumePlanner`, `ProgramGenerator` |
| **"Seu objetivo × seu treino"**: confere em números se o programa treina o que a pessoa pediu (dias, séries focadas por músculo, fatia das séries, ordem) e avisa quando não dá | ✅ | `GoalAlignment`, `GoalViews` |
| **Questionário de segurança** com red flags que bloqueiam a prescrição | ✅ | `core/safety`, `safety_questions.json` |
| **"Perder barriga"** como objetivo, com explicação sobre perda localizada e evidência conflitante | ✅ | `Goal.spotReductionNotice`, claim `spot_reduction` |
| **Gerador de programa** por dias e tempo; recalcula ao mudar a disponibilidade | ✅ | `core/program` |
| **"Tenho só 40 minutos"** — treino rápido explicando o que saiu e por quê | ✅ | `SessionFitter`, `SessionAdapter.forTime` |
| **Banco de exercícios** (125) com padrão, músculos, foco curado, equipamento (40 aparelhos/acessórios), dificuldade, estabilidade, mobilidade, demanda articular, instruções, erros comuns, segurança, progressão, substituições | ✅ (meta 300+) | `exercises.json`, `equipment.json` |
| **Ilustrações animadas** dos exercícios (sem fotos de terceiros): 119 movimentos, todos os exercícios mapeados | ✅ | `app/figure`, `ExerciseScreen`, `WorkoutScreen` |
| **23 padrões de movimento** (empurrar/puxar H/V, agachar, dobradiça, afundo, carregar, antirrotação, antiextensão…) | ✅ | `patterns.json` |
| **Substituição** por padrão, músculos, equipamento, nível, estabilidade, dificuldade, dor, curadoria e histórico | ✅ | `SubstitutionEngine` |
| **Prescrição**: séries, faixa de reps/tempo, RIR, descanso, cadência, aquecimento | ✅ | regra `prescription.reps_rir_rest`, `WarmupGenerator` |
| **Progressive overload**: dupla progressão, RIR, redução após falhas, padrão aprendido do usuário | ✅ | `ProgressionEngine` |
| **PRs** (carga, reps na carga, 1RM estimado, volume) e **tendência** de 1RM | ✅ | `Records.kt` |
| **Dashboard de volume** semanal por músculo com mensagens | ✅ | `VolumeDashboard` |
| **Autorregulação**: avaliação do dia → índice de recuperação → ajuste do treino | ✅ | `core/recovery`, `SessionAdapter.forReadiness` |
| **Fadiga por músculo** (inclui esportes) | ✅ | `FatigueModel` |
| **Esportes** (kickboxing etc.) no agendamento da semana | ✅ | `WeekScheduler`, `sports.json` |
| **Dor/lesões**: sem diagnóstico, filtros por articulação, substituições | ✅ | `JointLimitation`, `SubstitutionEngine` |
| **Treino perdido** (A mover · B incorporar · C ignorar · D recalcular) | ✅ | `MissedWorkoutPlanner` |
| **Simulador "E se?"** (dias, tempo, casa × academia) | ✅ no `core` · fora do app desde a 0.4.0 | `ProgramSimulator` |
| **Semana de descarga (deload)** sugerida por queda persistente + prontidão baixa | ✅ | `DeloadAdvisor` |
| **Hidratação**: meta, registro +250/+500 ml | ✅ | `core/hydration` |
| **Lembretes locais** (treino do dia, sequência), sem servidor; água desligada no app desde a 0.5.0 | ✅ | `appcore/Reminders.kt`, `app/notify`, `NotificationsScreen` |
| **Nutrição**: metas de energia/proteína, registro por toque (alimento + porções); na CLI também em linguagem natural | ✅ no `core`/CLI · fora do app desde a 0.5.0 | `core/nutrition` |
| **Suplementos**: informação baseada em evidência, sem prescrição | ✅ | `supplements.json` |
| **Composição corporal**: IMC e cintura/altura com ressalvas | ✅ · ⬜ massa muscular estimada | `BodyMetrics` |
| **"Desinchar"** — flutuação de peso vs. tendência | ✅ | `WeightTrend` |
| **Tracker corporal** (peso, cintura) com gráfico e média móvel | ✅ | `BodyLogScreen`, `ProgressScreen` |
| **Progresso visual** (fotos frente/lado/costas, só no aparelho) | ✅ | `PhotosScreen` |
| **Sono**: registro, média e noites ≥ 7 h; entra no check-in | ✅ no `appcore` (check-in) · tela fora do app desde a 0.5.0 | `appcore` |
| **Cardio**: registro e minutos da semana vs. OMS | ✅ | `CardioScreen` |
| **Mobilidade** | 🟡 registro no `appcore` · fora do app desde a 0.5.0 | `appcore` |
| **Gamificação** discreta (XP, nível, streak) | ✅ | `core/gamification` |
| **Ferramentas**: anilhas, 1RM, volume, aquecimento | ✅ no `core` (aquecimento e 1RM no treino/Progresso) · tela fora do app desde a 0.5.0 | `core/tools`, `OneRepMax` |
| **Timer de descanso** (vibração + som) | ✅ | `WorkoutScreen` |
| **Semana** com status por dia (feito, perdido, replanejado); semanas anteriores (só consulta) e a próxima; qualquer dia abre o treino; fazer hoje o treino de outro dia; trocar dias de hoje em diante ou na próxima semana (só nessa semana ou todas), com desfazer | ✅ · calendário em Progresso | `WeekScreen`, `DayScreen`, `appcore/WeekReorder.kt` |
| **Animações** de navegação, toque, cronômetro em anel e comemoração (respeitam "remover animações") | ✅ | `app/ui/Motion.kt` |
| **Mapa muscular** | 🟡 barras de volume por músculo · ⬜ desenho | `ProgressScreen` |

## Evidências e IA

| Item | Status |
|---|---|
| Banco de evidências: fonte de cada afirmação, data de verificação, tiers S/A/B | ✅ |
| "🔬 Por que isso?" — recomendação → regra → evidência → fonte | ✅ `WhyService` |
| Conflito entre estudos exibido, sem consenso inventado | ✅ |
| Níveis de evidência (alta, moderada, limitada, inconclusiva) | ✅ |
| Fontes brasileiras (Ministério da Saúde: atividade física e alimentar; TACO) | ✅ |
| Evidence Update Engine | 🟡 tabela `evidence_updates` e `v_sources_to_verify`; ⬜ pipeline |
| **AI Coach local** (offline, sem custo): entende português, conversa, aprende, nunca prescreve sozinho | ✅ `coach` na CLI · fora do app por decisão de produto |
| Separação 🔵 FATO / 🟢 REGRA / 🟣 ASSISTENTE em todas as respostas | ✅ |

## Engenharia

| Item | Status |
|---|---|
| Testes de unidade, integração, banco, motor de regras, geração (216 cenários), prioridade por região (~300 cenários), questionário (90 combinações), UI (Robolectric), regressão e diálogo | ✅ ~920 testes |
| Banco distribuído não vazio (`fitness.db`) separado do `user.db` | ✅ |
| Privacidade: local, consentimento, exportar (JSON e CSV), cópia de segurança e restauração, apagar dados, sem permissão de internet | ✅ · ⬜ criptografia (SQLCipher) |
| App Android (Kotlin, telas em código, SQLite do sistema) — APK em `dist/` | ✅ v0.5.0 — ver [ADR 0004](adr/0004-apk-sem-agp.md) |
| Checagem de API do Android 8 no build | ✅ `:app:checkAndroidApi` |
