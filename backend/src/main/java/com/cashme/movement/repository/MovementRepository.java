package com.cashme.movement.repository;

import java.math.BigDecimal;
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

    List<Movement> findByInvoiceIdInOrderByOccurredOnAscCreatedAtAsc(Collection<UUID> invoiceIds);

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

    /**
     * Saídas da conta (e transferências que saem dela) com o valor exato numa faixa de datas: candidatos do Open
     * Finance para um débito na conta (RF-11).
     */
    @Query("""
            select m from Movement m
            where m.userId = ?1 and m.accountId = ?2 and m.amount = ?3 and m.occurredOn between ?4 and ?5
              and (m.kind = com.cashme.movement.domain.enums.MovementKind.EXPENSE
                   or m.kind = com.cashme.movement.domain.enums.MovementKind.TRANSFER)
            """)
    List<Movement> findOutgoingCandidates(UUID userId, UUID accountId, BigDecimal amount, LocalDate from,
            LocalDate to);

    /**
     * Entradas na conta (e transferências que chegam nela) com o valor exato numa faixa de datas: candidatos do Open
     * Finance para um crédito na conta (RF-11).
     */
    @Query("""
            select m from Movement m
            where m.userId = ?1 and m.amount = ?3 and m.occurredOn between ?4 and ?5
              and ((m.kind = com.cashme.movement.domain.enums.MovementKind.INCOME and m.accountId = ?2)
                   or (m.kind = com.cashme.movement.domain.enums.MovementKind.TRANSFER and m.destinationAccountId = ?2))
            """)
    List<Movement> findIncomingCandidates(UUID userId, UUID accountId, BigDecimal amount, LocalDate from,
            LocalDate to);

    /** Transferências de uma conta para outra com o valor exato numa faixa de datas (RF-11, RF-14). */
    @Query("""
            select m from Movement m
            where m.userId = ?1 and m.kind = com.cashme.movement.domain.enums.MovementKind.TRANSFER
              and m.accountId = ?2 and m.destinationAccountId = ?3 and m.amount = ?4
              and m.occurredOn between ?5 and ?6
            """)
    List<Movement> findTransferCandidates(UUID userId, UUID fromAccountId, UUID toAccountId, BigDecimal amount,
            LocalDate from, LocalDate to);

    /** Compras do cartão numa fatura com o valor exato (RF-11). */
    @Query("select m from Movement m where m.userId = ?1 and m.cardId = ?2 and m.invoiceId = ?3 and m.amount = ?4")
    List<Movement> findCardCandidates(UUID userId, UUID cardId, UUID invoiceId, BigDecimal amount);
}
