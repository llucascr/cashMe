package com.cashme.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.openfinance.service.MovementMatcher.Candidate;
import com.cashme.openfinance.service.MovementMatcher.Mode;
import com.cashme.openfinance.service.MovementMatcher.Target;

/** Casos C9–C11, C13, C15 e C19 da seção 8.1 do plano 002, e as bordas da janela de 3 dias. */
class MovementMatcherTest {

    static final UUID FATURA_JAN = UUID.fromString("00000000-0000-0000-0000-00000000a001");
    static final UUID FATURA_DEZ = UUID.fromString("00000000-0000-0000-0000-00000000a002");

    @Test
    void entradaIgualAManualNoMesmoDiaEReconhecida() {
        // C9
        Candidate manual = candidate(MovementKind.INCOME, "1200.00", "2026-12-14");
        assertThat(MovementMatcher.match(account(MovementKind.INCOME, "1200.00", "2026-12-14"), List.of(manual)))
                .contains(manual);
    }

    @Test
    void previstoUmDiaAntesEReconhecido() {
        // C10: Netflix prevista em 15/12, banco em 16/12
        Candidate netflix = candidate(MovementKind.EXPENSE, "55.90", "2026-12-15");
        assertThat(MovementMatcher.match(account(MovementKind.EXPENSE, "55.90", "2026-12-16"), List.of(netflix)))
                .contains(netflix);
    }

    @Test
    void valorDiferenteNaoEOMesmoLancamento() {
        // C11
        Candidate manual = candidate(MovementKind.EXPENSE, "45.00", "2026-12-14");
        assertThat(MovementMatcher.match(account(MovementKind.EXPENSE, "40.00", "2026-12-14"), List.of(manual)))
                .isEmpty();
    }

    @Test
    void tresDiasDeDistanciaAindaReconhece() {
        Candidate c = candidate(MovementKind.EXPENSE, "10.00", "2026-12-10");
        assertThat(MovementMatcher.match(account(MovementKind.EXPENSE, "10.00", "2026-12-13"), List.of(c)))
                .contains(c);
    }

    @Test
    void quatroDiasDeDistanciaNaoReconhece() {
        Candidate c = candidate(MovementKind.EXPENSE, "10.00", "2026-12-09");
        assertThat(MovementMatcher.match(account(MovementKind.EXPENSE, "10.00", "2026-12-13"), List.of(c)))
                .isEmpty();
    }

    @Test
    void tipoDiferenteNaoReconhece() {
        Candidate entrada = candidate(MovementKind.INCOME, "10.00", "2026-12-13");
        assertThat(MovementMatcher.match(account(MovementKind.EXPENSE, "10.00", "2026-12-13"), List.of(entrada)))
                .isEmpty();
    }

    @Test
    void transferenciaNoMesmoSentidoContaComoOMesmoLancamento() {
        Candidate guardado = candidate(MovementKind.TRANSFER, "500.00", "2026-12-14");
        assertThat(MovementMatcher.match(account(MovementKind.EXPENSE, "500.00", "2026-12-14"), List.of(guardado)))
                .contains(guardado);
    }

    @Test
    void desempataPelaDataMaisPerto() {
        Candidate longe = candidate(MovementKind.EXPENSE, "8.00", "2026-12-11");
        Candidate perto = candidate(MovementKind.EXPENSE, "8.00", "2026-12-14");
        assertThat(MovementMatcher.match(account(MovementKind.EXPENSE, "8.00", "2026-12-14"), List.of(longe, perto)))
                .contains(perto);
    }

    @Test
    void naMesmaDataDesempataPeloMaisAntigo() {
        Candidate novo = new Candidate(UUID.randomUUID(), MovementKind.EXPENSE, new BigDecimal("8.00"),
                LocalDate.of(2026, 12, 14), null, null, Instant.parse("2026-12-14T12:00:00Z"));
        Candidate antigo = new Candidate(UUID.randomUUID(), MovementKind.EXPENSE, new BigDecimal("8.00"),
                LocalDate.of(2026, 12, 14), null, null, Instant.parse("2026-12-14T09:00:00Z"));
        assertThat(MovementMatcher.match(account(MovementKind.EXPENSE, "8.00", "2026-12-14"), List.of(novo, antigo)))
                .contains(antigo);
    }

    @Test
    void parcelaDoCartaoReconhecidaPelaMesmaFatura() {
        // C15: 99,90 na fatura de 2027-01, datas diferentes
        Candidate parcela = new Candidate(UUID.randomUUID(), MovementKind.EXPENSE, new BigDecimal("99.90"),
                LocalDate.of(2026, 11, 13), FATURA_JAN, null, Instant.EPOCH);
        Target banco = new Target(Mode.CARD, MovementKind.EXPENSE, new BigDecimal("99.90"),
                LocalDate.of(2026, 12, 13), FATURA_JAN);
        assertThat(MovementMatcher.match(banco, List.of(parcela))).contains(parcela);
    }

    @Test
    void compraDeOutraFaturaNaoEReconhecida() {
        Candidate outra = new Candidate(UUID.randomUUID(), MovementKind.EXPENSE, new BigDecimal("99.90"),
                LocalDate.of(2026, 12, 13), FATURA_DEZ, null, Instant.EPOCH);
        Target banco = new Target(Mode.CARD, MovementKind.EXPENSE, new BigDecimal("99.90"),
                LocalDate.of(2026, 12, 13), FATURA_JAN);
        assertThat(MovementMatcher.match(banco, List.of(outra))).isEmpty();
    }

    @Test
    void pagamentoDeFaturaReconhecidoPelaFatura() {
        // C19
        Candidate pagamento = new Candidate(UUID.randomUUID(), MovementKind.EXPENSE, new BigDecimal("800.00"),
                LocalDate.of(2026, 12, 15), null, FATURA_DEZ, Instant.EPOCH);
        Target banco = new Target(Mode.INVOICE_PAYMENT, MovementKind.EXPENSE, new BigDecimal("800.00"),
                LocalDate.of(2026, 12, 15), FATURA_DEZ);
        assertThat(MovementMatcher.match(banco, List.of(pagamento))).contains(pagamento);
    }

    private static Target account(MovementKind kind, String amount, String date) {
        return new Target(Mode.ACCOUNT, kind, new BigDecimal(amount), LocalDate.parse(date), null);
    }

    private static Candidate candidate(MovementKind kind, String amount, String date) {
        return new Candidate(UUID.randomUUID(), kind, new BigDecimal(amount), LocalDate.parse(date), null, null,
                Instant.EPOCH);
    }
}
