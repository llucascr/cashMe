package com.cashme.movement.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import com.cashme.movement.domain.entity.Movement;

public interface MovementRepository extends JpaRepository<Movement, UUID>, JpaSpecificationExecutor<Movement> {

    Optional<Movement> findByIdAndUserId(UUID id, UUID userId);

    List<Movement> findByInvoiceIdOrderByOccurredOnAsc(UUID invoiceId);

    Optional<Movement> findByPaidInvoiceId(UUID invoiceId);

    /** Pagamento de cada fatura paga numa consulta só: [paidInvoiceId, movementId]. */
    @Query("select m.paidInvoiceId, m.id from Movement m where m.paidInvoiceId in ?1")
    List<Object[]> paymentIdsOf(Collection<UUID> invoiceIds);

    List<Movement> findByInstallmentGroupIdOrderByInstallmentNumberAsc(UUID groupId);

    boolean existsByRecurrenceIdAndRecurrenceDate(UUID recurrenceId, LocalDate recurrenceDate);

    @Query("""
            select m from Movement m
            where m.recurrenceId = ?1 and m.status = com.cashme.movement.domain.enums.MovementStatus.PLANNED and m.recurrenceDate >= ?2
            """)
    List<Movement> findPlannedOfRecurrenceFrom(UUID recurrenceId, LocalDate from);

    @Query("""
            select m from Movement m
            where m.userId = ?1 and m.status = com.cashme.movement.domain.enums.MovementStatus.PLANNED and m.occurredOn <= ?2
            order by m.occurredOn, m.createdAt
            """)
    List<Movement> findPending(UUID userId, LocalDate today);

    @Query("""
            select m from Movement m
            where m.userId = ?1 and m.status = com.cashme.movement.domain.enums.MovementStatus.PLANNED
              and m.occurredOn > ?2 and m.occurredOn <= ?3 and m.cardId is null
            order by m.occurredOn, m.createdAt
            """)
    List<Movement> findUpcoming(UUID userId, LocalDate after, LocalDate until);

    boolean existsByAccountIdOrDestinationAccountId(UUID accountId, UUID destinationAccountId);
}
