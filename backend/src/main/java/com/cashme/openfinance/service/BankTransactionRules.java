package com.cashme.openfinance.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import com.cashme.common.Money;
import com.cashme.openfinance.domain.entity.BankTransaction;
import com.cashme.openfinance.domain.enums.BankAccountType;
import com.cashme.openfinance.domain.enums.BankTxBankStatus;
import com.cashme.openfinance.domain.enums.BankTxDirection;
import com.cashme.openfinance.domain.enums.PostingOutcome;

/**
 * Regras puras sobre as transações do banco (spec 002): data no fuso do usuário, direção, valor e se a transação pode
 * virar lançamento.
 */
public final class BankTransactionRules {

    private BankTransactionRules() {
    }

    /** Dia da transação no fuso do usuário (RN-01). Ex.: 14/12 02:30 UTC em America/Sao_Paulo = 13/12. */
    public static LocalDate localDate(Instant date, ZoneId zone) {
        return date.atZone(zone).toLocalDate();
    }

    /**
     * Direção da transação. Em conta corrente e poupança vem do tipo da Pluggy (DEBIT sai, CREDIT entra), qualquer
     * que seja o sinal do valor. No cartão, valor positivo é compra (DEBIT) e negativo é pagamento ou estorno (CREDIT).
     */
    public static BankTxDirection direction(BankAccountType type, String pluggyType, BigDecimal amount) {
        if (type == BankAccountType.CREDIT) {
            return amount.signum() < 0 ? BankTxDirection.CREDIT : BankTxDirection.DEBIT;
        }
        return "CREDIT".equalsIgnoreCase(pluggyType) ? BankTxDirection.CREDIT : BankTxDirection.DEBIT;
    }

    /** Valor sempre positivo, em reais com duas casas. Mais de duas casas é erro (não arredonda dinheiro). */
    public static BigDecimal amount(BigDecimal pluggyAmount) {
        return pluggyAmount.abs().setScale(Money.SCALE, RoundingMode.UNNECESSARY);
    }

    /**
     * Por que a transação não pode virar lançamento agora, ou {@code null} se pode. Na ordem: anterior à data de corte
     * (inclusive parcela de compra feita antes do corte), pendente no banco, conta do banco sem ligação usável e, no
     * cartão, pagamento ({@code equalsAnInvoiceTotal}) ou estorno.
     */
    public static PostingOutcome eligibility(BankTransaction t, BankAccountType type, LocalDate cutoff,
            boolean linkUsable, boolean equalsAnInvoiceTotal) {
        if (t.getOccurredOn().isBefore(cutoff)) {
            return PostingOutcome.BEFORE_CUTOFF;
        }
        boolean laterInstallment = t.getInstallmentNumber() != null && t.getInstallmentNumber() > 1;
        if (laterInstallment && t.getPurchaseDate() != null && t.getPurchaseDate().isBefore(cutoff)) {
            return PostingOutcome.BEFORE_CUTOFF;
        }
        if (t.getBankStatus() == BankTxBankStatus.PENDING) {
            return PostingOutcome.WAITING_BANK;
        }
        if (!linkUsable) {
            return PostingOutcome.WAITING_LINK;
        }
        if (type == BankAccountType.CREDIT && t.getDirection() == BankTxDirection.CREDIT) {
            return equalsAnInvoiceTotal ? PostingOutcome.NOT_POSTABLE : PostingOutcome.NEEDS_ATTENTION;
        }
        return null;
    }
}
