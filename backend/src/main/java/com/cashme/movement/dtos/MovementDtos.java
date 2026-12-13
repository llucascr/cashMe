package com.cashme.movement.dtos;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

import com.cashme.movement.domain.entity.Movement;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.domain.enums.MovementStatus;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class MovementDtos {

    private MovementDtos() {
    }

    /**
     * Novo lançamento. Informe accountId ou cardId (só saídas). Transferência pede accountId e destinationAccountId.
     * Com installments &gt;= 2, amountCents é o total da compra e vira N parcelas mensais.
     * status vazio: DONE se a data já chegou, PLANNED se é futura.
     */
    public record MovementRequest(
            @NotNull MovementKind kind,
            MovementStatus status,
            @Positive long amountCents,
            @NotNull LocalDate occurredOn,
            @Size(max = 200) String description,
            UUID accountId,
            UUID cardId,
            UUID destinationAccountId,
            Set<UUID> tagIds,
            @Min(1) @Max(120) Integer installments,
            UUID chargedCardId) {
    }

    /** Alteração de um lançamento (uma parcela ou ocorrência só). */
    public record MovementUpdateRequest(
            @NotNull MovementStatus status,
            @Positive long amountCents,
            @NotNull LocalDate occurredOn,
            @Size(max = 200) String description,
            UUID accountId,
            UUID cardId,
            UUID destinationAccountId,
            Set<UUID> tagIds,
            UUID chargedCardId) {
    }

    /** Confirma um previsto; dá para ajustar valor e data na hora. */
    public record ConfirmRequest(@Positive Long amountCents, LocalDate occurredOn) {
    }

    public record MovementResponse(UUID id, MovementKind kind, MovementStatus status, long amountCents,
            LocalDate occurredOn, String description, UUID accountId, UUID cardId, UUID invoiceId,
            UUID destinationAccountId, UUID paidInvoiceId, UUID recurrenceId, UUID installmentGroupId,
            Short installmentNumber, Short installmentsCount, Set<UUID> tagIds, UUID chargedCardId) {

        public static MovementResponse of(Movement m, Short installmentsCount) {
            return new MovementResponse(m.getId(), m.getKind(), m.getStatus(), m.getAmountCents(), m.getOccurredOn(),
                    m.getDescription(), m.getAccountId(), m.getCardId(), m.getInvoiceId(), m.getDestinationAccountId(),
                    m.getPaidInvoiceId(), m.getRecurrenceId(), m.getInstallmentGroupId(), m.getInstallmentNumber(),
                    installmentsCount, Set.copyOf(m.getTagIds()), m.getChargedCardId());
        }
    }
}
