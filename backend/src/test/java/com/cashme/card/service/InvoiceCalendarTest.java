package com.cashme.card.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;

import org.junit.jupiter.api.Test;

class InvoiceCalendarTest {

    @Test
    void compraAntesDoFechamentoEntraNaFaturaDoMes() {
        assertThat(InvoiceCalendar.referenceMonthFor(LocalDate.of(2026, 12, 2), 3)).isEqualTo(YearMonth.of(2026, 12));
    }

    @Test
    void compraNoDiaDoFechamentoVaiParaOMesSeguinte() {
        assertThat(InvoiceCalendar.referenceMonthFor(LocalDate.of(2026, 12, 3), 3)).isEqualTo(YearMonth.of(2027, 1));
    }

    @Test
    void vencimentoAntesDoFechamentoCaiNoMesSeguinte() {
        assertThat(InvoiceCalendar.dueDate(YearMonth.of(2026, 12), 25, 5)).isEqualTo(LocalDate.of(2027, 1, 5));
        assertThat(InvoiceCalendar.dueDate(YearMonth.of(2026, 12), 3, 10)).isEqualTo(LocalDate.of(2026, 12, 10));
    }

    @Test
    void diaDeFechamentoMaiorQueOMesUsaOUltimoDia() {
        assertThat(InvoiceCalendar.closingDate(YearMonth.of(2027, 2), 31)).isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(InvoiceCalendar.referenceMonthFor(LocalDate.of(2027, 2, 28), 31)).isEqualTo(YearMonth.of(2027, 3));
    }
}
