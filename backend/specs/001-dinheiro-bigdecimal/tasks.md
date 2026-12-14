# Tarefas: Dinheiro em BigDecimal no backend

**ID:** 001-dinheiro-bigdecimal
**Spec:** [./spec.md](./spec.md)
**Plano:** [./plan.md](./plan.md)
**Data:** 2026-12-14
**Status:** Aprovado

> **Regra de ouro:** cada tarefa é pequena (cabe em uma sessão de trabalho),
> cita os arquivos que altera e aponta para o requisito ou a história que atende.
> As tarefas vêm do plano aprovado; não invente escopo aqui.

## Legenda

- `[ ]` pendente · `[x]` concluída
- **`[P]`** pode rodar em paralelo (mexe em arquivos diferentes e não depende de outra tarefa pendente)
- **`[US-xx]`** história de usuário que a tarefa atende
- Formato: `- [ ] T### [P] [US-xx] Descrição — caminho/do/arquivo`
- Caminhos relativos a `backend/`.

> Trocar o tipo de um campo de entidade quebra a compilação em todos os lugares que o usam. Por isso as fases 3, 4 e 5 só voltam a compilar no fim da T017: o checkpoint de `mvn test` é a T018, e não no fim de cada tarefa. Os testes de integração (`ApiFlowTest`, `ImportFlowTest`) não mudam e são a prova de que nenhum resultado mudou (RF-02).

---

## Fase 1: Preparação

- [x] T001 Rodar `mvn test` na base e confirmar os 22 testes passando (feito em 2026-12-13). Não altera arquivos.
- [x] T002 Subir a API na base e guardar o contrato de referência fora do repositório: `curl -s localhost:8080/v3/api-docs | jq -S . > /tmp/antes.json` (plano, seção 12). Não altera arquivos.

## Fase 2: Fundação (`Money`)

**Objetivo:** a conversão e a divisão de dinheiro existem e estão testadas antes de qualquer entidade mudar.

### Conta à mão e testes primeiro

- [x] T003 [US-01] [US-03] Conferir os valores esperados da seção 9 do plano (conversões, parcelas, diário). Já registrados no plano aprovado — `specs/001-dinheiro-bigdecimal/plan.md`
- [x] T004 [US-01] [US-03] Escrever `MoneyTest` com os casos da seção 9: `fromCents(1290)` = 12.90 com escala 2, `fromCents(-5000)`, `fromCents((Long) null)` = `null`, `toCents(12.90)` = 1290, `toCents(0)` com escala 0 = 0, `toCents(12.905)` lança erro, `split(1000.00, 3)`, `split(100.00, 3)`, `split(90.00, 3)`, `split(0.02, 2)` e a soma de cada `split` igual ao total. Precisa falhar (a classe não existe) — `src/test/java/com/cashme/common/MoneyTest.java`

### Implementação

- [x] T005 [US-01] [US-03] Criar `Money` (`final`, sem estado): `ZERO`, `fromCents(long)`, `fromCents(Long)`, `toCents(BigDecimal)`, `split(BigDecimal, int)` com `RoundingMode.DOWN` e o resto na primeira (plano D-03). `MoneyTest` passa — `src/main/java/com/cashme/common/Money.java`

**Checkpoint:** `mvn -Dtest=MoneyTest test` passa; nada mais mudou.

## Fase 3: US-02 e US-03, banco e entidades em reais com o contrato igual (P1) 🎯 MVP

**Objetivo:** o banco e as entidades guardam reais; os DTOs convertem na borda e o JSON continua em centavos.
**Teste independente:** `ApiFlowTest` passa sem mudança e o `diff` do OpenAPI sai vazio.

### Conta à mão primeiro

- [x] T006 [US-02] Conferir no plano (seção 9) os valores esperados da migração: 1290 → 12.90 e −5000 → −50.00 — `specs/001-dinheiro-bigdecimal/plan.md`

### Implementação

- [x] T007 [US-02] Criar a migração: rename e `type numeric(15,2) using x / 100.0` das 7 colunas da seção 6 do plano (`credit_card.limit_cents` → `limit_amount`) — `src/main/resources/db/migration/V4__dinheiro_em_reais.sql`
- [x] T008 [P] [US-02] Trocar os campos das entidades para `BigDecimal` com `@Column(precision = 15, scale = 2)` e os nomes novos (`amount`, `totalAmount`, `initialBalance`, `goal`, `limitAmount`, `savingsGoal`) — `src/main/java/com/cashme/movement/domain/entity/Movement.java`, `.../movement/domain/entity/InstallmentGroup.java`, `.../recurrence/domain/entity/Recurrence.java`, `.../account/domain/entity/Account.java`, `.../card/domain/entity/CreditCard.java`, `.../plan/domain/entity/MonthlyPlan.java`
- [x] T009 [P] [US-03] DTOs: os de requisição ganham os métodos de conversão (`amount()`, `initialBalance()`, `goal()`, `limitAmount()`, `savingsGoal()`) com `Money.fromCents`; os de resposta convertem com `Money.toCents` nas fábricas (plano D-01). Os componentes dos records não mudam — `src/main/java/com/cashme/movement/dtos/MovementDtos.java`, `.../recurrence/dtos/RecurrenceDtos.java`, `.../account/dtos/AccountDtos.java`, `.../card/dtos/CardDtos.java`, `.../plan/controller/PlanController.java` (records `PlanRequest`/`PlanResponse`)
- [x] T010 [US-02] [US-03] Contas, cartões, faturas e plano do mês em `BigDecimal`: saldo por conta, total da fatura, limite usado e disponível, pagamento de fatura e meta do mês (plano D-05) — `src/main/java/com/cashme/account/controller/AccountController.java`, `.../card/controller/CardController.java`, `.../card/repository/InvoiceRepository.java`, `.../plan/controller/PlanController.java`
- [x] T011 [US-02] Recorrências em `BigDecimal` — `src/main/java/com/cashme/recurrence/service/RecurrenceService.java`

## Fase 4: US-01, regras de cálculo em decimal (P1)

**Objetivo:** parcelas, projeção e diário disponível calculam em `BigDecimal` com os mesmos resultados.
**Teste independente:** `MoneyTest` (parcelas) e os valores de `/api/today` e `/api/projection` no `ApiFlowTest`.

### Conta à mão primeiro

- [x] T012 [US-01] Conferir no plano (seção 9) parcelas de R$ 1.000,00 em 3 (333,34 · 333,33 · 333,33), diário 88,46 (`8846`) e diário negativo −33,34 — `specs/001-dinheiro-bigdecimal/plan.md`

### Implementação

- [x] T013 [US-01] Lançamentos: criar, editar e confirmar com `BigDecimal`; parcelas com `Money.split`; validação "total menor que R$ 0,01 × parcelas" (plano D-03) — `src/main/java/com/cashme/movement/service/MovementService.java`
- [x] T014 [US-01] Projeção, tela Hoje e resumo do mês: SQL com as colunas novas, `getBigDecimal`/`BigDecimal.class`, diário com `RoundingMode.FLOOR` em `Money.perDay`, com teste em `MoneyTest` (plano D-04, D-05) e conversão para centavos só ao montar os DTOs de `ProjectionDtos` — `src/main/java/com/cashme/projection/service/ProjectionService.java`, `db/projecao_saldo.sql`

## Fase 5: US-04, importação em decimal (P2)

**Objetivo:** a planilha é lida e comparada em reais, com a mesma prévia de antes.
**Teste independente:** `SpreadsheetParserTest` em reais e `ImportFlowTest` sem mudança.

### Conta à mão e testes primeiro

- [x] T015 [US-04] Reescrever as asserções de `SpreadsheetParserTest` com `ParsedValue::amount` em `BigDecimal` (mesmos valores ÷ 100, comparados com `isEqualByComparingTo`) e um caso `12,905` → 12.91 — `src/test/java/com/cashme/importer/service/SpreadsheetParserTest.java`

### Implementação

- [x] T016 [US-04] `ParsedValue.amount` em `BigDecimal` (`setScale(2, HALF_UP)`) — `src/main/java/com/cashme/importer/service/SpreadsheetParser.java`
- [x] T017 [US-04] `ImportService` em `BigDecimal`: grupos, valores existentes, comparação com `compareTo`, criação dos lançamentos e `money(BigDecimal)` sem `double` (plano D-06). `Part` e `PreviewItem` continuam em centavos — `src/main/java/com/cashme/importer/service/ImportService.java`
- [x] T018 Rodar `mvn test`: os 22 testes antigos e o `MoneyTest` passam. Não altera arquivos.

**Checkpoint:** as quatro histórias funcionam e todos os testes passam.

## Fase 6: Acabamento

- [x] T019 Subir a API na branch, salvar `/tmp/depois.json` e conferir `diff /tmp/antes.json /tmp/depois.json` vazio (RF-05). Não altera arquivos.
- [x] T020 Validar a migração com dados: banco vazio, `V1`–`V3`, conta com saldo inicial −5000 e lançamento de 1290, depois `V4`; conferir −50.00 e 12.90 (plano, seção 12, passo 3). Não altera arquivos.
- [x] T021 Conferir com `grep` que não sobrou `long`/`Long` de dinheiro fora dos DTOs e de `Money`, nenhum `double` em dinheiro e nenhum `.equals(` entre valores (RF-06). Não altera arquivos, ou corrige o que achar.
- [x] T022 [P] Atualizar a regra "Valores em centavos" — `../README.md`
- [x] T023 [P] Tirar a frase de transição do princípio I e atualizar a linha do banco — `.specify/memory/constitution.md`, `CLAUDE.md`
- [x] T024 Conferir os critérios de aceite e as métricas da spec, um por um, e mudar o Status para "Implementada" — `specs/001-dinheiro-bigdecimal/spec.md`

---

## Dependências e ordem de execução

```
Preparação (T001–T002) → Fundação/Money (T003–T005) → US-02+US-03 (T006–T011) → US-01 (T012–T014) → US-04 (T015–T017) → mvn test (T018) → Acabamento (T019–T024)
```

- As fases 3, 4 e 5 mudam o tipo de campos usados em vários domínios; o código só compila de novo no fim da T017, e a T018 é o checkpoint de testes.
- `[P]`: T008 e T009 mexem em arquivos diferentes; T022 e T023 também.

## Rastreabilidade

| Requisito / história | Tarefas |
|----------------------|---------|
| US-01 | T003–T005, T012–T014 |
| US-02 | T006–T008, T010–T011, T020 |
| US-03 | T004–T005, T009–T010, T019 |
| US-04 | T015–T017 |
| RF-01 (decimal em entidades, regras e banco) | T007–T008, T010–T011, T013–T014, T016–T017 |
| RF-02 (resultados iguais) | T001, T018 |
| RF-03 (arredondamento declarado) | T005, T013, T014 |
| RF-04 (migração sem perda) | T007, T020 |
| RF-05 (contrato igual) | T002, T009, T019 |
| RF-06 (centavos só na borda) | T009, T021 |
| RNF-01 (web e iOS funcionam) | T019 |
| RNF-02 (desempenho) | T014 (somas no banco continuam no SQL) |
| RNF-03 (migração reversível) | T007 (plano, seção 11) |

---

## Checklist de revisão

- [x] Toda história da spec tem uma fase com conta à mão, testes e implementação
- [x] Todo RF e RNF aparece na tabela de rastreabilidade
- [x] Toda tarefa cita o arquivo que altera (verificações dizem que não alteram arquivos)
- [x] Nenhuma tarefa `[P]` mexe no mesmo arquivo que outra `[P]` da mesma fase
- [x] Os testes vêm antes da implementação em cada história
- [x] Existe um checkpoint de MVP claro (fim da T018, porque a troca de tipo só compila inteira)
