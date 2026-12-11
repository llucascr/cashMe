-- Compra feita no cartão mas cobrada no próprio dia, direto da conta de pagamento (não vai para a fatura).
-- O lançamento é uma saída comum da conta; esta coluna só guarda de qual cartão ela veio, para mostrar na coluna do cartão.
alter table movement
    add column charged_card_id uuid references credit_card (id) on delete set null;
