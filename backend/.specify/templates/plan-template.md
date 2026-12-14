# Plano de implementação: [NOME DA FEATURE]

**ID:** [###-nome-da-feature]
**Spec:** [./spec.md](./spec.md)
**Status:** Rascunho | Em revisão | Aprovado
**Autor:** [nome]
**Data:** [AAAA-MM-DD]

> **Regra de ouro:** este plano descreve **COMO** a spec será atendida.
> Toda decisão deve apontar para um requisito da spec (RF-xx / RNF-xx / US-xx)
> e respeitar a constitution (`backend/.specify/memory/constitution.md`).
> Só comece este plano quando a spec estiver **aprovada**.

---

## 1. Resumo

<!-- Em 3–5 frases: a abordagem técnica escolhida e por quê. -->

[Resumo da solução.]

## 2. Contexto técnico

| Item | Escolha |
|------|---------|
| Linguagem / versão | Java 21 |
| Framework principal | Spring Boot 4 (Web MVC, Data JPA, Security com JWT, Validation) |
| Armazenamento | PostgreSQL 16, esquema por Flyway |
| Testes | JUnit 5 + AssertJ; integração com `@SpringBootTest` + MockMvc no banco `cashme_test` |
| Plataforma de execução | container Docker no Railway (`backend/Dockerfile`) |
| Dependências novas | [listar, ou "nenhuma"] |
| Restrições | [Ex.: o iOS atual continua funcionando sem atualizar] |

## 3. Checagem da constitution

<!-- Passe por cada princípio da constitution. Se algum for violado, justifique em "Desvios". -->

| Princípio | Atende? | Observação |
|-----------|---------|------------|
| I. Dinheiro é `BigDecimal` | ✅ / ❌ | [...] |
| II. Datas sem hora e um relógio só | ✅ / ❌ | [...] |
| III. As regras de cálculo moram na API | ✅ / ❌ | [...] |
| IV. Cada usuário só vê os próprios dados | ✅ / ❌ | [...] |
| V. Camadas por domínio | ✅ / ❌ | [...] |
| VI. O banco muda só por migração Flyway | ✅ / ❌ | [...] |
| VII. O contrato da API é público | ✅ / ❌ | [...] |
| VIII. Teste antes do código | ✅ / ❌ | [...] |
| IX. Simplicidade | ✅ / ❌ | [...] |
| X. Idioma | ✅ / ❌ | [...] |

### Desvios justificados

| Desvio | Por que é necessário | Alternativa mais simples rejeitada porque |
|--------|----------------------|-------------------------------------------|
| [ou "Nenhum"] | | |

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

## 6. Modelo de dados

<!-- Detalhe em data-model.md se for grande. Aqui, o resumo e a migração. -->

| Entidade / tabela | Campos principais | Regras / validações |
|-------------------|-------------------|---------------------|
| [Ex.: `movement`] | id, user_id, amount_cents, occurred_on | amount_cents > 0; filtrada por user_id |

**Migração:** `V[n]__[descricao].sql` — [o que cria ou altera; o que acontece com os dados que já existem].

## 7. Contratos / interfaces

<!-- Endpoints da API. Detalhe em contracts/ se precisar. Marque o que quebra o contrato. -->

| Método | Rota | Entrada | Saída | Erros | Requisito |
|--------|------|---------|-------|-------|-----------|
| [POST] | [/api/...] | [`XRequest`] | [201 + `XResponse`] | [404, 422] | RF-01 |

**Quebra de contrato:** [nenhuma | o que muda e o impacto no web e no iOS]

## 8. Decisões técnicas (pesquisa)

<!-- Uma entrada por decisão relevante. Detalhe em research.md se precisar. -->

### D-01: [Título da decisão]

- **Decisão:** [o que foi escolhido]
- **Motivo:** [por que]
- **Alternativas consideradas:** [o que foi descartado e por quê]

## 9. Estratégia de testes

### Valores esperados (conta à mão)

<!-- Escritos antes de qualquer código (constitution, "Conta à mão antes do código"). Em reais, com duas casas. -->

| Caso | Entrada | Esperado | História |
|------|---------|----------|----------|
| [Ex.: compra no dia do fechamento] | [compra de R$ 100,00 em 03/12, fechamento dia 3] | [fatura de 2027-01] | US-01 |

### Testes

| Nível | O que cobre | Exemplos |
|-------|-------------|----------|
| Unitário | Regras puras de datas e contas | [Ex.: `InvoiceCalendarTest`] |
| Integração | Fluxos das histórias, de ponta a ponta pela API | [Ex.: US-01 em `ApiFlowTest`] |
| Contrato | Formato das respostas e códigos de erro | [Ex.: POST devolve 201 com o JSON certo; recurso de outro usuário dá 404] |

**Critério de pronto:** todos os critérios de aceite da spec cobertos por pelo menos um teste, e `mvn test` passando.

## 10. Riscos e mitigação

| Risco | Probabilidade | Impacto | Mitigação |
|-------|---------------|---------|-----------|
| [...] | Baixa/Média/Alta | Baixo/Médio/Alto | [...] |

## 11. Implantação e rollback

- **Como sobe:** [Ex.: deploy da API no Railway; o Flyway aplica `V[n]` ao subir]
- **Como desfaz:** [Ex.: nova migração que desfaz a anterior; reverter o deploy]
- **Observabilidade:** [logs ou alertas novos, ou "nenhuma"]

## 12. Validação manual (quickstart)

<!-- Passos para alguém confirmar a feature funcionando, sem ler o código (Swagger em /swagger-ui.html ou curl). -->

1. [Passo]
2. [Passo]
3. **Esperado:** [resultado]

---

## Checklist de revisão

- [ ] Todo RF e RNF da spec é atendido por algum componente
- [ ] A checagem da constitution está completa e os desvios, justificados
- [ ] Toda decisão relevante tem alternativas registradas
- [ ] Os valores esperados foram calculados à mão antes do código
- [ ] A estratégia de testes cobre todos os critérios de aceite
- [ ] O impacto no contrato (web e iOS) foi declarado
- [ ] Riscos e rollback foram pensados
- [ ] Nada aqui contradiz a spec (se contradiz, atualize a spec primeiro)
