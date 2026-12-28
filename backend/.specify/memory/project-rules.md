# Regras de projeto

> Como o time trabalha: o fluxo SDD com os portões, a nomenclatura de branches, as regras de PR e commit, a Definition of Done e o versionamento.
> Isto é processo, não código.

## Fluxo de desenvolvimento (SDD)

### RP-01 — Triagem: mudança simples vai direto, complexa passa por spec e plan aprovados

Antes de começar, classifique o pedido e diga ao usuário qual classificação escolheu:

- **Simples**: implemente direto, sem spec, plano e tarefas, mas com teste (RP-10 continua valendo). Exemplos: erro de digitação, mensagem de erro, bug com causa óbvia, ajuste pequeno em um arquivo só, sem regra de negócio nova.
- **Complexo**: passa por spec, plano e tarefas, nessa ordem, antes do código, em `specs/###-nome/`. É complexo o que cria ou muda uma regra de negócio (RN), entidade, migration Flyway, contrato da API, segurança/autenticação, dinheiro, Open Finance, ou mexe em mais de um domínio.

Na dúvida, trate como complexo.

### RP-02 — Onde ficam as specs

Toda feature do backend tem uma pasta própria em `backend/specs/`, numerada com três dígitos em sequência e nomeada em kebab-case. Para descobrir o próximo número, veja a maior pasta que já existe. Documentos de feature não ficam em nenhum outro lugar.

```
backend/specs/
└── 001-nome-da-feature/       # uma pasta por feature, numerada
    ├── spec.md                # o QUÊ e o PORQUÊ (user stories, critérios de aceite)
    ├── plan.md                # o COMO (arquitetura, stack, decisões)
    └── tasks.md               # checklist de implementação
```

- `spec.md`, `plan.md` e `tasks.md` são obrigatórios e nascem dos modelos em `.specify/templates/`.
- `research.md`, `data-model.md`, `contracts/` e `quickstart.md` são opcionais. Só são criados quando a seção correspondente do `plan.md` (decisões técnicas, modelo de dados, contratos, validação manual) fica grande demais e precisa de um arquivo próprio. `contracts/` guarda trechos do OpenAPI e exemplos de JSON das rotas que a feature cria ou muda.

### RP-03 — Portões e esclarecimentos

- Ao fim da spec, do plano e das tarefas, o documento é relido com as regras de RP-05. Só se avança de etapa depois que o usuário aprovar o documento (Status "Aprovada" ou "Aprovado").
- Cada `[PRECISA ESCLARECER]` é resolvido perguntando ao usuário, e a resposta fica registrada na própria spec. O plano só começa quando não resta nenhum, ou quando os que restam foram aceitos como risco pelo usuário.
- Se a implementação mostrar que a spec estava errada, o trabalho para: atualiza-se a spec, depois o plano, depois as tarefas, e só então se volta ao código. Se o erro for só do plano, a correção começa pelo plano.

### RP-04 — Seções que não se aplicam

O backend tem API, banco e implantação (Railway), então nenhuma seção dos modelos fica fora do projeto inteiro. Uma seção que não faz sentido para a feature (por exemplo, modelo de dados numa feature sem tabela nova, ou controllers numa regra sem rota nova) recebe "Não se aplica" e não é apagada.

### RP-05 — Regras de cada documento

Todo documento só passa pelo portão se cumprir todas as regras do seu tipo.

**`spec.md`**

- Não tem nenhum detalhe de implementação (linguagem, framework, banco, rota).
- Todo requisito é testável e não ambíguo.
- Toda história tem critérios de aceite, com valores e datas concretos nas regras de cálculo.
- As métricas de sucesso são mensuráveis.
- O que está fora do escopo está declarado.
- As regras de negócio de `business-rules.md` que a feature toca estão citadas (RN-xx), e nenhuma é contrariada.
- Não resta nenhum `[PRECISA ESCLARECER]`, ou os que restam foram aceitos como risco pelo usuário.
- Foi revista por alguém de negócio/produto.

**`plan.md`**

- Todo RF e RNF da spec é atendido por algum componente.
- A checagem da constitution está completa, documento por documento (atributos de qualidade, ADRs, variâncias, princípios, regras de negócio).
- Todo ADR quebrado tem uma variância registrada em `architecture/variances.md`, com aprovação e prazo.
- Todo DTO usado em Services e Controllers está definido na seção 6.1.
- O impacto no contrato da API (web e iOS) está declarado na seção 6.3 (ADR-0007).
- Toda decisão relevante tem alternativas registradas.
- Os valores esperados dos casos de cálculo foram calculados à mão (seção 8.1) antes do código (RP-10).
- A estratégia de testes cobre todos os critérios de aceite.
- Riscos e rollback foram pensados.
- Nada contradiz a spec; se contradiz, a spec é atualizada primeiro.

**`tasks.md`**

- Toda história da spec tem uma fase com conta à mão, testes e implementação.
- Todo RF e RNF aparece na tabela de rastreabilidade.
- Toda tarefa cita o arquivo que altera (verificações, como rodar `mvn test`, dizem que não alteram arquivos).
- Nenhuma tarefa `[P]` mexe no mesmo arquivo que outra `[P]` da mesma fase.
- Os testes vêm antes da implementação em cada história.
- Existe um checkpoint de MVP claro.

## Git e entrega

### RP-06 — Branches e commits

- A branch da feature tem o mesmo nome da pasta: `###-nome-da-feature`. Ela é criada a partir de `main` antes da spec. Quando o ambiente impõe outro nome de branch (por exemplo, sessões do Claude Code na nuvem), usa-se o nome imposto e o PR cita a pasta da spec.
- Há um commit em cada portão aprovado, só com o documento da etapa:
  - `spec: 001 nome da feature`
  - `plan: 001 nome da feature`
  - `tasks: 001 nome da feature`
- Mudanças na constitution têm commit próprio: `constitution: descrição`.
- Na implementação, as tarefas são feitas uma por vez, na ordem, marcando `[x]` no `tasks.md`. Há um commit por tarefa, ou por grupo pequeno de tarefas, seguindo Conventional Commits e citando o ID: `feat(T008): descrição` (ou `test(T006)`, `fix(T010)`, conforme o tipo).

### RP-07 — Pull requests

- O PR leva spec, plano e tarefas junto com o código, para que quem revisa leia a spec antes do diff.
- Um PR só é aprovado com `mvn test` passando e as tasks marcadas.
- Push e abertura de PR só acontecem quando o usuário pedir.

### RP-08 — Definition of Done

Para fechar a feature:

1. Rodar `mvn test` (o banco sobe com `docker compose up -d`) e a validação manual da seção "Validação manual (quickstart)" do plano (ou do `quickstart.md`).
2. Conferir os critérios de aceite da spec, um por um.
3. Atualizar a documentação afetada: as "Regras de cálculo" e os endpoints do `README.md` da raiz, se mudaram (eles são a referência das regras), e a seção "Arquitetura" do `CLAUDE.md`.
4. Mudar o Status da spec para "Implementada".
5. Abrir o PR conforme RP-07.

### RP-09 — Versionamento

O `pom.xml` usa SemVer (`0.1.0-SNAPSHOT`). [Ex.: a versão sobe no PR que fecha a feature: MINOR para feature nova, PATCH para correção.]

## Testes

### RP-10 — Conta à mão antes do código

Em finanças, um teste só vale se o valor esperado estiver certo. Por isso:

- Em cada história do `tasks.md`, a primeira tarefa registra no `plan.md` (seção 8.1, "Valores esperados") os valores esperados, calculados à mão e em reais com duas casas, para os casos que a história muda ou cria: datas, saldos, faturas, parcelas.
- A tarefa seguinte escreve os testes com esses valores, e eles precisam falhar antes da implementação.
- A última tarefa de cada história roda `mvn test` e confere que tudo passa, inclusive os testes que já existiam.
