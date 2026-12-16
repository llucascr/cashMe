# Plano de implementação: Conexão com bancos por Open Finance (Pluggy)

**ID:** 002-open-finance-pluggy
**Spec:** [./spec.md](./spec.md)
**Status:** Aprovado

> **Regra de ouro:** este plano descreve **COMO** a spec será atendida.
> Toda decisão aponta para um requisito da spec (RF-xx / RNF-xx / US-xx)
> e respeita a constitution (`.specify/memory/constitution.md` e os documentos que ela indexa).
> Escrito junto com a spec, a pedido do usuário, com as respostas de 2026-12-16 (seção 11 da spec). Spec, plano e tarefas aprovados pelo Lucas em 2026-12-16.

---

## 1. Resumo

Um domínio novo, `openfinance`, segue o passo a passo da Pluggy: (1) a API troca `PLUGGY_CLIENT_ID`/`PLUGGY_CLIENT_SECRET` por uma API key (2 h, guardada em memória) e gera um **connect token** por conexão, com `options.clientUserId` = id do usuário; (2) o web abre o **Pluggy Connect** com o `pluggy-connect-sdk` e, no `onSuccess`, registra o `item.id`, o que grava a **data de corte**; (3) a Pluggy chama o **webhook** `POST /api/webhooks/pluggy`, que confere o segredo, grava o aviso e responde 200 na hora; uma rotina `@Scheduled` processa os avisos gravados; (4) o processamento sincroniza item, **contas** e **transações** em tabelas próprias e chama o **lançamento automático**: para cada transação elegível (definitiva, da data de corte em diante, de conta ligada), um `MovementMatcher` puro procura um lançamento existente que seja o mesmo; achou, só registra o vínculo; não achou, cria o lançamento realizado pelos caminhos que já existem (`MovementService.create` para entrada, saída, compra no cartão e transferência, e o pagamento de fatura extraído do `CardController` para o `InvoiceService`). Nada existente é alterado (RF-10). A Pluggy é chamada por HTTP direto com o `RestClient` do Spring, sem SDK novo (D-01).

## 2. Contexto técnico

| Item | Escolha |
|------|---------|
| Linguagem / versão | Java 21 |
| Framework principal | Spring Boot 4 (Web MVC, Data JPA, Security com JWT, Validation) |
| Armazenamento | PostgreSQL 16, esquema por Flyway (`V5`) |
| Testes | JUnit 5 + AssertJ; integração com `@SpringBootTest` + MockMvc no banco `cashme_test`, com a Pluggy trocada por um `FakePluggyClient` `@Primary` |
| Plataforma de execução | container Docker no Railway (`backend/Dockerfile`) |
| Dependências novas | backend: nenhuma (PD-03, D-01). web: `pluggy-connect-sdk` (D-06) |
| Restrições | credenciais só em variáveis de ambiente; webhook responde em < 5 s; nenhum lançamento existente muda; web e iOS atuais continuam funcionando |

**Variáveis de ambiente novas (Railway, definidas pelo Lucas):**

| Variável | Uso | Padrão |
|----------|-----|--------|
| `PLUGGY_CLIENT_ID` | client id da aplicação na Pluggy | vazio (feature desligada) |
| `PLUGGY_CLIENT_SECRET` | client secret | vazio |
| `PLUGGY_WEBHOOK_SECRET` | segredo que a Pluggy manda no header `X-Webhook-Secret` | vazio (webhook recusa tudo) |
| `PLUGGY_INCLUDE_SANDBOX` | mostra o "Pluggy Bank" de teste no Connect | `false` (ligar só no ambiente local) |
| `PLUGGY_BASE_URL` | URL da API | `https://api.pluggy.ai` |

O prefixo `PLUGGY_` (e não `CLIENT_ID`/`CLIENT_SECRET` do exemplo da Pluggy) evita colisão com outras credenciais no Railway. O `application.yml` só referencia as variáveis, sem valor real (RNF-03).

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
| AQ-01 Exatidão | transações viram lançamentos que entram no saldo | valor lido como `BigDecimal` do JSON, sem arredondar; reconhecimento por `compareTo`; teste do saldo R$ 1.906,73 e das faturas (8.1) |
| AQ-02 Isolamento | rotas novas e lançamentos criados sem usuário no token | rotas filtram por `userId`; o lançamento automático usa o `userId` da conexão e só procura candidatos e ligações desse usuário; teste `usuarioNaoVeConexaoDeOutro` |
| AQ-03 Contrato | rotas e schemas novos; `CardController.pay` passa a chamar o service | nenhuma rota existente muda de forma; comparar `/v3/api-docs` antes e depois |
| AQ-04 Testabilidade | serviço externo e rotina agendada | `PluggyClient` é interface com fake; relógio do `Clock`; agendamento desligado no perfil `test`, e o teste chama o processador direto; `MovementMatcher` puro |
| AQ-05 Desempenho | webhook | o webhook só grava uma linha; meta p95 < 1 s, medida na validação manual |

### 3.3 ADRs que se aplicam (`architecture/decisions/`)
| ADR | Atende? | Observação |
|-----|---------|------------|
| ADR-0001 Camadas por domínio | ✅ | pacote `com.cashme.openfinance`; cliente HTTP em `openfinance/client/` (D-02). O pagamento de fatura sai do `CardController` para o `InvoiceService` (D-10), o que deixa o código mais perto do ADR |
| ADR-0002 Dinheiro em `BigDecimal` | ✅ | `balance` e `amount` `numeric(15,2)`; respostas em `...Cents` via `Money`; nenhuma divisão |
| ADR-0003 Datas sem hora e um relógio só | ✅ | `date` da Pluggy (instante UTC) vira `LocalDate` no fuso do usuário; data de corte por `UserService.today(userId)`; expiração da API key pelo `Clock` |
| ADR-0004 Cálculos só na API | ✅ | reconhecimento, fatura e saldo saem do backend; o web só mostra |
| ADR-0005 Cada usuário só vê os próprios dados | ✅ | `findByIdAndUserId` em tudo; no webhook o usuário vem da conexão registrada (ou do `clientUserId` do `GET /items/{id}`) |
| ADR-0006 Esquema só por Flyway | ✅ | `V5__open_finance.sql` |
| ADR-0007 Contrato OpenAPI público | ✅ | só acréscimos (6.3); erros pelas exceções de `common/` |

### 3.4 Variâncias (`architecture/variances.md`)
| VAR | ADR violado | Motivo | Alternativa mais simples rejeitada porque |
|-----|-------------|--------|-------------------------------------------|
| Nenhuma | — | — | — |

### 3.5 Princípios de design (`architecture/design-principles.md`)
| Princípio | Seguido? | Motivo, se não |
|-----------|----------|----------------|
| PD-01 Regras puras em classes `final` | ✅ | `BankTransactionRules` (data, direção, valor, elegibilidade) e `MovementMatcher` (reconhecimento) são `final` e sem estado |
| PD-02 Simplicidade | ✅ | sincronização completa do item a cada aviso; fila de avisos numa tabela, sem broker |
| PD-03 Dependências do `pom.xml` | ✅ | nenhuma dependência nova no backend |

### 3.6 Regras de negócio (`business-rules.md`)
| Regra | Onde é garantida |
|-------|------------------|
| RN-01 | `BankTransactionRules.localDate(instant, zone)` com o fuso de `AppUser`; valores com duas casas |
| RN-02 | lançamentos criados `DONE` via `MovementService.create`; transação não lançada não entra no saldo; previsto reconhecido continua contando como previsto |
| RN-03 | compra no cartão via `MovementService.create` com `cardId` (usa `InvoiceCalendar`); reconhecimento no cartão compara a fatura calculada pelo mesmo `InvoiceService.invoiceFor` |
| RN-04 | débito igual ao total da fatura aberta vira `InvoiceService.pay` (saída realizada + fatura paga); lado do cartão com valor negativo não lança |
| RN-05 | parcelas do banco viram compras avulsas do valor da parcela; nenhum `Money.split` novo |
| RN-07 | débito em conta + crédito em reserva no mesmo dia viram uma `TRANSFER` |

## 4. Arquitetura

```mermaid
sequenceDiagram
    participant W as Web (Angular)
    participant A as API CashMe
    participant P as Pluggy
    W->>A: POST /api/open-finance/connect-token (JWT)
    A->>P: POST /auth [cache 2 h], POST /connect_token {options.clientUserId}
    A-->>W: {accessToken, includeSandbox}
    W->>P: Pluggy Connect (banco, login, consentimento)
    P-->>W: onSuccess {item.id}
    W->>A: POST /api/open-finance/connections {itemId}
    A->>P: GET /items/{id} (confere clientUserId); grava data de corte
    P->>A: POST /api/webhooks/pluggy
    A-->>P: 200 {received: true} (só grava o aviso)
    Note over A: @Scheduled a cada 10 s
    A->>P: GET /items/{id}, /accounts?itemId, /v2/transactions?accountId
    A->>A: upsert contas e transações
    A->>A: AutoPostingService: reconhece (MovementMatcher) ou cria lançamento
```

| Componente | Responsabilidade | Requisitos atendidos |
|------------|------------------|----------------------|
| `PluggyProperties` | lê `PLUGGY_*`; `enabled()` quando id e secret existem | RF-02, RNF-03 |
| `PluggyClient` / `PluggyHttpClient` | HTTP à Pluggy; API key em cache até 5 min antes de expirar | RF-01, RF-03, RF-07, RF-19 |
| `ConnectionService` | connect token, registro com data de corte, lista, desconexão | US-01, US-05, RF-01, RF-03, RF-04, RF-17–RF-19 |
| `WebhookService` / `PluggyWebhookController` | segredo, `clientId`, grava o aviso com `eventId` único, responde | RF-05, RF-06, RNF-01 |
| `WebhookProcessor` | `@Scheduled`; processa `PENDING`/`FAILED` (até 5 tentativas) | RF-05, RNF-06 |
| `SyncService` | item, contas e transações por upsert; chama o lançamento automático | US-02, RF-07 |
| `BankTransactionRules` | data no fuso, direção, valor, resultado de elegibilidade | RF-07, RF-15 |
| `MovementMatcher` | escolhe o lançamento existente que é o mesmo, ou nenhum | RF-11 |
| `LinkService` | ligar conta/reserva/cartão; ao ligar, dispara o lançamento das que esperavam | US-03, RF-08 |
| `AutoPostingService` | para cada transação elegível: reconhece ou cria (saída, entrada, compra, transferência, pagamento de fatura) | US-04, RF-09–RF-16 |
| `InvoiceService.pay` (extraído) | paga a fatura (saída realizada + status pago), usado pelo `CardController` e pelo lançamento automático | RF-13 |
| Web: `OpenFinancePage`, `PluggyConnectService` | "Bancos conectados", Connect, ligações, histórico | US-01, US-03, US-05 |

## 5. Estrutura de código

```
backend/src/main/java/com/cashme/openfinance/            (novo)
├── client/PluggyClient.java, PluggyHttpClient.java, PluggyProperties.java
├── controller/OpenFinanceController.java
├── controller/PluggyWebhookController.java
├── service/ConnectionService.java
├── service/WebhookService.java
├── service/WebhookProcessor.java
├── service/SyncService.java
├── service/LinkService.java
├── service/AutoPostingService.java
├── service/BankTransactionRules.java      # final, sem estado
├── service/MovementMatcher.java           # final, sem estado
├── repository/BankConnectionRepository.java, BankAccountRepository.java,
│   BankTransactionRepository.java, PluggyWebhookEventRepository.java
├── domain/entity/BankConnection.java, BankAccount.java, BankTransaction.java, PluggyWebhookEvent.java
├── domain/enums/ConnectionStatus.java     # SYNCING, UPDATED, NEEDS_RECONNECT, ERROR
├── domain/enums/BankAccountType.java      # BANK, CREDIT
├── domain/enums/BankTxDirection.java      # CREDIT, DEBIT
├── domain/enums/BankTxBankStatus.java     # PENDING, POSTED
├── domain/enums/PostingOutcome.java       # POSTED, MATCHED, BEFORE_CUTOFF, WAITING_BANK, WAITING_LINK, NEEDS_ATTENTION, NOT_POSTABLE
├── domain/enums/WebhookEventStatus.java   # PENDING, DONE, FAILED
└── dtos/OpenFinanceDtos.java
backend/src/main/java/com/cashme/card/service/InvoiceService.java        (alterado: pay extraído)
backend/src/main/java/com/cashme/card/controller/CardController.java     (alterado: chama InvoiceService.pay)
backend/src/main/java/com/cashme/movement/repository/MovementRepository.java (alterado: busca de candidatos)
backend/src/main/java/com/cashme/security/SecurityConfig.java            (alterado: /api/webhooks/pluggy público)
backend/src/main/resources/application.yml                               (alterado: cashme.pluggy.*)
backend/src/test/resources/application-test.yml                          (alterado)
backend/src/main/resources/db/migration/V5__open_finance.sql             (novo)
backend/src/test/java/com/cashme/
├── openfinance/service/BankTransactionRulesTest.java
├── openfinance/service/MovementMatcherTest.java
├── openfinance/FakePluggyClient.java
└── OpenFinanceFlowTest.java
web/src/app/
├── pages/open-finance.page.ts, pluggy-connect.service.ts   (novos)
├── api.service.ts, models.ts, app.routes.ts, app.ts        (alterados)
└── package.json                                            (alterado)
```

## 6. Contratos / interfaces

### 6.1 DTOs

Todos em `OpenFinanceDtos`. Dinheiro em `...Cents` (`long`), convertido por `Money.toCents` só na saída (ADR-0002).

#### ConnectTokenRequest
- connectionId: UUID (opcional; presente = reconectar, RF-18)

#### ConnectTokenResponse
- accessToken: String
- includeSandbox: boolean

Premissas: o token nunca é logado nem gravado (RF-02).

#### RegisterConnectionRequest
- itemId: String (`@NotBlank`, `@Size(max = 64)`)

#### ConnectionResponse
- id: UUID, connectorName: String, connectorImageUrl: String
- status: ConnectionStatus, statusMessage: String
- cutoffDate: LocalDate
- lastSyncedAt: Instant
- accounts: List\<BankAccountResponse\>

#### BankAccountResponse
- id: UUID, type: BankAccountType, subtype: String, name: String, numberEnding: String
- balanceCents: long
- linkedAccountId: UUID, linkedCardId: UUID
- needsAttentionCount: int

#### LinkRequest
- accountId: UUID (conta ou reserva)
- cardId: UUID

Premissas: no máximo um dos dois; os dois nulos desfazem a ligação. `BANK` só liga a `accountId`; `CREDIT` só a `cardId`; senão 422 "Ligue cartões a cartões e contas a contas.". Conta arquivada dá 422 "Esta conta do CashMe não pode receber lançamentos do banco.".

#### BankTransactionResponse
- id: UUID, bankAccountId: UUID
- occurredOn: LocalDate, description: String
- amountCents: long (sempre positivo), direction: BankTxDirection
- bankStatus: BankTxBankStatus
- outcome: PostingOutcome
- movementId: UUID (lançamento criado ou reconhecido)
- installmentNumber: Integer, totalInstallments: Integer

#### PluggyWebhookPayload (entrada do webhook)
- event, eventId, clientId, itemId, triggeredBy, clientUserId: String; transactionIds: List\<String\>; accountId: String

Premissas: campos desconhecidos são ignorados; o corpo cru é gravado para auditoria (sem logar).

### 6.2 Services

#### ConnectionService
- `ConnectTokenResponse createConnectToken(UUID userId, UUID connectionId)` — 422 "Open Finance indisponível no momento." sem credenciais ou com falha da Pluggy; com `connectionId`, manda o `itemId` para reconectar.
- `ConnectionResponse register(UUID userId, String itemId)` — `GET /items/{id}`; `clientUserId` ≠ `userId` dá 404; se já existe (criada pelo webhook), devolve a mesma; senão cria `SYNCING` com `cutoffDate = users.today(userId)` (RF-04).
- `List<ConnectionResponse> list(UUID userId)`
- `void disconnect(UUID userId, UUID id)` — `DELETE /items/{id}` (404 da Pluggy ignorado); apaga a conexão (contas e transações por `on delete cascade`); lançamentos ficam.

#### WebhookService
- `void receive(String secretHeader, String rawBody)` — segredo com `MessageDigest.isEqual` (401 se diferente ou não configurado); `clientId` de outra aplicação é ignorado com 200; `insert ... on conflict (event_id) do nothing`.

#### WebhookProcessor
- `@Scheduled(fixedDelayString = "${cashme.pluggy.process-delay:10s}") void processPending()` — até 50 avisos `PENDING`/`FAILED` com `attempts < 5`, `for update skip locked`, uma transação por aviso.
- Despacho: `item/created`, `item/updated`, `item/login_succeeded`, `transactions/*` → `SyncService.syncItem`; `item/error`, `item/waiting_user_action`, `item/waiting_user_input` → status; `item/deleted` → apaga a conexão; outros → `DONE` sem ação.

#### SyncService
- `void syncItem(String itemId)` — `GET /items/{id}`; acha a conexão por `pluggy_item_id` ou cria pelo `clientUserId` (com data de corte do dia); mapeia o status (`UPDATED` → `UPDATED`; `UPDATING` → `SYNCING`; `LOGIN_ERROR`, `OUTDATED`, `WAITING_USER_INPUT`, `WAITING_USER_ACTION` → `NEEDS_RECONNECT`; resto → `ERROR`); upsert das contas; para cada conta, `GET /v2/transactions?accountId=` até `next == null`, upsert por `pluggy_transaction_id`. Uma transação com `outcome` `POSTED` ou `MATCHED` nunca é alterada (RF-16, US-04 AC 17); as outras têm data, valor, descrição e `bankStatus` atualizados. `transactions/deleted` apaga só as que não têm `outcome` `POSTED`/`MATCHED`. No fim, `AutoPostingService.postPending(connectionId)`.

#### BankTransactionRules (final, sem estado)
- `static LocalDate localDate(Instant date, ZoneId zone)`
- `static BankTxDirection direction(BankAccountType type, String pluggyType, BigDecimal amount)` — `BANK`: do `type`; `CREDIT`: `amount > 0` = DEBIT (compra), `< 0` = CREDIT (pagamento/estorno).
- `static BigDecimal amount(BigDecimal pluggyAmount)` — `abs().setScale(2, RoundingMode.UNNECESSARY)`; mais de 2 casas faz o aviso falhar com o erro, para investigar.
- `static PostingOutcome eligibility(BankTransaction t, BankAccount a, LocalDate cutoff, boolean linkUsable)` — na ordem: `occurredOn < cutoff` → `BEFORE_CUTOFF`; parcela > 1 de compra cuja 1ª parcela é anterior ao corte → `BEFORE_CUTOFF`; `CREDIT` com direção CREDIT → `NOT_POSTABLE` (pagamento, quando o valor bate com uma fatura) ou `NEEDS_ATTENTION` (estorno); `PENDING` → `WAITING_BANK`; sem ligação usável → `WAITING_LINK`; senão null (elegível).

  Pagamento × estorno no cartão: valor negativo igual ao total de uma fatura do cartão ligado com vencimento a até 5 dias → `NOT_POSTABLE`; qualquer outro negativo → `NEEDS_ATTENTION`.

#### MovementMatcher (final, sem estado)
- `static Optional<Candidate> match(Target target, List<Candidate> candidates)` — `Target` e `Candidate` são records simples (id, kind, amount, occurredOn, invoiceId, paidInvoiceId). Regras (RF-11):
  - conta: mesmo `kind`, `amount.compareTo == 0`, `|dias| ≤ 3`; status previsto ou realizado.
  - cartão: mesmo `amount`, mesmo `invoiceId` (a fatura que a compra do banco teria, por `InvoiceService.invoiceFor`).
  - pagamento de fatura: candidato com `paidInvoiceId` igual à fatura.
  - transferência: `kind TRANSFER`, mesma origem e destino, mesmo valor, `|dias| ≤ 3`.
  - Desempate: menor distância em dias, depois o lançamento mais antigo (`createdAt`), depois o menor `id`. Os candidatos já reconhecidos por outra transação são tirados antes pelo service.

#### LinkService
- `BankAccountResponse link(UUID userId, UUID bankAccountId, LinkRequest req)` — valida tipos e dono; grava; chama `AutoPostingService.postPending(connectionId)` para as que estavam `WAITING_LINK`.

#### AutoPostingService
- `void postPending(UUID connectionId)` — numa transação, com `select ... for update` nas transações sem `movement_id` da conexão, em ordem de data:
  1. calcula `eligibility`; se não elegível, grava o `outcome` e segue;
  2. monta o alvo: se é débito em conta e existe crédito elegível de mesmo valor e mesma data numa reserva ligada do mesmo usuário → transferência (as duas transações apontam para o mesmo lançamento); se é débito na conta de pagamento de um cartão ligado e o valor é igual ao total de uma fatura `OPEN` dele com vencimento a até 5 dias → pagamento de fatura; senão entrada, saída ou compra no cartão;
  3. busca candidatos (`MovementRepository.findCandidates(userId, accountId|cardId, amount, from, to)` sem os já vinculados a uma `bank_transaction`) e chama `MovementMatcher.match`;
  4. achou → `movement_id` = candidato, `outcome = MATCHED`; não achou → cria pelo caminho existente (`MovementService.create` com status `DONE` e a descrição do banco; ou `InvoiceService.pay(userId, invoiceId, accountId, occurredOn)`) e grava `outcome = POSTED`.
- Uma transação com `outcome` `POSTED`/`MATCHED` nunca volta a ser processada, mesmo com `movement_id` nulo depois de o usuário excluir o lançamento (RF-16).

#### InvoiceService (alterado)
- `Invoice pay(UUID userId, UUID invoiceId, UUID accountId, LocalDate paidOn)` — o corpo atual de `CardController.pay`, sem mudar o comportamento; o controller passa a chamá-lo (D-10).

### 6.3 Controllers

#### OpenFinanceController (`/api/open-finance`, autenticado)

- `POST /connect-token` → `ConnectTokenResponse` — RF-01, RF-18. 422 sem credenciais; 404 `connectionId` alheio.
- `POST /connections` → 201 `ConnectionResponse` — RF-03, RF-04. Item de outro usuário dá 404.
- `GET /connections` → `List<ConnectionResponse>` — RF-17.
- `DELETE /connections/{id}` → 204 — RF-19.
- `PUT /accounts/{id}/link` → `BankAccountResponse` — RF-08.
- `GET /transactions?bankAccountId=&outcome=` → `List<BankTransactionResponse>` — RF-17 (histórico e "Precisa de atenção").

#### PluggyWebhookController (público)

- `POST /api/webhooks/pluggy` (header `X-Webhook-Secret`, corpo cru) → 200 `{"received": true}` — RF-05, RF-06. 401 sem o segredo; 500 em erro de banco para a Pluggy tentar de novo. `@Hidden` no OpenAPI.

#### CardController (alterado)
- `POST /api/cards/invoices/{id}/payment` — mesma rota, mesmo contrato e mesmas respostas; só delega ao `InvoiceService.pay`.

**Quebra de contrato (ADR-0007):** nenhuma. Só rotas e schemas novos.

### 6.4 Modelo de dados e migração

| Entidade / tabela | Campos principais | Regras / validações |
|-------------------|-------------------|---------------------|
| `bank_connection` | id, user_id → app_user, pluggy_item_id (unique), connector_name, connector_image_url, status, status_message, cutoff_date date not null, last_synced_at, created_at, updated_at | filtrada por user_id |
| `bank_account` | id, user_id, connection_id → bank_connection on delete cascade, pluggy_account_id (unique), type, subtype, name, number_ending, balance `numeric(15,2)`, currency_code, linked_account_id → account on delete set null, linked_card_id → credit_card on delete set null | check: no máximo uma ligação |
| `bank_transaction` | id, user_id, bank_account_id → bank_account on delete cascade, pluggy_transaction_id (unique), occurred_on date, description, amount `numeric(15,2)` check ≥ 0, direction, bank_status, outcome, movement_id → movement on delete set null, installment_number, total_installments, purchase_date, created_at, updated_at | unique (movement_id, direction) quando movement_id não é nulo: um lançamento é reconhecido por uma transação de cada lado; índice (bank_account_id, outcome) |
| `pluggy_webhook_event` | id, event_id (unique), event, item_id, payload text, status, attempts, last_error, received_at, processed_at | índice (status, received_at) |

**Migração:** `V5__open_finance.sql` — só cria as quatro tabelas; nenhum dado existente muda.

## 7. Decisões técnicas

### D-01 — HTTP direto com `RestClient`, sem o SDK Java da Pluggy
- **Decisão:** `PluggyHttpClient` com o `RestClient` do Spring.
- **Motivo:** o `ai.pluggy:pluggy-java` (1.5.0) fica no GitHub Packages, que exige token pessoal do GitHub no `settings.xml`, complicando o build no Railway. Usamos 6 rotas da Pluggy. O exemplo do Lucas instanciava o cliente dentro do controller, o que também quebraria ADR-0001.
- **Alternativas consideradas:** SDK `pluggy-java` (acima); cliente gerado do `oas.json` (plugin novo para 6 rotas).

### D-02 — Cliente externo em `openfinance/client/`
- **Decisão:** interface `PluggyClient` e implementação numa pasta `client/` do domínio.
- **Motivo:** não é repositório nem regra; deixa o HTTP isolado e fácil de trocar por um fake.
- **Alternativas consideradas:** `service/` (mistura regra e HTTP); `common/` (só um domínio usa).

### D-03 — `clientUserId` vem do token, nunca do corpo
- **Decisão:** `CurrentUser.id()` vai em `options.clientUserId`.
- **Motivo:** no exemplo da Pluggy o front manda o id, o que deixaria um usuário gerar token em nome de outro (ADR-0005). O id é um UUID sem dado pessoal.
- **Alternativas consideradas:** e-mail (dado pessoal enviado a terceiro).

### D-04 — Webhook grava e responde; uma rotina processa
- **Decisão:** o webhook só insere na `pluggy_webhook_event` (`on conflict do nothing`); o `WebhookProcessor` (`@Scheduled`, 10 s, desligado no perfil `test`) processa, com até 5 tentativas.
- **Motivo:** responde em milissegundos (pedido: 5 s; doc da Pluggy: 10 s); não perde aviso se o container reiniciar (RNF-06); `event_id` único dá idempotência; o padrão `@Scheduled` já existe (`RecurrenceService`).
- **Alternativas consideradas:** `@Async` em memória (perde aviso no restart); fila externa (serviço novo no Railway); processar na requisição (estoura o prazo).

### D-05 — Segredo em header customizado, cadastrado no painel da Pluggy
- **Decisão:** webhook cadastrado no painel da Pluggy, evento `all`, URL `https://<api-no-railway>/api/webhooks/pluggy`, header `X-Webhook-Secret: <PLUGGY_WEBHOOK_SECRET>`.
- **Motivo:** recomendação da Pluggy (o `webhookUrl` do connect token não manda headers; a API dela recusa cadastrar webhook com API key). O header não é `Authorization` para não cair no filtro de JWT.
- **Alternativas consideradas:** assinatura `X-Pluggy-Signature` (melhoria futura, sem mudar a rota); só IP `52.67.145.81` (a Pluggy diz que não basta).

### D-06 — Web usa `pluggy-connect-sdk`
- **Decisão:** `npm i pluggy-connect-sdk` (2.16.0); `PluggyConnectService` com `import()` sob demanda e `new PluggyConnect({...}).init()`.
- **Motivo:** o `react-pluggy-connect` é só um embrulho React desse SDK.
- **Alternativas consideradas:** script da CDN (versão fixa na URL, sem tipos).

### D-07 — Sincronização completa por item
- **Decisão:** a cada aviso, o item inteiro é relido e gravado por upsert.
- **Motivo:** PD-02; até 12 meses cabem no processamento assíncrono.
- **Alternativas consideradas:** incremental pelos links dos avisos `transactions/*` (fica como otimização).

### D-08 — Reconhecimento por valor exato e janela de datas, sem alterar nada
- **Decisão:** regra do `MovementMatcher` (6.2): valor exato, mesmo tipo e conta, até 3 dias; no cartão, mesma fatura; um lançamento existente reconhece no máximo uma transação de cada lado; reconhecer só grava o vínculo na `bank_transaction`.
- **Motivo:** o Lucas definiu que o que está lançado é a verdade e não pode ser sobrescrito. A janela cobre previstos de recorrência e lançamentos digitados com a data aproximada; no cartão, a data da parcela no banco nem sempre é a do CashMe, mas a fatura é a mesma.
- **Alternativas consideradas:** comparar descrição (o texto do banco quase nunca bate com o digitado); valor com tolerância (criaria vínculos errados); confirmar o previsto reconhecido (mudaria um lançamento existente, contra RF-10).

### D-09 — Data de corte por conexão
- **Decisão:** `cutoff_date` = dia do registro da conexão no fuso do usuário; não muda ao reconectar.
- **Motivo:** "só as transações depois desta implementação"; a conexão é o primeiro momento em que o CashMe passa a receber dados de cada banco.
- **Alternativas consideradas:** data do deploy (global; lançaria dias entre o deploy e a conexão que o usuário provavelmente digitou); data da ligação (mudaria quando o usuário troca a ligação).

### D-10 — Extrair o pagamento de fatura para o `InvoiceService`
- **Decisão:** mover o corpo de `CardController.pay` para `InvoiceService.pay`, sem mudar comportamento, e usá-lo nos dois lugares.
- **Motivo:** o lançamento automático precisa pagar a fatura exatamente como a tela faz (RN-04); copiar o código criaria duas regras.
- **Alternativas consideradas:** chamar o controller de dentro do service (inverte as camadas); duplicar (duas fontes da regra).

## 8. Estratégia de testes

### 8.1 Valores esperados (conta à mão)

Relógio dos testes: 2026-12-16T15:00:00Z. Usuário com fuso `America/Sao_Paulo` (UTC−3). Conexão registrada em 12/12/2026 (data de corte). Conta "Nubank": saldo inicial R$ 1.000,00 em 01/12/2026, com entrada manual realizada de R$ 1.200,00 em 14/12, saída manual realizada de R$ 45,00 em 14/12 e previsto "Netflix" de R$ 55,90 em 15/12. Cartão "Visa": fecha dia 3, vence dia 15, paga pela "Nubank". Reserva "Caixinha".

Saldo projetado da "Nubank" em 16/12 antes da conexão: 1.000,00 + 1.200,00 − 45,00 − 55,90 = **R$ 2.099,10**.

Os casos C18–C19 (fatura) e C22 (economia) rodam com usuários próprios, para não mexer no saldo do C12.

| Caso | Entrada (banco) | Esperado | História |
|------|-----------------|----------|----------|
| C1 data no fuso | `date` 2026-12-13T15:00:00Z | 13/12/2026 | US-02 |
| C2 data que vira o dia | `date` 2026-12-14T02:30:00Z | 13/12/2026 | US-02 |
| C3 débito com valor negativo | BANK, `type` DEBIT, `amount` −152.37 | saída de R$ 152,37 | US-02 |
| C4 saldo da conta do banco | `balance` 4210.55 | `balanceCents` 421055 | US-02 |
| C5 mesma transação 2 vezes | 2 sincronizações, mesmo `id` | 1 linha em `bank_transaction`, 1 lançamento | US-02 |
| C6 mesmo aviso 2 vezes | 2 POSTs, mesmo `eventId` | 1 linha em `pluggy_webhook_event`, duas respostas 200 | US-02 |
| C7 antes do corte | crédito 2.500,00 em 05/12 | `BEFORE_CUTOFF`, nada criado | US-04 |
| C8 lançamento novo | débito 152,37 em 13/12 | `POSTED`: saída `DONE` de R$ 152,37 em 13/12 na "Nubank" | US-04 |
| C9 igual à manual | crédito 1.200,00 em 14/12 | `MATCHED` com a entrada manual; manual inalterada | US-04 |
| C10 igual ao previsto, 1 dia depois | débito 55,90 em 16/12 | `MATCHED` com "Netflix"; previsto continua `PLANNED` em 15/12 | US-04 |
| C11 valor diferente | débito 40,00 em 14/12 | `POSTED`: saída de R$ 40,00; a de R$ 45,00 inalterada | US-04 |
| C12 saldo final | C7–C11 | saldo da "Nubank" em 16/12 = 2.099,10 − 152,37 − 40,00 = **R$ 1.906,73**; em 13/12 = 1.000,00 − 152,37 = **R$ 847,63** | US-04 |
| C13 duas compras iguais | 2 débitos de 8,00 em 14/12; 1 saída manual de 8,00 em 14/12 | 1 `MATCHED` + 1 `POSTED`; total de saídas de 8,00 no dia = 2 | US-04 |
| C14 compra no cartão | CREDIT, `amount` 300.00 em 13/12 | compra `DONE` no "Visa", fatura 2027-01 (13 ≥ 3) | US-04 |
| C15 parcela já lançada | CREDIT, 99,90, parcela 3/10 em 13/12, sem data da compra original (fatura 2027-01); parcela 3/10 de 99,90 do CashMe na fatura 2027-01 | `MATCHED`; nada criado | US-04 |
| C16 parcela nova | CREDIT, 50,00, parcela 1/4 em 13/12 | 1 compra de R$ 50,00 na fatura 2027-01; nenhuma outra parcela | US-04 |
| C17 parcela de compra antiga | CREDIT, 70,00, parcela 5/6, compra original em 10/08/2026 | `BEFORE_CUTOFF` | US-04 |
| C18 pagamento de fatura | fatura 2026-12 do "Visa" `OPEN`, total 800,00, vence 15/12; débito 800,00 em 15/12 na "Nubank" | `POSTED` via `InvoiceService.pay`: saída `DONE` 800,00 em 15/12 com `paidInvoiceId`; fatura `PAID`; o saldo projetado de 16/12 não muda (conta abaixo) | US-04 |
| C19 fatura já paga | igual a C18, com a fatura já paga no CashMe | `MATCHED` com o pagamento existente | US-04 |
| C20 pagamento do lado do cartão | CREDIT, `amount` −800.00 em 15/12 | `NOT_POSTABLE` | US-04 |
| C21 estorno no cartão | CREDIT, `amount` −35.00 em 14/12 | `NEEDS_ATTENTION` | US-04 |
| C22 economia | débito 500,00 em 14/12 na corrente ("Nubank") + crédito 500,00 em 14/12 na poupança ("Caixinha") | 1 `TRANSFER` `DONE` de R$ 500,00 Nubank → Caixinha; as duas `POSTED` com o mesmo `movement_id`; saldo projetado em 16/12 cai R$ 500,00 | US-04 |
| C23 pendente | `status` PENDING | `WAITING_BANK`; ao virar POSTED, segue as regras | US-04 |
| C24 sem ligação | conta do banco sem ligação | `WAITING_LINK`; ao ligar, as da data de corte em diante são lançadas | US-03 |
| C25 lançamento excluído | C8 lançado; usuário exclui a saída; nova sincronização | nada recriado; `outcome` continua `POSTED`, `movement_id` nulo | US-04 |
| C26 desconectar | conexão com 3 lançamentos criados | 0 conexões, contas e transações; os 3 lançamentos e o saldo continuam iguais | US-05 |

Conta do C18: antes, a projeção de 16/12 já incluía a fatura de R$ 800,00 vencendo em 15/12 (RN-04); depois, a fatura paga sai da projeção e entra a saída realizada de R$ 800,00 em 15/12. O saldo de 16/12 fica igual. Se o débito virasse uma saída comum, o saldo cairia R$ 800,00 a mais, que é o erro que a regra evita.

### 8.2 Testes

| Nível | O que cobre | Exemplos |
|-------|-------------|----------|
| Contrato | rotas da 6.3 e códigos de erro | `connect-token` sem credenciais dá 422; webhook sem segredo dá 401; conexão alheia dá 404; ligação de tipo errado dá 422; `POST /api/cards/invoices/{id}/payment` igual a antes |
| Integração | fluxos pela API, com `FakePluggyClient` | `OpenFinanceFlowTest`: C5–C26, incluindo os saldos de C12 e C22 pela tela de projeção |
| Unitário | regras puras | `BankTransactionRulesTest` (C1–C3, C7, C17, C20, C21, C23, C24); `MovementMatcherTest` (C9–C11, C13, C15, C19 e desempate) |

Nenhum teste chama a Pluggy real.

**Critério de pronto:** todos os critérios de aceite da spec cobertos por pelo menos um teste, e `mvn test` passando.

## 9. Riscos e mitigação

| Risco | Probabilidade | Impacto | Mitigação |
|-------|---------------|---------|-----------|
| Lançamento em dobro quando o usuário digitou com valor diferente do banco | Média | Médio | é o comportamento definido (C11); o histórico mostra "Lançada" e o usuário exclui um dos dois; a exclusão é respeitada (C25) |
| Reconhecimento errado entre duas transações de mesmo valor em 3 dias | Baixa | Baixo | cada lançamento só reconhece uma transação; o saldo final fica certo mesmo que o par trocado |
| Pagamento parcial de fatura vira saída comum e a fatura continua na projeção | Média | Médio | caso de borda declarado na spec; o usuário paga a fatura pela tela de hoje |
| Credencial vazada (o connect token de exemplo foi colado no chat) | Média | Alto | nada real no repositório; o token expira em 30 min e não foi usado; gerar outro client secret no painel se ele foi exposto |
| Aviso chega antes do registro da janela | Alta | Baixo | `SyncService` cria a conexão pelo `clientUserId`; `pluggy_item_id` único |
| Dois processamentos simultâneos da mesma conexão | Baixa | Alto | `for update` nas transações e `skip locked` nos avisos; uma instância no Railway |
| Pluggy muda formato | Baixa | Médio | aviso falho vira `FAILED` com o erro, sem afetar os outros |
| `/transactions` antigo some em 2026-12-31 | Certa | Alto se usado | só `/v2/transactions` |

## 10. Implantação e rollback

- **Como sobe:** deploy da API; o Flyway aplica `V5`. Sem `PLUGGY_CLIENT_ID`/`PLUGGY_CLIENT_SECRET` a feature fica desligada (422 amigável). Depois: (1) Lucas cria as variáveis `PLUGGY_*` no serviço da API no Railway (aba Variables); (2) cadastra o webhook no painel da Pluggy com a URL pública da API no Railway e o header `X-Webhook-Secret`; (3) deploy do web.
- **Como desfaz:** apagar `PLUGGY_CLIENT_ID` desliga a feature sem deploy (os avisos param de ser processados porque o webhook recusa sem segredo, se `PLUGGY_WEBHOOK_SECRET` também for apagado); reverter o deploy; lançamentos criados são lançamentos comuns e podem ser excluídos.
- **Observabilidade:** log `INFO` por aviso processado (evento, `eventId`, item, criadas/reconhecidas, duração), `WARN` em falha; sem tokens nem descrições de transação no log.

## 11. Validação manual (quickstart)

1. Exportar `PLUGGY_CLIENT_ID`, `PLUGGY_CLIENT_SECRET`, `PLUGGY_WEBHOOK_SECRET` e `PLUGGY_INCLUDE_SANDBOX=true`; `docker compose up -d` e `mvn spring-boot:run`.
2. Expor a API local num túnel HTTPS e cadastrar o webhook no painel da Pluggy (a Pluggy não entrega em localhost).
3. No web, "Bancos conectados" → "Conectar banco" → "Pluggy Bank" com `user-ok` / `password-ok`.
4. **Esperado:** a conexão aparece "Sincronizando", com a data de corte de hoje, e em até ~1 min "Em dia" com as contas.
5. Ligar a conta corrente a uma conta do CashMe. **Esperado:** o histórico mostra as transações antigas como "Antes da conexão" e nenhuma vira lançamento (o sandbox não gera transações novas na hora; para ver "Lançada", usar o fake dos testes ou esperar a atualização semanal do sandbox).
6. Medir no log o tempo de resposta do webhook (< 1 s).
7. Desconectar. **Esperado:** a conexão some e os lançamentos continuam.

## 12. Notas da implementação

Ajustes feitos durante a implementação, sem mudar o que a spec pede (a spec foi atualizada antes, em RF-11 e na seção 8):

- **Nomes dos componentes:** a listagem do histórico (`GET /transactions`) ficou no `ConnectionService.transactions`; a ligação, no `LinkService`; o lançamento automático, no `AutoPostingService.postPending(userId)`, que roda por usuário (e não por conexão), porque uma economia pode ter um lado em cada banco.
- **Candidatos:** `MovementRepository.findOutgoingCandidates` (saídas e transferências que saem da conta) e `findIncomingCandidates` (entradas e transferências que chegam), além de `findTransferCandidates` e `findCardCandidates`. No modo conta, o `MovementMatcher` aceita uma transferência no mesmo sentido como o mesmo lançamento (spec RF-11).
- **Lado usado:** um lançamento é reconhecido no máximo uma vez por lado (`unique (movement_id, direction)`), para que os dois lados de uma transferência possam apontar para ela.
- **Economia com uma conta sem ligação:** a metade que já pode ser lançada espera (`WAITING_LINK`) enquanto a outra metade está numa conta do banco ainda sem ligação (spec seção 8).
- **`bank_transaction.purchase_date`:** data da compra original da parcela no cartão (`creditCardMetadata.purchaseDate` da Pluggy), usada na regra de parcela de compra anterior ao corte (C17).
- **`ConnectTokenResponse.updateItem`:** ao reconectar, a API devolve o item que o Pluggy Connect deve atualizar, porque o web não conhece o id do item na Pluggy.
- **Saldo da conta do banco:** só informativo, gravado com `setScale(2, HALF_EVEN)` para que um saldo com mais casas não trave a sincronização. Os valores das transações continuam com `RoundingMode.UNNECESSARY` (não arredondam dinheiro).
- **Webhook:** um corpo que não é JSON, sem `event`/`eventId` ou de outra aplicação da Pluggy é respondido com 200 e descartado, para a Pluggy não reenviar.
