# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

**As regras e os padrões do backend estão em `.specify/memory/`.** A `constitution.md` é o índice: leia-a, e os documentos que a tabela da seção "SDD" pede para a fase, antes de escrever spec, plano ou código. Se algo aqui contradisser a constitution, vale a constitution.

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

O CI (`.github/workflows/backend.yml`) roda `mvn test` com um PostgreSQL 16 em todo PR e push na `main` que toca `backend/`. O check `Backend (mvn test)` é obrigatório na `main`, e o Railway só publica a API depois que ele passa (*Wait for CI*).

Variáveis: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET` (32+ caracteres), `CORS_ORIGINS`, `PORT` e, para o Open Finance, `PLUGGY_CLIENT_ID`, `PLUGGY_CLIENT_SECRET`, `PLUGGY_WEBHOOK_SECRET` e `PLUGGY_INCLUDE_SANDBOX` (só local). O `Dockerfile` gera a imagem de produção sem rodar os testes.

## Arquitetura

Spring Boot 4, Java 21, pacote `com.cashme`, uma pasta por domínio com `controller/`, `service/`, `repository/`, `domain/entity/`, `domain/enums/` e `dtos/` (ADR-0001). O fluxo é: requisição → `*Controller` → `*Service` → `*Repository` → PostgreSQL.

- **Domínios:**
  - `user`: cadastro, login, perfil e fuso (`AuthController`, `UserService`), tokens de acesso JWT de 15 min e refresh rotativo de 30 dias (`TokenService`). `UserService.today(userId)` é o "hoje" no fuso do usuário.
  - `account`: contas e saldo de hoje. Conta do tipo reserva fica fora do saldo projetado.
  - `card`: cartões, faturas e pagamento de fatura (`InvoiceService.pay`, usado pela tela e pelo Open Finance). As datas de fechamento e vencimento ficam em `InvoiceCalendar` (regra pura, testada em `InvoiceCalendarTest`). `CreditCard` é a fatura do banco (uma ativa por banco, `BankName`) e `CardNumber` são os cartões dela (V6); `CardMergeService` junta dois cadastros do mesmo banco, `BankInvoiceOrganizer` faz isso sozinho com os cadastros antigos quando a API sobe e `InvoiceMonthService` monta a tela Faturas. Testes em `InvoiceByBankFlowTest`.
  - `movement`: lançamentos (entrada, saída, transferência), parcelamento (`InstallmentGroup`) e confirmação dos previstos.
  - `recurrence`: recorrências que geram lançamentos previstos até o fim do 12º mês. Uma rotina `@Scheduled` às 03:15 estende o horizonte (desligada no perfil `test`).
  - `projection`: tela Hoje, projeção dia a dia e resumo do mês. O saldo diário vem de um SQL com `NamedParameterJdbcTemplate`, o mesmo de `db/projecao_saldo.sql`.
  - `plan`: meta de sobra do mês.
  - `tag`: etiquetas dos lançamentos.
  - `importer`: importação de planilha (`SpreadsheetParser` com Apache POI), com prévia e confirmação.
  - `shortcut`: atalho do iPhone (spec `007-compras-na-hora`). `ShortcutKeyService` gera chaves pessoais (guardadas só como SHA-256), cada uma com destino fixo (conta ou cartão); `POST /api/shortcut/purchases` (público, header `X-CashMe-Key`) lança a compra do Apple Pay como saída realizada de hoje, sem repetir a mesma no mesmo minuto. `ShortcutAmount` lê o valor ("R$ 14,90").
  - `openfinance`: Open Finance pela Pluggy (spec `002-open-finance-pluggy`). `client/PluggyHttpClient` fala com a API da Pluggy por `RestClient` (sem SDK); `ConnectionService` gera o connect token e registra conexões com data de corte; o webhook (`PluggyWebhookController`, público, header `X-Webhook-Secret`) só grava o aviso em `pluggy_webhook_event`, e o `WebhookProcessor` (`@Scheduled`, desligado no perfil `test`) chama o `SyncService`, que relê item, contas e transações (o registro da conexão também sincroniza na hora, e uma rotina de reserva relê todas as conexões a cada 6 h; o `RefreshService` pede à Pluggy 6 atualizações por dia, spec `007`) e chama o `AutoPostingService`. Este lança o que é da data de corte em diante sem alterar nada existente: `MovementMatcher` (regra pura) reconhece o lançamento que já existe; `BankTransactionRules` diz se a transação pode virar lançamento. Os cartões não passam por aí: o `BankInvoiceService` deixa a fatura igual à do banco (spec `006`, regras puras em `BankInvoiceRules`, testes em `BankInvoiceFlowTest`), e o total de uma fatura vem sempre da view `invoice_amount`. Nos testes a Pluggy é o `FakePluggyClient`; o `PluggyCompraSimulacaoTest` liga nele o `PluggyHttpClient` de verdade contra uma Pluggy simulada em HTTP.
- **Comum:** `common/` tem `Money` (centavos ↔ reais e parcelas), `BusinessException` (422), `NotFoundException` (404), `UnauthorizedException` (401), o `GlobalExceptionHandler` com `ProblemDetail`, `Months` (competência AAAA-MM) e `TimeConfig` (o `Clock` único). `security/` tem o `SecurityConfig` (JWT, rotas públicas em `/api/auth/**` e no Swagger), `CurrentUser.id()` e o OpenAPI.
- **Banco:** esquema só por Flyway em `src/main/resources/db/migration/` (`V1` a `V8`); o Hibernate só valida. Dinheiro em reais: `numeric(15,2)` no banco e `BigDecimal` no Java (`V4__dinheiro_em_reais.sql`, spec `001-dinheiro-bigdecimal`). O JSON da API continua em centavos (`...Cents`), convertidos só nos DTOs por `common/Money`. Datas sem hora.
- **Testes:** `ApiFlowTest`, `ImportFlowTest`, `OpenFinanceFlowTest`, `PluggyCompraSimulacaoTest` e `ShortcutFlowTest`, assim como `InvoiceByBankFlowTest`, passam pela API com MockMvc contra o `cashme_test`, com o relógio parado num `Clock` `@Primary`. `CalculationRulesFlowTest` faz o mesmo com um relógio ajustável (RN-01, RN-02, RN-06 e RN-08). `InvoiceCalendarTest`, `MoneyTest`, `SpreadsheetParserTest`, `BankTransactionRulesTest`, `MovementMatcherTest` e `ShortcutAmountTest` são unitários. `ArchitectureTest` (ArchUnit) verifica CS-03 a CS-06 no código da API e confere cada regra contra um exemplo que a quebra, em `src/test/java/archfixture/` (fora de `com.cashme` para o Spring e o Hibernate não o carregarem).

## Desenvolvimento guiado por especificação (SDD)

Este projeto segue Spec-Driven Development. A constitution fica em `.specify/memory/constitution.md` (caminhos relativos a `backend/`): é um índice curto com os inegociáveis e a governança, e aponta para os demais documentos.

Não carregue tudo sempre. Leia só o que a fase pede (todos em `.specify/memory/`):

| Fase | Leia |
|------|------|
| Sempre | `constitution.md`, `project-rules.md` |
| specify (`spec.md`) | `business-rules.md` |
| plan (`plan.md`) | `business-rules.md`, `architecture/quality-attributes.md`, `architecture/decisions/` (README + ADRs que se aplicam), `architecture/variances.md`, `architecture/design-principles.md` |
| tasks (`tasks.md`) | `code-standards.md` |
| implement | `code-standards.md`, `architecture/design-principles.md` |

- Cada feature ganha uma pasta `specs/###-nome-da-feature/` com `spec.md`, `plan.md` e `tasks.md`, criados nessa ordem a partir dos modelos em `.specify/templates/` (RP-01, RP-02). Para o próximo número, veja a maior pasta em `specs/`.
- Cite as regras pelo ID (RN-xx, AQ-xx, ADR-xxxx, VAR-xx, PD-xx, RP-xx, CS-xx).
- Marque as dúvidas da spec com `[PRECISA ESCLARECER: ...]` e pergunte ao usuário em vez de supor; só avance de etapa com o documento aprovado (RP-03).
- Valores esperados são calculados à mão no plano antes dos testes, e os testes vêm antes do código (RP-10).
- Nunca edite um ADR aceito: proponha um novo que o substitua.
- Se o plano precisar quebrar um ADR, pare e peça ao usuário a aprovação de uma variância antes de seguir.
- Branch, commits, Definition of Done e PR estão em RP-06 a RP-08.
