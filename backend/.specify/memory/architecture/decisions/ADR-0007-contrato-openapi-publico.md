# ADR-0007 — O contrato da API (OpenAPI) é público

**Status:** Aceito · **Data:** 2026-12-13 · **Atende:** AQ-03

**Contexto:** o web consome a API e o iOS gera um cliente Swift a partir do OpenAPI (`/v3/api-docs`). Uma mudança silenciosa no contrato quebra os clientes. Veio do princípio VII da constitution 1.0.0.

**Decisão:**

- O OpenAPI DEVE ser tratado como o contrato do web e do iOS. Uma mudança que o quebra (campo removido ou renomeado, tipo trocado, rota nova obrigatória) DEVE estar declarada na spec e no plano, com o que muda no web e no iOS.
- Os erros DEVEM seguir o `GlobalExceptionHandler` com `ProblemDetail`: `NotFoundException` → 404, `BusinessException` → 422 com mensagem para o usuário, `UnauthorizedException` → 401, conflito de integridade → 409.

**Alternativas:** não registradas na constitution 1.0.0.

**Consequências:** toda feature que mexe em rota revisa o impacto nos clientes; os clientes tratam os erros de um jeito só.
