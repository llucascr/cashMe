# Tarefas: [NOME DA FEATURE]

**ID:** [###-nome-da-feature]
**Spec:** [./spec.md](./spec.md)
**Plano:** [./plan.md](./plan.md)
**Data:** [AAAA-MM-DD]
**Status:** Rascunho | Aprovado

> **Regra de ouro:** cada tarefa é pequena (cabe em uma sessão de trabalho),
> cita os arquivos que altera e aponta para o requisito ou a história que atende.
> As tarefas vêm do plano aprovado; não invente escopo aqui.

## Legenda

- `[ ]` pendente · `[x]` concluída
- **`[P]`** pode rodar em paralelo (mexe em arquivos diferentes e não depende de outra tarefa pendente)
- **`[US-xx]`** história de usuário que a tarefa atende
- Formato: `- [ ] T### [P] [US-xx] Descrição — caminho/do/arquivo`
- Caminhos relativos a `backend/`.

---

## Fase 1: Preparação

<!-- Dependências, configuração, ajustes na constitution aprovados na spec. -->

- [ ] T001 [Ex.: Adicionar a dependência aprovada no plano] — `pom.xml`
- [ ] T002 [P] [Ex.: Nova propriedade de configuração] — `src/main/resources/application.yml`

## Fase 2: Fundação

<!-- O que TODAS as histórias precisam: migração, entidades base, repositórios. -->
<!-- ⚠️ Nenhuma história começa antes desta fase terminar. -->

- [ ] T003 Criar a migração das tabelas novas — `src/main/resources/db/migration/V[n]__[descricao].sql`
- [ ] T004 [P] Criar a entidade e o repositório — `src/main/java/com/cashme/[dominio]/domain/entity/[Nome].java`, `.../repository/[Nome]Repository.java`

**Checkpoint:** a fundação está pronta (`mvn test` passa, o Hibernate valida o esquema); as histórias podem começar.

## Fase 3: US-01, [Título] (P1) 🎯 MVP

**Objetivo:** [o que esta história entrega]
**Teste independente:** [como validar só esta história]

### Conta à mão e testes primeiro (devem FALHAR antes da implementação)

- [ ] T005 [US-01] Registrar os valores esperados, calculados à mão, na seção 9 do plano — `specs/[###-nome]/plan.md`
- [ ] T006 [P] [US-01] Teste unitário de [regra] — `src/test/java/com/cashme/[dominio]/service/[Nome]Test.java`
- [ ] T007 [P] [US-01] Teste de integração do fluxo [nome] — `src/test/java/com/cashme/[Fluxo]Test.java`

### Implementação

- [ ] T008 [P] [US-01] Criar os DTOs — `src/main/java/com/cashme/[dominio]/dtos/[Nome]Dtos.java`
- [ ] T009 [US-01] Implementar a regra no serviço (depende de T008) — `src/main/java/com/cashme/[dominio]/service/[Nome]Service.java`
- [ ] T010 [US-01] Expor o endpoint — `src/main/java/com/cashme/[dominio]/controller/[Nome]Controller.java`
- [ ] T011 [US-01] Validações e mensagens de erro — `src/main/java/com/cashme/[dominio]/...`
- [ ] T012 [US-01] Rodar `mvn test` e conferir que T006–T007 e os testes antigos passam

**Checkpoint:** a US-01 funciona sozinha e os testes T006–T007 passam. ✅ Dá para entregar como MVP.

## Fase 4: US-02, [Título] (P2)

**Objetivo:** [...]
**Teste independente:** [...]

### Conta à mão e testes primeiro

- [ ] T013 [US-02] Registrar os valores esperados na seção 9 do plano — `specs/[###-nome]/plan.md`
- [ ] T014 [P] [US-02] [...] — `src/test/java/[...]`

### Implementação

- [ ] T015 [US-02] [...] — `src/main/java/[...]`
- [ ] T016 [US-02] Rodar `mvn test`

**Checkpoint:** as US-01 e US-02 funcionam, cada uma de forma independente.

## Fase N: Acabamento

<!-- O que atravessa várias histórias. -->

- [ ] T0XX [P] Atualizar as regras de cálculo e os endpoints, se mudaram — `../README.md`
- [ ] T0XX [P] Atualizar a seção "Arquitetura", se mudou — `CLAUDE.md`
- [ ] T0XX Rodar a validação manual do quickstart do plano
- [ ] T0XX Conferir os critérios de aceite da spec, um por um, e mudar o Status para "Implementada" — `specs/[###-nome]/spec.md`

---

## Dependências e ordem de execução

```
Preparação → Fundação → US-01 (MVP) → US-02 → ... → Acabamento
                         └─ as histórias podem andar em paralelo depois da Fundação
```

- Dentro de cada história: **conta à mão → testes → entidades → serviços → endpoints**
- Tarefas `[P]` da mesma fase podem ser feitas ao mesmo tempo

## Rastreabilidade

| Requisito / história | Tarefas |
|----------------------|---------|
| US-01 | T005–T012 |
| US-02 | T013–T016 |
| RF-01 | [T0XX] |
| RNF-01 | [T0XX] |

---

## Checklist de revisão

- [ ] Toda história da spec tem uma fase com conta à mão, testes e implementação
- [ ] Todo RF e RNF aparece na tabela de rastreabilidade
- [ ] Toda tarefa cita o arquivo que altera (verificações dizem que não alteram arquivos)
- [ ] Nenhuma tarefa `[P]` mexe no mesmo arquivo que outra `[P]` da mesma fase
- [ ] Os testes vêm antes da implementação em cada história
- [ ] Existe um checkpoint de MVP claro
