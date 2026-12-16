# ADR-0004 — As regras de cálculo moram na API

**Status:** Aceito · **Data:** 2026-12-13 · **Atende:** AQ-01

**Contexto:** o web e o iOS mostram os mesmos números. Se cada cliente calculasse, as regras divergiriam. Veio do princípio III da constitution 1.0.0.

**Decisão:** saldo projetado, faturas, parcelas, recorrências e diário disponível DEVEM ser calculados só no backend. O web e o iOS NÃO DEVEM fazer conta de dinheiro; mostram o que a API devolve. Uma regra nova de cálculo DEVE entrar no backend, com teste.

**Alternativas:** não registradas na constitution 1.0.0.

**Consequências:** uma fonte única de verdade, testada num lugar só; toda tela nova que mostra um número derivado depende de um campo na API.
