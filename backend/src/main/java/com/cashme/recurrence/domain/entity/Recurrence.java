package com.cashme.recurrence.domain.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.recurrence.domain.enums.Frequency;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Regra que gera lançamentos previstos (salário, aluguel, assinatura). */
@Entity
@Table(name = "recurrence")
@Getter
@Setter
public class Recurrence {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;

    @Enumerated(EnumType.STRING)
    private MovementKind kind;

    @Column(precision = 15, scale = 2)
    private BigDecimal amount;
    private String description;
    private UUID accountId;
    private UUID cardId;
    private UUID cardNumberId;
    private UUID destinationAccountId;

    @Enumerated(EnumType.STRING)
    private Frequency frequency;

    private short intervalCount = 1;
    private LocalDate startDate;
    private LocalDate endDate;

    /** Até que data os lançamentos já foram gerados. */
    private LocalDate generatedUntil;

    private boolean active = true;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "recurrence_tag", joinColumns = @JoinColumn(name = "recurrence_id"))
    @Column(name = "tag_id")
    private Set<UUID> tagIds = new HashSet<>();

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    /** Data da n-ésima ocorrência, sempre contada a partir do início para não acumular desvio no fim do mês. */
    public LocalDate occurrence(int n) {
        long step = (long) n * intervalCount;
        return switch (frequency) {
            case WEEKLY -> startDate.plusWeeks(step);
            case MONTHLY -> startDate.plusMonths(step);
            case YEARLY -> startDate.plusYears(step);
        };
    }
}
