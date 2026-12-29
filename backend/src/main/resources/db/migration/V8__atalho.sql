-- Atalho do iPhone (spec 007-compras-na-hora): chaves pessoais e compras do Apple Pay recebidas por elas.

create table shortcut_key (
    id            uuid primary key default gen_random_uuid(),
    user_id       uuid         not null references app_user (id) on delete cascade,
    name          varchar(60)  not null,
    -- SHA-256 da chave em hexadecimal; a chave em si nunca é guardada
    key_hash      char(64)     not null unique,
    account_id    uuid references account (id) on delete cascade,
    card_id       uuid references credit_card (id) on delete cascade,
    created_at    timestamptz  not null default now(),
    last_used_at  timestamptz,
    revoked_at    timestamptz,
    constraint ck_shortcut_key_destino check (num_nonnulls(account_id, card_id) = 1)
);
create index ix_shortcut_key_user on shortcut_key (user_id);

create table shortcut_purchase (
    id           uuid primary key default gen_random_uuid(),
    key_id       uuid           not null references shortcut_key (id) on delete cascade,
    amount       numeric(15, 2) not null,
    merchant     varchar(200)   not null,
    -- o minuto em que a compra chegou: a mesma compra repetida no mesmo minuto é ignorada
    minute       timestamptz    not null,
    movement_id  uuid references movement (id) on delete set null,
    created_at   timestamptz    not null default now(),
    constraint uq_shortcut_purchase unique (key_id, amount, merchant, minute)
);
