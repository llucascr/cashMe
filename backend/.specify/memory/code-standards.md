# Padrão de código

> Nomenclatura, estrutura de pastas, tratamento de erros, logs e testes.
> O que o linter ou o formatter já garante não precisa ser documentado: basta apontar para a configuração.
> Documente só o que a ferramenta não consegue verificar.

- **CS-01:** O backend não tem linter nem formatter (nem `.editorconfig`, Checkstyle ou Spotless). O CI do GitHub Actions (`.github/workflows/backend.yml`) roda `mvn test` em todo PR e push na `main`, e o `ArchitectureTest` verifica CS-03 a CS-06 no bytecode. O código novo segue o estilo do código vizinho, e `mvn test` continua obrigatório antes de cada commit de implementação.
- **CS-02:** Classes, métodos, campos, rotas e JSON ficam em inglês, como no código atual. Mensagens de erro para o usuário, comentários, nomes de testes, documentação, specs e mensagens de commit ficam em português.
- **CS-03:** O código fica em `src/main/java/com/cashme/<dominio>/`, com as pastas `controller/`, `service/`, `repository/`, `domain/entity/`, `domain/enums/` e `dtos/`. O que é comum a vários domínios fica em `common/` (exceções, `Money`, `Months`, `TimeConfig`) e `security/` (ADR-0001).
- **CS-04:** DTOs são `record`s, agrupados em `<Dominio>Dtos` ou declarados no controller, validados com Bean Validation. Entidades JPA nunca saem na resposta.
- **CS-05:** Dinheiro é `BigDecimal` com duas casas (`new BigDecimal("12.90")` ou `BigDecimal.valueOf(1290, 2)`); `double` e `float` nunca. A conversão entre centavos e reais é feita só por `Money.fromCents` / `Money.toCents`, a divisão em parcelas por `Money.split` e o diário por `Money.perDay`. Toda divisão declara o `RoundingMode`. Valores se comparam com `compareTo`, nunca com `equals` (ADR-0002).
- **CS-06:** Datas de negócio são `LocalDate` (ou `YearMonth` para competência, com `Months`). Nenhum código chama `LocalDate.now()` ou `Instant.now()` sem o `Clock` da aplicação; "hoje" vem de `UserService.today(userId)` (ADR-0003).
- **CS-07:** Toda consulta filtra pelo usuário do token (`CurrentUser.id()`). Os repositórios expõem métodos como `findByIdAndUserId`, e um `id` que chega na requisição nunca é buscado sem o usuário (ADR-0005).
- **CS-08:** Erros de domínio usam as exceções de `common/`: `NotFoundException` (404), `BusinessException` (422, com mensagem em português para o usuário) e `UnauthorizedException` (401). O `GlobalExceptionHandler` as transforma em `ProblemDetail` (ADR-0007).
- **CS-09:** Testes ficam em `src/test/java/com/cashme/`. Regra pura tem teste unitário (JUnit 5 + AssertJ) no pacote da classe, como `card/service/InvoiceCalendarTest`; fluxo de história tem teste de integração (`@SpringBootTest` + MockMvc, perfil `test`, banco `cashme_test`, relógio parado por um `Clock` `@Primary`), como `ApiFlowTest`. Os métodos de teste descrevem o comportamento em português, em camelCase e sem prefixo: `compraNoDiaDoFechamentoVaiParaOMesSeguinte`, `usuarioNaoVeDadosDeOutro`.
- **CS-10:** Migração nova em `src/main/resources/db/migration/` com o próximo número: `V{n}__descricao.sql`. Uma migração que já está na `main` nunca é editada (ADR-0006).
