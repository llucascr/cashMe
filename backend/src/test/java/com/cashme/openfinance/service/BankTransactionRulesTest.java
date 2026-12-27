package com.cashme.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

import com.cashme.openfinance.domain.entity.BankTransaction;
import com.cashme.openfinance.domain.enums.BankAccountType;
import com.cashme.openfinance.domain.enums.BankTxBankStatus;
import com.cashme.openfinance.domain.enums.BankTxDirection;
import com.cashme.openfinance.domain.enums.PostingOutcome;

/** Casos C1–C3, C7, C17, C20, C21, C23 e C24 da seção 8.1 do plano 002. */
class BankTransactionRulesTest {

    static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
    static final LocalDate CORTE = LocalDate.of(2026, 12, 12);

    @Test
    void dataDoBancoViraODiaNoFusoDoUsuario() {
        // C1: 13/12 15:00 UTC = 12:00 em Brasília
        assertThat(BankTransactionRules.localDate(Instant.parse("2026-12-13T15:00:00Z"), SP))
                .isEqualTo(LocalDate.of(2026, 12, 13));
    }

    @Test
    void madrugadaUtcAindaEODiaAnteriorEmBrasilia() {
        // C2: 14/12 02:30 UTC = 13/12 23:30 em Brasília
        assertThat(BankTransactionRules.localDate(Instant.parse("2026-12-14T02:30:00Z"), SP))
                .isEqualTo(LocalDate.of(2026, 12, 13));
    }

    @Test
    void meiaNoiteUtcEmPontoEDataSemHoraEValeODiaComoVeio() {
        // spec 004, C1: 16/12 00:00:00 UTC é só a data 16/12 (não 15/12 21:00 em Brasília)
        assertThat(BankTransactionRules.localDate(Instant.parse("2026-12-16T00:00:00Z"), SP))
                .isEqualTo(LocalDate.of(2026, 12, 16));
        // spec 004, C2: um segundo depois já é hora de verdade: 15/12 21:00:01 em Brasília
        assertThat(BankTransactionRules.localDate(Instant.parse("2026-12-16T00:00:01Z"), SP))
                .isEqualTo(LocalDate.of(2026, 12, 15));
    }

    @Test
    void transacaoSemDataSemValorOuComMaisDeDuasCasasNaoEGravada() {
        // spec 004, C3
        Instant hoje = Instant.parse("2026-12-16T14:20:00Z");
        assertThat(BankTransactionRules.invalidReason(hoje, new BigDecimal("-45.90"))).isNull();
        assertThat(BankTransactionRules.invalidReason(hoje, new BigDecimal("-45.900"))).isNull();
        assertThat(BankTransactionRules.invalidReason(hoje, new BigDecimal("-10.555")))
                .isEqualTo("valor com mais de 2 casas decimais");
        assertThat(BankTransactionRules.invalidReason(null, BigDecimal.TEN)).isEqualTo("sem data");
        assertThat(BankTransactionRules.invalidReason(hoje, null)).isEqualTo("sem valor");
    }

    @Test
    void debitoComValorNegativoViraSaidaPositiva() {
        // C3
        BigDecimal pluggy = new BigDecimal("-152.37");
        assertThat(BankTransactionRules.direction(BankAccountType.BANK, "DEBIT", pluggy))
                .isEqualTo(BankTxDirection.DEBIT);
        assertThat(BankTransactionRules.amount(pluggy)).isEqualByComparingTo("152.37");
        assertThat(BankTransactionRules.amount(pluggy).scale()).isEqualTo(2);
    }

    @Test
    void naContaADirecaoVemDoTipoENaoDoSinal() {
        assertThat(BankTransactionRules.direction(BankAccountType.BANK, "CREDIT", new BigDecimal("2500.00")))
                .isEqualTo(BankTxDirection.CREDIT);
        assertThat(BankTransactionRules.direction(BankAccountType.BANK, "CREDIT", new BigDecimal("-2500.00")))
                .isEqualTo(BankTxDirection.CREDIT);
    }

    @Test
    void noCartaoPositivoECompraENegativoEPagamentoOuEstorno() {
        assertThat(BankTransactionRules.direction(BankAccountType.CREDIT, "DEBIT", new BigDecimal("300.00")))
                .isEqualTo(BankTxDirection.DEBIT);
        assertThat(BankTransactionRules.direction(BankAccountType.CREDIT, "CREDIT", new BigDecimal("-800.00")))
                .isEqualTo(BankTxDirection.CREDIT);
    }

    @Test
    void valorComMaisDeDuasCasasNaoEArredondado() {
        assertThatThrownBy(() -> BankTransactionRules.amount(new BigDecimal("10.005")))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void anteriorAoCorteNaoViraLancamento() {
        // C7: 05/12 com corte em 12/12
        assertThat(eligibility(tx("2026-12-05", BankTxDirection.CREDIT), BankAccountType.BANK, true, false))
                .isEqualTo(PostingOutcome.BEFORE_CUTOFF);
    }

    @Test
    void noDiaDoCorteJaViraLancamento() {
        assertThat(eligibility(tx("2026-12-12", BankTxDirection.DEBIT), BankAccountType.BANK, true, false)).isNull();
    }

    @Test
    void parcelaDeCompraFeitaAntesDoCorteNaoViraLancamento() {
        // C17: parcela 5/6 de uma compra de 10/08/2026
        BankTransaction t = tx("2026-12-13", BankTxDirection.DEBIT);
        t.setInstallmentNumber((short) 5);
        t.setTotalInstallments((short) 6);
        t.setPurchaseDate(LocalDate.of(2026, 8, 10));
        assertThat(eligibility(t, BankAccountType.CREDIT, true, false)).isEqualTo(PostingOutcome.BEFORE_CUTOFF);
    }

    @Test
    void primeiraParcelaDepoisDoCorteViraLancamento() {
        BankTransaction t = tx("2026-12-13", BankTxDirection.DEBIT);
        t.setInstallmentNumber((short) 1);
        t.setTotalInstallments((short) 4);
        t.setPurchaseDate(LocalDate.of(2026, 12, 13));
        assertThat(eligibility(t, BankAccountType.CREDIT, true, false)).isNull();
    }

    @Test
    void pendenteNoBancoEspera() {
        // C23
        BankTransaction t = tx("2026-12-14", BankTxDirection.DEBIT);
        t.setBankStatus(BankTxBankStatus.PENDING);
        assertThat(eligibility(t, BankAccountType.BANK, true, false)).isEqualTo(PostingOutcome.WAITING_BANK);
    }

    @Test
    void semLigacaoEspera() {
        // C24
        assertThat(eligibility(tx("2026-12-14", BankTxDirection.DEBIT), BankAccountType.BANK, false, false))
                .isEqualTo(PostingOutcome.WAITING_LINK);
    }

    @Test
    void pagamentoDoLadoDoCartaoNaoELancado() {
        // C20: -800,00 no cartão, igual ao total de uma fatura
        assertThat(eligibility(tx("2026-12-15", BankTxDirection.CREDIT), BankAccountType.CREDIT, true, true))
                .isEqualTo(PostingOutcome.NOT_POSTABLE);
    }

    @Test
    void estornoNoCartaoPrecisaDeAtencao() {
        // C21: -35,00 no cartão, sem fatura com esse total
        assertThat(eligibility(tx("2026-12-14", BankTxDirection.CREDIT), BankAccountType.CREDIT, true, false))
                .isEqualTo(PostingOutcome.NEEDS_ATTENTION);
    }

    private static PostingOutcome eligibility(BankTransaction t, BankAccountType type, boolean linked,
            boolean invoiceTotal) {
        return BankTransactionRules.eligibility(t, type, CORTE, linked, invoiceTotal);
    }

    private static BankTransaction tx(String date, BankTxDirection direction) {
        BankTransaction t = new BankTransaction();
        t.setOccurredOn(LocalDate.parse(date));
        t.setDirection(direction);
        t.setBankStatus(BankTxBankStatus.POSTED);
        t.setAmount(new BigDecimal("10.00"));
        return t;
    }
}
