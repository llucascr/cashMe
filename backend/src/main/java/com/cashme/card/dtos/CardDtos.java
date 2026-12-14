package com.cashme.card.dtos;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.common.Money;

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

    public record CardRequest(
            @NotBlank @Size(max = 80) String name,
            @PositiveOrZero long limitCents,
            @Min(1) @Max(31) int closingDay,
            @Min(1) @Max(31) int dueDay,
            @NotNull UUID paymentAccountId,
            boolean archived,
            @Pattern(regexp = "\\d{4}") String lastDigits,
            @Pattern(regexp = "VIOLET|GREEN|GRAPHITE") String color,
            boolean virtual) {

        /** Limite em reais (o contrato é em centavos). */
        public BigDecimal limitAmount() {
            return Money.fromCents(limitCents);
        }
    }

    public record CardResponse(UUID id, String name, long limitCents, long availableLimitCents, int closingDay,
            int dueDay, UUID paymentAccountId, boolean archived, String lastDigits, String color, boolean virtual) {
    }

    public record InvoiceResponse(UUID id, UUID cardId, String referenceMonth, LocalDate closingDate,
            LocalDate dueDate, InvoiceStatus status, long totalCents, UUID paymentMovementId) {
    }

    /** Sem conta: usa a conta de pagamento do cartão. Sem data: hoje. */
    public record PayInvoiceRequest(UUID accountId, LocalDate paidOn) {
    }
}
