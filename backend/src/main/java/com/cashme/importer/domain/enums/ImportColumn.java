package com.cashme.importer.domain.enums;

/** Colunas da tela Saldos que a planilha pode trazer. */
public enum ImportColumn {
    /** Entrada na conta corrente. */
    INCOME,
    /** Saída da conta corrente. */
    EXPENSE,
    /** Gasto do dia, sai da carteira. */
    DAILY,
    /** Economia: positivo guarda na reserva, negativo é resgate. */
    SAVING,
    /** Compra no cartão. */
    CARD
}
