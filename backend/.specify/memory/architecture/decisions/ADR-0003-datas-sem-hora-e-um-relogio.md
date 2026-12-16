# ADR-0003 — Datas sem hora e um relógio só

**Status:** Aceito · **Data:** 2026-12-13 · **Atende:** AQ-01, AQ-04

**Contexto:** saldo, faturas e diário dependem de "hoje" e de datas de calendário. Os testes precisam parar o relógio para que os valores esperados sejam fixos. Veio do princípio II da constitution 1.0.0.

**Decisão:**

- Datas de negócio DEVEM ser `LocalDate` (ou `YearMonth` para competência), sem hora.
- "Hoje" DEVE ser calculado no fuso do usuário, por `UserService.today(userId)`.
- O código NÃO DEVE chamar `LocalDate.now()` ou `Instant.now()` sem passar pelo `Clock` único da aplicação (`TimeConfig`).

**Alternativas:** não registradas na constitution 1.0.0.

**Consequências:** os testes fixam o relógio com um `Clock` `@Primary`; todo código que precisa de "agora" recebe o `Clock` por injeção.
