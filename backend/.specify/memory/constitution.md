# Constitution: CashMe Backend

**Versão:** 1.0.0 · **Ratificada em:** 2026-12-13 · **Última alteração:** 2026-12-13

Vale para tudo que está em `backend/`. O `web/` e o `ios/` consomem a API, mas não seguem esta constitution.

## Princípios

### I. Dinheiro é `BigDecimal`

Todo valor monetário é um `BigDecimal` em reais, com duas casas decimais (`new BigDecimal("12.90")` ou `BigDecimal.valueOf(1290, 2)`). `double` e `float` nunca representam dinheiro. `long` em centavos só aparece em dois lugares: nos DTOs da API, porque o contrato com o web e o iOS é em centavos (campos `...Cents`), com a conversão feita só na entrada e na saída; e dentro de um método que precise repartir centavos, sem sair dele. Entidades, regras de negócio e o banco nunca guardam centavos. Toda divisão declara o `RoundingMode`, e o plano diz para onde vão os centavos que sobram (parcelas, diário disponível). Valores se comparam com `compareTo`, nunca com `equals`.

O código escrito antes desta constitution ainda usa `long` em centavos. A troca para `BigDecimal` é a spec `001-dinheiro-bigdecimal`; até ela terminar, código novo já segue este princípio.

### II. Datas sem hora e um relógio só

Datas de negócio são `LocalDate` (ou `YearMonth` para competência). "Hoje" é sempre calculado no fuso do usuário, por `UserService.today(userId)`. Nenhum código chama `LocalDate.now()` ou `Instant.now()` sem passar pelo `Clock` da aplicação (`TimeConfig`), para que os testes possam parar o relógio.

### III. As regras de cálculo moram na API

Saldo projetado, faturas, parcelas, recorrências e diário disponível são calculados só no backend. O web e o iOS mostram o que a API devolve. Uma regra nova de cálculo entra aqui, com teste, e não no cliente.

### IV. Cada usuário só vê os próprios dados

Toda consulta filtra pelo usuário do token (`CurrentUser.id()`). Um recurso de outro usuário responde 404, como se não existisse. Os repositórios expõem métodos como `findByIdAndUserId`, e um `id` que chega na requisição nunca é buscado só pelo `id`, sem o usuário.

### V. Camadas por domínio

O código fica em `com.cashme.<domínio>/`, com as pastas `controller/`, `service/`, `repository/`, `domain/entity/`, `domain/enums/` e `dtos/`. O que é comum a vários domínios fica em `common/` (exceções, `Months`, `TimeConfig`) e `security/`.

- **Controller:** recebe a requisição, valida com Bean Validation e chama o serviço. Não tem regra de negócio. Um CRUD sem regra pode falar direto com o repositório.
- **Service:** toda a regra de negócio e as transações (`@Transactional`).
- **Repository:** Spring Data JPA. Consultas pesadas (como a projeção) usam SQL com `NamedParameterJdbcTemplate`.
- **DTOs:** `record`s, agrupados em `<Domínio>Dtos` ou declarados no controller. Entidades JPA nunca saem na resposta.
- Regras puras de datas e contas ficam em classes `final` sem estado (como `InvoiceCalendar`), fáceis de testar sozinhas.

### VI. O banco muda só por migração Flyway

O esquema muda só por uma migração nova em `src/main/resources/db/migration/`, com o próximo número: `V{n}__descricao.sql`. Uma migração que já está na `main` nunca é editada. O Hibernate só valida o esquema (`ddl-auto: validate`).

### VII. O contrato da API é público

O OpenAPI (`/v3/api-docs`) é o contrato do web e do iOS, e o iOS gera um cliente Swift a partir dele. Mudança que quebra o contrato (campo removido ou renomeado, tipo trocado, rota nova obrigatória) precisa estar declarada na spec e no plano, com o que muda no web e no iOS. Os erros seguem `GlobalExceptionHandler` com `ProblemDetail`: `NotFoundException` → 404, `BusinessException` → 422 com mensagem para o usuário, `UnauthorizedException` → 401, conflito de integridade → 409.

### VIII. Teste antes do código

Toda regra nova ou alterada tem teste automatizado em `src/test/java`, escrito antes da implementação e falhando antes dela:

- **Unitário** (JUnit 5 + AssertJ) para regras puras, como `InvoiceCalendarTest`.
- **Integração** (`@SpringBootTest` + MockMvc, perfil `test`) para os fluxos das histórias, contra o PostgreSQL de verdade (`cashme_test`) e com o relógio fixo por um `Clock` `@Primary`, como `ApiFlowTest`.

Os nomes dos métodos de teste descrevem o comportamento em português (`compraNoDiaDoFechamentoVaiParaOMesSeguinte`).

### IX. Simplicidade

Java 21, Spring Boot e as dependências que já estão no `pom.xml`. Dependência nova só entra justificada em "Desvios justificados" do plano e aprovada pelo usuário. Métodos pequenos, sem camadas ou abstrações que a feature não pede.

### X. Idioma

Classes, métodos, campos, rotas e JSON ficam em inglês, como no código atual. Mensagens de erro para o usuário, comentários, nomes de testes, documentação, specs e mensagens de commit ficam em português.

## Verificação

Toda mudança precisa passar em `mvn test` (o banco sobe com `docker compose up -d` na pasta `backend/`). As regras de cálculo do `README.md` da raiz ("Regras de cálculo") são a referência: se uma feature muda alguma delas, o `README.md` é atualizado junto.

### Conta à mão antes do código

Em finanças, um teste só vale se o valor esperado estiver certo. Por isso:

- Em cada história do `tasks.md`, a primeira tarefa registra no `plan.md` (seção "Estratégia de testes") os valores esperados, calculados à mão e em reais com duas casas, para os casos que a história muda ou cria: datas, saldos, faturas, parcelas.
- A tarefa seguinte escreve os testes com esses valores, e eles precisam falhar antes da implementação.
- A última tarefa de cada história roda `mvn test` e confere que tudo passa, inclusive os testes que já existiam.

## Fluxo de desenvolvimento (SDD)

### Onde ficam as specs

Toda feature do backend tem uma pasta própria em `backend/specs/`, numerada com três dígitos em sequência e nomeada em kebab-case. Documentos de feature não ficam em nenhum outro lugar.

```
backend/specs/
└── 001-nome-da-feature/       # uma pasta por feature, numerada
    ├── spec.md                # o QUÊ e o PORQUÊ (user stories, critérios de aceite)
    ├── plan.md                # o COMO (arquitetura, stack, decisões)
    ├── research.md            # pesquisas e alternativas avaliadas
    ├── data-model.md          # entidades, tabelas e migrações
    ├── contracts/             # contratos de API (trechos de OpenAPI, exemplos de JSON)
    ├── quickstart.md          # como validar a feature manualmente
    └── tasks.md               # checklist de implementação
```

- `spec.md`, `plan.md` e `tasks.md` são obrigatórios e nascem dos modelos em `backend/.specify/templates/`.
- `research.md`, `data-model.md`, `contracts/` e `quickstart.md` são opcionais. Só são criados quando a seção correspondente do `plan.md` (decisões técnicas, modelo de dados, contratos, validação manual) fica grande demais e precisa de um arquivo próprio.

### Regras do fluxo

- Toda mudança nova passa por spec, plano e tarefas, nessa ordem, antes do código. Correções pequenas (erro de digitação, mensagem de erro, bug com causa óbvia e teste que o reproduz) dispensam spec.
- **Portões:** ao fim da spec, do plano e das tarefas, o documento é relido com o checklist do fim do modelo. Só se avança de etapa depois que o usuário aprovar o documento (Status "Aprovada" ou "Aprovado").
- Cada `[PRECISA ESCLARECER]` é resolvido perguntando ao usuário, e a resposta fica registrada na própria spec. O plano só começa quando não resta nenhum, ou quando os que restam foram aceitos como risco pelo usuário.
- Se a implementação mostrar que a spec estava errada, o trabalho para: atualiza-se a spec, depois o plano, depois as tarefas, e só então se volta ao código. Se o erro for só do plano, a correção começa pelo plano.
- Seções dos modelos que não fazem sentido para a feature (por exemplo, modelo de dados numa feature sem tabela nova) recebem "Não se aplica" e não são apagadas.

### Git e entrega

- A branch da feature tem o mesmo nome da pasta: `001-nome-da-feature`, criada a partir de `main` antes da spec. Quando o ambiente impõe outro nome de branch (por exemplo, sessões do Claude Code na nuvem), usa-se o nome imposto e o PR cita a pasta da spec.
- Há um commit em cada portão aprovado, só com o documento da etapa:
  - `spec: 001 nome da feature`
  - `plan: 001 nome da feature`
  - `tasks: 001 nome da feature`
- Na implementação, as tarefas são feitas uma por vez, na ordem, marcando `[x]` no `tasks.md`. Há um commit por tarefa, ou por grupo pequeno de tarefas, citando o ID: `feat(T008): descrição` (ou `test(T006)`, `fix(T010)`, conforme o tipo).
- Para fechar a feature:
  1. Rodar `mvn test` e a validação manual da seção "Validação manual (quickstart)" do plano (ou do `quickstart.md`).
  2. Conferir os critérios de aceite da spec, um por um.
  3. Mudar o Status da spec para "Implementada".
  4. Abrir o PR com spec, plano e tarefas junto com o código, para que quem revisa leia a spec antes do diff.
- Push e abertura de PR só acontecem quando o usuário pedir.

## Governança

A constitution vale mais que spec, plano e `CLAUDE.md`. Para mudá-la, o usuário precisa aprovar e a versão sobe.
