# ADR-0002 — Dinheiro em `BigDecimal`, centavos só na borda da API

**Status:** Aceito · **Data:** 2026-12-13 · **Atende:** AQ-01, AQ-03

**Contexto:** o backend guardava dinheiro como centavos inteiros (`long`, `bigint`) em todas as camadas. O domínio fala em reais, e o web e o iOS já consomem campos `...Cents`. Veio do princípio I da constitution 1.0.0 e foi implantado pela spec `001-dinheiro-bigdecimal`.

**Decisão:**

- Todo valor monetário DEVE ser `BigDecimal` em reais, com duas casas; no banco, `numeric(15,2)`.
- `double` e `float` NÃO DEVEM representar dinheiro.
- `long` em centavos só PODE aparecer nos DTOs da API (campos `...Cents`, com a conversão feita só na entrada e na saída por `common/Money`) e dentro de um método que precise repartir centavos, sem sair dele. Entidades, regras e banco NÃO DEVEM guardar centavos.
- Toda divisão DEVE declarar o `RoundingMode`, e o plano DEVE dizer para onde vão os centavos que sobram.

**Alternativas:** manter centavos inteiros em todas as camadas (rejeitada: o código não fala a língua do domínio; ver spec 001); trocar também o JSON para reais (rejeitada: quebraria o contrato com o web e o iOS, ADR-0007).

**Consequências:** regras e banco em reais; uma conversão obrigatória em cada DTO; testes comparam com `compareTo`.
