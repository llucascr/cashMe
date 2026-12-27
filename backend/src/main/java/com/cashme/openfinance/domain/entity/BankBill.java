package com.cashme.openfinance.domain.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Fatura do cartão como o banco a informou (spec 006). */
@Entity
@Table(name = "bank_bill")
@Getter
@Setter
public class BankBill {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID bankAccountId;
    private String pluggyBillId;
    private LocalDate dueDate;
    /** Nem todo banco informa. */
    private LocalDate closingDate;
    @Column(precision = 15, scale = 2)
    private BigDecimal total;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;
}
