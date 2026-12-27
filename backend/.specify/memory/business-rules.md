# Regras de negócio

> Regras que valem para o negócio inteiro, independentemente de tecnologia, e o glossário do domínio.
> Uma regra exclusiva de uma feature fica no `spec.md` daquela feature. Quando passa a valer para várias, ela "sobe" para este arquivo e a spec passa a citá-la (`atende RN-xx`).
> As regras RN-01 a RN-08 vêm da seção "Regras de cálculo" do `README.md` da raiz. Se uma feature muda alguma delas, este arquivo e o README mudam juntos.

## Glossário

- **Conta:** onde o dinheiro está (corrente, carteira…). Tem um saldo inicial que vale a partir de uma data.
- **Reserva (caixinha):** conta que fica fora do saldo projetado.
- **Lançamento:** entrada, saída ou transferência numa data. É **previsto** (ainda vai acontecer) ou **realizado** (confirmado).
- **Fatura do banco:** uma por banco para cada usuário; tem limite, dia de fechamento, dia de vencimento e conta de pagamento. No código é o `credit_card`.
- **Cartão:** físico ou virtual, identificado pelos 4 últimos números; cai na fatura do banco dele. Nas regras abaixo, fechamento, vencimento e fatura do cartão são os da fatura do banco.
- **Fatura:** soma das compras de todos os cartões de um banco numa competência; vira saída na conta de pagamento no vencimento.
- **Competência:** o mês (AAAA-MM) a que um valor pertence, como o mês de uma fatura.
- **Parcelamento:** compra dividida em N parcelas mensais.
- **Recorrência:** regra que gera lançamentos previstos todo mês.
- **Saldo projetado:** o saldo previsto em cada dia dos próximos 12 meses.
- **Meta de sobra:** quanto o usuário quer que sobre no fim do mês.
- **Diário disponível:** quanto dá para gastar por dia até o fim do mês sem passar da meta de sobra.
- **Hoje:** a data atual no fuso do usuário.

## Regras

- **RN-01:** Todo valor é em reais, com duas casas decimais; as datas de negócio não têm hora; "hoje" é calculado no fuso do usuário.
- **RN-02:** Saldo(d) = saldos iniciais das contas que não são reserva + entradas − saídas até `d`, previstas e realizadas. O saldo inicial vale no começo da data informada; lançamentos anteriores a ela não contam.
- **RN-03:** Uma compra no cartão não sai da conta na data: entra na fatura. Compra antes do dia de fechamento vai para a fatura do mês; no dia do fechamento ou depois, para a do mês seguinte.
- **RN-04:** A fatura não paga vira saída na conta de pagamento no vencimento. Pagar a fatura cria uma saída realizada e tira a fatura da projeção.
- **RN-05:** Num parcelamento, o total é dividido em N parcelas mensais, e os centavos que sobram ficam na primeira parcela.
- **RN-06:** Recorrências geram lançamentos previstos até o fim do 12º mês à frente, e o horizonte é estendido todo dia. Editar uma recorrência altera "esta e as próximas": os previstos de hoje em diante são regenerados; os passados e os confirmados ficam.
- **RN-07:** A reserva fica fora do saldo projetado; guardar dinheiro é uma transferência para ela.
- **RN-08:** Diário disponível = (saldo previsto no fim do mês + o que já saiu das contas hoje − meta de sobra) ÷ dias restantes contando hoje, arredondado para baixo no centavo. O quanto ainda dá para gastar hoje é o diário menos o gasto de hoje (contas e cartão).
- **RN-11:** Na fatura ligada a um banco conectado, o banco é a verdade: total, datas, limite e compras são os dele, e o que só existe no CashMe não soma nem é apagado. Estorno abate no total. (spec `006-fatura-igual-ao-banco`)
- **RN-09:** [Ex.: Um lançamento realizado não volta a ser previsto; desfazer é excluir e lançar de novo.]
- **RN-10:** [Ex.: O usuário pode excluir a própria conta e todos os dados (LGPD).]
