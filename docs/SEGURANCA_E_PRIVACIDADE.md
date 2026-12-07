# Segurança e privacidade

## Segurança do usuário

**Triagem antes do primeiro treino** (`SafetyScreening`, perguntas em `safety_questions.json`, redação própria inspirada nos componentes da triagem pré-participação da ACSM — Riebe et al., 2015):

| Resposta "sim" | Resultado |
|---|---|
| Dor no peito, desmaio/tontura no esforço, falta de ar desproporcional/palpitações, restrição médica, cirurgia < 3 meses, gestação ou pós-parto < 6 meses | **Sem prescrição normal** — orientação para procurar um profissional. |
| Doença cardiovascular/metabólica/renal, pressão não controlada, medicação que altera a resposta ao esforço, dor atual | Programa gerado **com cautela**: avisos e filtros. |
| Limitação de mobilidade | Informativo: reduz exercícios com alta demanda de mobilidade. |

Também: menores de 18 anos são encaminhados (recomendações próprias da OMS); questionário incompleto não libera.

**Dor relatada**: o app nunca diagnostica. Cada exercício tem demanda 0–3 por articulação; a dor informada (0–10) define o máximo tolerado (leve exclui demanda alta; moderada exclui média; forte ≥ 7 exclui tudo que usa a articulação e orienta procurar avaliação).

**IA local**: camada de segurança antes do entendimento (ver [IA_LOCAL.md](IA_LOCAL.md)) — sinais de alerta, autolesão (CVV 188), estratégias de risco e hormônios.

**Suplementos**: só informação baseada em evidência, sempre com "não é recomendação individual".

## Privacidade (LGPD)

| Princípio | Como está implementado |
|---|---|
| Local por padrão | Dados pessoais só no `user.db` do aparelho. O APK não pede permissão de internet. Pede só vibração (fim do descanso) e, para os lembretes opcionais (Mais → Lembretes ou o convite da tela Hoje, tudo desligado por padrão), notificações — perguntada no Android 13+ só quando a pessoa liga um lembrete ou toca "Ligar" no convite — e "iniciar com o aparelho" para reagendar os alarmes locais. |
| Separação | `fitness.db` (conhecimento, sem dados pessoais) é separado do `user.db`; atualizar conteúdo nunca toca dados do usuário. |
| Consentimento | Tabela `consents` granular e auditável (armazenamento, coach, fotos, analytics, backup). |
| Minimização | O coach lê o perfil localmente e não registra conversas sem consentimento (`ai_messages`). |
| Apagar dados | `ON DELETE CASCADE` em todas as tabelas: remover o usuário remove tudo (testado). |
| Exportar | Mais → Perfil e dados → "Exportar meus dados": todas as tabelas do `user.db` em JSON, salvo onde o usuário escolher (sem permissões). Mais → Importar, exportar e cópia de segurança: histórico em CSV e cópia completa (com restauração), também via seletor de arquivos do sistema. |
| Compartilhar com o personal | Só quando a pessoa toca "Enviar": o plano (`FK1P:`) leva exercícios e prescrição; o relatório do aluno (`FK1R:`) leva o nome informado, o nome do plano, o período, os treinos feitos (cargas, repetições, RIR e como foi o treino) e o recado — nada de peso, medidas, triagem, dores ou fotos. O texto vai pelo app de mensagem que a pessoa escolher; o FitKingIA continua sem internet. No modo personal, os dados dos alunos ficam só no aparelho do personal e são apagados com "Apagar meus dados". |
| Fotos | Copiadas para o armazenamento privado do app; não vão para a galeria nem saem do aparelho; apagadas junto com os dados. |
| Backup | `allowBackup=false`: o Android não copia o `user.db` para a nuvem. A cópia de segurança é manual: um arquivo salvo onde a pessoa escolher (ele contém todos os dados pessoais, sem as fotos). |
| Criptografia | Planejado: SQLCipher para o `user.db` e as fotos. |
| Logs | Sem dados pessoais em logs; `recommendation_log` guarda só regra, versão e conteúdo da recomendação. |
