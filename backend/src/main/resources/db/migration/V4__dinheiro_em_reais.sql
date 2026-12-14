-- Dinheiro em reais (numeric com duas casas), e não mais em centavos (spec 001-dinheiro-bigdecimal).
-- A divisão de bigint por numeric é exata; as checks e os defaults acompanham o rename.
-- "limit" é palavra reservada no SQL, por isso o limite do cartão vira limit_amount.

alter table account rename column initial_balance_cents to initial_balance;
alter table account alter column initial_balance type numeric(15, 2) using initial_balance / 100.0;

alter table account rename column goal_cents to goal;
alter table account alter column goal type numeric(15, 2) using goal / 100.0;

alter table credit_card rename column limit_cents to limit_amount;
alter table credit_card alter column limit_amount type numeric(15, 2) using limit_amount / 100.0;

alter table movement rename column amount_cents to amount;
alter table movement alter column amount type numeric(15, 2) using amount / 100.0;

alter table installment_group rename column total_amount_cents to total_amount;
alter table installment_group alter column total_amount type numeric(15, 2) using total_amount / 100.0;

alter table recurrence rename column amount_cents to amount;
alter table recurrence alter column amount type numeric(15, 2) using amount / 100.0;

alter table monthly_plan rename column savings_goal_cents to savings_goal;
alter table monthly_plan alter column savings_goal type numeric(15, 2) using savings_goal / 100.0;
