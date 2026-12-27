package com.cashme.movement.domain.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.cashme.movement.domain.enums.BankState;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.domain.enums.MovementStatus;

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

/** Movimentação: entrada, saída ou transferência, prevista ou realizada. */
@Entity
@Table(name = "movement")
@Getter
@Setter
public class Movement {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;

    @Enumerated(EnumType.STRING)
    private MovementKind kind;

    @Enumerated(EnumType.STRING)
    private MovementStatus status;

    @Column(precision = 15, scale = 2)
    private BigDecimal amount;
    private LocalDate occurredOn;
    private String description;

    private UUID accountId;
    private UUID cardId;
    /** Cartão usado na compra (o final), se informado. */
    private UUID cardNumberId;
    private UUID invoiceId;
    private UUID destinationAccountId;
    private UUID paidInvoiceId;
    /** Cartão da compra cobrada no dia (sai da conta, não entra na fatura). */
    private UUID chargedCardId;

    /** Só muda nas compras no cartão de um banco conectado (spec 006). */
    @Enumerated(EnumType.STRING)
    private BankState bankState = BankState.NONE;

    private UUID recurrenceId;
    private LocalDate recurrenceDate;

    private UUID installmentGroupId;
    private Short installmentNumber;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "movement_tag", joinColumns = @JoinColumn(name = "movement_id"))
    @Column(name = "tag_id")
    private Set<UUID> tagIds = new HashSet<>();

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    /** Não soma na fatura: o banco a retirou, ou a fatura vem do banco ({@code bankSynced}) e ele não a informou. */
    public boolean outsideBank(boolean bankSynced) {
        return cardId != null
                && (bankState == BankState.REMOVED || bankSynced && bankState == BankState.NONE);
    }
}
