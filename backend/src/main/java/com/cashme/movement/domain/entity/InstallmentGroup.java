package com.cashme.movement.domain.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "installment_group")
@Getter
@Setter
public class InstallmentGroup {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;
    private String description;
    @Column(precision = 15, scale = 2)
    private BigDecimal totalAmount;
    private short installmentsCount;
    private LocalDate purchaseDate;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
}
