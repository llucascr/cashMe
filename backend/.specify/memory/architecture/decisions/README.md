# Decisões de arquitetura (ADRs)

> ADRs são regras estruturais obrigatórias (**DEVE** / **NÃO DEVE**).
> Um ADR aceito **nunca é editado**. Se a decisão mudar, crie um novo ADR que o substitui
> e mude só o Status do antigo para "Substituído por ADR-xxxx".
> Quebrar um ADR em um caso específico exige uma variância em `../variances.md`.

Os ADR-0001 a ADR-0007 registram os princípios I a VII da constitution 1.0.0, ratificada em 2026-12-13. Por isso já nascem aceitos. A coluna "Atende" aponta para atributos de qualidade que ainda são propostas em `../quality-attributes.md`.

## Índice

| ADR | Título | Status | Data | Atende |
|-----|--------|--------|------|--------|
| [ADR-0001](./ADR-0001-monolito-modular.md) | Monólito em camadas, dividido por domínio | Aceito | 2026-12-13 | AQ-04 |
| [ADR-0002](./ADR-0002-dinheiro-em-bigdecimal.md) | Dinheiro em `BigDecimal`, centavos só na borda da API | Aceito | 2026-12-13 | AQ-01, AQ-03 |
| [ADR-0003](./ADR-0003-datas-sem-hora-e-um-relogio.md) | Datas sem hora e um relógio só | Aceito | 2026-12-13 | AQ-01, AQ-04 |
| [ADR-0004](./ADR-0004-calculos-so-na-api.md) | As regras de cálculo moram na API | Aceito | 2026-12-13 | AQ-01 |
| [ADR-0005](./ADR-0005-isolamento-por-usuario.md) | Cada usuário só vê os próprios dados | Aceito | 2026-12-13 | AQ-02 |
| [ADR-0006](./ADR-0006-esquema-so-por-flyway.md) | O banco muda só por migração Flyway | Aceito | 2026-12-13 | AQ-04 |
| [ADR-0007](./ADR-0007-contrato-openapi-publico.md) | O contrato da API (OpenAPI) é público | Aceito | 2026-12-13 | AQ-03 |

**Status possíveis:** Proposto · Aceito · Rejeitado · Substituído por ADR-xxxx

## Modelo

Arquivo `ADR-####-titulo-em-kebab-case.md`, numeração sequencial de quatro dígitos:

```markdown
# ADR-#### — [Título]
**Status:** Proposto · **Data:** AAAA-MM-DD · **Atende:** AQ-xx
**Contexto:** [o problema e as forças em jogo]
**Decisão:** [a regra, com DEVE / NÃO DEVE]
**Alternativas:** [o que foi considerado e por que foi rejeitado]
**Consequências:** [o que fica melhor, o que fica pior]
```
