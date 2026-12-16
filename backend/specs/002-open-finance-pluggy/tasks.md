# Tarefas: Conexão com bancos por Open Finance (Pluggy)

**ID:** 002-open-finance-pluggy
**Spec:** [./spec.md](./spec.md)
**Plano:** [./plan.md](./plan.md)
**Status:** Rascunho

> **Regra de ouro:** cada tarefa é pequena (cabe em uma sessão de trabalho),
> cita os arquivos que altera e aponta para o requisito ou a história que atende.
> As tarefas vêm do plano aprovado; não invente escopo aqui.
> O código segue `.specify/memory/code-standards.md` (CS-xx) e `.specify/memory/architecture/design-principles.md` (PD-xx).

## Legenda

- `[ ]` pendente · `[x]` concluída
- **`[P]`** pode rodar em paralelo (mexe em arquivos diferentes e não depende de outra tarefa pendente)
- **`[US-xx]`** história de usuário que a tarefa atende
- Formato: `- [ ] T### [P] [US-xx] Descrição — caminho/do/arquivo`
- Caminhos relativos a `backend/`; os do web começam com `../web/`.
- Base do pacote: `src/main/java/com/cashme/openfinance/` (abreviado como `openfinance/`); testes em `src/test/java/com/cashme/`.

---

## Fase 1 — Preparação

- [ ] T001 Adicionar `cashme.pluggy.*` (client-id, client-secret, webhook-secret, include-sandbox, base-url, process-delay) lendo as variáveis `PLUGGY_*`, sem valor real (RNF-03, D-01) — `src/main/resources/application.yml`
- [ ] T002 [P] Desligar o processador no perfil `test` (`cashme.pluggy.process-delay` alto e cron desligado) e pôr credenciais falsas para o fake — `src/test/resources/application-test.yml`
- [ ] T003 [P] Criar `PluggyProperties` (`@ConfigurationProperties`, `enabled()`) — `openfinance/client/PluggyProperties.java`

## Fase 2 — Fundação

- [ ] T004 Criar a migração das 4 tabelas da seção 6.4 do plano — `src/main/resources/db/migration/V5__open_finance.sql`
- [ ] T005 [P] Criar os enums `ConnectionStatus`, `BankAccountType`, `BankTxDirection`, `BankTxBankStatus`, `ReviewStatus`, `WebhookEventStatus` — `openfinance/domain/enums/*.java`
- [ ] T006 Criar as entidades `BankConnection`, `BankAccount`, `BankTransaction`, `PluggyWebhookEvent` (depende de T004, T005) — `openfinance/domain/entity/*.java`
- [ ] T007 Criar os repositórios com `findByIdAndUserId`, `findByPluggyItemId`, `findByPluggyAccountId`, `findByPluggyTransactionId`, busca de avisos pendentes com `for update skip locked` e insert idempotente do aviso (depende de T006) — `openfinance/repository/*.java`
- [ ] T008 [P] Criar a interface `PluggyClient` e os records `PluggyItem`, `PluggyAccount`, `PluggyTransaction`, `TransactionPage` — `openfinance/client/PluggyClient.java`
- [ ] T009 Implementar `PluggyHttpClient` com `RestClient`: `/auth` com cache da API key pelo `Clock` (renova 5 min antes das 2 h), `/connect_token` com `options.clientUserId`, `GET`/`DELETE /items/{id}`, `/accounts?itemId=`, `/v2/transactions` (depende de T003, T008) — `openfinance/client/PluggyHttpClient.java`
- [ ] T010 [P] Criar o `FakePluggyClient` `@Primary` dos testes (dados fixos da seção 8.1, registra os connect tokens pedidos) — `src/test/java/com/cashme/openfinance/FakePluggyClient.java`
- [ ] T011 [P] Criar os DTOs da seção 6.1 — `openfinance/dtos/OpenFinanceDtos.java`
- [ ] T012 Rodar `mvn test` (o Hibernate valida o esquema novo; testes antigos passam)

**Checkpoint:** a fundação está pronta; as histórias podem começar.

## Fase 3 — US-01: Conectar um banco (P1)
**Objetivo:** gerar o connect token e registrar a conexão depois do Pluggy Connect.
**Teste independente:** com o fake, pedir o token, registrar o item e ver a conexão "Sincronizando" só para o dono.

### Conta à mão e testes primeiro (devem FALHAR antes da implementação)
- [ ] T013 [US-01] Conferir na seção 8.1 do plano que não há valor de dinheiro nesta história e registrar o caso do `clientUserId` (id do usuário logado) — `specs/002-open-finance-pluggy/plan.md`
- [ ] T014 [US-01] Testes de integração: token pedido com `clientUserId` do usuário logado (D-03); sem credenciais dá 422 "Open Finance indisponível no momento."; registrar item devolve 201 `SYNCING`; item de outro `clientUserId` dá 404; registrar 2 vezes não duplica; usuário B não vê a conexão de A — `src/test/java/com/cashme/OpenFinanceFlowTest.java`

### Implementação
- [ ] T015 [US-01] Implementar `createConnectToken` e `register` — `openfinance/service/ConnectionService.java`
- [ ] T016 [US-01] Expor `POST /api/open-finance/connect-token` e `POST /api/open-finance/connections` (depende de T015) — `openfinance/controller/OpenFinanceController.java`
- [ ] T017 [US-01] Rodar `mvn test` e conferir que T014 e os testes antigos passam

**Checkpoint:** dá para conectar e registrar um banco.

## Fase 4 — US-02: Receber contas e transações (P1)
**Objetivo:** webhook rápido e idempotente, processamento assíncrono e sincronização.
**Teste independente:** POST no webhook, `processPending()`, e as contas e transações aparecem com os valores de C1–C7.

### Conta à mão e testes primeiro
- [ ] T018 [US-02] Revisar os valores C1–C7 da seção 8.1 do plano — `specs/002-open-finance-pluggy/plan.md`
- [ ] T019 [P] [US-02] Teste unitário de `localDate`, `direction` e `amount` (C1–C4) — `src/test/java/com/cashme/openfinance/service/BankTransactionRulesTest.java`
- [ ] T020 [P] [US-02] Testes de integração: webhook sem segredo dá 401 e não grava; com segredo dá 200 `{"received":true}`; mesmo `eventId` 2 vezes grava 1 (C7); aviso antes do registro cria a conexão pelo `clientUserId` (RF-04); depois do processamento a conta tem `balanceCents` 421055 (C5) e as transações têm as datas e valores de C1–C4; 2 sincronizações não duplicam (C6); `transactions/deleted` remove só as não confirmadas; aviso com erro fica `FAILED` e é tentado de novo; o saldo projetado não muda só com a sincronização (RF-19) — `src/test/java/com/cashme/OpenFinanceFlowTest.java`

### Implementação
- [ ] T021 [P] [US-02] Implementar `localDate`, `direction` e `amount` — `openfinance/service/BankTransactionRules.java`
- [ ] T022 [US-02] Implementar `receive` (segredo com `MessageDigest.isEqual`, confere `clientId`, insert idempotente) — `openfinance/service/WebhookService.java`
- [ ] T023 [US-02] Expor `POST /api/webhooks/pluggy` com `@Hidden` (depende de T022) — `openfinance/controller/PluggyWebhookController.java`
- [ ] T024 [US-02] Liberar `/api/webhooks/pluggy` sem JWT (depende de T023) — `src/main/java/com/cashme/security/SecurityConfig.java`
- [ ] T025 [US-02] Implementar `syncItem` e `removeTransactions` com o mapeamento de status da seção 6.2 (depende de T021) — `openfinance/service/SyncService.java`
- [ ] T026 [US-02] Implementar o `@Scheduled processPending` com despacho por evento e até 5 tentativas (depende de T025) — `openfinance/service/WebhookProcessor.java`
- [ ] T027 [US-02] Rodar `mvn test` e conferir que T019–T020 e os testes antigos passam

**Checkpoint:** US-01 + US-02 funcionam: o usuário conecta e os dados chegam. ✅ Dá para entregar como MVP (ainda sem virar lançamento).

## Fase 5 — US-03: Acompanhar e desconectar (P2)
**Objetivo:** listar conexões com status e desconectar.
**Teste independente:** listar, simular `item/error` e desconectar com lançamentos confirmados.

### Conta à mão e testes primeiro
- [ ] T028 [US-03] Revisar o caso C16 da seção 8.1 do plano — `specs/002-open-finance-pluggy/plan.md`
- [ ] T029 [US-03] Testes de integração: lista com status e `lastSyncedAt`; `item/error` vira `NEEDS_RECONNECT`; connect token com `connectionId` manda o `itemId` ao fake (RF-12); `connectionId` alheio dá 404; desconectar chama `DELETE` no fake, apaga contas e transações e mantém os lançamentos e o saldo (C16) — `src/test/java/com/cashme/OpenFinanceFlowTest.java`

### Implementação
- [ ] T030 [US-03] Implementar `list`, reconexão em `createConnectToken` e `disconnect` — `openfinance/service/ConnectionService.java`
- [ ] T031 [US-03] Expor `GET /api/open-finance/connections` e `DELETE /api/open-finance/connections/{id}` (depende de T030) — `openfinance/controller/OpenFinanceController.java`
- [ ] T032 [US-03] Rodar `mvn test`

**Checkpoint:** US-01, US-02 e US-03 funcionam, cada uma de forma independente.

## Fase 6 — US-04: Revisar e transformar em lançamentos (P2)
**Objetivo:** ligar contas e cartões, confirmar e ignorar transações.
**Teste independente:** ligar, confirmar e conferir saldo (C8) e faturas (C9, C10).

### Conta à mão e testes primeiro
- [ ] T033 [US-04] Revisar os valores C8–C15 da seção 8.1 do plano — `specs/002-open-finance-pluggy/plan.md`
- [ ] T034 [P] [US-04] Teste unitário de `blockedReason` (C11–C13, C15, conta sem ligação) — `src/test/java/com/cashme/openfinance/service/BankTransactionRulesTest.java`
- [ ] T035 [P] [US-04] Testes de integração: ligar conta BANK a conta e CREDIT a cartão; ligar a reserva ou ao tipo errado dá 422; confirmar C3 e C4 dá saldo R$ 3.347,63 em 10/12/2026 (C8); confirmar C9 e C10 cai nas faturas 2027-01 e 2026-12; C11 cria 1 lançamento só; confirmar de novo pula (C14); ignorar tira da lista; transação de outro usuário não é confirmada — `src/test/java/com/cashme/OpenFinanceFlowTest.java`

### Implementação
- [ ] T036 [P] [US-04] Implementar `blockedReason` — `openfinance/service/BankTransactionRules.java`
- [ ] T037 [US-04] Implementar `link`, `list`, `confirm` (trava as linhas e chama `MovementService.create`) e `ignore` (depende de T036) — `openfinance/service/ReviewService.java`
- [ ] T038 [US-04] Recalcular `reviewStatus` na sincronização com `blockedReason` (depende de T036) — `openfinance/service/SyncService.java`
- [ ] T039 [US-04] Expor `PUT /accounts/{id}/link`, `GET /transactions`, `POST /transactions/confirm` e `POST /transactions/ignore` (depende de T037) — `openfinance/controller/OpenFinanceController.java`
- [ ] T040 [US-04] Rodar `mvn test`

**Checkpoint:** todas as histórias do backend funcionam.

## Fase 7 — Web (Angular)
<!-- O web não segue a constitution do backend, mas a spec pede as telas (dependência da seção 10). -->
- [ ] T041 Instalar `pluggy-connect-sdk` (D-06) — `../web/package.json`, `../web/package-lock.json`
- [ ] T042 [P] Tipos e chamadas das rotas da seção 6.3 — `../web/src/app/models.ts`, `../web/src/app/api.service.ts`
- [ ] T043 [P] `PluggyConnectService`: import dinâmico, `new PluggyConnect({connectToken, includeSandbox, updateItem, onSuccess, onError, onClose}).init()`, devolve o `item.id` — `../web/src/app/pluggy-connect.service.ts`
- [ ] T044 Página "Bancos conectados": conectar, status, reconectar, desconectar, ligar contas e revisão com confirmar/ignorar em lote e as mensagens da spec (depende de T042, T043) — `../web/src/app/pages/open-finance.page.ts`
- [ ] T045 Rota e item no menu (depende de T044) — `../web/src/app/app.routes.ts`, `../web/src/app/app.ts`
- [ ] T046 Rodar `npm run build` no web (não altera arquivos)

## Fase 8 — Acabamento
- [ ] T047 [P] Documentar as variáveis `PLUGGY_*`, o cadastro do webhook no painel da Pluggy e os endpoints novos — `../README.md`
- [ ] T048 [P] Acrescentar o domínio `openfinance` e as variáveis na seção "Arquitetura" — `CLAUDE.md`
- [ ] T049 Rodar a validação manual da seção 11 do plano no sandbox da Pluggy (não altera arquivos)
- [ ] T050 Conferir os critérios de aceite da spec, um por um, e mudar o Status para "Implementada" — `specs/002-open-finance-pluggy/spec.md`
- [ ] T051 Subir a versão para `0.2.0-SNAPSHOT` (RP-09, feature nova) — `pom.xml`

---

## Dependências e ordem de execução

```
Preparação → Fundação → US-01 → US-02 (MVP) → US-03 → US-04 → Web → Acabamento
                                               └─ US-03 e US-04 podem andar em paralelo depois da US-02
```

- Dentro de cada história: **conta à mão → testes → regras puras → services → controllers**
- Tarefas `[P]` da mesma fase podem ser feitas ao mesmo tempo
- O web (Fase 7) pode começar depois da US-01 para a parte de conectar, mas só fecha depois da US-04

## Rastreabilidade

| Requisito / história | Tarefas |
|----------------------|---------|
| US-01 | T013–T017, T043–T045 |
| US-02 | T018–T027 |
| US-03 | T028–T032, T044 |
| US-04 | T033–T040, T044 |
| RF-01 | T009, T015, T016, T043 |
| RF-02 | T001, T003, T015 |
| RF-03 | T015, T016 |
| RF-04 | T020, T025 |
| RF-05 | T022, T023, T026 |
| RF-06 | T020, T022, T024 |
| RF-07 | T007, T020, T022 |
| RF-08 | T025 |
| RF-09 | T007, T025 |
| RF-10 | T019, T021 |
| RF-11 | T025, T029, T030 |
| RF-12 | T029, T030, T043 |
| RF-13 | T029, T030, T031 |
| RF-14 | T035, T037, T039 |
| RF-15 | T035, T037 |
| RF-16 | T035, T037 |
| RF-17 | T034, T036, T038 |
| RF-18 | T035, T037 |
| RF-19 | T020 (saldo não muda só com a sincronização), T035 |
| RNF-01 | T022, T049 |
| RNF-02 | T014, T029, T035 |
| RNF-03 | T001, T003, T047 |
| RNF-04 | T029, T030 |
| RNF-05 | T012, T046 |
| RNF-06 | T020, T026 |
