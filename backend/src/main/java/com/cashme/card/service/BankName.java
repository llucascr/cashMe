package com.cashme.card.service;

import java.text.Normalizer;
import java.util.Locale;

/** Compara nomes de banco sem diferenciar maiúsculas, acentos e espaços (spec 005, RF-01). */
public final class BankName {

    private BankName() {
    }

    /** Chave do banco, ou nulo se o nome está vazio. */
    public static String key(String bank) {
        if (bank == null || bank.isBlank()) {
            return null;
        }
        return Normalizer.normalize(bank.strip(), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
