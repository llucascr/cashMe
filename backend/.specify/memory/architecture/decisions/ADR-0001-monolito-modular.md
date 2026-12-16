# ADR-0001 — Monólito em camadas, dividido por domínio

**Status:** Aceito · **Data:** 2026-12-13 · **Atende:** AQ-04

**Contexto:** o CashMe é um produto só, mantido por uma pessoa, com uma API consumida pelo `web/` e pelo `ios/`. Os domínios (`user`, `account`, `card`, `movement`, `recurrence`, `projection`, `plan`, `tag`, `importer`) compartilham o mesmo banco e as mesmas regras de dinheiro e datas. Veio do princípio V da constitution 1.0.0.

**Decisão:**

- A API DEVE ser um único deployável Spring Boot, com o código em `com.cashme.<dominio>/` e as pastas `controller/`, `service/`, `repository/`, `domain/entity/`, `domain/enums/` e `dtos/`. O que é comum a vários domínios DEVE ficar em `common/` e `security/`.
- O fluxo DEVE ser requisição → Controller → Service → Repository → PostgreSQL.
- O Controller DEVE só receber a requisição, validar com Bean Validation e chamar o Service; ele NÃO DEVE ter regra de negócio. Um CRUD sem regra pode falar direto com o Repository.
- O Service DEVE concentrar a regra de negócio e as transações (`@Transactional`).
- O Repository DEVE usar Spring Data JPA; consultas pesadas (como a projeção) usam SQL com `NamedParameterJdbcTemplate`.
- Entidades JPA NÃO DEVEM sair na resposta; a API responde com DTOs.

**Alternativas:** não registradas na constitution 1.0.0.

**Consequências:** um deploy só e testes de integração simples contra um banco só; a separação por domínio é de pastas, não de módulos isolados, então um domínio pode usar classes de outro. Extrair um domínio para um serviço exige um novo ADR.
