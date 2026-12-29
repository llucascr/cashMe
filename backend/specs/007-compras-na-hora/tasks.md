# Tarefas: Compras e Pix no saldo em até poucas horas (ou na hora)

**ID:** 007-compras-na-hora · **Spec:** [./spec.md](./spec.md) · **Plano:** [./plan.md](./plan.md) · **Status:** Em revisão

Formato: `- [ ] T### [US-xx] Descrição — arquivo`. Caminhos relativos a `backend/`. Cada tarefa: teste que falha, código, teste passa, commit.

## Fase 1 — US-01: compra pendente entra na hora (P1)

- [ ] T001 [US-01] Testes unitários de `eligibility(t, cutoff, linkUsable, today)`: pendente com data de hoje → `null`; com data futura → `WAITING_BANK` (C4) — `src/test/java/com/cashme/openfinance/service/BankTransactionRulesTest.java`
- [ ] T002 [US-01] `BankTransactionRules.eligibility` ganha `LocalDate today` (D-01); `AutoPostingService` passa `users.today(userId)` — `BankTransactionRules.java`, `AutoPostingService.java`
- [ ] T003 [US-01] Testes de fluxo C1, C2, C3, C5 e C6 pela Pluggy simulada — `src/test/java/com/cashme/PluggyCompraSimulacaoTest.java`
- [ ] T004 [US-01] `SyncService.removeTransactions` e a sincronização desfazem o lançamento criado (D-02), com `MovementService.delete` — `SyncService.java`

## Fase 2 — US-02: atualizações durante o dia (P1)

- [ ] T005 [US-02] `PluggyClient.updateItem(String itemId): boolean` (PATCH `/items/{id}`, `false` no 409), no `PluggyHttpClient` e no `FakePluggyClient`; teste contra a Pluggy simulada: 200 → `true`, 409 → `false` — `PluggyClient.java`, `PluggyHttpClient.java`, `FakePluggyClient.java`, `PluggyCompraSimulacaoTest.java`
- [ ] T006 [US-02] `RefreshService.refreshAll()` com o cron de D-03, pulando `NEEDS_RECONNECT` e seguindo depois de um 409 ou de uma falha; `refresh-cron: "-"` no perfil `test`; teste com 3 conexões (ativa, 409, precisa reconectar) — `openfinance/service/RefreshService.java`, `application.yml`, `application-test.yml`, `OpenFinanceFlowTest.java`

## Fase 3 — US-03: atalho do iPhone (P2)

- [ ] T007 [US-03] Migration V8 com `shortcut_key` e `shortcut_purchase` (D-04, D-05) e as entidades e repositórios — `db/migration/V8__atalho.sql`, `shortcut/domain/entity/*`, `shortcut/repository/*`
- [ ] T008 [US-03] `ShortcutAmount.parse(String): BigDecimal` (C10; zero, negativo ou ilegível → `BusinessException`) com teste unitário — `shortcut/service/ShortcutAmount.java`, `ShortcutAmountTest.java`
- [ ] T009 [US-03] Chaves: `ShortcutKeyService` e `ShortcutKeyController` (criar, listar, revogar; hash SHA-256; destino conta ou cartão do próprio usuário) com testes — `shortcut/service/ShortcutKeyService.java`, `shortcut/controller/ShortcutKeyController.java`, `ShortcutFlowTest.java`
- [ ] T010 [US-03] Compra: `ShortcutPurchaseController` público em `POST /api/shortcut/purchases`, `X-CashMe-Key`, duplicata por minuto; testes C7, C8, C9, chave revogada e chave de outro usuário → 401 — `shortcut/controller/ShortcutPurchaseController.java`, `shortcut/service/ShortcutPurchaseService.java`, `security/SecurityConfig.java`, `ShortcutFlowTest.java`

## Fase 4 — Fechamento

- [ ] T011 `backend/CLAUDE.md` (domínio `shortcut`, V8, testes novos), `README.md` (como configurar o atalho no iPhone), `pom.xml` 0.4.0 — docs
- [ ] T012 `mvn test` completo e PR (RP-07)
