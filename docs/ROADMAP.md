# Roadmap

## ✅ Fase 1 — Fundação (concluída)
Motor determinístico (`core`), banco de conhecimento com evidências (`knowledge`), IA local offline (`coach`), CLI. Detalhe em [VISAO.md](VISAO.md).

## ✅ Fase 2 — App Android (concluída, v0.1.0)
- `appcore` (lógica testável na JVM) + `app` (telas em código), APK montado sem AGP — [ADR 0004](adr/0004-apk-sem-agp.md).
- Questionário só de toque, programa gerado pelo motor, Hoje (pouco tempo, check-in, treino perdido A–D, água, sono), execução do treino (carga sugerida, aquecimento, anilhas, RIR, cronômetro, PRs, XP), Semana, Progresso (volume, 1RM, deload, recordes, peso/cintura, fotos), nutrição, cardio, mobilidade, suplementos, evidências, simulador, ferramentas, perfil, exportar e apagar dados.
- `user.db` no aparelho com o schema de `user.sql`; `fitness.db` empacotado nos assets e renovado a cada atualização do APK.
- Testes de UI com Robolectric, capturas de tela e checagem de API do Android 8 no build.

## ✅ Fase 2.1 — Treino que faz sentido para o objetivo (concluída, v0.2.0)
- Prioridade por região no questionário (ex.: glúteos) com redistribuição real de volume, frequência mínima e ordem; modelos com ênfase em glúteos (2–6 dias) e em pernas (3–5 dias); "Inferiores" (dia de pernas da divisão superiores/inferiores) diferenciado de "Pernas" (dia completo da divisão empurrar/puxar/pernas), com sessões de quadríceps × glúteos e posterior.
- Checagem "seu objetivo × seu treino" em números, com aviso quando não dá.
- 11 aparelhos e 17 exercícios novos; ilustrações animadas próprias para todos os exercícios.
- Ver o treino de qualquer dia, fazer hoje o de outro dia e trocar a ordem da semana.
- Lembretes locais (água, treino, sequência); termos em português; animações.
- Revisão adversarial independente do motor (centenas de perfis) com os achados corrigidos.

## ✅ Fase 2.2 — O treino é seu (concluída, v0.3.0)
Guiada por uma [pesquisa sobre os apps de treino mais usados](PESQUISA_APPS.md).
- Começo por caminhos (treino próprio, do personal, app monta, personal) com questionário rápido.
- Meus treinos: montar, editar, colar a ficha em texto, 7 modelos prontos, exercícios personalizados; o motor fica opcional e não troca o plano da pessoa.
- Modo personal ↔ aluno por mensagem, sem servidor (códigos `FK1P:`/`FK1R:`).
- Só hoje: outro lugar e dor; bi-set no treino; anotação fixa por exercício.
- Calendário, relatório do mês, CSV (importar/exportar), cópia de segurança e restauração, cronômetro de intervalos.

## ✅ Fase 2.4 — Mais simples (concluída, v0.5.0)
- Saíram do app: ferramentas/anilhas, mobilidade, cardio, sono, água (registro e lembrete), nutrição, cronômetro de intervalos e o relatório do aluno (o personal ainda lê `FK1R:`). Os motores continuam no `core` e na CLI.
- Visual novo (kit em `app/ui/Kit.kt`): cartão do treino de hoje, pílulas de ajuste, listas com miniatura, seções recolhíveis, folha de baixo, Progresso em abas.
- Catálogo com seleção múltipla; troca recomendada (motor de substituição) em todo lugar onde se troca exercício.
- Reordenar segurando e arrastando (`app/ui/DragList.kt`), acessível pelo leitor de tela.
- Foto própria por exercício (preferência `exercise_photo:<id>`, arquivo no armazenamento privado).

## ✅ Fase 2.3 — Cole do jeito que estiver (concluída, v0.4.0)
- Começo sem questionário; perfil opcional; o app não monta mais treino (motor só na CLI e nas análises).
- Ficha colada em qualquer formato com nomes exatos, palpites marcados para conferir, cardio e observações do dia (`user.db` v4).
- Editor com reordenar dias e exercícios e "nome no seu plano"; catálogo por grupo muscular com figura e para que serve.

## Fase 3 — Próximos passos do app
- Modelos prontos como seeds do `knowledge` (com `basis` e fonte), em vez de estruturas no `appcore`.
- Tipos de série (drop, falha), progressão configurável por exercício (parâmetros no `rules.json`), inventário de anilhas e halteres por academia.
- Voz (descanso, próxima carga) com o TTS do aparelho; detecção de platô.
- QR para o código do plano (gerar no app; ler depende da câmera do aparelho).
- Criptografia do `user.db` (SQLCipher) e das fotos.
- Modelos com ênfase em superiores (costas, braços) para quem prioriza uma região de cima com poucos dias.
- Linha do tempo de PRs; mapa muscular desenhado.
- Exercícios de mobilidade guiados no banco (hoje a mobilidade é só registro).
- Correlações pessoais: sono × desempenho, prontidão × volume (sem diagnóstico).
- Chave de release e publicação.

## Fase 4 — Conhecimento
- Importar a TACO completa (conferindo contra o PDF original) e porções caseiras — hoje são 10 alimentos verificados.
- Ampliar exercícios (alvo: 300+), afirmações e regras.
- **Evidence Update Engine**: busca periódica de publicações → fila `evidence_updates` → revisão humana → nova `content_version`.

## Fase 5 — IA local (opcional)
- O `coach` segue disponível na CLI. Se um dia entrar no app, será como tela opcional, nunca no fluxo principal (o app é guiado por alternativas).
