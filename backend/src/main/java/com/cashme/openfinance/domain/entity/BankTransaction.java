package com.cashme.openfinance.domain.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.cashme.openfinance.domain.enums.BankTxBankStatus;
import com.cashme.openfinance.domain.enums.BankTxDirection;
import com.cashme.openfinance.domain.enums.PostingOutcome;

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

/** Transação informada pelo banco e o que o lançamento automático fez com ela. */
@Entity
@Table(name = "bank_transaction")
@Getter
@Setter
public class BankTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;
    private UUID bankAccountId;
    private String pluggyTransactionId;

    /** Dia da transação no fuso do usuário (RN-01). */
    private LocalDate occurredOn;
    private String description;

    /** Sempre positivo; a direção diz se entra ou sai. */
    @Column(precision = 15, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    private BankTxDirection direction;

    @Enumerated(EnumType.STRING)
    private BankTxBankStatus bankStatus;

    @Enumerated(EnumType.STRING)
    private PostingOutcome outcome;

    /** Lançamento criado ou reconhecido. Fica nulo se o usuário excluir o lançamento depois. */
    private UUID movementId;

    private Short installmentNumber;
    private Short totalInstallments;
    /** Data da compra original de uma parcela no cartão. */
    private LocalDate purchaseDate;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;
}
