# Constitution: CashMe Backend

**Versão:** 3.0.0 · **Ratificada em:** 2026-12-13 · **Última alteração:** 2026-12-28

> Este arquivo é o índice da constitution. Ele guarda só o que é inegociável e a governança;
> o resto está nos documentos listados abaixo. Cada regra tem um ID (AQ, ADR, VAR, PD, RN, RP, CS)
> para que spec, plano e tarefas citem exatamente a regra que usaram.

Vale para tudo que está em `backend/`; os caminhos citados nestes documentos são relativos a `backend/`. O `web/` e o `ios/` consomem a API, mas não seguem esta constitution.

## Inegociáveis

1. Nenhum código sem spec e plan aprovados, salvo as mudanças simples da triagem da RP-01.
2. Testes antes da implementação, com os valores esperados calculados à mão antes dos testes (RP-10).
3. Uma decisão de arquitetura (ADR) só é quebrada com uma variância registrada.

## Documentos que compõem esta constitution

| Documento | Natureza | Quando ler | Dono |
|-----------|----------|------------|------|
| [architecture/quality-attributes.md](./architecture/quality-attributes.md) | Atributos de qualidade / requisitos não funcionais (AQ) | plan | Arquiteto |
| [architecture/decisions/](./architecture/decisions/README.md) | Regras obrigatórias, DEVE (ADR) | plan | Arquiteto |
| [architecture/variances.md](./architecture/variances.md) | Exceções aprovadas (VAR) | plan | Arquiteto |
| [architecture/design-principles.md](./architecture/design-principles.md) | Orientações, DEVERIA (PD) | plan, implement | Time |
| [business-rules.md](./business-rules.md) | Regras de domínio (RN) | specify, plan | Produto |
| [project-rules.md](./project-rules.md) | Processo (RP) | sempre | Tech lead |
| [code-standards.md](./code-standards.md) | Padrão de código (CS) | tasks, implement | Time |

**Resumo:** os atributos de qualidade dizem o que importa, as decisões dizem o que é obrigatório, as variâncias dizem onde a regra foi quebrada com aprovação e os princípios dizem o que é preferível.

## Onde foram parar os princípios da versão 1.0.0

Specs antigas citam os princípios por número romano. Na versão 2.0.0 eles viraram:

| Princípio 1.0.0 | Agora |
|-----------------|-------|
| I. Dinheiro é `BigDecimal` | ADR-0002, CS-05 |
| II. Datas sem hora e um relógio só | ADR-0003, CS-06 |
| III. As regras de cálculo moram na API | ADR-0004 |
| IV. Cada usuário só vê os próprios dados | ADR-0005, CS-07 |
| V. Camadas por domínio | ADR-0001, CS-03, CS-04 |
| VI. O banco muda só por migração Flyway | ADR-0006, CS-10 |
| VII. O contrato da API é público | ADR-0007, CS-08 |
| VIII. Teste antes do código | Inegociável 2, RP-10, CS-09 |
| IX. Simplicidade | PD-02, PD-03 |
| X. Idioma | CS-02 |
| Verificação / Conta à mão | RP-08, RP-10 |
| Fluxo de desenvolvimento / Git e entrega | RP-01 a RP-07 |

## Governança

- A constitution e os documentos que ela indexa valem mais que spec, plano e `CLAUDE.md`. Mudá-los exige aprovação do usuário.
- Mudança em um inegociável → versão MAJOR; nova regra → MINOR; ajuste de texto → PATCH.
- ADRs nunca são editados depois de aceitos; são substituídos por um novo ADR.
- Toda variância tem prazo de expiração e é revisada quando vence.
- Uma regra de negócio exclusiva de uma feature fica no `spec.md`; quando passa a valer para várias, sobe para `business-rules.md`.
