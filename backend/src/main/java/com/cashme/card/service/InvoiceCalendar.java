package com.cashme.card.service;

import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Regras de datas da fatura.
 * <ul>
 * <li>A fatura da competência M fecha no dia de fechamento de M (ou no último dia do mês, se ele for menor).</li>
 * <li>Compra feita antes do fechamento entra na fatura do mês; no dia do fechamento ou depois, na do mês seguinte.</li>
 * <li>Se o dia de vencimento é maior que o de fechamento, vence no mesmo mês; senão, no mês seguinte.</li>
 * </ul>
 */
public final class InvoiceCalendar {

    private InvoiceCalendar() {
    }

    public static YearMonth referenceMonthFor(LocalDate purchase, int closingDay) {
        YearMonth ym = YearMonth.from(purchase);
        return purchase.isBefore(closingDate(ym, closingDay)) ? ym : ym.plusMonths(1);
    }

    public static LocalDate closingDate(YearMonth ym, int closingDay) {
        return ym.atDay(Math.min(closingDay, ym.lengthOfMonth()));
    }

    public static LocalDate dueDate(YearMonth ym, int closingDay, int dueDay) {
        YearMonth dueMonth = dueDay > closingDay ? ym : ym.plusMonths(1);
        return dueMonth.atDay(Math.min(dueDay, dueMonth.lengthOfMonth()));
    }

    /** Competência da fatura que vence no mês. */
    public static YearMonth referenceMonthDueIn(YearMonth dueMonth, int closingDay, int dueDay) {
        return dueDay > closingDay ? dueMonth : dueMonth.minusMonths(1);
    }
}
