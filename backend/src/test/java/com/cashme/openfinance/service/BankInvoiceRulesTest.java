package com.cashme.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.cashme.openfinance.domain.entity.BankTransaction;

/** Valores calculados à mão (seção 4 de specs/006-fatura-igual-ao-banco). */
class BankInvoiceRulesTest {

    static final Map<YearMonth, LocalDate> SEM_BANCO = Map.of();

    @Test
    void semFechamentoDoBancoValemOsDiasDoCadastro() {
        assertThat(due("2026-12-01", 2, 9, SEM_BANCO)).isEqualTo(YearMonth.of(2026, 12));
        assertThat(due("2026-12-02", 2, 9, SEM_BANCO)).isEqualTo(YearMonth.of(2027, 1));
        // fecha 28 e vence 5: a compra de 27/12 vence em janeiro
        assertThat(due("2026-12-27", 28, 5, SEM_BANCO)).isEqualTo(YearMonth.of(2027, 1));
    }

    @Test
    void oFechamentoDeVerdadeDaquelaFaturaCorrige() {
        // em dezembro o banco fechou no dia 5, e não no 2
        Map<YearMonth, LocalDate> tarde = Map.of(YearMonth.of(2026, 12), LocalDate.of(2026, 12, 5));
        assertThat(due("2026-12-04", 2, 9, tarde)).isEqualTo(YearMonth.of(2026, 12));
        assertThat(due("2026-12-05", 2, 9, tarde)).isEqualTo(YearMonth.of(2027, 1));
        // e em janeiro fechou antes, em 30/12
        Map<YearMonth, LocalDate> cedo = Map.of(YearMonth.of(2027, 1), LocalDate.of(2026, 12, 30));
        assertThat(due("2026-12-31", 2, 9, cedo)).isEqualTo(YearMonth.of(2027, 2));
        assertThat(due("2026-12-29", 2, 9, cedo)).isEqualTo(YearMonth.of(2027, 1));
    }

    @Test
    void parcelaComADataDaCompraContaNoMesDela() {
        BankTransaction t = new BankTransaction();
        t.setOccurredOn(LocalDate.of(2026, 12, 14));
        t.setPurchaseDate(LocalDate.of(2026, 12, 14));
        t.setInstallmentNumber((short) 3);
        assertThat(BankInvoiceRules.effectiveDate(t)).isEqualTo("2027-02-14");
        t.setOccurredOn(LocalDate.of(2027, 2, 1));
        assertThat(BankInvoiceRules.effectiveDate(t)).isEqualTo("2027-02-01");
    }

    @Test
    void pagamentoEEstornoNaoSeConfundem() {
        assertThat(BankInvoiceRules.isBillPayment(true, "PAGAMENTO_FATURA", null)).isTrue();
        assertThat(BankInvoiceRules.isBillPayment(true, null, "Pagamento recebido")).isTrue();
        assertThat(BankInvoiceRules.isBillPayment(true, "ESTORNO", "Pagamento Loja")).isFalse();
        assertThat(BankInvoiceRules.isBillPayment(true, null, "Estorno Loja")).isFalse();
        assertThat(BankInvoiceRules.isBillPayment(false, null, "Pagamento de boleto no crédito")).isFalse();
    }

    @Test
    void leFinalMesEDia() {
        assertThat(BankInvoiceRules.ending("5162********1111")).isEqualTo("1111");
        assertThat(BankInvoiceRules.ending("****")).isNull();
        assertThat(BankInvoiceRules.month("2027-01")).isEqualTo(YearMonth.of(2027, 1));
        assertThat(BankInvoiceRules.month("01/2027")).isNull();
        assertThat(BankInvoiceRules.day("2027-01-09T00:00:00")).isEqualTo("2027-01-09");
        assertThat(BankInvoiceRules.day("2027-01-09T00:00:00.000Z")).isEqualTo("2027-01-09");
        assertThat(BankInvoiceRules.day(null)).isNull();
    }

    private static YearMonth due(String date, int closing, int due, Map<YearMonth, LocalDate> closings) {
        return BankInvoiceRules.dueMonth(LocalDate.parse(date), closing, due, closings);
    }
}
