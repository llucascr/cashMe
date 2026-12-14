package com.cashme.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Dinheiro em reais, como {@link BigDecimal} com duas casas (constitution, princípio I).
 * <p>
 * O contrato da API continua em centavos (campos {@code ...Cents}): {@link #fromCents} e {@link #toCents} são a única
 * conversão, feita nos DTOs.
 */
public final class Money {

    public static final int SCALE = 2;
    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE);
    private static final BigDecimal ONE_CENT = BigDecimal.ONE.movePointLeft(SCALE);

    private Money() {
    }

    /** Centavos do contrato da API para reais. */
    public static BigDecimal fromCents(long cents) {
        return BigDecimal.valueOf(cents, SCALE);
    }

    /** Como {@link #fromCents(long)}, mas campo opcional: nulo continua nulo. */
    public static BigDecimal fromCents(Long cents) {
        return cents == null ? null : fromCents(cents.longValue());
    }

    /** Reais para os centavos do contrato da API. Valor com mais de duas casas é erro de programação. */
    public static long toCents(BigDecimal value) {
        return value.movePointRight(SCALE).longValueExact();
    }

    /** Como {@link #toCents(BigDecimal)}, mas campo opcional: nulo continua nulo. */
    public static Long toCentsOrNull(BigDecimal value) {
        return value == null ? null : toCents(value);
    }

    /** Menor total que dá para dividir em {@code n} parcelas de pelo menos um centavo. */
    public static BigDecimal minimumFor(int n) {
        return ONE_CENT.multiply(BigDecimal.valueOf(n));
    }

    /**
     * Quanto cabe por dia, cortando para baixo no centavo, inclusive quando o valor é negativo (como o
     * {@code Math.floorDiv} em centavos). Ex.: R$ 100,00 em 3 dias = 33,33; R$ -100,00 em 3 dias = -33,34.
     */
    public static BigDecimal perDay(BigDecimal amount, int days) {
        return amount.divide(BigDecimal.valueOf(days), SCALE, RoundingMode.FLOOR);
    }

    /**
     * Divide o total em {@code n} parcelas iguais, cortando no centavo; a primeira leva os centavos que sobram.
     * Ex.: R$ 100,00 em 3 = 33,34 + 33,33 + 33,33.
     */
    public static List<BigDecimal> split(BigDecimal total, int n) {
        BigDecimal base = total.divide(BigDecimal.valueOf(n), SCALE, RoundingMode.DOWN);
        BigDecimal remainder = total.subtract(base.multiply(BigDecimal.valueOf(n)));
        List<BigDecimal> parts = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            parts.add((i == 0 ? base.add(remainder) : base).setScale(SCALE));
        }
        return parts;
    }
}
