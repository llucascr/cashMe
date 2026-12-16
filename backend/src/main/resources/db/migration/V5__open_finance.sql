-- Open Finance pela Pluggy (spec 002-open-finance-pluggy).
-- Conexões (items da Pluggy), contas do banco, transações do banco e a fila dos avisos (webhooks).

create table bank_connection (
    id                   uuid primary key default gen_random_uuid(),
    user_id              uuid          not null references app_user (id) on delete cascade,
    pluggy_item_id       varchar(64)   not null unique,
    connector_name       varchar(120),
    connector_image_url  varchar(300),
    status               varchar(20)   not null check (status in ('SYNCING', 'UPDATED', 'NEEDS_RECONNECT', 'ERROR')),
    status_message       varchar(300),
    -- só transações deste dia em diante viram lançamento
    cutoff_date          date          not null,
    last_synced_at       timestamptz,
    created_at           timestamptz   not null default now(),
    updated_at           timestamptz   not null default now()
);
create index ix_bank_connection_user on bank_connection (user_id);

create table bank_account (
    id                 uuid primary key default gen_random_uuid(),
    user_id            uuid          not null references app_user (id) on delete cascade,
    connection_id      uuid          not null references bank_connection (id) on delete cascade,
    pluggy_account_id  varchar(64)   not null unique,
    type               varchar(10)   not null check (type in ('BANK', 'CREDIT')),
    subtype            varchar(40),
    name               varchar(120),
    number_ending      varchar(8),
    balance            numeric(15, 2),
    currency_code      varchar(3),
    linked_account_id  uuid references account (id) on delete set null,
    linked_card_id     uuid references credit_card (id) on delete set null,
    created_at         timestamptz   not null default now(),
    updated_at         timestamptz   not null default now(),
    constraint ck_bank_account_link check (num_nonnulls(linked_account_id, linked_card_id) <= 1)
);
create index ix_bank_account_connection on bank_account (connection_id);

create table bank_transaction (
    id                     uuid primary key default gen_random_uuid(),
    user_id                uuid           not null references app_user (id) on delete cascade,
    bank_account_id        uuid           not null references bank_account (id) on delete cascade,
    pluggy_transaction_id  varchar(64)    not null unique,
    occurred_on            date           not null,
    description            varchar(200),
    amount                 numeric(15, 2) not null check (amount >= 0),
    direction              varchar(6)     not null check (direction in ('CREDIT', 'DEBIT')),
    bank_status            varchar(10)    not null check (bank_status in ('PENDING', 'POSTED')),
    outcome                varchar(20)    check (outcome in ('POSTED', 'MATCHED', 'BEFORE_CUTOFF', 'WAITING_BANK',
                                                            'WAITING_LINK', 'NEEDS_ATTENTION', 'NOT_POSTABLE')),
    movement_id            uuid references movement (id) on delete set null,
    installment_number     smallint,
    total_installments     smallint,
    purchase_date          date,
    created_at             timestamptz    not null default now(),
    updated_at             timestamptz    not null default now()
);
create index ix_bank_transaction_account on bank_transaction (bank_account_id, outcome);
-- um lançamento é reconhecido por no máximo uma transação de cada lado (a transferência tem os dois lados)
create unique index ux_bank_transaction_movement on bank_transaction (movement_id, direction) where movement_id is not null;

create table pluggy_webhook_event (
    id            uuid primary key default gen_random_uuid(),
    event_id      varchar(100)  not null unique,
    event         varchar(60)   not null,
    item_id       varchar(64),
    payload       text          not null,
    status        varchar(10)   not null check (status in ('PENDING', 'DONE', 'FAILED')),
    attempts      int           not null default 0,
    last_error    varchar(500),
    received_at   timestamptz   not null,
    processed_at  timestamptz
);
create index ix_pluggy_webhook_event_status on pluggy_webhook_event (status, received_at);
