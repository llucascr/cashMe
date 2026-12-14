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

-- os nomes das checks geradas na V1 e na V2 ainda citam _cents
alter table account rename constraint account_goal_cents_check to account_goal_check;
alter table credit_card rename constraint credit_card_limit_cents_check to credit_card_limit_amount_check;
alter table movement rename constraint movement_amount_cents_check to movement_amount_check;
alter table installment_group rename constraint installment_group_total_amount_cents_check to installment_group_total_amount_check;
alter table recurrence rename constraint recurrence_amount_cents_check to recurrence_amount_check;
alter table monthly_plan rename constraint monthly_plan_savings_goal_cents_check to monthly_plan_savings_goal_check;
