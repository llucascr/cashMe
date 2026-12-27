package com.cashme.card.domain.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.cashme.card.domain.enums.InvoiceStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "invoice")
@Getter
@Setter
public class Invoice {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID cardId;

    /** Competência: dia 1 do mês em que a fatura fecha. */
    private LocalDate referenceMonth;

    private LocalDate closingDate;
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    private InvoiceStatus status = InvoiceStatus.OPEN;

    /** O banco conectado informa esta fatura: só soma o que está no banco (spec 006). */
    private boolean bankSynced;
    /** Total da fatura fechada, como o banco informou. */
    @Column(precision = 15, scale = 2)
    private BigDecimal bankTotal;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    /** Status para exibir: OPEN vira CLOSED depois da data de fechamento. */
    public InvoiceStatus effectiveStatus(LocalDate today) {
        if (status == InvoiceStatus.PAID) {
            return status;
        }
        return today.isBefore(closingDate) ? InvoiceStatus.OPEN : InvoiceStatus.CLOSED;
    }
}
