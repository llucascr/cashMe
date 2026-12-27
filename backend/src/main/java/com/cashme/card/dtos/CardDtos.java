package com.cashme.card.dtos;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.common.Money;
import com.cashme.movement.dtos.MovementDtos.MovementResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public final class CardDtos {

    private CardDtos() {
    }

    /** Um cartão da fatura. Sem id, é um cartão novo. */
    public record CardNumberRequest(UUID id, @NotNull @Pattern(regexp = "\\d{4}") String lastDigits, boolean virtual) {
    }

    public record CardNumberResponse(UUID id, String lastDigits, boolean virtual) {
    }

    /**
     * Sem bank, o banco atual é mantido; vazio, é removido. Sem numbers, lastDigits e virtual valem para o primeiro
     * cartão; com numbers, a lista substitui a atual.
     */
    public record CardRequest(
            @NotBlank @Size(max = 80) String name,
            @PositiveOrZero long limitCents,
            @Min(1) @Max(31) int closingDay,
            @Min(1) @Max(31) int dueDay,
            @NotNull UUID paymentAccountId,
            boolean archived,
            @Pattern(regexp = "\\d{4}") String lastDigits,
            @Pattern(regexp = "VIOLET|GREEN|GRAPHITE") String color,
            boolean virtual,
            @Size(max = 40) String bank,
            @Size(max = 20) List<@Valid @NotNull CardNumberRequest> numbers) {

        /** Limite em reais (o contrato é em centavos). */
        public BigDecimal limitAmount() {
            return Money.fromCents(limitCents);
        }
    }

    public record CardResponse(UUID id, String name, long limitCents, long availableLimitCents, int closingDay,
            int dueDay, UUID paymentAccountId, boolean archived, String lastDigits, String color, boolean virtual,
            String bank, List<CardNumberResponse> numbers) {
    }

    /** Fatura que recebe os cartões e as compras não pagas da outra. */
    public record MergeRequest(@NotNull UUID targetCardId) {
    }

    /**
     * bankSynced: a fatura vem do banco conectado e só soma o que está nele. bankAdjustmentCents: quanto o total que o
     * banco deu passa da soma das contas (juros, encargos ou saldo anterior); zero se bate.
     */
    public record InvoiceResponse(UUID id, UUID cardId, String referenceMonth, LocalDate closingDate,
            LocalDate dueDate, InvoiceStatus status, long totalCents, UUID paymentMovementId, boolean bankSynced,
            long bankAdjustmentCents) {
    }

    /** Subtotal de um cartão numa fatura; cardNumberId e lastDigits nulos são as compras sem cartão informado. */
    public record NumberTotal(UUID cardNumberId, String lastDigits, long totalCents, int count) {
    }

    public record InvoiceDetail(InvoiceResponse invoice, List<NumberTotal> numbers, List<MovementResponse> movements) {
    }

    /** Faturas que vencem no mês; toPayCents soma as que ainda não foram pagas. */
    public record InvoiceMonthResponse(String month, long toPayCents, List<InvoiceDetail> invoices) {
    }

    /** Sem conta: usa a conta de pagamento do cartão. Sem data: hoje. */
    public record PayInvoiceRequest(UUID accountId, LocalDate paidOn) {
    }
}
