# Tarefas: Fatura por banco

**ID:** 005-fatura-por-banco
**Spec:** [./spec.md](./spec.md)
**Plano:** [./plan.md](./plan.md)
**Status:** Aprovado (o Lucas aprovou a spec e o plano e pediu o código em 27/12/2026)

Caminhos relativos a `backend/`.

## Fase 1 — Preparação
Não se aplica: nenhuma dependência nova.

## Fase 2 — Fundação
- [x] T001 Migração do banco e dos finais — `src/main/resources/db/migration/V6__fatura_por_banco.sql`
- [x] T002 Entidade e repositório dos finais — `src/main/java/com/cashme/card/domain/entity/CardNumber.java`, `src/main/java/com/cashme/card/repository/CardNumberRepository.java`

## Fase 3 — US-01: Uma fatura por banco (P1)
- [x] T003 [US-01] Valores esperados — `specs/005-fatura-por-banco/plan.md` (8.1)
- [x] T004 [US-01] Testes, que falham antes do código — `src/test/java/com/cashme/InvoiceByBankFlowTest.java`, `src/test/java/com/cashme/card/service/BankNameTest.java`
- [x] T005 [US-01] Banco e finais no cadastro — `src/main/java/com/cashme/card/service/CardService.java`, `BankName.java`, `dtos/CardDtos.java`, `controller/CardController.java`
- [x] T006 [US-01] Final na compra e na assinatura — `src/main/java/com/cashme/movement/service/MovementService.java`, `src/main/java/com/cashme/recurrence/service/RecurrenceService.java` e DTOs

**Checkpoint (MVP):** dois finais do mesmo banco caem na mesma fatura.

## Fase 4 — US-02: Faturas do mês (P1)
- [x] T007 [US-02] Valores esperados — `specs/005-fatura-por-banco/plan.md` (8.1)
- [x] T008 [US-02] Testes — `src/test/java/com/cashme/InvoiceByBankFlowTest.java`
- [x] T009 [US-02] Tela do mês — `src/main/java/com/cashme/card/service/InvoiceMonthService.java`

## Fase 5 — US-03: Juntar (P1)
- [x] T010 [US-03] Valores esperados — `specs/005-fatura-por-banco/plan.md` (8.1)
- [x] T011 [US-03] Testes — `src/test/java/com/cashme/InvoiceByBankFlowTest.java`
- [x] T012 [US-03] Junção numa transação — `src/main/java/com/cashme/card/service/CardMergeService.java`

## Fase 6 — US-04: Web e celular (P1)
- [x] T013 [US-04] Página Faturas — `../web/src/app/pages/faturas.page.ts`
- [x] T014 [US-04] Cadastro com banco, finais e junção — `../web/src/app/dialogs/simple-dialogs.ts`
- [x] T015 [US-04] Final ao lançar compra e assinatura — `../web/src/app/dialogs/`

## Fase 7 — US-05: iOS (P2)
- [ ] T016 [US-05] Fora desta entrega, a pedido do Lucas em 27/12/2026: aba Faturas — `../ios/CashMe/CashMe/Screens/FaturasView.swift`

## Fase 8 — Acabamento
- [x] T017 Regras e endpoints — `../README.md`, `.specify/memory/business-rules.md`, `CLAUDE.md`
- [x] T018 Validação manual e critérios de aceite; Status "Implementada" — `specs/005-fatura-por-banco/spec.md`
- [x] T019 Rodar `mvn test` (não altera arquivos)

## Fase 9 — Ajuste pedido em 27/12/2026
- [x] T020 Testes da junção automática e do banco pelo nome — `src/test/java/com/cashme/InvoiceByBankFlowTest.java`, `src/test/java/com/cashme/card/service/BankNameTest.java`
- [x] T021 Junção dos cadastros antigos ao subir a API — `src/main/java/com/cashme/card/service/BankInvoiceOrganizer.java`
- [x] T022 Filtro com todos os cartões da fatura — `../web/src/app/pages/faturas.page.ts`

## Rastreabilidade

| Requisito / história | Tarefas |
|----------------------|---------|
| RF-01, RF-02, RF-03, RF-09 | T001–T005 |
| RF-04, RF-08 | T006, T015 |
| RF-05 | T007–T009 |
| RF-09 | T020, T021 |
| RF-06, RF-07 | T010–T012 |
| US-04 | T013–T015 |
| US-05 | T016 |
| RNF-01 | T004, T008, T011 |
| RNF-02 | T005, T006, T019 |
