package com.cashme.card;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {

    Optional<Invoice> findByCardIdAndReferenceMonth(UUID cardId, LocalDate referenceMonth);

    List<Invoice> findByCardIdOrderByReferenceMonthAsc(UUID cardId);

    @Query("select i from Invoice i, CreditCard c where c.id = i.cardId and i.id = ?1 and c.userId = ?2")
    Optional<Invoice> findByIdAndUserId(UUID id, UUID userId);

    @Query("select coalesce(sum(m.amountCents), 0) from Movement m where m.invoiceId = ?1")
    long totalOf(UUID invoiceId);

    /** Soma das faturas não pagas: é o quanto do limite está tomado. */
    @Query("""
            select coalesce(sum(m.amountCents), 0) from Movement m, Invoice i
            where i.id = m.invoiceId and i.cardId = ?1 and i.status <> com.cashme.card.InvoiceStatus.PAID
            """)
    long usedLimitOf(UUID cardId);
}
