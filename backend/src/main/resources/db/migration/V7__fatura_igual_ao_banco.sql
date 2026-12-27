-- Fatura igual à do banco (spec 006): faturas, limite e datas vindos da Pluggy e o total da fatura num lugar só.

-- faturas que o banco informou (GET /bills da Pluggy)
create table bank_bill (
    id               uuid primary key default gen_random_uuid(),
    bank_account_id  uuid           not null references bank_account (id) on delete cascade,
    pluggy_bill_id   varchar(64)    not null unique,
    due_date         date           not null,
    closing_date     date,
    total            numeric(15, 2) not null,
    created_at       timestamptz    not null default now(),
    updated_at       timestamptz    not null default now()
);
create index ix_bank_bill_account on bank_bill (bank_account_id, due_date);

alter table bank_account
    add column credit_limit    numeric(15, 2),
    add column available_limit numeric(15, 2),
    add column close_date      date,
    add column due_date        date,
    -- o usuário já escolheu a ligação na tela: a ligação automática não mexe mais
    add column link_decided    boolean not null default false;
update bank_account set link_decided = true where linked_account_id is not null or linked_card_id is not null;

alter table bank_transaction
    add column pluggy_bill_id varchar(64),
    -- mês previsto da fatura (AAAA-MM), que a Pluggy manda também para compras pendentes
    add column bill_forecast  varchar(7),
    add column card_ending    varchar(4),
    add column bill_payment   boolean not null default false;

alter table invoice
    -- o banco informa esta fatura: só soma o que está no banco
    add column bank_synced boolean not null default false,
    -- total da fatura fechada, como o banco informou
    add column bank_total  numeric(15, 2);

alter table credit_card
    add column bank_available_limit numeric(15, 2);

alter table movement
    -- NONE: lançado no CashMe; IN_BANK: está no banco; REMOVED: veio do banco, que depois o retirou
    add column bank_state varchar(10) not null default 'NONE' check (bank_state in ('NONE', 'IN_BANK', 'REMOVED'));
update movement m set bank_state = 'IN_BANK'
where m.card_id is not null and exists (select 1 from bank_transaction t where t.movement_id = m.id);

-- O total de cada fatura. Compra soma e estorno (INCOME no cartão) abate. Na fatura que o banco informa, só conta o que
-- está no banco, e o total que ele deu para a fatura fechada vale mais que a soma.
create view invoice_amount as
select x.invoice_id, x.items_total, coalesce(x.bank_total, x.items_total) as total
from (
    select i.id as invoice_id, i.bank_total,
           coalesce(sum(case when m.kind = 'INCOME' then -m.amount else m.amount end)
               filter (where m.bank_state = 'IN_BANK' or (m.bank_state = 'NONE' and not i.bank_synced)), 0.00) as items_total
    from invoice i
    left join movement m on m.invoice_id = i.id
    group by i.id
) x;
