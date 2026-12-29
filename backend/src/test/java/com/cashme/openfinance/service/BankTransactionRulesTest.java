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
    static final LocalDate HOJE = LocalDate.of(2026, 12, 16);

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
        assertThat(eligibility(tx("2026-12-05", BankTxDirection.CREDIT), true))
                .isEqualTo(PostingOutcome.BEFORE_CUTOFF);
    }

    @Test
    void noDiaDoCorteJaViraLancamento() {
        assertThat(eligibility(tx("2026-12-12", BankTxDirection.DEBIT), true)).isNull();
    }

    @Test
    void pendenteComDataAteHojeJaViraLancamento() {
        // spec 007, C1: pendente de hoje (16/12) ou de antes segue as regras de sempre
        BankTransaction hoje = tx("2026-12-16", BankTxDirection.DEBIT);
        hoje.setBankStatus(BankTxBankStatus.PENDING);
        assertThat(eligibility(hoje, true)).isNull();
        BankTransaction ontem = tx("2026-12-15", BankTxDirection.DEBIT);
        ontem.setBankStatus(BankTxBankStatus.PENDING);
        assertThat(eligibility(ontem, true)).isNull();
    }

    @Test
    void pendenteComDataFuturaEspera() {
        // spec 007, C4: Pix agendado para 18/12, hoje 16/12
        BankTransaction t = tx("2026-12-18", BankTxDirection.DEBIT);
        t.setBankStatus(BankTxBankStatus.PENDING);
        assertThat(eligibility(t, true)).isEqualTo(PostingOutcome.WAITING_BANK);
    }

    @Test
    void semLigacaoEspera() {
        // C24
        assertThat(eligibility(tx("2026-12-14", BankTxDirection.DEBIT), false))
                .isEqualTo(PostingOutcome.WAITING_LINK);
    }

    @Test
    void compraEmOutraMoedaValeOValorConvertido() {
        BigDecimal dez = new BigDecimal("10.00");
        assertThat(BankTransactionRules.inAccountCurrency(dez, new BigDecimal("52.3478"))).isEqualByComparingTo("52.35");
        assertThat(BankTransactionRules.inAccountCurrency(dez.negate(), new BigDecimal("52.30"))).isEqualByComparingTo("-52.30");
        assertThat(BankTransactionRules.inAccountCurrency(dez, null)).isEqualByComparingTo("10.00");
    }

    private static PostingOutcome eligibility(BankTransaction t, boolean linked) {
        return BankTransactionRules.eligibility(t, CORTE, linked, HOJE);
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
