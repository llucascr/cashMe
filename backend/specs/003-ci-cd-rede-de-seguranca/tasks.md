# Tarefas: CI/CD do backend e rede de segurança de testes

**ID:** 003-ci-cd-rede-de-seguranca
**Spec:** [./spec.md](./spec.md)
**Plano:** [./plan.md](./plan.md)
**Status:** Aprovado

> **Regra de ouro:** cada tarefa é pequena (cabe em uma sessão de trabalho),
> cita os arquivos que altera e aponta para o requisito ou a história que atende.
> As tarefas vêm do plano aprovado; não invente escopo aqui.
> O código segue `.specify/memory/code-standards.md` (CS-xx) e `.specify/memory/architecture/design-principles.md` (PD-xx).

## Legenda

- `[ ]` pendente · `[x]` concluída
- **`[P]`** pode rodar em paralelo (mexe em arquivos diferentes e não depende de outra tarefa pendente)
- **`[US-xx]`** história de usuário que a tarefa atende
- Formato: `- [ ] T### [P] [US-xx] Descrição — caminho/do/arquivo`
- Caminhos relativos a `backend/`.

---

## Fase 1 — Preparação
- [x] T001 Adicionar `com.tngtech.archunit:archunit-junit5:1.5.0` com `<scope>test</scope>`, depois do `spring-boot-starter-security-test` (D-03) — `pom.xml`

## Fase 2 — Fundação
Não se aplica: sem migração, entidade nem repositório.

## Fase 3 — US-01: Testar toda mudança do backend (P1)
**Objetivo:** o `mvn test` roda sozinho em todo PR e push na `main` que toca o backend.
**Teste independente:** passos 1 a 4 da seção 11 do plano.

### Conta à mão e testes primeiro
Não se aplica: a história não tem cálculo, e um workflow não se testa com `mvn test` (plano, 8.2). A verificação fica em T003 e na T016.

### Implementação
- [x] T002 [US-01] Criar o workflow exatamente como a seção 6.5 do plano: `name: Backend`; gatilhos `pull_request`, `push` em `main` e `workflow_dispatch`, sem `paths`; `concurrency` `backend-${{ github.event.pull_request.number || github.ref }}`, com cancelamento fora da `main`; `permissions` `contents: read` e `pull-requests: read`; job `changes` com `dorny/paths-filter@v3` (filtro `backend`: `backend/**` e `.github/workflows/backend.yml`); job `test` com `name: Backend (mvn test)`, `needs: changes`, o `if:` do plano, `timeout-minutes: 15`, service `postgres:16` (`cashme`/`cashme`, `POSTGRES_DB=cashme_test`, `pg_isready`), `TEST_DB_URL`, `setup-java` temurin 21 com `cache: maven`, `mvn -B test` em `backend` e upload de `backend/target/surefire-reports` em `failure()`. Comentários em português, no estilo do `ios.yml`, explicando o porquê do job `changes` (D-02) — `../.github/workflows/backend.yml`
- [x] T003 [US-01] Conferir que o YAML é válido (`ruby -ryaml -e 'YAML.load_file(ARGV[0])' ../.github/workflows/backend.yml` sem erro; `actionlint`, se estiver instalado) e que o nome do job é `Backend (mvn test)`. Não altera arquivos

**Checkpoint:** o workflow existe. Ele só roda de verdade no primeiro push, que acontece quando o usuário pedir (RP-07). ✅ Dá para entregar como MVP.

## Fase 4 — US-02: Só publicar o que passou nos testes (P1)
**Objetivo:** o README diz como ligar o Wait for CI e o check obrigatório.
**Teste independente:** passos 4 e 5 da seção 11 do plano, depois do merge.

### Implementação
- [x] T004 [US-02] Na seção "Deploy no Railway", passo 2 (`api`): acrescentar *Wait for CI* ligado em *Settings* e explicar que o deploy fica em `WAITING` até os workflows do commit terminarem e é pulado se algum falhar. Avisar que um commit que também toca `ios/` espera o `ios.yml`, e que o *Redeploy* manual é a saída. Logo depois, um parágrafo sobre o ruleset da `main`: *Require status checks to pass* → `Backend (mvn test)` com *Require branches to be up to date before merging*; mudar o nome do job quebra o check (D-01, D-02, plano seção 10) — `../README.md`

**Checkpoint:** as US-01 e US-02 estão prontas no código; falta só ligar as duas opções depois do merge.

## Fase 5 — US-03: Proteger as regras de cálculo sem cobertura (P1)
**Objetivo:** os quatro cenários C1 a C4 do plano com os valores feitos à mão.
**Teste independente:** `mvn -Dtest=CalculationRulesFlowTest test`.

### Conta à mão e testes primeiro
- [x] T005 [US-03] Conferir que os valores C1 a C4 estão na seção 8.1 do plano (já registrados no portão do plano). Não altera arquivos
- [x] T006 [US-03] Criar a classe de integração no molde do `ApiFlowTest` (`@SpringBootTest`, `@AutoConfigureMockMvc`, `@ActiveProfiles("test")`, os mesmos helpers `call` e `id`), com um `@TestConfiguration` que expõe como `@Bean @Primary` uma `MutableClock extends Clock` aninhada (`set(Instant)`, zona UTC; D-04). No `@BeforeEach`, o relógio volta a `2026-12-06T15:00:00Z` e um usuário novo é cadastrado, guardando e-mail e senha. **O `JwtDecoder` usa o mesmo `Clock`**: depois de cada `clock.set(...)` o teste faz `POST /api/auth/login` de novo para pegar um token válido. Os testes, em centavos — `src/test/java/com/cashme/CalculationRulesFlowTest.java`:
  - `diarioCortaParaBaixoEContaOCartaoNoGastoDeHoje` (C1): conta `{"name":"Corrente","type":"CHECKING","initialBalanceCents":130000}`; cartão `{"name":"Visa","limitCents":500000,"closingDay":3,"dueDay":10,"paymentAccountId":…}`; saída `3000` na conta em `2026-12-06`; saída `2000` no cartão em `2026-12-06`; `PUT /api/plans/2026-12` `{"savingsGoalCents":20000}`. `GET /api/today`: `balanceTodayCents` 127000, `endOfMonthBalanceCents` 127000, `daysRemaining` 26, `dailyAvailableCents` 4230, `spentTodayCents` 5000, `remainingTodayCents` −770.
  - `saldoInicialSoValeAPartirDaData` (C2): conta `initialBalanceCents` 50000 com `initialBalanceDate` `2026-12-01`; saída `10000` em `2026-11-30`; saída `5000` em `2026-12-01`. `GET /api/today` → `balanceTodayCents` 45000; `GET /api/accounts/{id}` → `balanceTodayCents` 45000.
  - `hojeSegueOFusoDoUsuario` (C3): `clock.set(2026-12-07T01:30:00Z)` e login. `GET /api/today` → `today` `"2026-12-06"`, `daysRemaining` 26. `PUT /api/me` `{"name":"Teste","timezone":"UTC"}`. `GET /api/today` → `today` `"2026-12-07"`, `daysRemaining` 25.
  - `rotinaDiariaEstendeOHorizonteDaRecorrencia` (C4): recorrência `{"kind":"EXPENSE","amountCents":10000,"description":"Academia","accountId":…,"frequency":"MONTHLY","startDate":"2026-12-10"}` → `generatedUntil` `"2027-12-31"`, e `GET /api/movements?recurrenceId=…` com 13 itens. `clock.set(2027-01-01T15:00:00Z)`, `RecurrenceService.extendAll()` (`@Autowired`) e login. `GET /api/recurrences/{id}` → `generatedUntil` `"2028-01-31"`; a lista tem 14 itens e `$[0].occurredOn` é `"2028-01-10"`.
- [x] T007 [US-03] Rodar `mvn -Dtest=CalculationRulesFlowTest test`. Os quatro passam. **Se algum falhar, parar e mostrar ao usuário** (spec, seção 8): o valor esperado não muda. Depois, prova do "falha antes" (RP-10, premissa da spec): trocar um valor esperado de cada teste (por exemplo, 4230 → 4231), ver o teste falhar com os dois valores na mensagem e desfazer. Não altera arquivos

### Implementação
Não se aplica: o comportamento já existe (plano, 3.1).

- [x] T008 [US-03] Rodar `mvn test` e conferir que todos passam, inclusive os testes antigos. Não altera arquivos

**Checkpoint:** a US-03 roda sozinha e os quatro cenários passam com o código atual.

## Fase 6 — US-04: Verificar as regras de código da casa (P2)
**Objetivo:** CS-03 a CS-06 viram teste, e cada regra prova que acusa o seu exemplo.
**Teste independente:** `mvn -Dtest=ArchitectureTest test`.

### Testes primeiro
- [x] T009 [P] [US-04] Criar os exemplos que quebram as regras, fora de `com.cashme` (plano, 3.5 e seção 5), cada um com um comentário de uma linha dizendo qual regra quebra — `src/test/java/archfixture/domain/entity/FixtureEntity.java` (`@jakarta.persistence.Entity`, `@Id Long id`), `src/test/java/archfixture/controller/EntityLeakingController.java` (`@RestController`, `public List<FixtureEntity> list()`), `src/test/java/archfixture/repository/BackwardsRepository.java` (campo do tipo `EntityLeakingController`), `src/test/java/archfixture/service/FloatAndClocklessService.java` (campo `double total` e `LocalDate today()` com `LocalDate.now()`)
- [x] T010 [US-04] Criar o teste com as quatro constantes `ArchRule` da seção 6.6 do plano (`CS03_LAYERS_DONT_GO_BACKWARDS`, `CS04_NO_ENTITY_IN_RESPONSE`, `CS05_NO_FLOATING_POINT_MONEY`, `CS06_NOW_ONLY_WITH_CLOCK`). Cada uma tem `.because("CS-0x: …")` em português, e a CS-05 traz um comentário `shortcut:` sobre variável local, que fica de fora. `API` = `new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("com.cashme")`; `FIXTURES` = `new ClassFileImporter().importPackages("archfixture")`. Os testes — `src/test/java/com/cashme/ArchitectureTest.java`:
  - `codigoDaApiSegueAsRegras`: as quatro constantes passam (`check(API)` sem erro).
  - `camadaParaTrasEAcusada`: `CS03….check(FIXTURES)` lança `AssertionError` contendo `"CS-03"` e `"archfixture.repository.BackwardsRepository"`.
  - `entidadeNaRespostaEAcusada`: `CS04…` → contém `"CS-04"` e `"archfixture.controller.EntityLeakingController"`.
  - `pontoFlutuanteEAcusado`: `CS05…` → contém `"CS-05"` e `"archfixture.service.FloatAndClocklessService"`.
  - `nowSemClockEAcusado`: `CS06…` → contém `"CS-06"` e `"archfixture.service.FloatAndClocklessService"`.
- [x] T011 [US-04] Rodar `mvn -Dtest=ArchitectureTest test`: tudo passa. **Se `codigoDaApiSegueAsRegras` acusar algo no código atual, parar e mostrar ao usuário** (spec, seção 8), que decide entre corrigir ou listar a exceção com o motivo (RF-09). Prova de que as regras pegam o que devem: comentar uma linha de cada exemplo, ver o teste correspondente falhar e desfazer. Não altera arquivos

### Implementação
Não se aplica: as regras são o próprio teste, e o código da API não muda.

- [x] T012 [US-04] Rodar `mvn test` e conferir que todos passam, inclusive os de integração (os exemplos em `archfixture` não podem entrar no contexto Spring nem no Hibernate). Não altera arquivos

**Checkpoint:** as quatro histórias funcionam, cada uma de forma independente.

## Fase 7 — Acabamento
- [ ] T013 [US-01] CS-01: trocar "nem CI" por: o CI do GitHub Actions (`.github/workflows/backend.yml`) roda `mvn test` em todo PR e push na `main`, e o `ArchitectureTest` verifica CS-03 a CS-06. `mvn test` continua obrigatório antes de cada commit. Subir a constitution para 2.0.1 (ajuste de texto, PATCH) e atualizar "Última alteração". Commit próprio: `constitution: CS-01 cita o CI do backend e o ArchitectureTest` — `.specify/memory/code-standards.md`, `.specify/memory/constitution.md`
- [ ] T014 [P] Em "Compilar, testar e executar", uma linha sobre o CI e o check `Backend (mvn test)`. Em "Testes", acrescentar `CalculationRulesFlowTest` (integração, relógio ajustável) e `ArchitectureTest` (ArchUnit, CS-03 a CS-06, exemplos em `src/test/java/archfixture/`) — `CLAUDE.md`
- [ ] T015 [P] Subir a versão para `0.3.0-SNAPSHOT` (MINOR: feature nova, RP-09, como na 002) — `pom.xml`
- [ ] T016 Rodar a validação manual da seção 11 do plano. Precisa de push e PR, então só acontece quando o usuário pedir (RP-07); os passos 4 e 5 dependem das duas configurações feitas pelo dono do projeto. Não altera arquivos
- [ ] T017 Conferir os critérios de aceite da spec, um por um, e mudar o Status para "Implementada" — `specs/003-ci-cd-rede-de-seguranca/spec.md`

---

## Dependências e ordem de execução

```
Preparação (T001) → US-01 (MVP) → US-02 → US-03 → US-04 → Acabamento
                     └─ US-03 e US-04 não dependem de US-01/US-02; US-04 precisa de T001
```

- US-03: conta à mão → testes → `mvn test` (sem implementação).
- US-04: exemplos → regras/testes → `mvn test` (sem implementação).
- T014 e T015 são `[P]`: arquivos diferentes.

## Rastreabilidade

| Requisito / história | Tarefas |
|----------------------|---------|
| US-01 | T002, T003, T016 (passos 1–4) |
| US-02 | T004, T016 (passo 5) |
| US-03 | T005–T008 |
| US-04 | T001, T009–T012 |
| RF-01, RF-02 | T002, T016 (passos 1 e 3) |
| RF-03 | T002 (upload do Surefire), T016 (passo 2) |
| RF-04 | T002 (`concurrency`), T016 (passo 2) |
| RF-05 | T004, T016 (passo 4) |
| RF-06 | T004, T016 (passo 5) |
| RF-07 | T006, T007 |
| RF-08 | T010, T011 |
| RF-09 | T010, T011 |
| RF-10 | T004, T013, T014 |
| RNF-01 | T002 (`timeout-minutes: 15`), T016 (passo 1) |
| RNF-02 | T002 (sem `secrets`) |
| RNF-03 | T012 (nada em `src/main/` muda; `ios.yml` intocado) |
| RNF-04 | T006 (`MutableClock`) |
