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

    /** Total da fatura; a regra (o que soma e quando vale o total do banco) está na view invoice_amount. */
    @Query(value = "select total from invoice_amount where invoice_id = ?1", nativeQuery = true)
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
              and (i.bankTotal > 0 or exists (select 1 from Movement m where m.invoiceId = i.id))
            """)
    LocalDate firstUnpaidDueDate(UUID userId);

    /** Total de cada fatura numa consulta só: [invoiceId, total, soma das contas]. */
    @Query(value = "select invoice_id, total, items_total from invoice_amount where invoice_id in (?1)", nativeQuery = true)
    List<Object[]> totalsOf(Collection<UUID> invoiceIds);

    /** Soma das faturas não pagas: é o quanto do limite está tomado. */
    @Query(value = """
            select coalesce(sum(greatest(a.total, 0)), 0.00) from invoice i join invoice_amount a on a.invoice_id = i.id
            where i.card_id = ?1 and i.status <> 'PAID'
            """, nativeQuery = true)
    BigDecimal usedLimitOf(UUID cardId);
}
