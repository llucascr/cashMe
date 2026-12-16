# ADR-0006 — O banco muda só por migração Flyway

**Status:** Aceito · **Data:** 2026-12-13 · **Atende:** AQ-04

**Contexto:** o mesmo esquema precisa existir no banco local, no `cashme_test` e em produção (Railway), com os dados de produção preservados. Veio do princípio VI da constitution 1.0.0.

**Decisão:** o esquema DEVE mudar só por uma migração nova em `src/main/resources/db/migration/`, com o próximo número (`V{n}__descricao.sql`). Uma migração que já está na `main` NÃO DEVE ser editada. O Hibernate DEVE só validar o esquema (`ddl-auto: validate`).

**Alternativas:** não registradas na constitution 1.0.0.

**Consequências:** o esquema é reproduzível em qualquer ambiente; desfazer uma mudança exige outra migração.
