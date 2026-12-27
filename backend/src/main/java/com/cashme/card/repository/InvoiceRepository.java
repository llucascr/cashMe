package com.cashme.card.repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.cashme.card.domain.entity.Invoice;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {

    Optional<Invoice> findByCardIdAndReferenceMonth(UUID cardId, LocalDate referenceMonth);

    List<Invoice> findByCardIdOrderByReferenceMonthAsc(UUID cardId);

    @Query("select i from Invoice i, CreditCard c where c.id = i.cardId and i.id = ?1 and c.userId = ?2")
    Optional<Invoice> findByIdAndUserId(UUID id, UUID userId);

    @Query("select coalesce(sum(m.amount), 0bd) from Movement m where m.invoiceId = ?1")
    BigDecimal totalOf(UUID invoiceId);

    @Query("select i from Invoice i, CreditCard c where c.id = i.cardId and c.userId = ?1 order by i.cardId, i.referenceMonth")
    List<Invoice> findAllOfUser(UUID userId);

    /** Faturas do usuário que vencem no período, em ordem de vencimento. */
    @Query("""
            select i from Invoice i, CreditCard c
            where c.id = i.cardId and c.userId = ?1 and i.dueDate between ?2 and ?3
            order by i.dueDate, c.name, i.id
            """)
    List<Invoice> findDueBetween(UUID userId, LocalDate from, LocalDate to);

    /** Vencimento mais antigo entre as faturas com compras que ainda não foram pagas; nulo se não houver. */
    @Query("""
            select min(i.dueDate) from Invoice i, CreditCard c
            where c.id = i.cardId and c.userId = ?1 and i.status <> com.cashme.card.domain.enums.InvoiceStatus.PAID
              and exists (select 1 from Movement m where m.invoiceId = i.id)
            """)
    LocalDate firstUnpaidDueDate(UUID userId);

    /** Total de cada fatura numa consulta só: [invoiceId, total]. */
    @Query("select m.invoiceId, coalesce(sum(m.amount), 0bd) from Movement m where m.invoiceId in ?1 group by m.invoiceId")
    List<Object[]> totalsOf(Collection<UUID> invoiceIds);

    /** Soma das faturas não pagas: é o quanto do limite está tomado. */
    @Query("""
            select coalesce(sum(m.amount), 0bd) from Movement m, Invoice i
            where i.id = m.invoiceId and i.cardId = ?1 and i.status <> com.cashme.card.domain.enums.InvoiceStatus.PAID
            """)
    BigDecimal usedLimitOf(UUID cardId);
}
