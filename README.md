# FitKingIA

**Sistema de apoio à decisão para treino, composição corporal e hábitos — app Android offline, motor de regras e evidências rastreáveis.**

O FitKingIA não deixa uma IA "inventar treino". No app, **o treino é o seu** (ou o do seu personal): você cola a ficha do jeito que estiver ou monta pelo catálogo, e o app segue, registra e analisa com regras e evidências — offline, no aparelho, sem custo por uso. O **motor determinístico** (regras + banco de dados + evidências) continua no projeto (CLI e análises). Toda recomendação responde à pergunta *"por que você está me recomendando isso?"* com a cadeia **recomendação → regra → evidência → fonte**.

```
🔵 FATO        "O ACSM (2026) associou ≥10 séries/semana a mais hipertrofia."      → vem de fontes verificadas
🟢 REGRA       "Para o seu perfil, o motor definiu 8–16 séries/semana, alvo 12."   → decisão determinística, auditável
🟣 ASSISTENTE  "Entendi: você tem 35 minutos hoje."                                → só na IA local da CLI; nunca decide prescrição
```

## 📱 App Android

**Baixe o APK:** [`dist/FitKingIA-0.5.0.apk`](dist/FitKingIA-0.5.0.apk) (Android 8.0+, sem internet, sem conta). Instala por cima da 0.1.0–0.4.0 sem perder dados.
No celular: abrir o arquivo → permitir "instalar apps desconhecidos" para o gerenciador de arquivos/navegador → Instalar.

### Novidades da 0.5.0 — mais simples, mais direto

- **Menos coisa**: saíram do app ferramentas/anilhas, mobilidade, cardio, sono, água (registro e lembrete), nutrição, cronômetro de intervalos e o relatório do aluno para o personal. O app fica no treino: Hoje, Semana, Progresso e Mais com três grupos (Treino, Você, Saiba mais). Os dados antigos continuam no aparelho e na cópia de segurança; o personal ainda lê relatórios `FK1R:` recebidos.
- **Visual novo**: cartão do treino de hoje em destaque com "▶ Começar treino", ajustes do dia em pílulas (⚡ Pouco tempo, 📍 Outro lugar, 🤕 Dor hoje, 🙂 Como estou, 🔄 Trocar treino) e o detalhe recolhido em "Ajustes de hoje"; listas de exercícios com miniatura, nome e séries × repetições; semana em círculos; Progresso em abas (Treinos, Força, Corpo) com os números da semana no topo; folha de baixo deslizando e seções que abrem no lugar, com animação.
- **Montar o treino mais rápido**: no dia do plano, "＋ Adicionar" abre o catálogo por grupo muscular em pílulas (Peito, Costas, Glúteos…) e dá para **marcar vários exercícios** e adicionar de uma vez.
- **Troca recomendada**: em qualquer exercício (no plano, no dia de hoje, no treino ou na ficha colada), ⇄ mostra **os recomendados para trocar** — os mais parecidos primeiro (mesmo movimento, mesmos músculos), o primeiro marcado "⭐ Mais parecido" —, e o catálogo continua a um toque. O nome da sua ficha continua o mesmo.
- **Segurar e arrastar**: no editor, dias e exercícios mudam de ordem segurando e arrastando (ou pela alça ≡); sem setas. O leitor de tela oferece "Mover para cima/baixo".
- **Treino**: séries em lista (feitas ✓, a atual, as que faltam), sugestão de carga dentro do cartão de registro, aquecimento recolhido; "Registrar série" aparece sem rolar.
- **Foto sua em cada exercício**: "📷 Usar uma foto minha" (a máquina da sua academia, a sua execução) troca a ilustração nas listas e no treino. A foto fica só no aparelho, reduzida, e some ao apagar os dados. Fotos de bancos de outros apps ou academias não podem ser copiadas (têm direitos autorais); por isso o app usa ilustrações próprias e, se quiser, as suas fotos.

![0.5.0: Hoje com cartão do treino e pílulas, treino com séries em lista, dia do plano com arrastar e trocar, recomendados para trocar](docs/img/telas-10.png)
![0.5.0: catálogo por grupo com seleção múltipla, Progresso em abas, exercício com números grandes e Mais enxuto](docs/img/telas-11.png)

### Novidades da 0.4.0 — cole do jeito que estiver

- **Sem questionário para começar**: "Já tenho meu treino", "Meu personal me mandou um treino" e "Sou personal" abrem direto. O perfil (idade, peso, triagem de segurança) é **opcional**, em Mais → Perfil e dados; água e nutrição explicam que precisam dele. O app **não monta mais treino sozinho**: saíram "Quero que o app monte", "Gerado pelo app", o simulador e o "refazer programa" (registrar dor também não mexe no treino).
- **Ficha colada reconhecida inteira**: dias pelo dia da semana ou "Treino A", o nome exato de cada exercício como está na ficha ("Leg Press 45º"), séries e repetições em qualquer forma ("4 séries x 10 a 12 repetições", "3 a 4 séries de 8", "4x10", "3 séries x 45 segundos a 1 minuto"), descanso, falha, RPE, bi-set/tri-set, observações e técnicas (drop, rest-pause…) e **cardio do dia**. Cada exercício fica ligado a um do app (figura, cargas, histórico): pelo nome quando há certeza, senão um **palpite pelo tipo de movimento**, marcado com ❓ para você conferir e trocar — o nome da sua ficha continua o mesmo.
- **Revisão antes de salvar** e **editor**: "✅ Salvar e usar este treino" direto da revisão; no editor, "↕️ Reordenar dias e exercícios" com setas, "Nome no seu plano" separado do "Exercício do app" e observações do dia.
- **Catálogo por grupo muscular**: Peito, Costas, Ombros, Bíceps, Tríceps, Antebraço, Glúteos, Quadríceps, Posterior de coxa, Adutores, Panturrilha e Abdômen — cada exercício com a figura, **para que serve** (músculo em foco, o que também trabalha, tipo de movimento e equipamento, tirados do banco) e "Como fazer". Também em Mais → Exercícios por grupo muscular.
- **Cardio do dia** na Hoje, no dia e no treino, com "🚶 Registrar cardio" já preenchido com a atividade e os minutos do texto.

![0.4.0: começo sem questionário, ficha colada com nomes exatos e palpites, conferir exercício e cardio do dia](docs/img/telas-8.png)
![0.4.0: catálogo por grupo muscular, Costas com figura e para que serve, como fazer e reordenar](docs/img/telas-9.png)

### Novidades da 0.3.0 — o treino é seu

Na primeira abertura o app pergunta **como você quer treinar**: "Já tenho meu treino", "Meu personal me mandou um treino", "Quero que o app monte" (o questionário completo de antes) ou "Sou personal". O motor de regras continua lá, mas agora é **opcional**: o app segue o plano que você usa sem trocar seus exercícios — só analisa e avisa. O que entrou veio de uma [pesquisa sobre os apps de treino mais usados](docs/PESQUISA_APPS.md).

- **Meus treinos**: monte do zero (dias, exercícios, séries, repetições ou tempo, RIR, descanso, observação, bi-set), **cole a ficha em texto** ("Supino reto 4x10", "Tríceps corda + francês 3x12") ou comece de **7 modelos prontos**; vários planos salvos, um em uso; análise de volume por músculo e do tempo de cada dia. Exercícios **personalizados**.
- **Personal ↔ aluno sem servidor**: o personal cadastra alunos, monta um plano para cada um e manda por qualquer app de mensagem (um código `FK1P:` dentro do texto); o aluno abre pelo "Compartilhar" ou colando, treina e devolve um **relatório** (`FK1R:`) com adesão, séries e evolução das cargas.
- **Treino que se ajusta ao dia**: "📍 Outro lugar" (só hoje, os exercícios sem o equipamento do local viram o substituto mais parecido, mesmas séries e repetições) e "🤕 Dor hoje" (articulação + intensidade), além de "⚡ Pouco tempo" e "🙂 Como estou".
- **Caderno de treino**: bi-set alternando os exercícios com descanso só no fim da volta, anotação fixa por exercício (ajuste do aparelho), "última vez" em cada exercício.
- **Análises**: calendário de 17 semanas, relatório do mês (com a diferença para o mês anterior), todos os exercícios registrados com histórico.
- **Dados**: importar histórico em CSV (Strong, Hevy ou planilha), exportar CSV, cópia de segurança completa e restauração.
- **Cronômetro de intervalos**: EMOM, Tabata, AMRAP e intervalos livres, com bipe e tela ligada.

### O que já existia

Tudo é **por toque** — nada para digitar (exceto nomes e fichas coladas):

1. **Perfil (opcional)**, por toque: sexo, idade, altura, peso, objetivo, experiência, local, dias, atividade, triagem de segurança e dores. No resumo, tocar numa linha volta à pergunta.
2. O **motor determinístico** (CLI) gera programas e mostra *por quê* e **"Seu objetivo × seu treino"**; no app ele não monta treino — quem tinha um programa gerado nas versões anteriores continua com ele, editável em Meus treinos.
3. **Hoje**: treino do dia já ajustado; "⚡ Pouco tempo" (20–60 min) e "🙂 Como estou" (avaliação → índice de recuperação) refazem a sessão; "🔄 Trocar treino" por outro da semana; treino perdido abre as opções A–D.
4. **Semana**: "‹ Anterior / Próxima ›" navega entre as semanas que passaram (só consulta: o que foi feito e o que ficou sem fazer), a atual e a próxima; tocar num dia mostra o treino; "Fazer este treino hoje" (desta semana) e "Trocar com outro dia" (de hoje em diante ou na próxima semana; só nessa semana ou todas), com avisos de pernas em dias seguidos ou perto do esporte e "↩️ Desfazer".
5. **Treino**: ilustração animada do movimento ("👁 Ver o movimento"), carga sugerida pelo seu histórico (dupla progressão), aquecimento, séries por toque (carga, repetições, RIR), cronômetro de descanso em anel com vibração, troca de exercício com os recomendados, resumo com recordes, XP e confete.
6. **Progresso** (abas Treinos, Força e Corpo): consistência, calendário, séries da semana por músculo, recordes, 1RM estimado e tendência, sugestão de semana de descarga, peso e cintura (média móvel, IMC, cintura/altura), fotos de progresso.
7. **Mais**: meus treinos, receber treino, exercícios por grupo muscular, **lembretes** (treino do dia e sequência — notificações do próprio aparelho, desligadas até você ligar), modo personal, perfil (opcional) e dores, importar/exportar e cópia de segurança, suplementos, evidências, sobre.

As "fotos" dos exercícios são **ilustrações animadas desenhadas pelo próprio app** (119 movimentos, todos os 125 exercícios mapeados; para iniciantes a ilustração já vem aberta no treino) — não usamos fotos de terceiros. Desde a 0.5.0 dá para pôr **uma foto sua** em cada exercício. Navegação com transições curtas, toques com mola e animações que respeitam a opção "remover animações" do Android (sem animação, a ilustração mostra o início e o fim do movimento lado a lado).

![Telas](docs/img/telas-1.png)
![Telas](docs/img/telas-2.png)
![Prioridade, objetivo × treino, ilustração do exercício e descanso](docs/img/telas-3.png)
![Semana: ver qualquer dia, trocar dias, trocar o treino de hoje e lembretes](docs/img/telas-4.png)
![0.3.0: começo por caminhos, modelos prontos, editor do plano e ficha colada](docs/img/telas-5.png)
![0.3.0: outro lugar hoje, bi-set no treino, meus treinos e cronômetro de intervalos](docs/img/telas-6.png)
![0.3.0: modo personal, aluno, relatório do mês e importar/exportar](docs/img/telas-7.png)

> A IA de conversa (`coach`) continua no repositório e na CLI, mas **não entra no app**: o app é guiado só por alternativas, como pedido. Nenhuma parte usa LLM pago.

## Módulos

| Módulo | O que faz |
|---|---|
| [`core`](core/) | Domínio puro em Kotlin (sem IO, sem Android). Motores: triagem de segurança, gerador de programa, seleção e substituição de exercícios, volume semanal com contagem fracionada, ajuste ao tempo, agendamento com esportes, dupla progressão, PRs, tendência de 1RM, semana de descarga, índice de recuperação, prioridade por região com checagem "objetivo × treino", fadiga, dashboard de volume, treino perdido (A–D), simulador "e se?", hidratação, nutrição, IMC/cintura-altura, flutuação de peso, anilhas, aquecimento, gamificação e "🔬 Por que isso?". |
| [`knowledge`](knowledge/) | Banco de conhecimento: seeds JSON revisáveis → `fitness.db` (SQLite). 125 exercícios, 23 padrões de movimento, 15 divisões (inclui modelos com ênfase em glúteos e em pernas), 35 fontes verificadas, 28 afirmações (2 com evidência conflitante), 19 regras parametrizadas, alimentos TACO, 5 suplementos. Schema do `user.db`, validador de integridade e acesso SQL comum à JVM e ao Android. |
| [`appcore`](appcore/) | Lógica do app sem Android: perfil opcional só de toque, repositório do `user.db` e casos de uso (programa, planos próprios, ficha em texto com nomes exatos e palpites, catálogo por grupo muscular, códigos de compartilhamento, modo personal, ajustes só de hoje, supersérie, semana, treino perdido, autorregulação, execução, PRs, XP, água, sono, nutrição, corpo, CSV, cópia de segurança, relatórios). Testado na JVM. |
| [`app`](app/) | App Android (telas em código, sem AndroidX) montado **sem o Android Gradle Plugin** — ver [ADR 0004](docs/adr/0004-apk-sem-agp.md). |
| [`coach`](coach/) | IA local de conversa em português (classificador + entidades + evidências), offline. Ver [docs/IA_LOCAL.md](docs/IA_LOCAL.md). |
| [`cli`](cli/) | `fitking`: ferramenta de terminal que exercita todos os motores e o chat. |

## Rodando

Requer JDK 21. Para o APK, as ferramentas Android livres do Ubuntu:

```bash
sudo apt-get install aapt dalvik-exchange libandroid-23-java zipalign apksigner zip

./gradlew build                                   # compila e roda os ~900 testes (inclui UI com Robolectric)
./gradlew :app:apk                                # APK assinado em app/build/outputs/ (+ checagem de API do Android 8)
./gradlew :app:test -Pscreenshots                 # capturas das telas em app/build/screenshots/
./gradlew :knowledge:buildKnowledgeDb             # gera knowledge/build/fitness.db + relatório de integridade
./gradlew :cli:installDist                        # instala o fitking em cli/build/install/fitking

F=cli/build/install/fitking/bin/fitking
$F demo                                           # passeio por todas as funções
$F programa                                       # programa do perfil de exemplo
$F porque supino                                  # 🔬 regra → evidência → fonte
$F substituir agachamento joelho                  # substituições com dor relatada
$F simular                                        # 3 × 4 × 5 dias
$F coach                                          # 💬 chat com a IA local (só na CLI)
```

## Princípios

1. **O motor decide.** Nenhuma prescrição sai de texto gerado; o app explica cada decisão com a regra e as fontes.
2. **Toda afirmação tem fonte e data de verificação.** Fontes pendentes são marcadas como pendentes; números não verificados ficam vazios, nunca inventados.
3. **Evidência conflitante é mostrada, não resolvida à força.**
4. **Segurança antes de tudo.** Sinais de alerta interrompem a prescrição; o app não diagnostica.
5. **Local primeiro.** Dados pessoais no `user.db` do aparelho, separado do conhecimento; o app não tem permissão de internet.
6. **Determinismo e testes.** Mesma entrada → mesmo programa; 216 cenários de perfil no motor, ~300 cenários de prioridade por região e 90 combinações de respostas do questionário testadas de ponta a ponta.

## Documentação

- [Visão e status das funcionalidades](docs/VISAO.md)
- [Arquitetura](docs/ARQUITETURA.md)
- [IA local](docs/IA_LOCAL.md)
- [Política de evidências](docs/EVIDENCIAS.md)
- [Segurança e privacidade](docs/SEGURANCA_E_PRIVACIDADE.md)
- [Roadmap](docs/ROADMAP.md)
- [Pesquisa: o que os apps de treino oferecem](docs/PESQUISA_APPS.md)
- Decisões de arquitetura: [ADR 0001](docs/adr/0001-motor-deterministico.md) · [ADR 0002](docs/adr/0002-dois-bancos-sqlite.md) · [ADR 0003](docs/adr/0003-ia-local-sem-llm.md) · [ADR 0004](docs/adr/0004-apk-sem-agp.md)

> ⚠️ O FitKingIA é uma ferramenta de apoio e educação. Não substitui avaliação médica, fisioterapêutica ou nutricional.
