-- Fatura por banco (spec 005): credit_card passa a ser a fatura do banco, e os cartões dela ficam em card_number.
-- Nada é juntado aqui: o banco de cada cadastro ainda não é conhecido, e o usuário informa na tela.
alter table credit_card
    add column bank     varchar(40),
    -- nome normalizado (sem maiúsculas, acentos e espaços a mais), preenchido pela API
    add column bank_key varchar(40);
create unique index uq_credit_card_bank on credit_card (user_id, bank_key) where not archived;

create table card_number (
    id          uuid primary key default gen_random_uuid(),
    user_id     uuid        not null references app_user (id) on delete cascade,
    card_id     uuid        not null references credit_card (id) on delete cascade,
    position    smallint    not null default 0,
    last_digits varchar(4)  not null,
    virtual     boolean     not null default false,
    created_at  timestamptz not null default now()
);
create index ix_card_number_card on card_number (card_id);

alter table movement   add column card_number_id uuid references card_number (id) on delete set null;
alter table recurrence add column card_number_id uuid references card_number (id) on delete set null;
create index ix_movement_card_number on movement (card_number_id) where card_number_id is not null;

insert into card_number (user_id, card_id, last_digits, virtual)
select user_id, id, last_digits, virtual from credit_card where last_digits is not null;

update movement m set card_number_id = n.id from card_number n where n.card_id = m.card_id;
update recurrence r set card_number_id = n.id from card_number n where n.card_id = r.card_id;
