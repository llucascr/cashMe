package com.cashme.recurrence.dtos;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.recurrence.domain.enums.Frequency;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class RecurrenceDtos {

    private RecurrenceDtos() {
    }

    public record RecurrenceRequest(
            @NotNull MovementKind kind,
            @Positive long amountCents,
            @NotBlank @Size(max = 200) String description,
            UUID accountId,
            UUID cardId,
            UUID destinationAccountId,
            @NotNull Frequency frequency,
            @Min(1) @Max(52) Integer intervalCount,
            @NotNull LocalDate startDate,
            LocalDate endDate,
            Set<UUID> tagIds) {
    }

    public record RecurrenceResponse(UUID id, MovementKind kind, long amountCents, String description, UUID accountId,
            UUID cardId, UUID destinationAccountId, Frequency frequency, int intervalCount, LocalDate startDate,
            LocalDate endDate, LocalDate generatedUntil, boolean active, Set<UUID> tagIds,
            LocalDate nextOccurrence) {
    }
}
