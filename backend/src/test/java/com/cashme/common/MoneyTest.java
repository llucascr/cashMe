package com.cashme.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void centavosViramReaisComDuasCasas() {
        assertThat(Money.fromCents(1290)).isEqualTo(new BigDecimal("12.90"));
        assertThat(Money.fromCents(-5000)).isEqualTo(new BigDecimal("-50.00"));
        assertThat(Money.fromCents(0)).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void centavosNulosContinuamNulos() {
        assertThat(Money.fromCents((Long) null)).isNull();
        assertThat(Money.fromCents(Long.valueOf(150))).isEqualTo(new BigDecimal("1.50"));
    }

    @Test
    void reaisViramCentavos() {
        assertThat(Money.toCents(new BigDecimal("12.90"))).isEqualTo(1290);
        assertThat(Money.toCents(new BigDecimal("-50.00"))).isEqualTo(-5000);
        assertThat(Money.toCents(new BigDecimal("7.5"))).isEqualTo(750);
    }

    @Test
    void zeroSemCasasDecimaisViraZeroCentavos() {
        assertThat(Money.toCents(BigDecimal.ZERO)).isZero();
    }

    @Test
    void reaisNulosViramCentavosNulos() {
        assertThat(Money.toCentsOrNull(null)).isNull();
        assertThat(Money.toCentsOrNull(new BigDecimal("3.00"))).isEqualTo(300L);
    }

    @Test
    void reaisComMaisDeDuasCasasNaoViramCentavos() {
        assertThatThrownBy(() -> Money.toCents(new BigDecimal("12.905"))).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void diarioCortaParaBaixoNoCentavo() {
        assertThat(Money.perDay(new BigDecimal("2300.00"), 26)).isEqualTo(new BigDecimal("88.46"));
        assertThat(Money.perDay(new BigDecimal("100.00"), 3)).isEqualTo(new BigDecimal("33.33"));
    }

    @Test
    void diarioNegativoTambemCortaParaBaixo() {
        // igual ao Math.floorDiv(-10000, 3) = -3334 de antes
        assertThat(Money.perDay(new BigDecimal("-100.00"), 3)).isEqualTo(new BigDecimal("-33.34"));
    }

    @Test
    void parcelasDeMilEmTresVezes() {
        assertThat(Money.split(new BigDecimal("1000.00"), 3))
                .containsExactly(new BigDecimal("333.34"), new BigDecimal("333.33"), new BigDecimal("333.33"));
    }

    @Test
    void primeiraParcelaLevaOsCentavosQueSobram() {
        assertThat(Money.split(new BigDecimal("100.00"), 3))
                .containsExactly(new BigDecimal("33.34"), new BigDecimal("33.33"), new BigDecimal("33.33"));
    }

    @Test
    void parcelasExatas() {
        assertThat(Money.split(new BigDecimal("90.00"), 3))
                .containsExactly(new BigDecimal("30.00"), new BigDecimal("30.00"), new BigDecimal("30.00"));
    }

    @Test
    void parcelasDeUmCentavo() {
        assertThat(Money.split(new BigDecimal("0.02"), 2)).containsExactly(new BigDecimal("0.01"), new BigDecimal("0.01"));
    }

    @Test
    void somaDasParcelasFechaComOTotal() {
        for (String total : List.of("1000.00", "100.00", "90.00", "0.02", "123.45", "999.99")) {
            for (int n = 2; n <= 12; n++) {
                BigDecimal t = new BigDecimal(total);
                if (t.compareTo(new BigDecimal("0.01").multiply(BigDecimal.valueOf(n))) < 0) {
                    continue;
                }
                List<BigDecimal> parts = Money.split(t, n);
                assertThat(parts).hasSize(n);
                assertThat(parts.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(t);
                assertThat(parts.getFirst()).isGreaterThanOrEqualTo(parts.getLast());
            }
        }
    }
}
