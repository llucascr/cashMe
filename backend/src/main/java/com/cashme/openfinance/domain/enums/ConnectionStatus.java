package com.cashme.openfinance.domain.enums;

/** Status da conexão para o usuário (vem do status do item na Pluggy). */
public enum ConnectionStatus {
    SYNCING, UPDATED, NEEDS_RECONNECT, ERROR
}
