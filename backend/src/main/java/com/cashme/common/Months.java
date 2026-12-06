package com.cashme.common;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;

public final class Months {

    private Months() {
    }

    /** Lê uma competência no formato AAAA-MM. */
    public static YearMonth parse(String value) {
        try {
            return YearMonth.parse(value);
        } catch (DateTimeParseException e) {
            throw new BusinessException("Competência inválida, use o formato AAAA-MM: " + value);
        }
    }
}
