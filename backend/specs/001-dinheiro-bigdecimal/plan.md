# Plano de implementação: Dinheiro em BigDecimal no backend

**ID:** 001-dinheiro-bigdecimal
**Spec:** [./spec.md](./spec.md)
**Status:** Aprovado
**Autor:** Claude (para Lucas)
**Data:** 2026-12-13

> **Regra de ouro:** este plano descreve **COMO** a spec será atendida.
> Toda decisão aponta para um requisito da spec (RF-xx / RNF-xx / US-xx)
> e respeita a constitution (`backend/.specify/memory/constitution.md`).

---

## 1. Resumo

Dentro do backend, todo dinheiro vira `BigDecimal` em reais com escala 2: entidades, regras, consultas SQL e colunas do banco (`numeric(15,2)`, renomeadas sem `_cents`). Uma migração Flyway nova (`V4`) converte os dados que já existem dividindo por 100, sem perda. O contrato da API não muda: os DTOs continuam com `long` nos campos `...Cents`, e a conversão acontece só na borda, por uma classe utilitária `Money` (`fromCents` / `toCents`). As duas divisões que existem hoje (parcelas e diário disponível) passam a usar `BigDecimal` com `RoundingMode` explícito, dando os mesmos centavos de antes. Os testes de integração atuais, que conferem o JSON em centavos, ficam sem mudança e são a prova de que nada mudou.

## 2. Contexto técnico

| Item | Escolha |
|------|---------|
| Linguagem / versão | Java 21 |
| Framework principal | Spring Boot 4 (Web MVC, Data JPA, Validation) |
| Armazenamento | PostgreSQL 16, migração Flyway `V4__dinheiro_em_reais.sql` |
| Testes | JUnit 5 + AssertJ (unitário); `@SpringBootTest` + MockMvc no `cashme_test` (integração) |
| Plataforma de execução | container no Railway; o Flyway aplica a `V4` quando a API sobe |
| Dependências novas | nenhuma |
| Restrições | contrato OpenAPI idêntico (RF-05); nenhum resultado muda (RF-02) |

## 3. Checagem da constitution

| Princípio | Atende? | Observação |
|-----------|---------|------------|
| I. Dinheiro é `BigDecimal` | ✅ | É o objetivo da feature. `long` em centavos fica só nos DTOs e dentro de `Money`. |
| II. Datas sem hora e um relógio só | ✅ | Não muda. |
| III. As regras de cálculo moram na API | ✅ | Não muda. |
| IV. Cada usuário só vê os próprios dados | ✅ | As consultas mudam só a coluna somada; os filtros por usuário continuam. |
| V. Camadas por domínio | ✅ | `Money` fica em `common/`, como regra pura `final` sem estado. |
| VI. O banco muda só por migração Flyway | ✅ | `V4` nova; `V1` a `V3` não são tocadas. |
| VII. O contrato da API é público | ✅ | Não muda; conferido com o `diff` do `/v3/api-docs` (seção 9). |
| VIII. Teste antes do código | ✅ | Testes de `Money` e das parcelas antes do código; os de integração já existem e não mudam. |
| IX. Simplicidade | ✅ | Sem dependências novas; uma classe utilitária. |
| X. Idioma | ✅ | Campos em inglês (`amount`), comentários e testes em português. |

### Desvios justificados

Nenhum.

## 4. Arquitetura

```mermaid
flowchart LR
    Cliente[Web / iOS] -->|JSON em centavos| DTO
    DTO -->|Money.fromCents| Service
    Service -->|BigDecimal| Repository
    Repository -->|numeric 15,2| Banco[(PostgreSQL)]
    Service -->|BigDecimal| DTOResp[DTO de resposta]
    DTOResp -->|Money.toCents| Cliente
```

| Componente | Responsabilidade | Requisitos atendidos |
|------------|------------------|----------------------|
| `common/Money` (novo) | converter centavos ↔ reais, repartir um total em N parcelas, constante `ZERO` com escala 2 | RF-03, RF-05, RF-06 |
| `V4__dinheiro_em_reais.sql` (novo) | trocar tipo e nome das 7 colunas, convertendo os dados | RF-04, US-02 |
| Entidades `Movement`, `InstallmentGroup`, `Recurrence`, `Account`, `CreditCard`, `MonthlyPlan` | campos `BigDecimal` | RF-01 |
| DTOs de requisição | continuam `long ...Cents`; ganham um método `amount()` (ou equivalente) que devolve `Money.fromCents(...)` | RF-05, US-03 |
| DTOs de resposta | continuam `long ...Cents`; as fábricas `of(...)` / `toResponse(...)` convertem com `Money.toCents` | RF-05, US-03 |
| `MovementService` | parcelas com `Money.split` | US-01, RF-03 |
| `ProjectionService` | SQL somando `numeric`, leitura com `getBigDecimal`, diário com `RoundingMode.FLOOR` | US-01, RF-02, RF-03 |
| `InvoiceRepository`, `CardController` | totais de fatura e limite usado em `BigDecimal` | RF-01, RF-02 |
| `RecurrenceService`, `AccountController`, `PlanController` | passam `BigDecimal` adiante | RF-01 |
| `SpreadsheetParser`, `ImportService` | valores da planilha e comparação com o que já existe em `BigDecimal`; `money(...)` formata `BigDecimal` sem `double` | US-04, RF-02 |

## 5. Estrutura de código

```
backend/src/main/java/com/cashme/
├── common/Money.java                                   (novo)
├── account/domain/entity/Account.java                  (alterado)
├── account/controller/AccountController.java           (alterado)
├── account/dtos/AccountDtos.java                       (alterado: conversão)
├── card/domain/entity/CreditCard.java                  (alterado)
├── card/repository/InvoiceRepository.java              (alterado)
├── card/controller/CardController.java                 (alterado)
├── card/dtos/CardDtos.java                             (alterado: conversão)
├── movement/domain/entity/Movement.java                (alterado)
├── movement/domain/entity/InstallmentGroup.java        (alterado)
├── movement/dtos/MovementDtos.java                     (alterado: conversão)
├── movement/service/MovementService.java               (alterado)
├── recurrence/domain/entity/Recurrence.java            (alterado)
├── recurrence/dtos/RecurrenceDtos.java                 (alterado: conversão)
├── recurrence/service/RecurrenceService.java           (alterado)
├── plan/domain/entity/MonthlyPlan.java                 (alterado)
├── plan/controller/PlanController.java                 (alterado)
├── projection/service/ProjectionService.java           (alterado)
├── projection/dtos/ProjectionDtos.java                 (sem mudança: só centavos)
├── importer/service/SpreadsheetParser.java             (alterado)
├── importer/service/ImportService.java                 (alterado)
└── importer/dtos/ImportDtos.java                       (sem mudança: só centavos)
backend/src/main/resources/db/migration/V4__dinheiro_em_reais.sql   (novo)
backend/db/projecao_saldo.sql                                       (alterado: colunas novas)
backend/src/test/java/com/cashme/
├── common/MoneyTest.java                               (novo)
└── importer/service/SpreadsheetParserTest.java         (alterado: valores em reais)
```

`ApiFlowTest` e `ImportFlowTest` **não mudam**: eles conferem o JSON, que continua em centavos.

## 6. Modelo de dados

| Tabela | Coluna hoje | Coluna nova | Regra mantida |
|--------|-------------|-------------|---------------|
| `account` | `initial_balance_cents bigint not null default 0` | `initial_balance numeric(15,2) not null default 0` | — |
| `account` | `goal_cents bigint` | `goal numeric(15,2)` | nula ou ≥ 0 |
| `credit_card` | `limit_cents bigint not null` | `limit_amount numeric(15,2) not null` | ≥ 0 (`limit` é palavra reservada no SQL) |
| `movement` | `amount_cents bigint not null` | `amount numeric(15,2) not null` | > 0 |
| `installment_group` | `total_amount_cents bigint not null` | `total_amount numeric(15,2) not null` | > 0 |
| `recurrence` | `amount_cents bigint not null` | `amount numeric(15,2) not null` | > 0 |
| `monthly_plan` | `savings_goal_cents bigint not null default 0` | `savings_goal numeric(15,2) not null default 0` | ≥ 0 |

**Migração:** `V4__dinheiro_em_reais.sql`, para cada coluna: `alter table ... rename column x_cents to x;` e `alter table ... alter column x type numeric(15,2) using x / 100.0;` (a divisão de `bigint` por `numeric` é exata no PostgreSQL). As `check` existentes acompanham o rename sozinhas, porque o PostgreSQL guarda a coluna e não o nome; o `default 0` continua válido. `numeric(15,2)` vai até R$ 9.999.999.999.999,99, bem acima do maior `bigint` de centavos que o app aceita na prática.

As entidades usam `@Column(precision = 15, scale = 2)` para o `ddl-auto: validate` aceitar.

## 7. Contratos / interfaces

Não há mudança de rota, campo ou tipo no JSON. As interfaces internas novas:

| Método | Entrada | Saída | Requisito |
|--------|---------|-------|-----------|
| `Money.fromCents(long)` | centavos | `BigDecimal` com escala 2 | RF-05 |
| `Money.fromCents(Long)` | centavos ou `null` | `BigDecimal` ou `null` (meta opcional da conta, valor opcional da confirmação) | RF-05 |
| `Money.toCents(BigDecimal)` | reais | `long`; lança erro se tiver mais de 2 casas (nunca deveria acontecer) | RF-05 |
| `Money.split(BigDecimal total, int n)` | total e número de parcelas | `List<BigDecimal>`; a primeira leva os centavos que sobram | RF-03 |

**Quebra de contrato:** nenhuma. Conferido com o `diff` do `/v3/api-docs` antes e depois (seção 9).

## 8. Decisões técnicas (pesquisa)

### D-01: Conversão na borda, com métodos nos DTOs

- **Decisão:** os records de requisição ganham métodos sem prefixo `get` (ex.: `MovementRequest.amount()`) que devolvem `Money.fromCents(amountCents)`; os serviços só usam esses métodos. As respostas convertem nas fábricas `of(...)`.
- **Motivo:** a conversão fica num lugar só por DTO, e o serviço nunca vê centavos (RF-06). O Jackson e o springdoc só expõem os componentes do record e getters `getX`, então o contrato não muda.
- **Alternativas consideradas:** converter dentro de cada serviço (espalha `Money.fromCents` pelas regras); trocar os DTOs para `BigDecimal` com um serializador que multiplica por 100 (esconde a conversão e muda o tipo no OpenAPI).

### D-02: Colunas renomeadas, `numeric(15,2)`

- **Decisão:** trocar tipo e nome numa migração só (seção 6).
- **Motivo:** uma coluna `amount_cents` guardando reais mentiria sobre a unidade. `numeric` é exato.
- **Alternativas consideradas:** manter `bigint` em centavos no banco (contradiz a spec, RF-01); coluna nova + cópia + remoção da antiga (mais passos para o mesmo resultado, sem ganho para um app com um banco só).

### D-03: Parcelas com `Money.split`

- **Decisão:** `base = total.divide(n, 2, RoundingMode.DOWN)`; `resto = total − base × n`; a primeira parcela é `base + resto`.
- **Motivo:** para valores positivos dá exatamente os centavos da divisão inteira de hoje (`/` e `%`), e a regra "a primeira leva o que sobra" continua (RF-03). A validação "valor menor que o número de parcelas" vira "total menor que R$ 0,01 × n".
- **Alternativas consideradas:** `RoundingMode.HALF_EVEN` em cada parcela (a soma pode não fechar com o total).

### D-04: Diário disponível com `RoundingMode.FLOOR`

- **Decisão:** `(fimDoMês + gastoHojeContas − meta).divide(diasRestantes, 2, RoundingMode.FLOOR)`, em `Money.perDay` (na implementação a conta saiu do `ProjectionService` para poder ter teste unitário do caso negativo).
- **Motivo:** `FLOOR` na segunda casa decimal é o mesmo que `Math.floorDiv` em centavos, inclusive para valores negativos (RF-02, RF-03).
- **Alternativas consideradas:** `DOWN` (arredonda para cima quando o valor é negativo, mudando o resultado).

### D-05: SQL soma `numeric`, Java lê `BigDecimal`

- **Decisão:** nas consultas com `NamedParameterJdbcTemplate`, trocar `rs.getLong` por `rs.getBigDecimal` e `Long.class` por `BigDecimal.class`; `coalesce(sum(...), 0)` passa a devolver `numeric`. No JPQL do `InvoiceRepository`, o retorno vira `BigDecimal`.
- **Motivo:** a soma de `numeric(15,2)` é exata e já sai com escala 2.
- **Cuidado:** `coalesce(..., 0)` pode devolver escala 0 (`0` em vez de `0.00`). Por isso valores se comparam com `compareTo` (constitution I) e `Money.toCents` não depende da escala.

### D-06: Importação em `BigDecimal`

- **Decisão:** `ParsedValue.amountCents` vira `amount` (`BigDecimal`, escala 2, `HALF_UP` como hoje). Internamente o `ImportService` soma e compara em `BigDecimal` (`compareTo` no lugar de `==` e `<`), e `money(BigDecimal)` formata sem passar por `double`. `Part` e `PreviewItem` são DTOs e continuam em centavos.
- **Motivo:** US-04 e princípio I; hoje `money(long)` divide por `100.0` em `double`.
- **Alternativas consideradas:** deixar o importador em centavos (violaria RF-01).

## 9. Estratégia de testes

### Valores esperados (conta à mão)

| Caso | Entrada | Esperado | História |
|------|---------|----------|----------|
| Centavos para reais | 1290 | R$ 12,90 (escala 2) | US-03 |
| Centavos para reais, negativo | −5000 | R$ −50,00 | US-03 |
| Reais para centavos | R$ 12,90 | 1290 | US-03 |
| Reais para centavos, escala 0 | `0` (vindo de `coalesce`) | 0 | US-03 |
| Reais para centavos com 3 casas | R$ 12,905 | erro | RF-06 |
| Parcelas | R$ 1.000,00 em 3 | 333,34 · 333,33 · 333,33 (soma 1.000,00) | US-01 |
| Parcelas | R$ 100,00 em 3 | 33,34 · 33,33 · 33,33 | US-01 |
| Parcelas exatas | R$ 90,00 em 3 | 30,00 · 30,00 · 30,00 | US-01 |
| Parcelas mínimas | R$ 0,02 em 2 | 0,01 · 0,01 | US-01 |
| Diário (cenário do `ApiFlowTest`) | (2.750,00 + 50,00 − 500,00) ÷ 26 = 88,4615… | R$ 88,46 → `8846` | US-01 |
| Diário negativo | −100,00 ÷ 3 = −33,333… | R$ −33,34 (igual a `floorDiv(−10000, 3) = −3334`) | US-01 |
| Migração | `amount_cents = 1290` | `amount = 12.90` | US-02 |
| Migração | `initial_balance_cents = −5000` | `initial_balance = −50.00` | US-02 |
| Importação | célula `=12,905` | R$ 12,91 (`HALF_UP`, como hoje) | US-04 |

Os valores do `ApiFlowTest` e do `ImportFlowTest` (saldo de hoje `295000`, fim do mês `275000`, diário `8846`, gasto de hoje `38334`, projeção `741666`, fatura `33334`, limite disponível `400000` etc.) continuam iguais, porque o JSON não muda.

### Testes

| Nível | O que cobre | Exemplos |
|-------|-------------|----------|
| Unitário | `Money`: conversões, `split`, escala | `MoneyTest` (novo, casos da tabela acima) |
| Unitário | Planilha em reais | `SpreadsheetParserTest` com os valores esperados em `BigDecimal` |
| Integração | Todas as regras de cálculo, de ponta a ponta | `ApiFlowTest`, `ImportFlowTest` sem mudança |
| Contrato | OpenAPI idêntico | `diff` do `/v3/api-docs` gerado na `main` e na branch (manual, seção 12) |
| Migração | Conversão dos dados existentes | banco com `V1`–`V3` + dados, depois `V4` (manual, seção 12) |

**Critério de pronto:** os 22 testes atuais e os novos passam com `mvn test`, o `diff` do OpenAPI sai vazio e a migração converte os dados de exemplo.

## 10. Riscos e mitigação

| Risco | Probabilidade | Impacto | Mitigação |
|-------|---------------|---------|-----------|
| `equals` entre `BigDecimal` de escalas diferentes (`0` vs `0.00`) dá falso | Média | Alto | `compareTo` em toda comparação; revisão com `grep` por `.equals(` em valores |
| `coalesce(sum)` devolve `Integer`/`Long` no JPQL | Baixa | Médio | Tipar o retorno como `BigDecimal` e cobrir com os testes de fatura e limite |
| Migração falha em produção | Baixa | Alto | Testar a `V4` num banco com dados antes; o Flyway roda a migração numa transação (PostgreSQL), então uma falha não deixa o esquema pela metade |
| O OpenAPI muda sem querer (método novo no DTO exposto) | Baixa | Alto | `diff` do `/v3/api-docs` antes do PR |
| O web ou o iOS quebram | Baixa | Alto | Contrato idêntico; os testes de integração conferem o JSON |

## 11. Implantação e rollback

- **Como sobe:** merge na `main` → deploy da API no Railway → o Flyway aplica a `V4` antes de a API atender. O web e o iOS não mudam.
- **Como desfaz:** uma `V5` que faz o caminho de volta (`rename` para `_cents` e `type bigint using round(x * 100)`) junto com o revert do código. Não há perda, porque todo valor tem no máximo 2 casas.
- **Observabilidade:** nenhuma nova; o log do Flyway mostra a `V4` aplicada.

## 12. Validação manual (quickstart)

1. Na `main`, subir a API e salvar o contrato: `curl -s localhost:8080/v3/api-docs | jq -S . > /tmp/antes.json`.
2. Na branch, subir a API e salvar de novo em `/tmp/depois.json`. **Esperado:** `diff /tmp/antes.json /tmp/depois.json` vazio.
3. Num banco vazio, aplicar `V1`–`V3`, inserir uma conta com saldo inicial de −5000 e um lançamento de 1290 centavos, aplicar a `V4`. **Esperado:** `initial_balance = -50.00` e `amount = 12.90`.
4. Com o seed de demonstração (`node web/scripts/seed-demo.mjs`), abrir o web antes e depois da troca. **Esperado:** os mesmos valores na tela Saldos e no resumo do mês.

---

## Checklist de revisão

- [x] Todo RF e RNF da spec é atendido por algum componente
- [x] A checagem da constitution está completa e os desvios, justificados
- [x] Toda decisão relevante tem alternativas registradas
- [x] Os valores esperados foram calculados à mão antes do código
- [x] A estratégia de testes cobre todos os critérios de aceite
- [x] O impacto no contrato (web e iOS) foi declarado
- [x] Riscos e rollback foram pensados
- [x] Nada aqui contradiz a spec (se contradiz, atualize a spec primeiro)
