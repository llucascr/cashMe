# Princípios de design

> Os princípios são **DEVERIA**, não **DEVE**. Orientam a escolha quando não existe uma regra (ADR).
> O time pode fugir deles com bom senso, sem precisar de variância; basta registrar o motivo no `plan.md`.

- **PD-01:** Regras puras de datas e contas ficam em classes `final` sem estado (como `InvoiceCalendar` e `Money`), fáceis de testar sozinhas.
- **PD-02:** Prefira a solução mais simples que atenda à spec: métodos pequenos, sem camadas ou abstrações que a feature não pede.
- **PD-03:** Use Java 21, Spring Boot e as dependências que já estão no `pom.xml`. Dependência nova vira uma decisão (D-xx) no plano, com as alternativas, e só entra com o plano aprovado pelo usuário.
- **PD-04:** [Ex.: Prefira composição a herança.]
