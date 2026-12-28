# Tarefas: [NOME DA FEATURE]

**ID:** [###-nome-da-feature]
**Spec:** [./spec.md](./spec.md)
**Plano:** [./plan.md](./plan.md)
**Status:** Rascunho | Aprovado

> **Regra de ouro:** cada tarefa é pequena (cabe em uma sessão de trabalho),
> cita os arquivos que altera e aponta para o requisito ou a história que atende.
> As tarefas vêm do plano aprovado; não invente escopo aqui.
> O código segue `.specify/memory/code-standards.md` (CS-xx) e `.specify/memory/architecture/design-principles.md` (PD-xx).

## Legenda

- `[ ]` pendente · `[x]` concluída
- **`[P1]`, `[P2]`...** prioridade (a da história de usuário que a tarefa atende)
- **`[US-xx]`** história de usuário que a tarefa atende
- **`∥ T###`** tarefas com que esta pode rodar em paralelo (arquivos diferentes, sem depender uma da outra); `—` se nenhuma
- Formato: `- [ ] T### [Px] [US-xx] Descrição — caminho/do/arquivo · ∥ T###`
- Caminhos relativos a `backend/`.

---

## Tarefas (em ordem de execução)

- [ ] T008 [P1] [US-01] Criar os DTOs — `src/main/java/com/cashme/[dominio]/dtos/[Nome]Dtos.java` · ∥ T011
- [ ] T009 [P1] [US-01] Implementar a regra no serviço (depende de T008) — `src/main/java/com/cashme/[dominio]/service/[Nome]Service.java` · ∥ —
- [ ] T010 [P1] [US-01] Expor o endpoint (depende de T009) — `src/main/java/com/cashme/[dominio]/controller/[Nome]Controller.java` · ∥ —
- [ ] T011 [P1] [US-01] Validações e mensagens de erro — `src/main/java/com/cashme/[dominio]/[camada]/[Nome].java` · ∥ T008
- [ ] T012 [P1] [US-01] Rodar `mvn test` e conferir que T006–T007 e os testes antigos passam · ∥ —
- [ ] T015 [P2] [US-02] [...] — `src/main/java/com/cashme/[dominio]/[camada]/[Nome].java` · ∥ —
- [ ] T016 [P2] [US-02] Rodar `mvn test` · ∥ —

---

## Dependências e ordem de execução (se possível parallelism as tarefas)

```
Preparação → Fundação → US-01 (MVP) → US-02 → ... → Acabamento
                         └─ as histórias podem andar em paralelo depois da Fundação
```

- Dentro de cada história: **conta à mão → testes → entidades/DTOs → services → controllers**
- Tarefas `[P]` da mesma fase podem ser feitas ao mesmo tempo

## Rastreabilidade

| Requisito / história | Tarefas |
|----------------------|---------|
| US-01 | T005–T012 |
| US-02 | T013–T016 |
| RF-01 | [T0XX] |
| RNF-01 | [T0XX] |
