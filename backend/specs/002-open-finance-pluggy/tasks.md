# Tarefas: Conexão com bancos por Open Finance (Pluggy)

**ID:** 002-open-finance-pluggy
**Spec:** [./spec.md](./spec.md)
**Plano:** [./plan.md](./plan.md)
**Status:** Aprovado

> **Regra de ouro:** cada tarefa é pequena (cabe em uma sessão de trabalho),
> cita os arquivos que altera e aponta para o requisito ou a história que atende.
> As tarefas vêm do plano aprovado; não invente escopo aqui.
> O código segue `.specify/memory/code-standards.md` (CS-xx) e `.specify/memory/architecture/design-principles.md` (PD-xx).

## Legenda

- `[ ]` pendente · `[x]` concluída
- **`[P]`** pode rodar em paralelo (mexe em arquivos diferentes e não depende de outra tarefa pendente)
- **`[US-xx]`** história de usuário que a tarefa atende
- Formato: `- [x] T### [P] [US-xx] Descrição — caminho/do/arquivo`
- Caminhos relativos a `backend/`; os do web começam com `../web/`.
- `openfinance/` = `src/main/java/com/cashme/openfinance/`; testes em `src/test/java/com/cashme/`.

---

## Fase 1 — Preparação

- [x] T001 Adicionar `cashme.pluggy.*` (client-id, client-secret, webhook-secret, include-sandbox=false, base-url, process-delay) lendo `PLUGGY_*`, sem valor real (RNF-03) — `src/main/resources/application.yml`
- [x] T002 [P] Desligar o processador no perfil `test` e pôr credenciais falsas para o fake — `src/test/resources/application-test.yml`
- [x] T003 [P] Criar `PluggyProperties` (`@ConfigurationProperties`, `enabled()`) — `openfinance/client/PluggyProperties.java`

## Fase 2 — Fundação

- [x] T004 Criar a migração das 4 tabelas da seção 6.4 do plano, com `cutoff_date` e o unique `(movement_id, direction)` — `src/main/resources/db/migration/V5__open_finance.sql`
- [x] T005 [P] Criar os enums `ConnectionStatus`, `BankAccountType`, `BankTxDirection`, `BankTxBankStatus`, `PostingOutcome`, `WebhookEventStatus` — `openfinance/domain/enums/*.java`
- [x] T006 Criar as entidades `BankConnection`, `BankAccount`, `BankTransaction`, `PluggyWebhookEvent` (depende de T004, T005) — `openfinance/domain/entity/*.java`
- [x] T007 Criar os repositórios com `findByIdAndUserId`, buscas por id da Pluggy, avisos pendentes com `for update skip locked`, insert idempotente do aviso e transações sem `movement_id` com `for update` (depende de T006) — `openfinance/repository/*.java`
- [x] T008 [P] Criar a interface `PluggyClient` e os records `PluggyItem`, `PluggyAccount`, `PluggyTransaction`, `TransactionPage` — `openfinance/client/PluggyClient.java`
- [x] T009 Implementar `PluggyHttpClient` com `RestClient`: `/auth` com cache pelo `Clock`, `/connect_token` com `options.clientUserId`, `GET`/`DELETE /items/{id}`, `/accounts?itemId=`, `/v2/transactions` com cursor (depende de T003, T008) — `openfinance/client/PluggyHttpClient.java`
- [x] T010 [P] Criar o `FakePluggyClient` `@Primary` dos testes, com os dados da seção 8.1 e registro dos connect tokens pedidos — `src/test/java/com/cashme/openfinance/FakePluggyClient.java`
- [x] T011 [P] Criar os DTOs da seção 6.1 — `openfinance/dtos/OpenFinanceDtos.java`
- [x] T012 Rodar `mvn test` (Hibernate valida o esquema novo; testes antigos passam)

**Checkpoint:** a fundação está pronta; as histórias podem começar.

## Fase 3 — US-01: Conectar um banco (P1)
**Objetivo:** connect token e registro da conexão com data de corte.
**Teste independente:** pedir o token, registrar o item e ver a conexão "Sincronizando" com data de corte 16/12/2026, só para o dono.

### Conta à mão e testes primeiro (devem FALHAR antes da implementação)
- [x] T013 [US-01] Conferir na seção 8.1 do plano a data de corte do teste (dia do registro no fuso do usuário) — `specs/002-open-finance-pluggy/plan.md`
- [x] T014 [US-01] Testes de integração: token pedido com `clientUserId` do usuário logado; sem credenciais dá 422; registrar devolve 201 `SYNCING` com `cutoffDate`; item de outro `clientUserId` dá 404; registrar 2 vezes não duplica; B não vê a conexão de A — `src/test/java/com/cashme/OpenFinanceFlowTest.java`

### Implementação
- [x] T015 [US-01] Implementar `createConnectToken` e `register` — `openfinance/service/ConnectionService.java`
- [x] T016 [US-01] Expor `POST /connect-token` e `POST /connections` (depende de T015) — `openfinance/controller/OpenFinanceController.java`
- [x] T017 [US-01] Rodar `mvn test`

## Fase 4 — US-02: Receber contas e transações (P1)
**Objetivo:** webhook rápido e idempotente, processamento assíncrono e sincronização (ainda sem lançar).
**Teste independente:** POST no webhook, `processPending()`, e as contas e transações aparecem com C1–C6.

### Conta à mão e testes primeiro
- [x] T018 [US-02] Revisar C1–C6 da seção 8.1 do plano — `specs/002-open-finance-pluggy/plan.md`
- [x] T019 [P] [US-02] Teste unitário de `localDate`, `direction` e `amount` (C1–C3) — `src/test/java/com/cashme/openfinance/service/BankTransactionRulesTest.java`
- [x] T020 [P] [US-02] Testes de integração: webhook sem segredo dá 401 e não grava; com segredo dá 200 `{"received":true}`; C6; aviso antes do registro cria a conexão pelo `clientUserId`; C4; C5; aviso com erro fica `FAILED` e é tentado de novo — `src/test/java/com/cashme/OpenFinanceFlowTest.java`

### Implementação
- [x] T021 [P] [US-02] Implementar `localDate`, `direction` e `amount` — `openfinance/service/BankTransactionRules.java`
- [x] T022 [US-02] Implementar `receive` — `openfinance/service/WebhookService.java`
- [x] T023 [US-02] Expor `POST /api/webhooks/pluggy` com `@Hidden` (depende de T022) — `openfinance/controller/PluggyWebhookController.java`
- [x] T024 [US-02] Liberar `/api/webhooks/pluggy` sem JWT — `src/main/java/com/cashme/security/SecurityConfig.java`
- [x] T025 [US-02] Implementar `syncItem` (upsert, status, sem tocar em `POSTED`/`MATCHED`) e a remoção de `transactions/deleted` (depende de T021) — `openfinance/service/SyncService.java`
- [x] T026 [US-02] Implementar o `@Scheduled processPending` com despacho por evento (depende de T025) — `openfinance/service/WebhookProcessor.java`
- [x] T027 [US-02] Rodar `mvn test`

**Checkpoint:** o usuário conecta e os dados chegam ao CashMe.

## Fase 5 — US-03: Ligar as contas (P1)
**Objetivo:** ligar conta, reserva e cartão.
**Teste independente:** ligar cada tipo e receber 422 nas combinações erradas.

### Conta à mão e testes primeiro
- [x] T028 [US-03] Revisar C24 da seção 8.1 do plano — `specs/002-open-finance-pluggy/plan.md`
- [x] T029 [US-03] Testes de integração: BANK → conta, BANK → reserva, CREDIT → cartão; tipo cruzado dá 422 "Ligue cartões a cartões e contas a contas."; conta arquivada dá 422; conta de outro usuário dá 404; os dois nulos desfazem — `src/test/java/com/cashme/OpenFinanceFlowTest.java`

### Implementação
- [x] T030 [US-03] Implementar `link` (o disparo do lançamento entra na T041) — `openfinance/service/LinkService.java`
- [x] T031 [US-03] Expor `PUT /accounts/{id}/link` (depende de T030) — `openfinance/controller/OpenFinanceController.java`
- [x] T032 [US-03] Rodar `mvn test`

## Fase 6 — US-04: Lançar automaticamente sem sobrescrever (P1)
**Objetivo:** reconhecer o que já existe e lançar o resto.
**Teste independente:** C7–C25, com o saldo de 16/12 em R$ 1.906,73.

### Conta à mão e testes primeiro
- [x] T033 [US-04] Revisar C7–C25 e as contas de C12, C18 e C22 da seção 8.1 do plano — `specs/002-open-finance-pluggy/plan.md`
- [x] T034 [P] [US-04] Teste unitário de `eligibility` (C7, C17, C20, C21, C23, C24) — `src/test/java/com/cashme/openfinance/service/BankTransactionRulesTest.java`
- [x] T035 [P] [US-04] Teste unitário do `MovementMatcher` (C9, C10, C11, C13, C15, C19, janela de 3 e 4 dias, desempate) — `src/test/java/com/cashme/openfinance/service/MovementMatcherTest.java`
- [x] T036 [P] [US-04] Testes de integração de C7–C25: lançamentos criados, existentes sem nenhuma alteração (valor, data, status, descrição, `updatedAt`), saldo de C12, faturas de C14–C16, C18/C19 com usuário próprio, C22 com usuário próprio, C25 — `src/test/java/com/cashme/OpenFinanceFlowTest.java`
- [x] T037 [P] [US-04] Teste de regressão: `POST /api/cards/invoices/{id}/payment` responde igual a antes — `src/test/java/com/cashme/ApiFlowTest.java`

### Implementação
- [x] T038 [US-04] Extrair `pay` do controller para o service, sem mudar comportamento (D-10) — `src/main/java/com/cashme/card/service/InvoiceService.java`, `src/main/java/com/cashme/card/controller/CardController.java`
- [x] T039 [P] [US-04] Implementar `eligibility` — `openfinance/service/BankTransactionRules.java`
- [x] T040 [P] [US-04] Implementar o `MovementMatcher` — `openfinance/service/MovementMatcher.java`
- [x] T041 [US-04] Busca de candidatos sem os já vinculados — `src/main/java/com/cashme/movement/repository/MovementRepository.java`
- [x] T042 [US-04] Implementar `postPending`: elegibilidade, transferência, pagamento de fatura, reconhecimento e criação (depende de T038–T041) — `openfinance/service/AutoPostingService.java`
- [x] T043 [US-04] Chamar `postPending` no fim do `syncItem` e depois de `link` (depende de T042) — `openfinance/service/SyncService.java`, `openfinance/service/LinkService.java`
- [x] T044 [US-04] Rodar `mvn test`

**Checkpoint:** US-01 a US-04 funcionam. ✅ Dá para entregar como MVP do backend.

## Fase 7 — US-05: Acompanhar e desconectar (P2)
**Objetivo:** lista com status, histórico e desconexão.
**Teste independente:** listar, ver o histórico, simular `item/error` e desconectar.

### Conta à mão e testes primeiro
- [x] T045 [US-05] Revisar C26 da seção 8.1 do plano — `specs/002-open-finance-pluggy/plan.md`
- [x] T046 [US-05] Testes de integração: lista com status, `cutoffDate` e `lastSyncedAt`; histórico filtrado por `outcome`; `item/error` vira `NEEDS_RECONNECT`; reconectar manda o `itemId` e não muda a data de corte; `connectionId` alheio dá 404; C26 — `src/test/java/com/cashme/OpenFinanceFlowTest.java`

### Implementação
- [x] T047 [US-05] Implementar `list`, reconexão e `disconnect` — `openfinance/service/ConnectionService.java`
- [x] T048 [US-05] Expor `GET /connections`, `DELETE /connections/{id}` e `GET /transactions` (depende de T047) — `openfinance/controller/OpenFinanceController.java`
- [x] T049 [US-05] Rodar `mvn test`

## Fase 8 — Web (Angular)
- [x] T050 Instalar `pluggy-connect-sdk` (D-06) — `../web/package.json`, `../web/package-lock.json`
- [x] T051 [P] Tipos e chamadas das rotas da seção 6.3 — `../web/src/app/models.ts`, `../web/src/app/api.service.ts`
- [x] T052 [P] `PluggyConnectService` com `import()`, `new PluggyConnect({...}).init()` e retorno do `item.id` — `../web/src/app/pluggy-connect.service.ts`
- [x] T053 Página "Bancos conectados": conectar, status, data de corte, reconectar, desconectar, ligações e histórico com "Precisa de atenção" (depende de T051, T052) — `../web/src/app/pages/open-finance.page.ts`
- [x] T054 Rota e item no menu (depende de T053) — `../web/src/app/app.routes.ts`, `../web/src/app/app.ts`
- [x] T055 Rodar `npm run build` no web (não altera arquivos)

## Fase 9 — Acabamento
- [x] T056 [P] Documentar as variáveis `PLUGGY_*`, o cadastro do webhook e os endpoints novos — `../README.md`
- [x] T057 [P] Acrescentar o domínio `openfinance` e as variáveis na seção "Arquitetura" — `CLAUDE.md`
- [ ] T058 Rodar a validação manual da seção 11 do plano no sandbox da Pluggy (não altera arquivos) — pendente: precisa das credenciais da Pluggy, que só o Lucas tem
- [ ] T059 Conferir os critérios de aceite da spec, um por um, e mudar o Status para "Implementada" — `specs/002-open-finance-pluggy/spec.md`
- [x] T060 Subir a versão para `0.2.0-SNAPSHOT` (RP-09) — `pom.xml`

---

## Dependências e ordem de execução

```
Preparação → Fundação → US-01 → US-02 → US-03 → US-04 (MVP) → US-05 → Web → Acabamento
```

- Dentro de cada história: **conta à mão → testes → regras puras → services → controllers**
- Tarefas `[P]` da mesma fase podem ser feitas ao mesmo tempo
- O web pode começar a parte de conectar depois da US-01

## Rastreabilidade

| Requisito / história | Tarefas |
|----------------------|---------|
| US-01 | T013–T017, T052–T054 |
| US-02 | T018–T027 |
| US-03 | T028–T032, T043, T053 |
| US-04 | T033–T044 |
| US-05 | T045–T049, T053 |
| RF-01 | T009, T015, T016, T052 |
| RF-02 | T001, T003, T015 |
| RF-03 | T014, T015, T020, T025 |
| RF-04 | T014, T015, T046 |
| RF-05 | T020, T022, T023, T026 |
| RF-06 | T020, T022, T024 |
| RF-07 | T019, T020, T021, T025 |
| RF-08 | T029, T030, T031 |
| RF-09 | T036, T042, T043 |
| RF-10 | T036, T042 |
| RF-11 | T035, T040, T041, T042 |
| RF-12 | T036, T042 |
| RF-13 | T036, T037, T038, T042 |
| RF-14 | T036, T042 |
| RF-15 | T034, T039 |
| RF-16 | T025, T036, T042 |
| RF-17 | T046, T047, T048, T053 |
| RF-18 | T046, T047 |
| RF-19 | T046, T047, T048 |
| RNF-01 | T022, T058 |
| RNF-02 | T014, T029, T036, T046 |
| RNF-03 | T001, T003, T056 |
| RNF-04 | T046, T047 |
| RNF-05 | T012, T037, T055 |
| RNF-06 | T020, T026, T036 |
