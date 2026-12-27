package com.cashme.openfinance.service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.cashme.card.service.InvoiceCalendar;
import com.cashme.openfinance.domain.entity.BankTransaction;

/** Regras puras da fatura igual à do banco (spec 006): em que fatura cada transação cai e o que é pagamento. */
public final class BankInvoiceRules {

    private static final Pattern ENDING = Pattern.compile("(\\d{4})\\D*$");
    private static final Pattern PAYMENT = Pattern.compile("^(pagamento|pagto|pgto)\\b", Pattern.CASE_INSENSITIVE);

    private BankInvoiceRules() {
    }

    /**
     * Mês em que vence a fatura de uma compra feita em {@code date}. Os dias do cadastro dão o mês; o fechamento de
     * verdade daquela fatura ({@code closings}: mês do vencimento → fechamento) corrige, porque o banco antecipa ou
     * atrasa o fechamento de um mês para o outro.
     */
    public static YearMonth dueMonth(LocalDate date, int closingDay, int dueDay, Map<YearMonth, LocalDate> closings) {
        YearMonth due = YearMonth.from(InvoiceCalendar.dueDate(InvoiceCalendar.referenceMonthFor(date, closingDay),
                closingDay, dueDay));
        LocalDate closing = closings.get(due);
        if (closing != null && !date.isBefore(closing)) {
            return due.plusMonths(1);
        }
        LocalDate previous = closings.get(due.minusMonths(1));
        return previous != null && date.isBefore(previous) ? due.minusMonths(1) : due;
    }

    /**
     * Dia em que a transação conta. Alguns bancos dão a todas as parcelas a data da compra: aí a parcela n conta n − 1
     * meses depois, como nos parcelamentos do CashMe.
     */
    public static LocalDate effectiveDate(BankTransaction t) {
        Short n = t.getInstallmentNumber();
        return n != null && n > 1 && t.getOccurredOn().equals(t.getPurchaseDate()) ? t.getOccurredOn().plusMonths(n - 1)
                : t.getOccurredOn();
    }

    /** Pagamento de fatura do lado do cartão: pelo tipo da operação ou, sem ele, pela descrição. */
    public static boolean isBillPayment(boolean credit, String operationType, String description) {
        if (!credit) {
            return false;
        }
        if (operationType != null && !operationType.equals("OUTROS")) {
            return operationType.startsWith("PAGAMENTO");
        }
        return description != null && PAYMENT.matcher(description.strip()).find();
    }

    /** Os 4 últimos números do cartão, que vem mascarado, ou nulo. */
    public static String ending(String cardNumber) {
        if (cardNumber == null) {
            return null;
        }
        Matcher m = ENDING.matcher(cardNumber);
        return m.find() ? m.group(1) : null;
    }

    /** O mês AAAA-MM, ou nulo se veio em outro formato. */
    public static YearMonth month(String forecast) {
        try {
            return forecast == null || forecast.length() < 7 ? null : YearMonth.parse(forecast.substring(0, 7));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** O dia de uma data da Pluggy, que vem com ou sem hora e fuso, ou nulo. */
    public static LocalDate day(String date) {
        try {
            return date == null || date.length() < 10 ? null : LocalDate.parse(date.substring(0, 10));
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
