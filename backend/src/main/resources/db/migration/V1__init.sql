-- CashMe · migration inicial (Flyway V1)
-- Valores em centavos (bigint). Datas de lançamento em date, sem hora.
-- Enums como varchar + check, para mapear direto com @Enumerated(EnumType.STRING) no JPA.

create table app_user (
    id             uuid primary key default gen_random_uuid(),
    name           varchar(120) not null,
    email          varchar(254) not null,
    password_hash  varchar(100),
    apple_sub      varchar(255),
    timezone       varchar(64)  not null default 'America/Sao_Paulo',
    currency       char(3)      not null default 'BRL',
    created_at     timestamptz  not null default now(),
    updated_at     timestamptz  not null default now(),
    constraint ck_app_user_login check (password_hash is not null or apple_sub is not null)
);
create unique index ux_app_user_email     on app_user (lower(email));
create unique index ux_app_user_apple_sub on app_user (apple_sub) where apple_sub is not null;

create table refresh_token (
    id          uuid primary key default gen_random_uuid(),
    user_id     uuid        not null references app_user (id) on delete cascade,
    token_hash  varchar(64) not null unique,
    expires_at  timestamptz not null,
    revoked_at  timestamptz,
    created_at  timestamptz not null default now()
);
create index ix_refresh_token_user on refresh_token (user_id);

create table account (
    id                     uuid primary key default gen_random_uuid(),
    user_id                uuid        not null references app_user (id) on delete cascade,
    name                   varchar(80) not null,
    type                   varchar(20) not null check (type in ('CHECKING', 'WALLET', 'SAVINGS', 'RESERVE')),
    initial_balance_cents  bigint      not null default 0,
    initial_balance_date   date        not null,
    archived               boolean     not null default false,
    created_at             timestamptz not null default now(),
    updated_at             timestamptz not null default now()
);
create index ix_account_user on account (user_id);

create table credit_card (
    id                  uuid primary key default gen_random_uuid(),
    user_id             uuid        not null references app_user (id) on delete cascade,
    name                varchar(80) not null,
    limit_cents         bigint      not null check (limit_cents >= 0),
    closing_day         smallint    not null check (closing_day between 1 and 31),
    due_day             smallint    not null check (due_day between 1 and 31),
    payment_account_id  uuid        not null references account (id),
    archived            boolean     not null default false,
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now()
);
create index ix_credit_card_user on credit_card (user_id);

create table invoice (
    id               uuid primary key default gen_random_uuid(),
    card_id          uuid        not null references credit_card (id) on delete cascade,
    reference_month  date        not null check (extract(day from reference_month) = 1),
    closing_date     date        not null,
    due_date         date        not null,
    status           varchar(10) not null default 'OPEN' check (status in ('OPEN', 'CLOSED', 'PAID')),
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    constraint uq_invoice_card_month unique (card_id, reference_month),
    constraint ck_invoice_dates check (due_date >= closing_date)
);
create index ix_invoice_due on invoice (due_date) where status <> 'PAID';

create table recurrence (
    id                      uuid primary key default gen_random_uuid(),
    user_id                 uuid         not null references app_user (id) on delete cascade,
    kind                    varchar(10)  not null check (kind in ('INCOME', 'EXPENSE', 'TRANSFER')),
    amount_cents            bigint       not null check (amount_cents > 0),
    description             varchar(200) not null,
    account_id              uuid references account (id),
    card_id                 uuid references credit_card (id),
    destination_account_id  uuid references account (id),
    frequency               varchar(10)  not null check (frequency in ('WEEKLY', 'MONTHLY', 'YEARLY')),
    interval_count          smallint     not null default 1 check (interval_count >= 1),
    start_date              date         not null,
    end_date                date,
    generated_until         date,
    active                  boolean      not null default true,
    created_at              timestamptz  not null default now(),
    updated_at              timestamptz  not null default now(),
    constraint ck_recurrence_source   check (num_nonnulls(account_id, card_id) = 1),
    constraint ck_recurrence_transfer check ((kind = 'TRANSFER') = (destination_account_id is not null)),
    constraint ck_recurrence_dates    check (end_date is null or end_date >= start_date)
);
create index ix_recurrence_user on recurrence (user_id) where active;

create table installment_group (
    id                  uuid primary key default gen_random_uuid(),
    user_id             uuid         not null references app_user (id) on delete cascade,
    description         varchar(200) not null,
    total_amount_cents  bigint       not null check (total_amount_cents > 0),
    installments_count  smallint     not null check (installments_count between 2 and 120),
    purchase_date       date         not null,
    created_at          timestamptz  not null default now()
);
create index ix_installment_group_user on installment_group (user_id);

-- "movement" = movimentação. Evita a palavra transaction, que confunde com transações do banco e do Spring.
create table movement (
    id                      uuid primary key default gen_random_uuid(),
    user_id                 uuid         not null references app_user (id) on delete cascade,
    kind                    varchar(10)  not null check (kind in ('INCOME', 'EXPENSE', 'TRANSFER')),
    status                  varchar(10)  not null check (status in ('PLANNED', 'DONE')),
    amount_cents            bigint       not null check (amount_cents > 0),
    occurred_on             date         not null,
    description             varchar(200),
    account_id              uuid references account (id),
    card_id                 uuid references credit_card (id),
    invoice_id              uuid references invoice (id),
    destination_account_id  uuid references account (id),
    paid_invoice_id         uuid references invoice (id),
    recurrence_id           uuid references recurrence (id) on delete set null,
    recurrence_date         date,
    installment_group_id    uuid references installment_group (id) on delete cascade,
    installment_number      smallint,
    created_at              timestamptz  not null default now(),
    updated_at              timestamptz  not null default now(),
    constraint ck_movement_source       check (num_nonnulls(account_id, card_id) = 1),
    constraint ck_movement_card_invoice check ((card_id is null) = (invoice_id is null)),
    constraint ck_movement_transfer     check ((kind = 'TRANSFER') = (destination_account_id is not null)),
    constraint ck_movement_transfer_acc check (kind <> 'TRANSFER' or (card_id is null and destination_account_id <> account_id)),
    constraint ck_movement_payment      check (paid_invoice_id is null or (kind = 'EXPENSE' and account_id is not null)),
    constraint ck_movement_installment  check ((installment_group_id is null) = (installment_number is null)),
    constraint ck_movement_recurrence   check (recurrence_id is null or recurrence_date is not null)
);
create index ix_movement_user_date        on movement (user_id, occurred_on);
create index ix_movement_account_date     on movement (account_id, occurred_on) where account_id is not null;
create index ix_movement_destination_date on movement (destination_account_id, occurred_on) where destination_account_id is not null;
create index ix_movement_invoice          on movement (invoice_id) where invoice_id is not null;
create index ix_movement_planned          on movement (user_id, occurred_on) where status = 'PLANNED';
create index ix_movement_installment      on movement (installment_group_id) where installment_group_id is not null;
create unique index ux_movement_recurrence_date on movement (recurrence_id, recurrence_date) where recurrence_id is not null;
create unique index ux_movement_paid_invoice    on movement (paid_invoice_id) where paid_invoice_id is not null;

create table tag (
    id          uuid primary key default gen_random_uuid(),
    user_id     uuid        not null references app_user (id) on delete cascade,
    name        varchar(40) not null,
    color       char(7)     not null default '#6B7280' check (color ~ '^#[0-9A-Fa-f]{6}$'),
    created_at  timestamptz not null default now()
);
create unique index ux_tag_user_name on tag (user_id, lower(name));

create table movement_tag (
    movement_id  uuid not null references movement (id) on delete cascade,
    tag_id       uuid not null references tag (id) on delete cascade,
    primary key (movement_id, tag_id)
);
create index ix_movement_tag_tag on movement_tag (tag_id);

create table recurrence_tag (
    recurrence_id  uuid not null references recurrence (id) on delete cascade,
    tag_id         uuid not null references tag (id) on delete cascade,
    primary key (recurrence_id, tag_id)
);

create table monthly_plan (
    id                  uuid primary key default gen_random_uuid(),
    user_id             uuid        not null references app_user (id) on delete cascade,
    reference_month     date        not null check (extract(day from reference_month) = 1),
    savings_goal_cents  bigint      not null default 0 check (savings_goal_cents >= 0),
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    constraint uq_monthly_plan_user_month unique (user_id, reference_month)
);
