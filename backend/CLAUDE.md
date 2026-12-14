# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

**As regras e os padrões do backend estão em `backend/.specify/memory/constitution.md`.** Leia esse arquivo antes de escrever spec, plano ou código. Se algo aqui contradisser a constitution, vale a constitution.

## Contexto

API do CashMe, um app de finanças pessoais que projeta o saldo dia a dia pelos próximos 12 meses e diz quanto ainda dá para gastar hoje (o diário disponível). O `README.md` da raiz traz as regras de cálculo, os endpoints principais e o deploy no Railway. O `web/` (Angular) e o `ios/` (SwiftUI, com cliente gerado do OpenAPI) consomem esta API e não fazem conta de dinheiro.

## Compilar, testar e executar

Comandos a partir de `backend/`:

```bash
docker compose up -d     # PostgreSQL 16 com os bancos cashme e cashme_test (usuário/senha cashme)
mvn test                 # testes de unidade e de integração (usam o banco cashme_test; outro endereço com TEST_DB_URL)
mvn spring-boot:run      # API em http://localhost:8080, Swagger em /swagger-ui.html, contrato em /v3/api-docs
mvn -Dtest=InvoiceCalendarTest test   # uma classe de teste só
```

Variáveis: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET` (32+ caracteres), `CORS_ORIGINS`, `PORT`. O `Dockerfile` gera a imagem de produção sem rodar os testes.

## Arquitetura

Spring Boot 4, Java 21, pacote `com.cashme`, uma pasta por domínio com `controller/`, `service/`, `repository/`, `domain/entity/`, `domain/enums/` e `dtos/` (constitution, princípio V). O fluxo é: requisição → `*Controller` → `*Service` → `*Repository` → PostgreSQL.

- **Domínios:**
  - `user`: cadastro, login, perfil e fuso (`AuthController`, `UserService`), tokens de acesso JWT de 15 min e refresh rotativo de 30 dias (`TokenService`). `UserService.today(userId)` é o "hoje" no fuso do usuário.
  - `account`: contas e saldo de hoje. Conta do tipo reserva fica fora do saldo projetado.
  - `card`: cartões, faturas e pagamento de fatura. As datas de fechamento e vencimento ficam em `InvoiceCalendar` (regra pura, testada em `InvoiceCalendarTest`).
  - `movement`: lançamentos (entrada, saída, transferência), parcelamento (`InstallmentGroup`) e confirmação dos previstos.
  - `recurrence`: recorrências que geram lançamentos previstos até o fim do 12º mês. Uma rotina `@Scheduled` às 03:15 estende o horizonte (desligada no perfil `test`).
  - `projection`: tela Hoje, projeção dia a dia e resumo do mês. O saldo diário vem de um SQL com `NamedParameterJdbcTemplate`, o mesmo de `db/projecao_saldo.sql`.
  - `plan`: meta de sobra do mês.
  - `tag`: etiquetas dos lançamentos.
  - `importer`: importação de planilha (`SpreadsheetParser` com Apache POI), com prévia e confirmação.
- **Comum:** `common/` tem `Money` (centavos ↔ reais e parcelas), `BusinessException` (422), `NotFoundException` (404), `UnauthorizedException` (401), o `GlobalExceptionHandler` com `ProblemDetail`, `Months` (competência AAAA-MM) e `TimeConfig` (o `Clock` único). `security/` tem o `SecurityConfig` (JWT, rotas públicas em `/api/auth/**` e no Swagger), `CurrentUser.id()` e o OpenAPI.
- **Banco:** esquema só por Flyway em `src/main/resources/db/migration/` (`V1` a `V4`); o Hibernate só valida. Dinheiro em reais: `numeric(15,2)` no banco e `BigDecimal` no Java (`V4__dinheiro_em_reais.sql`, spec `001-dinheiro-bigdecimal`). O JSON da API continua em centavos (`...Cents`), convertidos só nos DTOs por `common/Money`. Datas sem hora.
- **Testes:** `ApiFlowTest` e `ImportFlowTest` passam pela API com MockMvc contra o `cashme_test`, com o relógio parado num `Clock` `@Primary`. `InvoiceCalendarTest`, `MoneyTest` e `SpreadsheetParserTest` são unitários.

## Desenvolvimento guiado por especificação (SDD)

Mudanças novas no backend seguem o fluxo SDD com os arquivos de `backend/.specify/`:

- `backend/.specify/memory/constitution.md`: as regras do projeto e do fluxo.
- `backend/.specify/templates/`: modelos `spec-template.md`, `plan-template.md` e `tasks-template.md`.

Cada feature ganha uma pasta `backend/specs/###-nome-da-feature/` (ex.: `backend/specs/001-meta-por-tag/`). A estrutura dessa pasta está em "Onde ficam as specs", na constitution. Para descobrir o próximo número, veja a maior pasta que já existe em `backend/specs/`. Os documentos obrigatórios são criados a partir dos modelos, nesta ordem:

1. `spec.md`: o quê e por quê, sem detalhes de implementação. Marque as dúvidas com `[PRECISA ESCLARECER: ...]` e pergunte ao usuário em vez de supor.
2. `plan.md`: como fazer, citando os requisitos da spec (RF-xx, US-xx), passando pela checagem da constitution e registrando os valores esperados calculados à mão.
3. `tasks.md`: tarefas pequenas `T###`, cada uma com o arquivo que altera e a história que atende.
4. Implementação: siga `tasks.md` na ordem, com os testes antes do código, e marque `[x]` em cada tarefa concluída.

As regras do fluxo (portões e aprovação entre etapas, ordem de correção, seções que não se aplicam, quando dispensar a spec) estão na seção "Fluxo de desenvolvimento (SDD)" da constitution. As regras de branch, commits, fechamento da feature e PR estão em "Git e entrega", e como os testes nascem dos valores calculados à mão está em "Conta à mão antes do código".
