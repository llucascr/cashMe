# Plano de implementação: [NOME DA FEATURE]

**ID:** [###-nome-da-feature]
**Spec:** [./spec.md](./spec.md)
**Status:** Rascunho | Em revisão | Aprovado

> **Regra de ouro:** este plano descreve **COMO** a spec será atendida.
> Toda decisão deve apontar para um requisito da spec (RF-xx / RNF-xx / US-xx)
> e respeitar a constitution (`.specify/memory/constitution.md` e os documentos que ela indexa).
> Só comece este plano quando a spec estiver **aprovada**.

---

## 1. Resumo
[Em 3–5 frases: a abordagem técnica escolhida, o que vai ser modificado e por quê]

## 2. Contexto técnico

| Item | Escolha |
|------|---------|
| Linguagem / versão | Java 21 |
| Framework principal | Spring Boot 4 (Web MVC, Data JPA, Security com JWT, Validation) |
| Armazenamento | PostgreSQL 16, esquema por Flyway |
| Testes | JUnit 5 + AssertJ; integração com `@SpringBootTest` + MockMvc no banco `cashme_test` |
| Plataforma de execução | container Docker no Railway (`backend/Dockerfile`) |
| Dependências novas | [listar, ou "nenhuma" (PD-03)] |
| Restrições | [Ex.: o iOS atual continua funcionando sem atualizar] |

## 3. Checagem da constitution
<!-- Uma subseção por documento de `.specify/memory/`. Cite os IDs; escreva "Nenhum" quando não houver. -->

### 3.1 Inegociáveis (`constitution.md`)
| Inegociável | Atende? | Observação |
|-------------|---------|------------|
| Spec e plan aprovados antes do código (RP-01) | ✅ / ❌ | [...] |
| Testes antes da implementação, com conta à mão (RP-10) | ✅ / ❌ | [...] |
| Nenhum ADR quebrado sem variância | ✅ / ❌ | [...] |

### 3.2 Atributos de qualidade afetados (`architecture/quality-attributes.md`)
| Atributo de qualidade | Impacto da feature | Como a meta é mantida/verificada |
|----------------|--------------------|----------------------------------|
| [AQ-xx] | [Ex.: rota nova com `id` na URL] | [Ex.: teste de integração com usuário de outro dono dá 404] |

### 3.3 ADRs que se aplicam (`architecture/decisions/`)
| ADR | Atende? | Observação |
|-----|---------|------------|
| ADR-0001 Camadas por domínio | ✅ / ❌ | [se ❌, a variância é obrigatória em 3.4] |
| ADR-0002 Dinheiro em `BigDecimal` | ✅ / ❌ | [para onde vão os centavos que sobram] |
| ADR-0003 Datas sem hora e um relógio só | ✅ / ❌ | [...] |
| ADR-0004 Cálculos só na API | ✅ / ❌ | [...] |
| ADR-0005 Cada usuário só vê os próprios dados | ✅ / ❌ | [...] |
| ADR-0006 Esquema só por Flyway | ✅ / ❌ | [...] |
| ADR-0007 Contrato OpenAPI público | ✅ / ❌ | [...] |

### 3.4 Variâncias (`architecture/variances.md`)
<!-- Todo ❌ em 3.3 vira uma linha aqui e uma VAR registrada em variances.md, com aprovação e prazo. -->
| VAR | ADR violado | Motivo | Alternativa mais simples rejeitada porque |
|-----|-------------|--------|-------------------------------------------|
| [VAR-xx, ou "Nenhuma"] | [ADR-xxxx] | [...] | [...] |

### 3.5 Princípios de design (`architecture/design-principles.md`)
<!-- Princípios são DEVERIA: fugir deles não exige variância, só o motivo. -->
| Princípio | Seguido? | Motivo, se não |
|-----------|----------|----------------|
| [PD-xx] | ✅ / ❌ | [...] |

### 3.6 Regras de negócio (`business-rules.md`)
| Regra | Onde é garantida |
|-------|------------------|
| [RN-xx] | [Ex.: `Money.split` chamado em `MovementService`] |

## 4. Arquitetura
<!-- Componentes, responsabilidades e como conversam. Um diagrama simples ajuda. -->
```mermaid
flowchart LR
    Cliente[Web / iOS] --> Controller
    Controller --> Service
    Service --> Repository
    Repository --> Banco[(PostgreSQL)]
```

| Componente | Responsabilidade | Requisitos atendidos |
|------------|------------------|----------------------|
| [Ex.: `MovementService`] | [...] | RF-01, RF-02 |
| [...] | [...] | [...] |

## 5. Estrutura de código
<!-- Onde os arquivos desta feature vão morar. Marque (novo) ou (alterado). Apague o que não se aplica. -->
```
backend/src/main/java/com/cashme/[dominio]/
├── controller/[Nome]Controller.java
├── service/[Nome]Service.java
├── repository/[Nome]Repository.java
├── domain/entity/[Nome].java
├── domain/enums/[Nome].java
└── dtos/[Nome]Dtos.java
backend/src/main/resources/db/migration/
└── V[n]__[descricao].sql
backend/src/test/java/com/cashme/
├── [dominio]/service/[Nome]Test.java     # unitário
└── [Fluxo]Test.java                      # integração
```

## 6. Contratos / interfaces
<!-- Liste só o que esta feature cria ou modifica. A subseção que não se aplica recebe "Não se aplica" (RP-04). -->

### 6.1 DTOs
<!-- Um bloco por DTO (`record` em `[Dominio]Dtos`). Todo DTO usado em Services ou Controllers deve estar definido aqui. -->
<!-- Dinheiro no JSON é `long` em centavos (`...Cents`), convertido por `Money` na entrada e na saída (ADR-0002). -->

#### [NomeRequest / NomeResponse]

Campos:

- [campo]: [tipo]
- [amountCents]: long

Premissas:

- [Ex.: `@NotNull` e `@Positive` em `amountCents`];
- [Ex.: Converter `amountCents` com `Money.fromCents` antes de chegar ao Service].

### 6.2 Services
<!-- Um bloco por Service. Cada método com assinatura e o que faz. -->

#### [NomeService]

- `[TipoRetorno] [metodo](Long userId, [Tipo] [param])`
  - [O que faz. Ex.: Cria o lançamento do usuário e reparte o total em parcelas com `Money.split`.]

### 6.3 Controllers
<!-- Um bloco por Controller. Todo DTO de entrada/saída deve existir em 6.1. -->

#### [NomeController]

- `[GET|POST|PUT|PATCH|DELETE] [/api/rota]` → `[NomeResponse] [metodo]([NomeRequest] [param])` — [RF-xx]
  - [O que faz. Ex.: Cria o lançamento e devolve 201; `id` de outro usuário dá 404; regra violada dá 422.]

**Quebra de contrato (ADR-0007):** [nenhuma | o que muda no `/v3/api-docs` e o impacto no web e no iOS]

### 6.4 Modelo de dados e migração
<!-- Detalhe em data-model.md se for grande (RP-02). -->

| Entidade / tabela | Campos principais | Regras / validações |
|-------------------|-------------------|---------------------|
| [Ex.: `movement`] | id, user_id, amount, occurred_on | amount `numeric(15,2)` > 0; filtrada por user_id |

**Migração:** `V[n]__[descricao].sql` — [o que cria ou altera; o que acontece com os dados que já existem].

## 7. Decisões técnicas (pesquisa se necessário)
<!-- Uma entrada por decisão relevante. Detalhe em research.md se precisar. -->
### D-01 — [Título da decisão]
- **Decisão:** [o que foi escolhido]
- **Motivo:** [por que]
- **Alternativas consideradas:** [o que foi descartado e por quê]

## 8. Estratégia de testes

### 8.1 Valores esperados (conta à mão)
<!-- Escritos antes de qualquer código (RP-10). Em reais, com duas casas. -->

| Caso | Entrada | Esperado | História |
|------|---------|----------|----------|
| [Ex.: compra no dia do fechamento] | [compra de R$ 100,00 em 03/12, fechamento dia 3] | [fatura de 2027-01] | US-01 |

### 8.2 Testes

| Nível | O que cobre | Exemplos |
|-------|-------------|----------|
| Contrato | Controllers e DTOs da §6: formato das respostas e códigos de erro | [Ex.: POST devolve 201 com o JSON certo; recurso de outro usuário dá 404] |
| Integração | Fluxos das histórias, de ponta a ponta pela API | [Ex.: US-01 em `ApiFlowTest`] |
| Unitário | Regras puras de datas e contas | [Ex.: `InvoiceCalendarTest`] |

**Critério de pronto:** todos os critérios de aceite da spec cobertos por pelo menos um teste, e `mvn test` passando.

## 9. Riscos e mitigação

| Risco | Probabilidade | Impacto | Mitigação |
|-------|---------------|---------|-----------|
| [...] | Baixa/Média/Alta | Baixo/Médio/Alto | [...] |

## 10. Implantação e rollback

- **Como sobe:** [Ex.: deploy da API no Railway; o Flyway aplica `V[n]` ao subir]
- **Como desfaz:** [Ex.: nova migração que desfaz a anterior; reverter o deploy]
- **Observabilidade:** [logs ou alertas novos, ou "nenhuma"]

## 11. Validação manual (quickstart)
<!-- Passos para alguém confirmar a feature funcionando, sem ler o código (Swagger em /swagger-ui.html ou curl). Detalhe em quickstart.md se precisar. -->
1. [Passo]
2. [Passo]
3. **Esperado:** [resultado]
