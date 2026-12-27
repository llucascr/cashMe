package com.cashme.movement.domain.enums;

/** O que o banco conectado diz de uma compra no cartão (spec 006). */
public enum BankState {
    /** Lançada no CashMe; o banco não a informou. */
    NONE,
    /** Está no banco. */
    IN_BANK,
    /** Veio do banco, que depois a retirou: fica guardada, mas não soma. */
    REMOVED
}
