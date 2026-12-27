# Diagnóstico e plano: fatura igual à do banco

**Status:** Implementado, em revisão. O Lucas pediu em 27/12/2026: "quero que conecte e fique 100% igual aos dados que estão vindo de lá".
**Vale mais que a spec `002-open-finance-pluggy` nos cartões:** RF-09, RF-10, RF-11, RF-12, RF-15, RF-16 e RF-19 continuam para contas e reservas.

## 1. Por que a fatura ficava diferente

| O que a Pluggy manda | O que o CashMe fazia |
|---|---|
| Compras da fatura aberta e parcelas futuras chegam **pendentes** (`PENDING`) | Esperava o banco lançar em definitivo, o que só acontece quando a fatura vence |
| Compras de antes da conexão | Ficavam de fora, mesmo na fatura ainda aberta |
| Fatura de cada compra (`billId`, `billForecastDate`) | Calculava pelo dia de fechamento digitado |
| Faturas (`GET /bills`): total, fechamento e vencimento | Não lia |
| Limite, limite livre e datas (`creditData`) | Não lia |
| Estornos | "Precisa de atenção", sem abater |
| Final do cartão da compra | Não lia |
| Compra alterada ou retirada pelo banco | Ficava como estava |
| Compra em outra moeda (`amountInAccountCurrency`) | Gravava o valor em dólar como se fosse real |

## 2. Regras

1. **O banco é a verdade na fatura ligada.** Compras pendentes, de antes da conexão, parcelas futuras e estornos entram. Um estorno é uma entrada (`INCOME`) no cartão e abate no total.
2. **Em que fatura a compra cai**, nesta ordem: a do `billId`; o mês de `billForecastDate`; a data da compra com o fechamento real informado pelo banco. A documentação não diz se `billForecastDate` é o mês do vencimento: vale como vencimento, e a diferença é corrigida pelas compras que têm os dois campos.
3. **Total:** a fatura fechada vale o `totalAmount` do banco. Se ele passa da soma das contas, a tela mostra "Ajuste do banco" (encargos ou saldo anterior). A aberta é a soma do que está no banco.
4. **Compra que só existe no CashMe** fica na fatura com "fora do banco, não soma". Nas faturas futuras ela continua somando, porque o banco ainda não as informou por inteiro. **Decisão tomada sem resposta do Lucas**, por ser reversível e não apagar nada.
5. **Reconhecimento:** mesmo valor na mesma fatura; mesma parcela com diferença de centavos; mesmo valor a até 3 dias. O valor e a fatura passam a ser os do banco; descrição e tags continuam do usuário.
6. **Nada é apagado.** O que o banco retira para de somar. O que o usuário excluiu não volta.
7. **Cadastro:** limite, limite livre, fechamento, vencimento e finais vêm do banco. Se há mais de um cartão do banco (conta `CREDIT`) na mesma fatura, os totais e limites de cada um não valem para ela toda: o total é a soma, e limite e dias ficam os do cadastro.
8. **Ligação automática** com a fatura do mesmo banco, até o usuário escolher outra na tela Bancos.
9. **Faturas de antes da conexão já pagas no banco** ficam pagas. A que nasceu da importação não gera saída (o saldo da conta já está sem o dinheiro); a que já estava em aberto no CashMe ganha o pagamento no vencimento.
10. Ao desconectar, os lançamentos ficam e o total volta a ser a soma deles.

## 3. Onde está

`V7__fatura_igual_ao_banco.sql` cria `bank_bill` e a view `invoice_amount`, o único lugar com a regra do total (usada por fatura, limite e projeção). `BankInvoiceService` faz a conferência, `BankInvoiceRules` tem as regras puras e o `SyncService` lê faturas e limites. A rotina de reserva roda também 1 minuto depois de a API subir. Campos novos no contrato: `bankSynced` e `bankAdjustmentCents` na fatura e `outsideBank` no lançamento.

## 4. Valores esperados (`BankInvoiceFlowTest`)

Hoje = data da conexão = 16/12/2026. Conta com 5.000,00. Banco fecha 02/01 e vence 09/01.

| Caso | Conta | Esperado |
|---|---|---|
| Fatura de janeiro | 120,00 − 20,00 + parcela de 50,00; feira manual de 30,00 fora | 150,00 |
| Fatura de dezembro | contas 800,00, banco 812,34 | 812,34, ajuste 12,34, paga |
| Saldo em 09/01 e 09/02 | 5.000,00 − 150,00; − 50,00 | 4.850,00; 4.800,00 |
| Dezembro já em aberto no CashMe | 5.000,00 − 812,34 | 4.187,66 |
| Banco muda 120,00 para 125,50 e retira o estorno | 125,50 + 50,00 | 175,50 |
| Desconectar | 150,00 + 30,00 | 180,00 |

## 5. Limites

- O CashMe mostra o que a Pluggy já leu do banco; uma compra feita agora aparece quando a Pluggy atualizar a conexão.
- Conferido com Pluggy simulada. Falta conferir com os dados reais de cada banco depois do deploy.
- Banco que não informa faturas (`/bills`): o total é a soma das compras.
