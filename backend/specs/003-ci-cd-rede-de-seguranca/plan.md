# Plano de implementação: CI/CD do backend e rede de segurança de testes

**ID:** 003-ci-cd-rede-de-seguranca
**Spec:** [./spec.md](./spec.md)
**Status:** Aprovado

> **Regra de ouro:** este plano descreve **COMO** a spec será atendida.
> Toda decisão aponta para um requisito da spec (RF-xx / RNF-xx / US-xx)
> e respeita a constitution (`.specify/memory/constitution.md` e os documentos que ela indexa).

---

## 1. Resumo

Um workflow novo, `.github/workflows/backend.yml`, roda `mvn -B test` com um `postgres:16` como service em todo PR e em todo push na `main`. Um job leve antes dele decide se o backend mudou. Assim o check pode ser obrigatório na `main` sem travar PR só de web ou iOS (D-02). O Railway passa a esperar o CI pela opção **Wait for CI** do serviço `api` (D-01). Do lado dos testes entram duas classes. A `CalculationRulesFlowTest` traz os quatro cenários da US-03, com relógio ajustável. A `ArchitectureTest` usa ArchUnit, a única dependência nova e só de teste, para checar CS-03 a CS-06 no código da API e confirmar que cada regra acusa um exemplo de código errado (US-04). O código da API não muda.

## 2. Contexto técnico

| Item | Escolha |
|------|---------|
| Linguagem / versão | Java 21 |
| Framework principal | Spring Boot 4 (Web MVC, Data JPA, Security com JWT, Validation) |
| Armazenamento | PostgreSQL 16, esquema por Flyway |
| Testes | JUnit 5 + AssertJ; integração com `@SpringBootTest` + MockMvc no banco `cashme_test`; ArchUnit para as regras de código |
| Plataforma de execução | container Docker no Railway (`backend/Dockerfile`); CI no GitHub Actions (`ubuntu-latest`) |
| Dependências novas | `com.tngtech.archunit:archunit-junit5:1.5.0`, escopo `test` (D-03). Actions: `actions/checkout@v4`, `actions/setup-java@v4`, `actions/upload-artifact@v4` (as mesmas do `ios.yml`) e `dorny/paths-filter@v3` (D-02) |
| Restrições | nenhum arquivo de `src/main/` muda; o `ios.yml` não muda; a imagem do `Dockerfile` não muda |

## 3. Checagem da constitution

### 3.1 Inegociáveis (`constitution.md`)
| Inegociável | Atende? | Observação |
|-------------|---------|------------|
| Spec e plan aprovados antes do código (RP-01) | ✅ | spec aprovada em 2026-12-18 e ajustada neste plano (US-04.3, US-04.6) |
| Testes antes da implementação, com conta à mão (RP-10) | ✅ | valores em 8.1. Os testes da US-03 descrevem comportamento que já existe, então passam desde o início. O "falhar antes" é conferido estragando cada valor esperado uma vez e vendo o teste falhar (premissa da spec, seção 10) |
| Nenhum ADR quebrado sem variância | ✅ | nenhum ADR é quebrado |

### 3.2 Atributos de qualidade afetados (`architecture/quality-attributes.md`)
Os AQ-01 a AQ-05 ainda são propostas no arquivo. A feature reforça as fitness functions deles:

| Atributo de qualidade | Impacto da feature | Como a meta é mantida/verificada |
|----------------|--------------------|----------------------------------|
| AQ-01 Exatidão dos cálculos | mais casos de cálculo com valor feito à mão | `CalculationRulesFlowTest` no CI |
| AQ-04 Testabilidade | o "nenhum `now()` sem `Clock`" vira teste | regra `CS-06` em `ArchitectureTest` |

### 3.3 ADRs que se aplicam (`architecture/decisions/`)
| ADR | Atende? | Observação |
|-----|---------|------------|
| ADR-0001 Camadas por domínio | ✅ | a regra CS-03 só proíbe dependência para trás (service/repository → controller, repository → service). Controller → repository continua permitido no CRUD |
| ADR-0002 Dinheiro em `BigDecimal` | ✅ | a regra CS-05 o verifica. Não há conta nova |
| ADR-0003 Datas sem hora e um relógio só | ✅ | a regra CS-06 o verifica. O teste usa um `Clock` `@Primary` ajustável, no mesmo padrão do `ApiFlowTest` |
| ADR-0004 Cálculos só na API | ✅ | não muda |
| ADR-0005 Cada usuário só vê os próprios dados | ✅ | não muda. Fica fora das regras de código (spec, seção 9) |
| ADR-0006 Esquema só por Flyway | ✅ | sem migração. O CI aplica `V1` a `V5` num banco vazio a cada execução |
| ADR-0007 Contrato OpenAPI público | ✅ | sem mudança de rota ou DTO |

### 3.4 Variâncias (`architecture/variances.md`)
| VAR | ADR violado | Motivo | Alternativa mais simples rejeitada porque |
|-----|-------------|--------|-------------------------------------------|
| Nenhuma | – | – | – |

### 3.5 Princípios de design (`architecture/design-principles.md`)
| Princípio | Seguido? | Motivo, se não |
|-----------|----------|----------------|
| PD-02 Solução mais simples | ✅ | um workflow, duas classes de teste e exemplos mínimos |
| PD-03 Dependência nova vira decisão | ✅ | ArchUnit na D-03, só em `test` |

**Fuga de CS-09 (padrão de código, não ADR):** os exemplos de código errado ficam em `src/test/java/archfixture/` e não em `com/cashme/`. Dentro de `com.cashme` o Spring acharia o `@RestController` e o Hibernate acharia o `@Entity` dos exemplos, e isso quebraria os testes de integração.

### 3.6 Regras de negócio (`business-rules.md`)
| Regra | Onde é garantida |
|-------|------------------|
| RN-01 | `UserService.today` (já existe); teste `hojeSegueOFusoDoUsuario` |
| RN-02 | SQL da projeção (já existe); teste `saldoInicialSoValeAPartirDaData` |
| RN-03 | `InvoiceCalendar` (já existe); entra no cenário do diário |
| RN-06 | `RecurrenceService.extendAll` (já existe); teste `rotinaDiariaEstendeOHorizonteDaRecorrencia` |
| RN-08 | `ProjectionService` + `Money.perDay` (já existe); teste `diarioCortaParaBaixoEContaOCartaoNoGastoDeHoje` |

## 4. Arquitetura

```mermaid
flowchart LR
    PR[PR ou push na main] --> C[job changes<br/>backend mudou?]
    C -- sim --> T[job test<br/>mvn -B test + postgres:16]
    C -- não --> S[job test pulado<br/>conta como sucesso]
    T -- verde --> R[Railway: Wait for CI<br/>publica a api]
    T -- vermelho --> X[Railway: deploy skipped]
```

| Componente | Responsabilidade | Requisitos atendidos |
|------------|------------------|----------------------|
| `.github/workflows/backend.yml`, job `changes` | olha se o diff toca `backend/**` ou o próprio workflow | RF-01, RF-02 |
| `.github/workflows/backend.yml`, job `test` | Java 21, cache Maven, `postgres:16` com `cashme_test`, `mvn -B test`, relatórios do Surefire como artifact quando falha | RF-01, RF-03, RNF-01, RNF-02 |
| `concurrency` do workflow | cancela a execução anterior no PR; na `main` vai até o fim | RF-04 |
| Ruleset `main` (GitHub) | já exige PR, sem bypass; passa a exigir o check `Backend (mvn test)` com a branch atualizada (`strict_required_status_checks_policy`), então só entra PR testado sobre a `main` atual | RF-05 |
| Railway, serviço `api`: Wait for CI | espera os workflows do commit e pula o deploy se algum falhar | RF-06 |
| `CalculationRulesFlowTest` | os quatro cenários da US-03 | RF-07, RNF-04 |
| `ArchitectureTest` + `archfixture/` | as regras CS-03 a CS-06 e a prova de que cada uma acusa seu exemplo | RF-08, RF-09 |
| `README.md`, `backend/CLAUDE.md`, `code-standards.md` | documentam o CI e o Wait for CI | RF-10 |

## 5. Estrutura de código

```
.github/workflows/
└── backend.yml                                   (novo)
backend/pom.xml                                   (alterado: archunit-junit5 em test)
backend/src/test/java/com/cashme/
├── CalculationRulesFlowTest.java                 (novo, integração)
└── ArchitectureTest.java                         (novo, ArchUnit)
backend/src/test/java/archfixture/                (novo: exemplos que quebram as regras, fora de com.cashme)
├── controller/EntityLeakingController.java       # @RestController que devolve List<FixtureEntity> (CS-04)
├── service/FloatAndClocklessService.java         # campo double e LocalDate.now() (CS-05, CS-06)
├── repository/BackwardsRepository.java           # depende do controller (CS-03)
└── domain/entity/FixtureEntity.java              # @jakarta.persistence.Entity
README.md                                         (alterado: deploy, passo 2, Wait for CI e o check)
backend/CLAUDE.md                                 (alterado: Compilar/testar e Testes citam o CI e as classes novas)
backend/.specify/memory/code-standards.md         (alterado: CS-01, commit próprio "constitution: ...")
```

## 6. Contratos / interfaces

### 6.1 DTOs
Não se aplica: nenhum DTO novo ou alterado.

### 6.2 Services
Não se aplica. Os testes usam `RecurrenceService.extendAll()`, que já existe e é público.

### 6.3 Controllers
Não se aplica.

**Quebra de contrato (ADR-0007):** nenhuma. O `/v3/api-docs` não muda.

### 6.4 Modelo de dados e migração
Não se aplica: sem tabela nem migração.

### 6.5 Workflow (`.github/workflows/backend.yml`)
- `name: Backend`. Gatilhos: `pull_request` (sem `paths`), `push` em `main` (sem `paths`) e `workflow_dispatch`.
- `concurrency`: `group: backend-${{ github.event.pull_request.number || github.ref }}`, `cancel-in-progress: ${{ github.ref != 'refs/heads/main' }}` (o mesmo modelo do `ios.yml`).
- Job `changes`: `dorny/paths-filter@v3` com o filtro `backend: ['backend/**', '.github/workflows/backend.yml']`; saída `backend`.
- Job `test`: `name: Backend (mvn test)` (é o nome exigido no ruleset), `needs: changes`, `if: needs.changes.outputs.backend == 'true' || github.event_name == 'workflow_dispatch'`, `runs-on: ubuntu-latest`, `timeout-minutes: 15`, `defaults.run.working-directory: backend`.
  - service `postgres:16` com `POSTGRES_USER/PASSWORD=cashme`, `POSTGRES_DB=cashme_test`, porta `5432:5432` e `--health-cmd pg_isready`.
  - `env`: `TEST_DB_URL=jdbc:postgresql://localhost:5432/cashme_test`. Nenhum segredo (RNF-02). O `JWT_SECRET` e o resto vêm do `application-test.yml`.
  - passos: checkout → setup-java (temurin 21, `cache: maven`) → `mvn -B test` → em `failure()`, upload de `backend/target/surefire-reports` como `surefire-reports`.
- `permissions: contents: read, pull-requests: read` (o paths-filter lê o diff do PR pela API).

### 6.6 Regras do `ArchitectureTest`
Importa `com.cashme` com `ImportOption.DoNotIncludeTests`. Cada regra é uma constante `ArchRule` com `.because("CS-0x: ...")`, para a mensagem dizer a regra; o ArchUnit mostra a classe e a linha.

| Constante | Regra (no código da API) |
|-----------|--------------------------|
| `CS03_LAYERS_DONT_GO_BACKWARDS` | classes em `..service..` ou `..repository..` não dependem de `..controller..`; classes em `..repository..` não dependem de `..service..` |
| `CS04_NO_ENTITY_IN_RESPONSE` | nenhum método de classe `@RestController` tem, no tipo de retorno (incluindo os argumentos genéricos, por `getAllInvolvedRawTypes()`), um tipo anotado com `@jakarta.persistence.Entity` |
| `CS05_NO_FLOATING_POINT_MONEY` | nenhum campo, parâmetro ou retorno do tipo `double`, `float`, `Double` ou `Float`; nenhuma chamada a `BigDecimal.doubleValue()`, `BigDecimal.floatValue()`, `BigDecimal.valueOf(double)` ou `new BigDecimal(double)` |
| `CS06_NOW_ONLY_WITH_CLOCK` | nenhuma chamada a `now()` ou `now(ZoneId)` de `LocalDate`, `LocalDateTime`, `LocalTime`, `Instant`, `ZonedDateTime`, `OffsetDateTime` e `YearMonth`, nem a `System.currentTimeMillis()`. `now(Clock)` e `clock.instant()` continuam permitidos |

Exceções: nenhuma hoje. O `double` do `SpreadsheetParser.java:398` é variável local, que o ArchUnit não enxerga, e o valor vira dia do mês, não dinheiro. Se uma exceção aparecer, entra como `.ignoreDependency(...)`/condição nomeada na própria constante, com comentário do motivo (RF-09).

## 7. Decisões técnicas

### D-01 — CD pelo "Wait for CI" do Railway
- **Decisão:** manter o autodeploy do Railway (Watch Paths `/backend/**`) e ligar *Settings → Wait for CI* no serviço `api`.
- **Motivo:** o deploy fica em `WAITING` até todos os workflows do GitHub Actions do commit terminarem e é pulado se algum falhar (docs.railway.com/deployments/github-autodeploys#wait-for-ci). Atende RF-06 sem token nem passo de deploy.
- **Alternativas consideradas:** `railway up` no próprio workflow com `RAILWAY_TOKEN` (escolhido contra na conversa: mais um segredo, build em dobro, dois caminhos de deploy).

### D-02 — Check obrigatório sem travar PR que não toca o backend
- **Decisão:** o workflow sempre dispara, e o job `test` é pulado por `if:` quando o backend não mudou. O GitHub conta job pulado como sucesso no check obrigatório.
- **Motivo:** com `paths:` no gatilho, um PR só de web/iOS nunca recebe o check obrigatório e fica preso em "Expected — Waiting".
- **Alternativas consideradas:** um `git diff` à mão num passo de shell (precisa de `fetch-depth: 0` e tratar push e PR separados; o paths-filter já faz isso); não exigir o check (fere RF-05).

### D-03 — ArchUnit para as regras de código
- **Decisão:** `archunit-junit5:1.5.0`, só em `test`. As regras rodam como teste JUnit comum dentro do `mvn test`.
- **Motivo:** dá para expressar CS-03 a CS-06 em poucas linhas sobre o bytecode, e a mensagem de erro cita classe e linha (US-04).
- **Alternativas consideradas:** grep no workflow (frágil: pega comentário, não entende tipos genéricos e não roda no `mvn test` local); Checkstyle/PMD (só enxergam o fonte, pedem configuração própria e não sabem se um tipo é `@Entity`).

### D-04 — Relógio ajustável no teste dos cenários
- **Decisão:** a `CalculationRulesFlowTest` declara um `Clock` `@Primary` próprio, uma classe aninhada `MutableClock extends Clock` com `set(Instant)`. Ela volta para `2026-12-06T15:00:00Z` (12:00 em Brasília) em cada `@BeforeEach`.
- **Motivo:** RN-01 e RN-06 precisam de outros instantes na mesma classe; o `Clock.fixed` do `ApiFlowTest` não muda.
- **Alternativas consideradas:** uma classe de teste por instante (três contextos Spring a mais e cenários espalhados).

## 8. Estratégia de testes

### 8.1 Valores esperados (conta à mão)

Hoje é 06/12/2026 (relógio `2026-12-06T15:00:00Z`) e o fuso é America/Sao_Paulo (UTC−3). Dezembro tem 31 dias, então do dia 6 ao 31 são 26 dias contando hoje.

| Caso | Entrada | Esperado | História |
|------|---------|----------|----------|
| C1 diário e gasto de hoje | "Corrente" com saldo inicial R$ 1.300,00 (data = hoje); saída de R$ 30,00 na conta em 06/12; compra de R$ 20,00 no "Visa" (fecha 3, vence 10, paga pela "Corrente") em 06/12; meta de dezembro R$ 200,00 | saldo hoje = 1.300,00 − 30,00 = **R$ 1.270,00**; fim do mês = **R$ 1.270,00** (a compra de 06/12 é depois do fechamento do dia 3 e vai para a fatura 2027-01, que vence 10/01/2027); dias = **26**; diário = (1.270,00 + 30,00 − 200,00) ÷ 26 = 1.100,00 ÷ 26 = 42,307… → **R$ 42,30** (arredondado seria R$ 42,31); gasto hoje = 30,00 + 20,00 = **R$ 50,00**; ainda dá hoje = 42,30 − 50,00 = **−R$ 7,70** | US-03.1 |
| C2 saldo inicial com data | "Corrente" com saldo inicial R$ 500,00 em 01/12/2026; saída de R$ 100,00 em 30/11/2026; saída de R$ 50,00 em 01/12/2026 (as duas viram realizadas por estarem no passado) | saldo hoje = 500,00 − 50,00 = **R$ 450,00**; os R$ 100,00 de 30/11 não contam | US-03.2 |
| C3 hoje no fuso | relógio `2026-12-07T01:30:00Z` = 06/12/2026 22:30 em Brasília | fuso America/Sao_Paulo: hoje = **2026-12-06**, dias = **26**; depois de trocar o fuso para `UTC`: hoje = **2026-12-07**, dias = 31 − 7 + 1 = **25** | US-03.3 |
| C4 horizonte estendido | saída mensal de R$ 100,00 na "Corrente" com início 10/12/2026, criada em 06/12/2026 | logo depois de criada: horizonte = fim de (12/2026 + 12 meses) = **2027-12-31**, ocorrências 10/12/2026 … 10/12/2027 = **13**. Relógio em `2027-01-01T15:00:00Z` e `extendAll()`: horizonte = fim de (01/2027 + 12) = **2028-01-31**, ocorrências = **14**, a mais nova **2028-01-10** | US-03.4 |

### 8.2 Testes

| Nível | O que cobre | Exemplos |
|-------|-------------|----------|
| Contrato | não se aplica (sem rota nova) | – |
| Integração | US-03, pela API, com relógio ajustável | `CalculationRulesFlowTest`: `diarioCortaParaBaixoEContaOCartaoNoGastoDeHoje` (C1), `saldoInicialSoValeAPartirDaData` (C2), `hojeSegueOFusoDoUsuario` (C3, troca o fuso por `PUT /api/me`), `rotinaDiariaEstendeOHorizonteDaRecorrencia` (C4: `generatedUntil` em `GET /api/recurrences/{id}` e `GET /api/movements?recurrenceId=`, lista do mais novo para o mais antigo, como no `ApiFlowTest`) |
| Arquitetura | US-04 | `ArchitectureTest`: `codigoDaApiSegueAsRegras` (as quatro constantes passam no código de `com.cashme`) e um teste por regra, `cs0xAcusaOExemplo`, que roda a constante sobre `archfixture` e espera `AssertionError` com o nome da classe do exemplo na mensagem |
| CI | US-01, US-02 | validação manual (seção 11), porque um workflow não se testa com `mvn test` |

**Critério de pronto:** cada critério de aceite da spec coberto por um teste ou por um passo da seção 11, e `mvn test` passando no local e no CI.

## 9. Riscos e mitigação

| Risco | Probabilidade | Impacto | Mitigação |
|-------|---------------|---------|-----------|
| Um cenário da US-03 falha com o código atual | Média | Médio | a implementação para e o defeito vai para o dono do projeto (spec, seção 8); o valor esperado não é ajustado |
| O Wait for CI espera **todos** os workflows do commit: um push na `main` que toca `backend/` e `ios/` também espera o `ios.yml` (macOS, até 30 min), e uma falha de screenshot do iOS pula o deploy da API | Baixa | Médio | documentar no README; se incomodar, separar os commits ou rodar *Redeploy* à mão no Railway |
| Cada `MutableClock` no contexto de teste gera um contexto Spring a mais | Alta | Baixo | só um contexto novo (uma classe); tempo do `mvn test` medido no CI (RNF-01: ≤ 10 min) |
| `extendAll()` estende as recorrências de todos os usuários do `cashme_test` | Alta | Baixo | o teste só confere a recorrência do próprio usuário; o banco é descartável no CI |
| CS-05 não enxerga `double` em variável local | Média | Baixo | ataca as portas de entrada (campos, parâmetros, retornos e conversões de `BigDecimal`); o resto fica na revisão. Fica registrado como limite no comentário da regra |
| Mudança de nome do job quebra o check obrigatório | Baixa | Médio | o nome `Backend (mvn test)` fica citado no README junto com o ruleset |
| Dois PRs verdes contra uma `main` antiga quebram juntos depois do merge (o código chega à `main`, e o Railway só pula o deploy) | Baixa | Médio | *Require branches to be up to date* no ruleset: o PR precisa ser atualizado e testado de novo sobre a `main` atual. Custo: um "Update branch" e mais um CI quando outro PR entra antes |

## 10. Implantação e rollback

- **Como sobe:** merge do PR. Depois, à mão e pelo dono do projeto: (1) no ruleset `main` do GitHub, *Require status checks to pass* → `Backend (mvn test)`, com *Require branches to be up to date before merging* ligado; (2) no Railway, serviço `api` → *Settings* → *Wait for CI* ligado. As duas configurações só aparecem depois que o workflow rodar uma vez.
- **Como desfaz:** desligar o Wait for CI e tirar o check do ruleset (o deploy volta ao que é hoje); reverter o PR tira o workflow e os testes.
- **Observabilidade:** o resultado do CI no PR e no commit; o deploy em `WAITING` ou `SKIPPED` no Railway.

## 11. Validação manual (quickstart)

1. Abrir o PR desta feature: o check `Backend (mvn test)` roda e fica verde em até 10 min (US-01.1, RNF-01).
2. Num commit descartável no PR, trocar `4230` por `4231` na `CalculationRulesFlowTest`: o check fica vermelho, e o artifact `surefire-reports` mostra o teste e os dois valores (US-01.3). Fazer dois pushes seguidos: o primeiro aparece como *cancelled* (US-01.4). Reverter o commit.
3. Abrir um PR que só muda um arquivo de `web/`: o job `test` aparece como *skipped* e o PR pode entrar (US-01.2, D-02).
4. Com o check obrigatório ligado, o botão de merge fica bloqueado enquanto o check está vermelho (US-01.5) e enquanto a branch estiver atrás da `main` ("This branch is out-of-date").
5. Com o Wait for CI ligado, o merge na `main` deixa o deploy da `api` em `WAITING` até o CI ficar verde e só então publica (US-02.1). Para US-02.2 o teste é o passo 2 feito numa branch ligada a um ambiente de teste do Railway, se houver; senão fica registrado como conferido pela documentação do Railway, porque quebrar a `main` de propósito publicaria o histórico.
6. **Esperado:** todos os passos acima como descrito; `/actuator/health` da API em produção responde depois do deploy.
