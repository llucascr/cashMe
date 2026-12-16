# ADR-0005 — Cada usuário só vê os próprios dados

**Status:** Aceito · **Data:** 2026-12-13 · **Atende:** AQ-02

**Contexto:** todos os usuários dividem as mesmas tabelas. Um `id` que chega na requisição pode ser de outro usuário. Veio do princípio IV da constitution 1.0.0.

**Decisão:** toda consulta DEVE filtrar pelo usuário do token (`CurrentUser.id()`). Um recurso de outro usuário DEVE responder 404, como se não existisse. Um `id` vindo da requisição NÃO DEVE ser buscado só pelo `id`, sem o usuário.

**Alternativas:** não registradas na constitution 1.0.0.

**Consequências:** os repositórios expõem métodos como `findByIdAndUserId`; responder 404 em vez de 403 não revela que o recurso existe.
