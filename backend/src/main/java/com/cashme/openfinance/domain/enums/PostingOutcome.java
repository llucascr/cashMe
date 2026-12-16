package com.cashme.openfinance.domain.enums;

/** O que o lançamento automático fez com a transação do banco. */
public enum PostingOutcome {
    /** Virou um lançamento novo. */
    POSTED,
    /** Já estava lançada: foi reconhecida como um lançamento que existia. */
    MATCHED,
    /** Anterior à data de corte da conexão: nunca vira lançamento. */
    BEFORE_CUTOFF,
    /** Pendente no banco: espera o banco lançar em definitivo. */
    WAITING_BANK,
    /** A conta do banco não está ligada a uma conta ou cartão do CashMe. */
    WAITING_LINK,
    /** Estorno no cartão: o usuário decide. */
    NEEDS_ATTENTION,
    /** Pagamento de fatura do lado do cartão: o pagamento é lançado pelo lado da conta. */
    NOT_POSTABLE;

    /** Já foi tratada em definitivo: nunca volta a ser processada (RF-16). */
    public boolean isFinal() {
        return this == POSTED || this == MATCHED || this == BEFORE_CUTOFF;
    }
}
