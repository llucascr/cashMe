# CashMe

App de finanças pessoais que olha para frente: projeta o saldo dia a dia pelos próximos 12 meses e diz quanto ainda dá para gastar hoje (o **diário disponível**).

| Pasta | O que é |
|---|---|
| `backend/` | API em Spring Boot 4 (Java 21), PostgreSQL + Flyway, Spring Security com JWT, contrato OpenAPI. Todas as regras de cálculo ficam aqui. |
| `web/` | Front Angular 22 com as telas do Figma (Saldos, Lançamentos, Cartões, Economias e Tags), usando a API de verdade. |
| `ios/` | App SwiftUI **de teste** (iOS 17+), com cliente Swift gerado do OpenAPI e gráfico em Swift Charts. Veja `ios/README.md`. |

## Rodando local

Pré-requisitos: Java 21+, Maven, Node 22+, Docker (ou um PostgreSQL 16 local).

```bash
# 1. banco (cria cashme e cashme_test, usuário/senha cashme)
cd backend
docker compose up -d

# 2. API em http://localhost:8080 (Swagger em /swagger-ui.html)
mvn spring-boot:run

# 3. front de teste em http://localhost:4200 (proxy de /api para a 8080)
cd ../web
npm install
npm start

# 4. (opcional) dados de demonstração iguais aos do Figma: demo@cashme.dev / cashme123
node scripts/seed-demo.mjs
```

Variáveis da API: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET` (mínimo 32 caracteres; **troque em produção**), `CORS_ORIGINS`, `PORT`.

Testes: `cd backend && mvn test` (usa o banco `cashme_test`; outro endereço com `TEST_DB_URL`).

## Deploy no Railway

Três serviços num projeto do Railway: **Postgres**, **api** (`backend/Dockerfile`) e **web** (`web/Dockerfile`). A web é servida pelo Caddy, que repassa `/api/*` para a API pela rede privada do Railway: o navegador só fala com o domínio da web, então não há CORS e o Angular continua chamando `/api`. O app iOS fala direto com o domínio público da API.

1. **Projeto e banco**: crie um projeto vazio e adicione um banco PostgreSQL (*+ Create > Database > PostgreSQL*). Deixe o nome `Postgres`. As tabelas são criadas pelo Flyway quando a API sobe.
2. **api**: *+ Create > GitHub Repo* com este repositório. Em *Settings*:
   - *Root Directory*: `backend` (o Railway acha o `Dockerfile` sozinho)
   - *Watch Paths*: `/backend/**`
   - *Healthcheck Path*: `/actuator/health`
   - *Networking*: gere um domínio público (usado pelo app iOS e pelo Swagger), porta 8080
   - Deixe o serviço sempre ligado (sem *App Sleeping*): a rotina diária das 03:15 que estende as recorrências roda dentro da API.

   Variáveis (*Variables > Raw Editor*):
   ```
   PORT=8080
   DB_URL=jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}
   DB_USER=${{Postgres.PGUSER}}
   DB_PASSWORD=${{Postgres.PGPASSWORD}}
   JWT_SECRET=<valor aleatório com 32+ caracteres, ex.: openssl rand -hex 32>
   CORS_ORIGINS=https://${{web.RAILWAY_PUBLIC_DOMAIN}}
   ```
   Renomeie o serviço para `api` (as referências `${{api....}}` abaixo usam esse nome). Trocar o `JWT_SECRET` depois desloga todo mundo.
3. **web**: outro *GitHub Repo* com o mesmo repositório, renomeado para `web`. Em *Settings*:
   - *Root Directory*: `web`
   - *Watch Paths*: `/web/**`
   - *Healthcheck Path*: `/`
   - *Networking*: gere um domínio público, porta 8080

   Variáveis:
   ```
   PORT=8080
   API_URL=http://${{api.RAILWAY_PRIVATE_DOMAIN}}:8080
   ```
   O `api` em `${{api.RAILWAY_PRIVATE_DOMAIN}}` é o nome do serviço da API: se ele tiver outro nome, troque aqui (o Railway mostra a referência resolvida em *Variables*). Se `API_URL` ficar vazia ou sem host, a web não sobe e o log diz por quê; antes desta checagem o proxy repassava `/api` para si mesmo e o cadastro dava "Erro 431".
4. **iOS**: coloque o domínio público da API em `ios/CashMe/Config/Local.xcconfig` (`CASHME_API_URL = https:/$()/<api>.up.railway.app`). Como o arquivo fica fora do git, cada Mac que gera o app precisa do seu.
5. (opcional) **dados de demonstração**: `node web/scripts/seed-demo.mjs https://<api>.up.railway.app`.

Para testar as imagens localmente: `docker build -t cashme-api backend` e `docker build -t cashme-web web`, depois rode a web com `-e API_URL=http://<host da api>:8080`.

## Regras de cálculo (na API)

- **Valores em reais** (`BigDecimal` com duas casas; `numeric(15,2)` no banco) e datas sem hora (`LocalDate`). O JSON da API continua em centavos inteiros (campos `...Cents`); a conversão fica só na borda. "Hoje" é calculado no fuso do usuário.
- **Saldo(d)** = saldos iniciais das contas que não são reserva + entradas − saídas até `d`, previstas e realizadas. O saldo inicial vale no começo da data informada; lançamentos anteriores a ela não contam.
- **Cartão**: a compra não sai da conta na data. Ela entra na fatura (compra antes do dia de fechamento vai para a fatura do mês; no dia ou depois, para a do mês seguinte). A fatura não paga vira saída na conta de pagamento no vencimento. Pagar a fatura cria uma saída realizada e tira a fatura da projeção.
- **Parcelas**: o total é dividido em N parcelas mensais; os centavos que sobram ficam na primeira.
- **Recorrências** geram lançamentos previstos de verdade até o fim do 12º mês à frente. Uma rotina diária (03:15) estende o horizonte. Editar altera "esta e as próximas": os previstos de hoje em diante são regenerados; os passados e confirmados ficam.
- **Reserva** (caixinha) é uma conta fora do saldo projetado; guardar dinheiro é uma transferência para ela.
- **Diário disponível** = (saldo previsto no fim do mês + o que já saiu das contas hoje − meta de sobra) ÷ dias restantes contando hoje. Somar de volta o gasto de hoje mantém o número estável durante o dia; o quanto ainda dá para gastar hoje é o diário menos o gasto de hoje (contas e cartão).

## Endpoints principais

| Método | Caminho | Para quê |
|---|---|---|
| POST | `/api/auth/register`, `/login`, `/refresh`, `/logout` | Conta e tokens (access JWT de 15 min + refresh rotativo de 30 dias) |
| GET/PUT | `/api/me` | Perfil e fuso horário |
| CRUD | `/api/accounts` | Contas, com saldo de hoje |
| CRUD | `/api/cards`, GET `/api/cards/{id}/invoices` | Cartões e faturas |
| POST/DELETE | `/api/invoices/{id}/payment` | Pagar / desfazer pagamento de fatura |
| CRUD | `/api/movements`, GET `/api/movements/pending`, POST `/api/movements/{id}/confirm` | Lançamentos (com `installments` para parcelar) |
| DELETE | `/api/installment-groups/{id}` | Apaga todas as parcelas de uma compra |
| CRUD | `/api/recurrences` | Recorrências |
| CRUD | `/api/tags` | Etiquetas |
| GET/PUT | `/api/plans/{AAAA-MM}` | Meta de sobra do mês |
| GET | `/api/today` | Tela Hoje: diário disponível, saldos e próximos vencimentos |
| GET | `/api/projection?from&to` | Saldo dia a dia e por mês, com o primeiro dia negativo |
| GET | `/api/summary/{AAAA-MM}` | Entrou, saiu, economizado e gasto por tag |

O contrato completo fica em `/v3/api-docs` (OpenAPI 3) com a API rodando.

## Ainda não feito

- Sign in with Apple (a tabela já tem `apple_sub`); o app iOS de teste ainda usa email e senha.
- Cliente TypeScript gerado do OpenAPI e Angular Material/ECharts: o front atual é só para teste, com cliente escrito à mão e gráfico em SVG.
- Testcontainers: os testes usam um PostgreSQL local (`cashme_test`).
