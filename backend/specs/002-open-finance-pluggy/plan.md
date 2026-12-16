# Plano de implementação: Conexão com bancos por Open Finance (Pluggy)

**ID:** 002-open-finance-pluggy
**Spec:** [./spec.md](./spec.md)
**Status:** Em revisão

> **Regra de ouro:** este plano descreve **COMO** a spec será atendida.
> Toda decisão aponta para um requisito da spec (RF-xx / RNF-xx / US-xx)
> e respeita a constitution (`.specify/memory/constitution.md` e os documentos que ela indexa).
> Este plano foi escrito junto com a spec, a pedido do usuário, usando as respostas propostas na seção 11 da spec. Ele só vale depois que a spec for aprovada (RP-03).

---

## 1. Resumo

Um domínio novo, `openfinance`, segue o passo a passo da Pluggy: (1) a API troca `PLUGGY_CLIENT_ID`/`PLUGGY_CLIENT_SECRET` por uma API key (válida por 2 h, guardada em memória) e gera um **connect token** por conexão, com `options.clientUserId` = id do usuário do CashMe; (2) o web abre o **Pluggy Connect** com o `pluggy-connect-sdk` (o mesmo SDK que o `react-pluggy-connect` embrulha) e, no `onSuccess`, registra o `item.id` na API; (3) a Pluggy chama o **webhook** `POST /api/webhooks/pluggy`, que confere o segredo, grava o aviso e responde 200 em milissegundos; uma rotina `@Scheduled` processa os avisos gravados (RF-05, RNF-06); (4) o processamento busca o item, as **contas** (`GET /accounts?itemId=`) e as **transações** (`GET /v2/transactions`, paginado por cursor) e grava tudo em tabelas próprias, sem tocar no saldo (RF-19). A revisão (US-04) transforma transações confirmadas em lançamentos realizados chamando o `MovementService.create` de hoje, o que reaproveita RN-02 e RN-03 sem regra nova de cálculo. A chamada à Pluggy é HTTP direto com o `RestClient` do Spring, sem SDK novo (D-01).

## 2. Contexto técnico

| Item | Escolha |
|------|---------|
| Linguagem / versão | Java 21 |
| Framework principal | Spring Boot 4 (Web MVC, Data JPA, Security com JWT, Validation) |
| Armazenamento | PostgreSQL 16, esquema por Flyway (`V5`) |
| Testes | JUnit 5 + AssertJ; integração com `@SpringBootTest` + MockMvc no banco `cashme_test`, com a Pluggy trocada por um `FakePluggyClient` `@Primary` |
| Plataforma de execução | container Docker no Railway (`backend/Dockerfile`) |
| Dependências novas | backend: nenhuma (PD-03, D-01). web: `pluggy-connect-sdk` (D-06) |
| Restrições | credenciais só em variáveis de ambiente; o webhook responde em < 5 s; web e iOS atuais continuam funcionando |

**Variáveis de ambiente novas (Railway, definidas pelo Lucas):**

| Variável | Uso | Padrão |
|----------|-----|--------|
| `PLUGGY_CLIENT_ID` | client id da aplicação na Pluggy | vazio (feature desligada) |
| `PLUGGY_CLIENT_SECRET` | client secret | vazio |
| `PLUGGY_WEBHOOK_SECRET` | segredo que a Pluggy manda no header `X-Webhook-Secret` | vazio (webhook recusa tudo) |
| `PLUGGY_INCLUDE_SANDBOX` | mostra os bancos de teste no Connect | `true` |
| `PLUGGY_BASE_URL` | URL da API | `https://api.pluggy.ai` |

Os nomes têm o prefixo `PLUGGY_` (e não `CLIENT_ID`/`CLIENT_SECRET` do exemplo da Pluggy) para não colidir com outras credenciais no Railway. O `application.yml` só referencia as variáveis, sem valor real (RNF-03).

## 3. Checagem da constitution

### 3.1 Inegociáveis (`constitution.md`)
| Inegociável | Atende? | Observação |
|-------------|---------|------------|
| Spec e plan aprovados antes do código (RP-01) | ✅ | Nenhum código antes da aprovação de spec, plano e tarefas |
| Testes antes da implementação, com conta à mão (RP-10) | ✅ | Seção 8.1; cada fase do `tasks.md` começa pela conta e pelos testes |
| Nenhum ADR quebrado sem variância | ✅ | Nenhum ADR quebrado (3.3) |

### 3.2 Atributos de qualidade afetados (`architecture/quality-attributes.md`)
| Atributo de qualidade | Impacto da feature | Como a meta é mantida/verificada |
|----------------|--------------------|----------------------------------|
| AQ-01 Exatidão | valores da Pluggy viram lançamentos | valor lido como `BigDecimal` direto do JSON, `abs()` e `setScale(2)` sem arredondar; teste com R$ 152,37 e R$ 3.347,63 de saldo (8.1) |
| AQ-02 Isolamento | 9 rotas novas com `id` | toda busca por `id` + `userId`; teste `usuarioNaoVeConexaoDeOutro`; item de outro `clientUserId` dá 404 |
| AQ-03 Contrato | só rotas e schemas novos | nenhuma rota existente muda; comparar `/v3/api-docs` antes e depois |
| AQ-04 Testabilidade | serviço externo e rotina agendada | `PluggyClient` é uma interface com fake nos testes; o relógio vem do `Clock`; o agendamento é desligado no perfil `test` e o teste chama o processador direto |
| AQ-05 Desempenho | webhook | o webhook só grava uma linha; meta p95 < 1 s, medida na validação manual |

### 3.3 ADRs que se aplicam (`architecture/decisions/`)
| ADR | Atende? | Observação |
|-----|---------|------------|
| ADR-0001 Camadas por domínio | ✅ | pacote `com.cashme.openfinance` com `controller/`, `service/`, `repository/`, `domain/`, `dtos/`; o cliente HTTP fica em `openfinance/client/` (D-02) |
| ADR-0002 Dinheiro em `BigDecimal` | ✅ | `balance` e `amount` `numeric(15,2)`; o JSON da Pluggy é lido em `BigDecimal`; respostas em `...Cents` via `Money`. Nenhuma divisão |
| ADR-0003 Datas sem hora e um relógio só | ✅ | `date` da Pluggy (instante UTC) vira `LocalDate` no fuso do usuário (RF-10); expiração da API key e carimbos usam o `Clock` |
| ADR-0004 Cálculos só na API | ✅ | a direção, a fatura e o saldo saem do backend; o web só mostra |
| ADR-0005 Cada usuário só vê os próprios dados | ✅ | `findByIdAndUserId` em todo repositório; o webhook não tem usuário no token, então o usuário vem da conexão registrada (ou do `clientUserId` que a Pluggy devolve em `GET /items/{id}`, conferido) |
| ADR-0006 Esquema só por Flyway | ✅ | `V5__open_finance.sql` |
| ADR-0007 Contrato OpenAPI público | ✅ | só acréscimos (6.3); erros pelas exceções de `common/` |

### 3.4 Variâncias (`architecture/variances.md`)
| VAR | ADR violado | Motivo | Alternativa mais simples rejeitada porque |
|-----|-------------|--------|-------------------------------------------|
| Nenhuma | — | — | — |

### 3.5 Princípios de design (`architecture/design-principles.md`)
| Princípio | Seguido? | Motivo, se não |
|-----------|----------|----------------|
| PD-01 Regras puras em classes `final` | ✅ | `BankTransactionRules` (data no fuso, direção, se é importável) é `final` e sem estado |
| PD-02 Simplicidade | ✅ | sincronização completa do item a cada aviso (sem sincronização incremental); fila de avisos numa tabela, sem broker |
| PD-03 Dependências do `pom.xml` | ✅ | nenhuma dependência nova no backend (D-01) |

### 3.6 Regras de negócio (`business-rules.md`)
| Regra | Onde é garantida |
|-------|------------------|
| RN-01 | `BankTransactionRules.localDate(instant, zone)` com o fuso de `AppUser`; valores com duas casas |
| RN-02 | a confirmação cria lançamento `DONE` via `MovementService.create`; transação antes de `initialBalanceDate` não é importável; transação sem confirmação não entra no saldo |
| RN-03 | compra confirmada no cartão passa por `MovementService.create` com `cardId`, que usa `InvoiceCalendar` |
| RN-04 | valor negativo em conta `CREDIT` (pagamento/estorno) fica `NOT_IMPORTABLE` |
| RN-07 | ligar a uma conta do tipo reserva dá 422 |

## 4. Arquitetura

```mermaid
sequenceDiagram
    participant W as Web (Angular)
    participant A as API CashMe
    participant P as Pluggy
    W->>A: POST /api/open-finance/connect-token (JWT)
    A->>P: POST /auth (clientId, clientSecret) [cache 2 h]
    A->>P: POST /connect_token {options.clientUserId = userId}
    A-->>W: {accessToken, includeSandbox}
    W->>P: Pluggy Connect (banco, login, consentimento)
    P-->>W: onSuccess {item.id}
    W->>A: POST /api/open-finance/connections {itemId}
    A->>P: GET /items/{id} (confere clientUserId)
    P->>A: POST /api/webhooks/pluggy (item/updated)
    A-->>P: 200 {received: true} (só grava o aviso)
    Note over A: @Scheduled a cada 10 s
    A->>P: GET /items/{id}, GET /accounts?itemId, GET /v2/transactions?accountId
    A->>A: upsert contas e transações
    W->>A: POST /api/open-finance/transactions/confirm
    A->>A: MovementService.create (lançamento DONE)
```

| Componente | Responsabilidade | Requisitos atendidos |
|------------|------------------|----------------------|
| `PluggyProperties` | lê as variáveis `PLUGGY_*`; `enabled()` quando id e secret existem | RF-02, RNF-03 |
| `PluggyClient` (interface) / `PluggyHttpClient` | chamadas HTTP à Pluggy; guarda a API key até 5 min antes de expirar | RF-01, RF-03, RF-08, RF-09, RF-13 |
| `ConnectionService` | connect token, registro, lista, status e desconexão | US-01, US-03, RF-01, RF-03, RF-04, RF-11–RF-13 |
| `WebhookService` | confere segredo e `clientId`, grava o aviso com `eventId` único | RF-05–RF-07, RNF-01 |
| `WebhookProcessor` | `@Scheduled` que processa os avisos `PENDING` e reprocessa `FAILED` (até 5 tentativas) | RF-05, RNF-06 |
| `SyncService` | sincroniza item, contas e transações (upsert por id da Pluggy) | US-02, RF-08–RF-10 |
| `BankTransactionRules` | data no fuso, direção, valor positivo, motivo de não importável | RF-10, RF-17 |
| `ReviewService` | ligar conta/cartão, listar, confirmar e ignorar transações | US-04, RF-14–RF-18 |
| `OpenFinanceController` / `PluggyWebhookController` | rotas | todas |
| Web: `OpenFinancePage`, `PluggyConnectService` | tela "Bancos conectados", abre o Connect, revisão | US-01, US-03, US-04 |

## 5. Estrutura de código

```
backend/src/main/java/com/cashme/openfinance/            (novo)
├── client/PluggyClient.java                  # interface + records da Pluggy (PluggyItem, PluggyAccount, PluggyTransaction, Page)
├── client/PluggyHttpClient.java              # RestClient, cache da API key
├── client/PluggyProperties.java              # @ConfigurationProperties("cashme.pluggy")
├── controller/OpenFinanceController.java
├── controller/PluggyWebhookController.java
├── service/ConnectionService.java
├── service/WebhookService.java
├── service/WebhookProcessor.java
├── service/SyncService.java
├── service/ReviewService.java
├── service/BankTransactionRules.java         # final, sem estado (PD-01)
├── repository/BankConnectionRepository.java
├── repository/BankAccountRepository.java
├── repository/BankTransactionRepository.java
├── repository/PluggyWebhookEventRepository.java
├── domain/entity/BankConnection.java
├── domain/entity/BankAccount.java
├── domain/entity/BankTransaction.java
├── domain/entity/PluggyWebhookEvent.java
├── domain/enums/ConnectionStatus.java        # SYNCING, UPDATED, NEEDS_RECONNECT, ERROR
├── domain/enums/BankAccountType.java         # BANK, CREDIT
├── domain/enums/BankTxDirection.java         # CREDIT, DEBIT
├── domain/enums/BankTxBankStatus.java        # PENDING, POSTED
├── domain/enums/ReviewStatus.java            # PENDING_REVIEW, CONFIRMED, IGNORED, NOT_IMPORTABLE
├── domain/enums/WebhookEventStatus.java      # PENDING, DONE, FAILED
└── dtos/OpenFinanceDtos.java
backend/src/main/java/com/cashme/security/SecurityConfig.java    (alterado: permitAll em /api/webhooks/pluggy)
backend/src/main/resources/application.yml                        (alterado: cashme.pluggy.*)
backend/src/test/resources/application-test.yml                   (alterado: cron do processador desligado)
backend/src/main/resources/db/migration/V5__open_finance.sql      (novo)
backend/src/test/java/com/cashme/
├── openfinance/service/BankTransactionRulesTest.java   # unitário
├── openfinance/FakePluggyClient.java                   # fake @Primary
└── OpenFinanceFlowTest.java                            # integração
web/src/app/
├── pages/open-finance.page.ts     (novo)
├── pluggy-connect.service.ts      (novo)
├── api.service.ts, models.ts, app.routes.ts, app.ts   (alterados: rotas, tipos e menu)
└── package.json                   (alterado: pluggy-connect-sdk)
```

## 6. Contratos / interfaces

### 6.1 DTOs

Todos em `OpenFinanceDtos`. Dinheiro em `...Cents` (`long`), convertido por `Money.toCents` só na saída (ADR-0002).

#### ConnectTokenRequest
- connectionId: UUID (opcional; presente = reconectar, RF-12)

Premissas: `connectionId` de outro usuário dá 404.

#### ConnectTokenResponse
- accessToken: String
- includeSandbox: boolean

Premissas: o token nunca é logado nem gravado (RF-02).

#### RegisterConnectionRequest
- itemId: String (`@NotBlank`, `@Size(max = 64)`)

#### ConnectionResponse
- id: UUID
- connectorName: String
- connectorImageUrl: String
- status: ConnectionStatus
- statusMessage: String (null quando em dia)
- lastSyncedAt: Instant
- accounts: List\<BankAccountResponse\>

#### BankAccountResponse
- id: UUID
- type: BankAccountType
- subtype: String
- name: String
- numberEnding: String (últimos 4)
- balanceCents: long
- linkedAccountId: UUID
- linkedCardId: UUID
- pendingReviewCount: int

#### LinkRequest
- accountId: UUID
- cardId: UUID

Premissas: no máximo um dos dois; os dois nulos desfazem a ligação. Conta `BANK` só liga a `accountId` e `CREDIT` só a `cardId` (422 caso contrário). Conta reserva dá 422 (RN-07).

#### BankTransactionResponse
- id: UUID
- bankAccountId: UUID
- occurredOn: LocalDate
- description: String
- amountCents: long (sempre positivo)
- direction: BankTxDirection
- bankStatus: BankTxBankStatus
- reviewStatus: ReviewStatus
- blockedReason: String (mensagem do RF-17, null quando confirmável)
- movementId: UUID
- installmentNumber: Integer, totalInstallments: Integer

#### TransactionIdsRequest
- ids: List\<UUID\> (`@NotEmpty`, `@Size(max = 500)`)

#### ConfirmResult
- created: int
- skipped: List\<SkippedItem\> (`id`, `reason`)

Premissas: confirmação em lote não falha inteira por um item bloqueado; os bloqueados voltam em `skipped` (US-04 AC 4).

#### PluggyWebhookPayload (entrada do webhook)
- event: String, eventId: String, clientId: String, itemId: String, triggeredBy: String, clientUserId: String, transactionIds: List\<String\>, accountId: String

Premissas: campos desconhecidos são ignorados; o corpo cru também é gravado para auditoria.

### 6.2 Services

#### ConnectionService
- `ConnectTokenResponse createConnectToken(UUID userId, UUID connectionId)` — 422 "Open Finance indisponível no momento." se `!properties.enabled()` ou a Pluggy falhar; com `connectionId`, manda `itemId` da conexão para reconectar.
- `ConnectionResponse register(UUID userId, String itemId)` — `GET /items/{id}`; se `clientUserId` ≠ `userId`, 404; se a conexão já existe para o usuário (criada pelo webhook, RF-04), devolve a mesma; senão cria com status `SYNCING`.
- `List<ConnectionResponse> list(UUID userId)`
- `void disconnect(UUID userId, UUID id)` — `DELETE /items/{id}` na Pluggy (404 dela é ignorado), depois apaga a conexão (contas e transações vão junto por `on delete cascade`); os lançamentos ficam, porque a FK aponta de `bank_transaction` para `movement` e não o contrário.

#### WebhookService
- `void receive(String secretHeader, String rawBody)` — compara o segredo com `MessageDigest.isEqual` (401 se diferente ou não configurado); confere `clientId` (ignora com 200 se de outra aplicação); `insert ... on conflict (event_id) do nothing`. Sem chamada externa.

#### WebhookProcessor
- `@Scheduled(fixedDelayString = "${cashme.pluggy.process-delay:10s}") void processPending()` — pega até 50 avisos `PENDING` ou `FAILED` com `attempts < 5` (`for update skip locked`), processa cada um numa transação própria, marca `DONE` ou `FAILED` com o erro.
- Despacho: `item/created`, `item/updated`, `item/login_succeeded`, `transactions/created`, `transactions/updated` → `SyncService.syncItem`; `item/error`, `item/waiting_user_action`, `item/waiting_user_input` → atualiza status; `item/deleted` → apaga a conexão; `transactions/deleted` → `SyncService.removeTransactions`; outros → `DONE` sem ação.

#### SyncService
- `void syncItem(String itemId)` — `GET /items/{id}`; acha a conexão pelo `pluggy_item_id` ou cria a partir do `clientUserId` (se o usuário existir; senão `FAILED` "usuário desconhecido"); mapeia status; upsert das contas; para cada conta, percorre `GET /v2/transactions?accountId=` até `next == null` e faz upsert das transações, sem mexer nas já `CONFIRMED` ou `IGNORED` além de descrição e status no banco; recalcula `reviewStatus` das demais com `BankTransactionRules`; grava `lastSyncedAt` pelo `Clock`.
- `void removeTransactions(String itemId, List<String> pluggyIds)` — apaga só as que não estão `CONFIRMED`.

Mapeamento de status do item (RF-11): `UPDATED` → `UPDATED`; `UPDATING` → `SYNCING`; `LOGIN_ERROR`, `OUTDATED`, `WAITING_USER_INPUT`, `WAITING_USER_ACTION` → `NEEDS_RECONNECT`; outros/erro de execução → `ERROR`.

#### BankTransactionRules (final, sem estado)
- `static LocalDate localDate(Instant date, ZoneId zone)`
- `static BankTxDirection direction(BankAccountType type, String pluggyType, BigDecimal amount)` — `BANK`: do `type` (`CREDIT` = entrada, `DEBIT` = saída); `CREDIT` (cartão): `amount > 0` = compra (DEBIT), `amount < 0` = pagamento/estorno (CREDIT).
- `static BigDecimal amount(BigDecimal pluggyAmount)` — `abs().setScale(2, RoundingMode.UNNECESSARY)` (falha se vier com mais de 2 casas, que vira `FAILED` no aviso e é investigado).
- `static String blockedReason(BankTransaction t, BankAccount a, Account linked, CreditCard linkedCard)` — devolve a mensagem do RF-17 ou null.

#### ReviewService
- `BankAccountResponse link(UUID userId, UUID bankAccountId, LinkRequest req)`
- `List<BankTransactionResponse> list(UUID userId, UUID bankAccountId, ReviewStatus status)`
- `ConfirmResult confirm(UUID userId, List<UUID> ids)` — trava as linhas (`for update`), pula as `CONFIRMED` e as bloqueadas, e para cada uma chama `MovementService.create(userId, new MovementRequest(kind, DONE, Money.toCents(amount), occurredOn, description, accountId, cardId, null, null, 1, null))` (kind `INCOME` se entrada, `EXPENSE` se saída ou compra); grava `movement_id` e `CONFIRMED`.
- `void ignore(UUID userId, List<UUID> ids)` — só `PENDING_REVIEW`/`NOT_IMPORTABLE` viram `IGNORED`.

### 6.3 Controllers

#### OpenFinanceController (`/api/open-finance`, autenticado)

- `POST /connect-token` → `ConnectTokenResponse createConnectToken(ConnectTokenRequest)` — RF-01, RF-12. 200; 422 sem credenciais; 404 `connectionId` alheio.
- `POST /connections` → `ConnectionResponse register(RegisterConnectionRequest)` — RF-03. 201; item de outro usuário dá 404.
- `GET /connections` → `List<ConnectionResponse>` — RF-11.
- `DELETE /connections/{id}` → 204 — RF-13.
- `PUT /accounts/{id}/link` → `BankAccountResponse link(LinkRequest)` — RF-14. 422 tipo/reserva errados; 404 alheio.
- `GET /transactions?bankAccountId=&status=` → `List<BankTransactionResponse>` — US-04.
- `POST /transactions/confirm` → `ConfirmResult confirm(TransactionIdsRequest)` — RF-15–RF-17.
- `POST /transactions/ignore` → 204 — RF-18.

#### PluggyWebhookController (público)

- `POST /api/webhooks/pluggy` (header `X-Webhook-Secret`, corpo cru) → 200 `{"received": true}` — RF-05–RF-07. 401 sem o segredo (a Pluggy não reenvia 401, o que é desejado). Um erro de banco devolve 500 para a Pluggy tentar de novo (a doc dela diz para usar 5XX em erro temporário).
- Escondido do OpenAPI (`@Hidden`), porque não é contrato do web nem do iOS.

**Quebra de contrato (ADR-0007):** nenhuma. Só rotas e schemas novos; o cliente gerado do iOS ganha tipos novos que ele não usa.

### 6.4 Modelo de dados e migração

| Entidade / tabela | Campos principais | Regras / validações |
|-------------------|-------------------|---------------------|
| `bank_connection` | id, user_id → app_user, pluggy_item_id (unique), connector_name, connector_image_url, status, status_message, last_synced_at, created_at, updated_at | filtrada por user_id |
| `bank_account` | id, user_id, connection_id → bank_connection on delete cascade, pluggy_account_id (unique), type, subtype, name, number_ending, balance `numeric(15,2)`, currency_code, linked_account_id → account on delete set null, linked_card_id → credit_card on delete set null | check: não ter as duas ligações |
| `bank_transaction` | id, user_id, bank_account_id → bank_account on delete cascade, pluggy_transaction_id (unique), occurred_on date, description, amount `numeric(15,2)` check ≥ 0, direction, bank_status, review_status, movement_id → movement on delete set null (unique), installment_number, total_installments, created_at, updated_at | índice (user_id, bank_account_id, review_status) |
| `pluggy_webhook_event` | id, event_id (unique), event, item_id, payload text, status, attempts, last_error, received_at, processed_at | índice (status, received_at) |

**Migração:** `V5__open_finance.sql` — só cria as quatro tabelas; nenhum dado existente muda. Excluir um lançamento solta a transação (`movement_id` vira null); o `SyncService` a devolve para `PENDING_REVIEW` na próxima sincronização se ela ainda vier.

## 7. Decisões técnicas

### D-01 — HTTP direto com `RestClient`, sem o SDK Java da Pluggy
- **Decisão:** `PluggyHttpClient` com o `RestClient` do Spring (já no `spring-boot-starter-webmvc`).
- **Motivo:** o `ai.pluggy:pluggy-java` (1.5.0) é publicado no GitHub Packages, que exige um token pessoal do GitHub no `settings.xml` para baixar; isso complicaria o build do Docker no Railway e poria mais um segredo no deploy. Usamos só 7 rotas (`/auth`, `/connect_token`, `/items/{id}` GET e DELETE, `/accounts`, `/v2/transactions`). O exemplo do Lucas usava `new PluggyClient(...)` direto no controller, o que também quebraria ADR-0001 (regra e chamada externa no controller).
- **Alternativas consideradas:** SDK `pluggy-java` (rejeitado acima); gerar cliente do `oas.json` da Pluggy (plugin novo e código gerado demais para 7 rotas).

### D-02 — Cliente externo em `openfinance/client/`
- **Decisão:** a interface `PluggyClient` e a implementação ficam numa pasta `client/` do domínio.
- **Motivo:** ADR-0001 lista as pastas padrão mas não fala de integração externa; `client/` deixa claro que não é repositório nem regra. É uma pasta a mais, não uma camada nova.
- **Alternativas consideradas:** pôr em `service/` (mistura regra com HTTP); em `common/` (só um domínio usa).

### D-03 — `clientUserId` vem do token, nunca do corpo
- **Decisão:** a API usa `CurrentUser.id()` como `options.clientUserId` (dentro de `options`, como a Pluggy exige).
- **Motivo:** no exemplo da Pluggy o front manda o `clientUserId`; aqui isso deixaria um usuário gerar token em nome de outro (ADR-0005). O id é um UUID sem dado pessoal.
- **Alternativas consideradas:** e-mail do usuário (dado pessoal enviado a terceiro, sem necessidade).

### D-04 — Webhook grava e responde; uma rotina processa
- **Decisão:** o webhook só confere o segredo e insere na `pluggy_webhook_event` (`on conflict do nothing`); o `WebhookProcessor` (`@Scheduled`, a cada 10 s, desligado no perfil `test`) processa, com até 5 tentativas.
- **Motivo:** a Pluggy pede 2XX rápido (o pedido do Lucas fala em 5 s; a doc atual diz 10 s) e processamento assíncrono. Gravar antes de responder garante que nenhum aviso se perde se a API reiniciar (RNF-06), e o `event_id` único dá idempotência (RF-07). O padrão `@Scheduled` já existe no projeto (`RecurrenceService`) e é determinístico nos testes.
- **Alternativas consideradas:** `@Async` em memória (perde o aviso se o container reiniciar no Railway); fila externa (serviço novo no Railway, desproporcional); processar dentro da requisição (estoura o prazo com 12 meses de transações).

### D-05 — Segredo em header customizado, cadastrado no painel da Pluggy
- **Decisão:** o webhook é cadastrado no painel da Pluggy (Applications → Webhooks), evento `all`, URL `https://<api-no-railway>/api/webhooks/pluggy` e header `X-Webhook-Secret: <PLUGGY_WEBHOOK_SECRET>`. O `webhookUrl` do connect token não é usado.
- **Motivo:** é a recomendação da Pluggy: o `webhookUrl` do connect token não manda headers customizados, e a API dela recusa (403) cadastrar webhook com API key. O header não é `Authorization` para não cair no filtro de JWT do Spring Security.
- **Alternativas consideradas:** assinatura HMAC `X-Pluggy-Signature` (mais forte, mas o formato exato do texto assinado precisa ser confirmado com o painel; fica como melhoria, sem mudar a rota); filtro só por IP `52.67.145.81` (a própria Pluggy diz que não basta).

### D-06 — Web usa `pluggy-connect-sdk`, não o `react-pluggy-connect`
- **Decisão:** `npm i pluggy-connect-sdk` (2.16.0) e um `PluggyConnectService` que faz `import('pluggy-connect-sdk')` sob demanda, `new PluggyConnect({ connectToken, includeSandbox, updateItem, onSuccess, onError, onClose }).init()`.
- **Motivo:** o `react-pluggy-connect` é só um embrulho React desse SDK; o import dinâmico não pesa no bundle das outras telas.
- **Alternativas consideradas:** tag `<script>` da CDN da Pluggy (versão fixa na URL e sem tipos).

### D-07 — Sincronização completa por item
- **Decisão:** a cada aviso de item ou de transação, o item inteiro é relido (contas e todas as transações por cursor) e gravado por upsert.
- **Motivo:** PD-02. Com até 12 meses (algumas centenas de transações por conta), cabe com folga no processamento assíncrono; evita controlar cursores e links de `createdTransactionsLinkV2`.
- **Alternativas consideradas:** sincronização incremental pelos links dos avisos `transactions/*` (mais rápida, mas com mais estados para dar errado); fica como otimização se o volume crescer.

## 8. Estratégia de testes

### 8.1 Valores esperados (conta à mão)

Relógio dos testes: 2026-12-16T15:00:00Z. Usuário com fuso `America/Sao_Paulo` (UTC−3).

| Caso | Entrada | Esperado | História |
|------|---------|----------|----------|
| C1 data no fuso | `date` 2026-12-10T15:00:00Z | 10/12/2026 (12:00 em Brasília) | US-02 |
| C2 data que vira o dia | `date` 2026-12-10T02:30:00Z | 09/12/2026 (23:30 de 09/12 em Brasília) | US-02 |
| C3 débito com valor negativo | conta BANK, `type` DEBIT, `amount` −152.37 | saída de R$ 152,37 | US-02 |
| C4 crédito | conta BANK, `type` CREDIT, `amount` 2500.00 | entrada de R$ 2.500,00 | US-02 |
| C5 saldo da conta do banco | `balance` 4210.55 | `balanceCents` 421055 | US-02 |
| C6 mesma transação 2 vezes | 2 sincronizações com o mesmo `id` da Pluggy | 1 linha em `bank_transaction` | US-02 |
| C7 mesmo aviso 2 vezes | 2 POSTs com o mesmo `eventId` | 1 linha em `pluggy_webhook_event`, 2 respostas 200 | US-02 |
| C8 saldo depois de confirmar | conta "Nubank" com R$ 1.000,00 em 01/12/2026; confirma C4 em 05/12 e C3 em 10/12 | saldo em 10/12/2026 = 1.000,00 + 2.500,00 − 152,37 = **R$ 3.347,63**; em 04/12 = R$ 1.000,00; em 05/12 = R$ 3.500,00 | US-04 |
| C9 compra no dia do fechamento | cartão CashMe fecha dia 3; compra Pluggy de R$ 300,00 em 03/12/2026 (13:00Z) | fatura 2027-01 com R$ 300,00 | US-04 |
| C10 compra antes do fechamento | compra de R$ 80,00 em 02/12/2026 (13:00Z) | fatura 2026-12 com R$ 80,00 | US-04 |
| C11 parcela informada pelo banco | `amount` 120.00, `installmentNumber` 2, `totalInstallments` 5, em 08/12/2026 | 1 compra de R$ 120,00 em 08/12/2026, sem outras parcelas | US-04 |
| C12 anterior ao saldo inicial | transação de 30/11/2026, conta com saldo inicial em 01/12/2026 | `NOT_IMPORTABLE`, motivo "Transação anterior ao saldo inicial da conta." | US-04 |
| C13 pagamento no cartão | conta CREDIT, `amount` −500.00 | `NOT_IMPORTABLE`, "Pagamentos de fatura e estornos não são importados." | US-04 |
| C14 confirmar 2 vezes | C3 confirmada; confirma de novo | `created` 0, `skipped` com "Esta transação já foi confirmada."; 1 lançamento | US-04 |
| C15 pendente no banco | `status` PENDING | `PENDING_REVIEW` com `blockedReason` "Aguarde o banco lançar esta transação em definitivo." | US-04 |
| C16 desconectar | conexão com 3 confirmadas e 2 pendentes | 0 conexões, 0 contas e 0 transações do banco; 3 lançamentos continuam; saldo igual ao de antes | US-03 |

### 8.2 Testes

| Nível | O que cobre | Exemplos |
|-------|-------------|----------|
| Contrato | rotas da 6.3 e códigos de erro | `connect-token` sem credenciais dá 422; webhook sem segredo dá 401; conexão de outro usuário dá 404 |
| Integração | fluxos das histórias pela API, com `FakePluggyClient` | `OpenFinanceFlowTest`: registra item, webhook, `processPending()`, lista contas, liga, confirma, confere saldo C8 e faturas C9/C10, desconecta |
| Unitário | `BankTransactionRules` | C1–C3, C11–C13, C15 |

A Pluggy real não é chamada em teste nenhum. O `FakePluggyClient` devolve item, contas e transações fixos e registra os connect tokens pedidos (para conferir `clientUserId`, D-03).

**Critério de pronto:** todos os critérios de aceite da spec cobertos por pelo menos um teste, e `mvn test` passando.

## 9. Riscos e mitigação

| Risco | Probabilidade | Impacto | Mitigação |
|-------|---------------|---------|-----------|
| Credencial vazada (o connect token de exemplo foi colado no chat) | Média | Alto | nada de valor real no repositório; o token colado expira em 30 min e não é reutilizado; se o client secret já foi exposto em algum lugar, gerar outro no painel da Pluggy |
| Aviso chega antes de a janela registrar o item | Alta | Baixo | RF-04: o `SyncService` cria a conexão pelo `clientUserId`; `pluggy_item_id` único evita duplicar |
| Pluggy muda o formato de data, valor ou status | Baixa | Médio | campos lidos com tolerância a desconhecidos; aviso falho vira `FAILED` com o erro, sem derrubar os outros |
| Rotina processa o mesmo aviso em 2 instâncias | Baixa | Médio | `for update skip locked`; hoje o Railway roda uma instância |
| `/transactions` antigo da Pluggy deixa de existir em 2026-12-31 | Certa | Alto se usado | usar só `/v2/transactions` |
| Usuário confirma uma transação que já lançou à mão | Média | Médio | a revisão mostra data e valor; casar com previstos fica para outra spec (fora do escopo) |
| Plano da Pluggy sem Open Finance em produção | Média | Médio | `PLUGGY_INCLUDE_SANDBOX=true` mantém os bancos de teste; nada quebra para quem não conecta |

## 10. Implantação e rollback

- **Como sobe:** deploy da API no Railway; o Flyway aplica `V5`. Sem `PLUGGY_CLIENT_ID`/`PLUGGY_CLIENT_SECRET` a feature fica desligada (422 amigável), então o deploy pode ir antes das variáveis. Depois: (1) Lucas cria as variáveis `PLUGGY_*` no Railway; (2) cadastra o webhook no painel da Pluggy com a URL da API e o header `X-Webhook-Secret`; (3) deploy do web.
- **Como desfaz:** apagar `PLUGGY_CLIENT_ID` desliga a feature sem deploy; reverter o deploy da API; as tabelas ficam (uma migração nova as remove, se for o caso). Lançamentos já confirmados são lançamentos comuns.
- **Observabilidade:** log `INFO` por aviso processado (evento, `eventId`, item, duração), `WARN` em falha, sem tokens nem corpo das transações; `pluggy_webhook_event` com `FAILED` mostra o que precisa de atenção.

## 11. Validação manual (quickstart)

1. Exportar `PLUGGY_CLIENT_ID`, `PLUGGY_CLIENT_SECRET` (aplicação de teste na Pluggy) e `PLUGGY_WEBHOOK_SECRET`; `docker compose up -d` e `mvn spring-boot:run`.
2. Expor a API local com um túnel HTTPS e cadastrar o webhook no painel da Pluggy com esse endereço e o header (a Pluggy não entrega em localhost).
3. No web (`npm start`), abrir "Bancos conectados" → "Conectar banco", escolher o banco de teste "Pluggy Bank" com as credenciais de sandbox da documentação.
4. **Esperado:** a conexão aparece "Sincronizando" e, em até ~1 min, "Em dia", com as contas e as transações.
5. Medir no log o tempo de resposta do webhook (< 1 s).
6. Ligar a conta corrente a uma conta do CashMe, confirmar 2 transações e conferir em Saldos que o saldo mudou exatamente pelos valores confirmados.
7. Desconectar. **Esperado:** a conexão some, os lançamentos confirmados continuam.
