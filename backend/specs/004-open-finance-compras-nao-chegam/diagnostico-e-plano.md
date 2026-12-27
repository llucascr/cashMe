# Diagnóstico e plano: compras do banco não chegam ao CashMe

**Status:** Passos 1, 2 (só a rotina de reserva), 4 e 5 implementados. Aprovado pelo Lucas sem spec, plano e tarefas formais.
**Data:** 27/12/2026
**Reprodução:** `src/test/java/com/cashme/PluggyCompraSimulacaoTest.java`

## 1. O que foi verificado em produção (Railway, últimos 7 dias, o máximo que o plano guarda)

| Verificação | Resultado |
|---|---|
| Chamadas a `POST /api/webhooks/pluggy` | **Nenhuma.** Nem com o segredo errado (daria 401 e apareceria no log). |
| Chamadas a `/api/open-finance/*` | Nenhuma: a tela Bancos não foi aberta nesse período. |
| Log "Aviso da Pluggy ... processado" ou "Open Finance: N lançadas" | Nenhum. |
| Avisos e erros (warn/error) do Open Finance | Nenhum. |
| Linhas em `bank_transaction` (estatística do Postgres) | No máximo 2; em `movement`, 155. As compras nunca chegaram ao banco do CashMe. |

Conclusão: o problema começa antes de qualquer regra de lançamento. **A Pluggy nunca avisou o CashMe**, e o CashMe só busca as transações quando recebe um aviso. Sem o aviso, nenhuma compra entra, e o saldo não muda.

Não consegui conferir as variáveis do serviço api nem o painel da Pluggy. Itens para você conferir estão na seção 4.

## 2. A simulação

O teste sobe uma Pluggy de mentira em HTTP que responde com o JSON no formato da documentação (`/auth`, `/items/{id}`, `/accounts`, `/v2/transactions`). O `PluggyHttpClient` de verdade lê esse JSON, o aviso entra pelo webhook com o segredo e o saldo é lido pela projeção.

| Teste | Hoje | O que mostra |
|---|---|---|
| Compra no débito chega pelo aviso e baixa o saldo (1.000,00 − 45,90 = 954,10) | Passa | Com aviso e conta ligada, a compra entra. |
| Compra no cartão vira lançamento no cartão ligado | Passa | O cartão funciona. |
| Conta sem ligação: compra espera (`WAITING_LINK`) e entra ao ligar | Passa | Ligar a conta é obrigatório. |
| Sem aviso da Pluggy nenhuma compra chega | Passa | É o que acontece em produção. |
| **BUG 1:** ao registrar a conexão, as contas já aparecem para ligar | **Falha** (0 contas) | O registro não busca nada: até contas para ligar dependem do aviso. |
| **BUG 2:** compra do dia da conexão com data `00:00 UTC` entra no dia certo | **Falha** (vai para 15/12 e cai antes do corte) | Datas só com dia viram o dia anterior em Brasília. |
| **BUG 3:** uma transação com valor fora do padrão não impede as outras | **Falha** (`ArithmeticException`) | Uma transação ruim derruba a sincronização do item inteiro. |

## 3. Causas, da mais provável para a menos

1. **O webhook não está cadastrado (ou não aponta para a API).** Os avisos são cadastrados só no painel da Pluggy, um por evento. A URL tem que ser a do serviço api, `https://backend-production-46a81dee.up.railway.app/api/webhooks/pluggy`, e não a do Frontend. O header `X-Webhook-Secret` tem que ter o mesmo valor de `PLUGGY_WEBHOOK_SECRET`.
2. **O CashMe depende 100% do webhook (BUG 1).** O registro da conexão não sincroniza, e não há sincronização periódica de reserva. Qualquer falha no aviso para tudo, sem nenhum sinal na tela.
3. **A Pluggy pode não estar atualizando o item sozinha.** A atualização automática (a cada 24, 12 ou 8 h, conforme o plano) é só para aplicações de **Production**. Numa aplicação de teste (trial), depois da conexão nenhuma compra nova é lida no banco, mesmo com o webhook certo.
4. **Dia errado nas datas sem hora (BUG 2).** Compras do dia da conexão são descartadas como "antes do corte", e as outras entram um dia antes.
5. **Uma transação ruim derruba o item inteiro (BUG 3).** O aviso é tentado 5 vezes e desiste, sem nada na tela.
6. **Conta do banco sem ligação.** Mesmo com tudo certo, a compra fica esperando até a conta ser ligada na tela Bancos.

Nada se perde: a data de corte é a do dia da conexão, então, quando a sincronização voltar, as compras desde aquele dia entram, sem mexer no que já está lançado.

## 4. O que você confere (configuração, sem código)

1. No painel da Pluggy, em Webhooks: há webhooks para `item/updated`, `transactions/created`, `transactions/updated`, `transactions/deleted`, `item/error` e `item/deleted`, com a URL do serviço api e o header `X-Webhook-Secret`?
2. A aplicação da Pluggy é de Production? Se for trial, as compras novas só chegam quando o item for atualizado à mão (item 2.3 do plano).
3. No serviço api do Railway, `PLUGGY_WEBHOOK_SECRET` está preenchida com o mesmo valor do header?
4. Na tela Bancos, as contas do banco estão ligadas às contas e cartões do CashMe?

## 5. Plano de correção (código)

Cada passo faz um teste da simulação passar e segue o fluxo SDD (spec 004, plano, tarefas, testes antes do código).

| # | Mudança | Teste que passa a valer |
|---|---|---|
| 1 | **Sincronizar ao registrar a conexão.** Depois do `onSuccess` do Pluggy Connect, o `register` grava a conexão e enfileira um aviso interno de sincronização, processado em segundos pelo `WebhookProcessor`. As contas aparecem para ligar sem depender da Pluggy. | BUG 1 |
| 2 | **Sincronização de reserva.** Uma rotina `@Scheduled` (a cada 6 h) relê todas as conexões ativas. Um botão "Atualizar agora" na tela Bancos chama `PATCH /items/{id}` para a Pluggy buscar no banco de novo, respeitando o limite mensal do Open Finance. Isso cobre aviso perdido e aplicação sem atualização automática. | novo: sem aviso, a rotina traz a compra |
| 3 | **Webhook por conexão.** O connect token passa a mandar `webhookUrl` com o segredo no próprio endereço (`?secret=`), aceito além do header. O aviso deixa de depender do cadastro no painel. | novo: aviso com o segredo na URL é aceito |
| 4 | **Data sem hora.** Quando a hora é exatamente `00:00:00Z`, vale o dia da data como veio. Fora disso, continua a conversão para o fuso do usuário (RN-01). | BUG 2 |
| 5 | **Uma transação não derruba as outras.** Valor com mais de duas casas ou dado inválido fica como `NEEDS_ATTENTION` com o motivo, sem arredondar dinheiro. As demais seguem. | BUG 3 |
| 6 | **Visível na tela.** A tela Bancos mostra "última atualização há X horas" e avisa quando passar de 24 h sem aviso ou quando houver conta sem ligação com compras esperando. O webhook grava log de aviso recusado (401). | novo: alerta com 24 h sem aviso |

**Feito:** 1, 4, 5 e a rotina de reserva do 2; os três testes de erro passam. **Fica para depois:** o botão "Atualizar agora" do 2 e os avisos na tela do 6 (o desenho passa antes pelo Paper) e o 3 (webhook por conexão, desnecessário agora que o webhook está no painel).

Ordem sugerida: 1, 4 e 5 juntos (pequenos e independentes), depois 2 e 3, e por fim 6. Os itens 2 e 3 mudam o contrato com a Pluggy e precisam ser validados no sandbox com as suas credenciais.
