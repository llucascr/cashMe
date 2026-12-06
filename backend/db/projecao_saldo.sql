-- O saldo inicial de uma conta vale no começo de initial_balance_date; lançamentos anteriores a essa data são ignorados.
-- Saldo projetado dia a dia (contas que não são reserva), de :inicio até :fim.
-- Compras no cartão não entram na data da compra: a fatura em aberto sai da conta de pagamento no vencimento.
with contas as (
    select id, initial_balance_cents, initial_balance_date
    from account
    where user_id = :'user_id' and type <> 'RESERVE' and not archived
),
fluxos as (
    -- entradas e saídas na própria conta (pagamento de fatura incluído)
    select m.occurred_on as dia,
           case m.kind when 'INCOME' then m.amount_cents else -m.amount_cents end as valor
    from movement m join contas c on c.id = m.account_id
    where m.kind in ('INCOME', 'EXPENSE') and m.occurred_on >= c.initial_balance_date
    union all
    -- transferências que saem de uma conta do saldo
    select m.occurred_on, -m.amount_cents
    from movement m join contas c on c.id = m.account_id
    where m.kind = 'TRANSFER' and m.occurred_on >= c.initial_balance_date
    union all
    -- transferências que chegam numa conta do saldo
    select m.occurred_on, m.amount_cents
    from movement m join contas c on c.id = m.destination_account_id
    where m.kind = 'TRANSFER' and m.occurred_on >= c.initial_balance_date
    union all
    -- faturas ainda não pagas viram saída no vencimento
    select i.due_date, -sum(m.amount_cents)
    from invoice i
    join credit_card cc on cc.id = i.card_id and cc.payment_account_id in (select id from contas)
    join movement m on m.invoice_id = i.id
    where i.status <> 'PAID'
      and not exists (select 1 from movement p where p.paid_invoice_id = i.id)
    group by i.id, i.due_date
),
saldo_base as (
    select coalesce(sum(initial_balance_cents), 0) as base from contas
)
select d::date as dia,
       (select base from saldo_base)
       + coalesce((select sum(valor) from fluxos f where f.dia <= d::date), 0) as saldo_cents
from generate_series(:'inicio'::date, :'fim'::date, interval '1 day') d
order by d;
