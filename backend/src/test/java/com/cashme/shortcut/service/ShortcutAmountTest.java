package com.cashme.shortcut.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.cashme.common.BusinessException;

/** Caso C10 do plano 007. */
class ShortcutAmountTest {

    @Test
    void leOValorComoOIphoneMostra() {
        assertThat(ShortcutAmount.parse("R$ 14,90")).isEqualByComparingTo("14.90");
        assertThat(ShortcutAmount.parse("R$\u00A014,90")).isEqualByComparingTo("14.90");
        assertThat(ShortcutAmount.parse("14,90")).isEqualByComparingTo("14.90");
        assertThat(ShortcutAmount.parse("14.90")).isEqualByComparingTo("14.90");
        assertThat(ShortcutAmount.parse("R$ 1.234,56")).isEqualByComparingTo("1234.56");
        assertThat(ShortcutAmount.parse("1.234")).isEqualByComparingTo("1234.00");
        assertThat(ShortcutAmount.parse("9")).isEqualByComparingTo("9.00");
    }

    @Test
    void zeroNegativoOuIlegivelEErro() {
        assertThatThrownBy(() -> ShortcutAmount.parse("R$ 0,00")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ShortcutAmount.parse("-14,90")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ShortcutAmount.parse("catorze")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ShortcutAmount.parse("14,905")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ShortcutAmount.parse(null)).isInstanceOf(BusinessException.class);
    }
}
