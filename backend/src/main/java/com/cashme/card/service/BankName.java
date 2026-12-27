package com.cashme.card.service;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Compara nomes de banco sem diferenciar maiúsculas, acentos e espaços (spec 005, RF-01). */
public final class BankName {

    private static final Map<String, Pattern> KNOWN = Map.ofEntries(
            bank("Nubank", "nubank"), bank("Itaú", "itau"), bank("C6 Bank", "c6"), bank("Bradesco", "bradesco"),
            bank("Santander", "santander"), bank("Banco do Brasil", "banco do brasil|bb"), bank("Caixa", "caixa"),
            bank("Inter", "inter"), bank("Mercado Pago", "mercado pago"), bank("PicPay", "picpay"), bank("XP", "xp"));

    private static Map.Entry<String, Pattern> bank(String name, String words) {
        return Map.entry(name, Pattern.compile("\\b(" + words + ")\\b"));
    }

    private BankName() {
    }

    /** Banco citado no nome do cartão ("Cartão Físico Nubank"), ou nulo se não há nenhum ou há mais de um. */
    public static String inCardName(String name) {
        String key = key(name);
        if (key == null) {
            return null;
        }
        List<String> found = KNOWN.entrySet().stream().filter(b -> b.getValue().matcher(key).find())
                .map(Map.Entry::getKey).toList();
        return found.size() == 1 ? found.getFirst() : null;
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
