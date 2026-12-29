package com.cashme.shortcut.service;

import java.math.BigDecimal;

import com.cashme.common.BusinessException;
import com.cashme.common.Money;

/** Lê o valor que o atalho manda: "R$ 14,90", "14,90", "14.90" ou "1.234,56" (spec 007, C10). */
public final class ShortcutAmount {

    private ShortcutAmount() {
    }

    public static BigDecimal parse(String text) {
        String s = text == null ? "" : text.replace("R$", "").replaceAll("[\\s\\u00A0]", "");
        if (s.contains(",")) {
            s = s.replace(".", "").replace(',', '.');
        } else if (s.matches("\\d{1,3}(\\.\\d{3})+")) {
            s = s.replace(".", "");
        }
        BigDecimal value;
        try {
            value = new BigDecimal(s);
        } catch (NumberFormatException e) {
            throw new BusinessException("Valor do atalho ilegível: " + text);
        }
        if (value.signum() <= 0 || value.stripTrailingZeros().scale() > Money.SCALE) {
            throw new BusinessException("Valor do atalho inválido: " + text);
        }
        return value.setScale(Money.SCALE);
    }
}
