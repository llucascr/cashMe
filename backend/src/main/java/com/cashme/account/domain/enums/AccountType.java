package com.cashme.account.domain.enums;

public enum AccountType {
    CHECKING, WALLET, SAVINGS,
    /** Reserva (caixinha): fica fora do saldo projetado; guardar dinheiro é transferir para ela. */
    RESERVE
}
