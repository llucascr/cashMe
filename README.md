# CashMe

App de finanças pessoais que olha para frente: projeta o saldo dia a dia pelos próximos 12 meses e diz quanto ainda dá para gastar hoje (o **diário disponível**).

| Pasta | O que é |
|---|---|
| `backend/` | API em Spring Boot 4 (Java 21), PostgreSQL + Flyway, Spring Security com JWT, contrato OpenAPI. Todas as regras de cálculo ficam aqui. |
| `web/` | Front Angular 22 com as telas do Figma (Saldos, Lançamentos, Faturas, Economias e Tags), usando a API de verdade. |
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
   - *Wait for CI*: ligado. O deploy fica em `WAITING` até os workflows do GitHub Actions do commit terminarem e é pulado (`SKIPPED`) se algum falhar; a versão anterior continua no ar. O Railway espera **todos** os workflows do commit: um commit que também toca `ios/` espera o `ios.yml` (macOS, até 30 min), e uma falha dele pula o deploy da API. Nesse caso, separe os commits ou use *Redeploy* no Railway.

   **CI do backend:** o `.github/workflows/backend.yml` roda `mvn test` com um PostgreSQL 16 em todo PR e push na `main` que toca `backend/`. No ruleset da `main` (*Settings > Rules*), ligue *Require status checks to pass* com o check `Backend (mvn test)` e *Require branches to be up to date before merging*: assim só entra na `main` um PR testado sobre a versão atual dela. Se o nome do job mudar no workflow, atualize o check no ruleset.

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

6. (opcional) **Open Finance pela Pluggy** (spec `backend/specs/002-open-finance-pluggy`). No serviço `api`, em *Variables*, crie:
   ```
   PLUGGY_CLIENT_ID=<client id da aplicação no painel da Pluggy>
   PLUGGY_CLIENT_SECRET=<client secret da aplicação>
   PLUGGY_WEBHOOK_SECRET=<valor aleatório, ex.: openssl rand -hex 32>
   ```
   Sem `PLUGGY_CLIENT_ID` e `PLUGGY_CLIENT_SECRET` a tela "Bancos conectados" responde "Open Finance indisponível no momento." e nada mais muda. As credenciais ficam só na API; o navegador recebe apenas o connect token de 30 minutos. Depois, no painel da Pluggy (*Applications → Webhooks*), cadastre o webhook com a URL `https://<api>.up.railway.app/api/webhooks/pluggy`, evento `all` e o header `X-Webhook-Secret` com o mesmo valor de `PLUGGY_WEBHOOK_SECRET`. `PLUGGY_INCLUDE_SANDBOX=true` mostra o banco de teste da Pluggy (Pluggy Bank, `user-ok` / `password-ok`): use só localmente.

Para testar as imagens localmente: `docker build -t cashme-api backend` e `docker build -t cashme-web web`, depois rode a web com `-e API_URL=http://<host da api>:8080`.

## Regras de cálculo (na API)

- **Valores em reais** (`BigDecimal` com duas casas; `numeric(15,2)` no banco) e datas sem hora (`LocalDate`). O JSON da API continua em centavos inteiros (campos `...Cents`); a conversão fica só na borda. "Hoje" é calculado no fuso do usuário.
- **Saldo(d)** = saldos iniciais das contas que não são reserva + entradas − saídas até `d`, previstas e realizadas. O saldo inicial vale no começo da data informada; lançamentos anteriores a ela não contam.
- **Fatura por banco**: cada banco tem uma fatura só, e todos os cartões dele (físicos e virtuais) caem nela. Limite, fechamento, vencimento e conta de pagamento são da fatura; a compra pode guardar qual cartão foi usado. Ao subir, a API reconhece o banco pelo nome dos cadastros antigos e junta os do mesmo banco e mesmo vencimento; os outros o usuário junta na tela Faturas: o que não foi pago passa para a fatura que fica, e as já pagas não mudam. Não dá para desfazer.
- **Cartão**: a compra não sai da conta na data. Ela entra na fatura (compra antes do dia de fechamento vai para a fatura do mês; no dia ou depois, para a do mês seguinte). A fatura não paga vira saída na conta de pagamento no vencimento. Pagar a fatura cria uma saída realizada e tira a fatura da projeção.
- **Parcelas**: o total é dividido em N parcelas mensais; os centavos que sobram ficam na primeira.
- **Recorrências** geram lançamentos previstos de verdade até o fim do 12º mês à frente. Uma rotina diária (03:15) estende o horizonte. Editar altera "esta e as próximas": os previstos de hoje em diante são regenerados; os passados e confirmados ficam.
- **Reserva** (caixinha) é uma conta fora do saldo projetado; guardar dinheiro é uma transferência para ela.
- **Open Finance**: cada conexão com um banco tem uma data de corte (o dia em que foi conectada). Toda transação definitiva do banco daquele dia em diante, numa conta do banco ligada a uma conta ou reserva do CashMe, vira lançamento realizado sozinha. Antes de criar, a API procura um lançamento existente que seja o mesmo (mesmo valor, mesma conta e até 3 dias de diferença); achando, só registra o vínculo e não muda nada no que já estava lançado. Débito igual ao total de uma fatura a até 5 dias do vencimento paga a fatura; débito numa conta e crédito de mesmo valor no mesmo dia numa reserva viram uma transferência.
- **Fatura igual à do banco**: a fatura ligada a um cartão do banco (automático quando é do mesmo banco) segue os dados da Pluggy: total da fatura fechada, fechamento, vencimento, limite, cartões, compras pendentes e de antes da conexão, parcelas e estornos. Compra que só existe no CashMe continua na fatura, mas não soma; nada é apagado (spec `backend/specs/006-fatura-igual-ao-banco`).
- **Diário disponível** = (saldo previsto no fim do mês + o que já saiu das contas hoje − meta de sobra) ÷ dias restantes contando hoje. Somar de volta o gasto de hoje mantém o número estável durante o dia; o quanto ainda dá para gastar hoje é o diário menos o gasto de hoje (contas e cartão).

## Endpoints principais

| Método | Caminho | Para quê |
|---|---|---|
| POST | `/api/auth/register`, `/login`, `/refresh`, `/logout` | Conta e tokens (access JWT de 15 min + refresh rotativo de 30 dias) |
| GET/PUT | `/api/me` | Perfil e fuso horário |
| CRUD | `/api/accounts` | Contas, com saldo de hoje |
| CRUD | `/api/cards`, GET `/api/cards/{id}/invoices` | Fatura de cada banco (com `bank` e a lista de cartões em `numbers`) e as faturas dela |
| GET | `/api/invoices/month?month=AAAA-MM` | Faturas que vencem no mês, com as contas, o subtotal por cartão e o total a pagar (sem mês, abre no da primeira a pagar) |
| POST | `/api/cards/{id}/merge` | Juntar esta fatura à de outro cadastro do mesmo banco |
| POST/DELETE | `/api/invoices/{id}/payment` | Pagar / desfazer pagamento de fatura |
| CRUD | `/api/movements`, GET `/api/movements/pending`, POST `/api/movements/{id}/confirm` | Lançamentos (com `installments` para parcelar) |
| DELETE | `/api/installment-groups/{id}` | Apaga todas as parcelas de uma compra |
| CRUD | `/api/recurrences` | Recorrências |
| CRUD | `/api/tags` | Etiquetas |
| GET/PUT | `/api/plans/{AAAA-MM}` | Meta de sobra do mês |
| GET | `/api/today` | Tela Hoje: diário disponível, saldos e próximos vencimentos |
| GET | `/api/projection?from&to` | Saldo dia a dia e por mês, com o primeiro dia negativo |
| GET | `/api/summary/{AAAA-MM}` | Entrou, saiu, economizado e gasto por tag |
| POST | `/api/open-finance/connect-token` | Token de 30 min para abrir o Pluggy Connect (ou reconectar) |
| POST/GET/DELETE | `/api/open-finance/connections` | Registrar, listar e desconectar bancos |
| PUT | `/api/open-finance/accounts/{id}/link` | Ligar a conta do banco a uma conta, reserva ou cartão |
| GET | `/api/open-finance/transactions?bankAccountId&outcome` | Histórico: o que o lançamento automático fez com cada transação |
| POST | `/api/webhooks/pluggy` | Avisos da Pluggy (público, protegido pelo header `X-Webhook-Secret`) |
| POST/GET/DELETE | `/api/shortcut-keys` | Chaves do atalho do iPhone (a chave aparece só ao criar) |
| POST | `/api/shortcut/purchases` | Compra do Apple Pay enviada pelo atalho (público, protegido pelo header `X-CashMe-Key`) |

O contrato completo fica em `/v3/api-docs` (OpenAPI 3) com a API rodando.

## Atalho do iPhone (compras do Apple Pay na hora)

A cada pagamento por Apple Pay, um atalho do iPhone manda o valor e a loja para o CashMe, e a saída aparece em segundos. Quando a mesma compra chega depois pela Pluggy, ela é reconhecida e não duplica (spec `007-compras-na-hora`).

1. Gere uma chave em `POST /api/shortcut-keys` com `{"name":"Nubank","accountId":"<id da conta>"}` (pelo Swagger, enquanto não há tela). Guarde o campo `key`: ele não aparece de novo.
2. No app Atalhos: **Automação › Nova automação › Transação**, escolha o cartão e marque **Executar imediatamente**.
3. Ação **Obter conteúdo de URL**: método `POST`, URL `https://<API>/api/shortcut/purchases`, cabeçalho `X-CashMe-Key` com a chave, corpo JSON com `amount` = *Valor*, `merchant` = *Comerciante* e `card` = *Cartão* (variáveis da automação).

## Ainda não feito

- Sign in with Apple (a tabela já tem `apple_sub`); o app iOS de teste ainda usa email e senha.
- Cliente TypeScript gerado do OpenAPI e Angular Material/ECharts: o front atual é só para teste, com cliente escrito à mão e gráfico em SVG.
- Testcontainers: os testes usam um PostgreSQL local (`cashme_test`).
