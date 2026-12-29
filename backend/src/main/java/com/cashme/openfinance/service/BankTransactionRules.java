package com.cashme.openfinance.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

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

    /**
     * Dia da transação no fuso do usuário (RN-01). Ex.: 14/12 02:30 UTC em America/Sao_Paulo = 13/12. Exceção: meia-noite
     * UTC em ponto é como a Pluggy entrega uma data sem hora (comum no Open Finance), e aí vale o dia como veio. Ex.:
     * 16/12 00:00:00 UTC = 16/12, não 15/12.
     */
    public static LocalDate localDate(Instant date, ZoneId zone) {
        if (date.getEpochSecond() % 86_400 == 0 && date.getNano() == 0) {
            return LocalDate.ofInstant(date, ZoneOffset.UTC);
        }
        return date.atZone(zone).toLocalDate();
    }

    /**
     * Por que a transação da Pluggy não pode ser gravada, ou {@code null} se pode: sem data, sem valor ou com mais de duas
     * casas decimais (dinheiro não é arredondado).
     */
    public static String invalidReason(Instant date, BigDecimal amount) {
        if (date == null) {
            return "sem data";
        }
        if (amount == null) {
            return "sem valor";
        }
        if (amount.stripTrailingZeros().scale() > Money.SCALE) {
            return "valor com mais de " + Money.SCALE + " casas decimais";
        }
        return null;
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

    /** Valor em reais: o convertido, se a compra foi em outra moeda. A conversão pode vir com mais casas e é arredondada. */
    public static BigDecimal inAccountCurrency(BigDecimal amount, BigDecimal converted) {
        if (amount == null || converted == null || converted.signum() == 0) {
            return amount;
        }
        BigDecimal value = converted.abs().setScale(Money.SCALE, RoundingMode.HALF_EVEN);
        return amount.signum() < 0 ? value.negate() : value;
    }

    /**
     * Por que a transação de uma conta não pode virar lançamento agora, ou {@code null} se pode. Na ordem: anterior à
     * data de corte, pendente no banco com data futura (Pix agendado) e conta do banco sem ligação usável. A pendente
     * com data até hoje já vira lançamento (spec 007, D-01): o saldo do banco já a descontou. No cartão vale a fatura
     * do banco inteira.
     */
    public static PostingOutcome eligibility(BankTransaction t, LocalDate cutoff, boolean linkUsable, LocalDate today) {
        if (t.getOccurredOn().isBefore(cutoff)) {
            return PostingOutcome.BEFORE_CUTOFF;
        }
        if (t.getBankStatus() == BankTxBankStatus.PENDING && t.getOccurredOn().isAfter(today)) {
            return PostingOutcome.WAITING_BANK;
        }
        return linkUsable ? null : PostingOutcome.WAITING_LINK;
    }
}
