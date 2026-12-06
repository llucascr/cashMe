-- Campos visuais pedidos pelo design: final e cor do cartão, meta e descrição das contas.
alter table credit_card
    add column last_digits varchar(4),
    add column color       varchar(20) not null default 'VIOLET' check (color in ('VIOLET', 'GREEN', 'GRAPHITE')),
    add column virtual     boolean     not null default false;

alter table account
    add column goal_cents  bigint check (goal_cents is null or goal_cents >= 0),
    add column description varchar(120);
