package com.cashme.openfinance.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.cashme.movement.domain.enums.MovementKind;

/**
 * Reconhece, entre os lançamentos que já existem, o que é a mesma coisa que uma transação do banco (RF-11, D-08). O
 * que está lançado é a verdade: reconhecer não muda nada no lançamento.
 * <ul>
 * <li>conta: mesmo tipo (ou uma transferência no mesmo sentido), mesmo valor e até 3 dias de diferença, previsto ou
 * realizado;</li>
 * <li>cartão: mesmo valor e mesma fatura;</li>
 * <li>pagamento de fatura: o pagamento daquela fatura;</li>
 * <li>transferência: mesmo valor e até 3 dias (origem e destino já filtrados na busca).</li>
 * </ul>
 * Desempate: menor distância em dias, depois o lançamento mais antigo, depois o menor id.
 */
public final class MovementMatcher {

    public static final int MAX_DAYS = 3;

    private MovementMatcher() {
    }

    public enum Mode {
        ACCOUNT, CARD, INVOICE_PAYMENT, TRANSFER
    }

    /** O que a transação do banco seria como lançamento. */
    public record Target(Mode mode, MovementKind kind, BigDecimal amount, LocalDate occurredOn, UUID invoiceId) {
    }

    /** Um lançamento existente, já sem os que outra transação reconheceu. */
    public record Candidate(UUID id, MovementKind kind, BigDecimal amount, LocalDate occurredOn, UUID invoiceId,
            UUID paidInvoiceId, Instant createdAt) {
    }

    public static Optional<Candidate> match(Target target, List<Candidate> candidates) {
        return candidates.stream()
                .filter(c -> matches(target, c))
                .min(Comparator.<Candidate>comparingLong(c -> days(target, c))
                        .thenComparing(Candidate::createdAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Candidate::id));
    }

    private static boolean matches(Target t, Candidate c) {
        return switch (t.mode()) {
            case ACCOUNT -> (c.kind() == t.kind() || c.kind() == MovementKind.TRANSFER) && sameAmount(t, c)
                    && days(t, c) <= MAX_DAYS;
            case CARD -> sameAmount(t, c) && t.invoiceId() != null && t.invoiceId().equals(c.invoiceId());
            case INVOICE_PAYMENT -> t.invoiceId() != null && t.invoiceId().equals(c.paidInvoiceId());
            case TRANSFER -> c.kind() == MovementKind.TRANSFER && sameAmount(t, c) && days(t, c) <= MAX_DAYS;
        };
    }

    private static boolean sameAmount(Target t, Candidate c) {
        return c.amount().compareTo(t.amount()) == 0;
    }

    private static long days(Target t, Candidate c) {
        return Math.abs(ChronoUnit.DAYS.between(t.occurredOn(), c.occurredOn()));
    }
}
