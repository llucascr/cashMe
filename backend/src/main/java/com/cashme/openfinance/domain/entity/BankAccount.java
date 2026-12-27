package com.cashme.openfinance.domain.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.cashme.openfinance.domain.enums.BankAccountType;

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

/** Conta corrente, poupança ou cartão de crédito que veio de uma conexão, e a ligação dela com o CashMe. */
@Entity
@Table(name = "bank_account")
@Getter
@Setter
public class BankAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;
    private UUID connectionId;
    private String pluggyAccountId;

    @Enumerated(EnumType.STRING)
    private BankAccountType type;
    private String subtype;
    private String name;
    private String numberEnding;

    @Column(precision = 15, scale = 2)
    private BigDecimal balance;
    private String currencyCode;

    /** Conta ou reserva do CashMe que recebe os lançamentos (contas do banco do tipo BANK). */
    private UUID linkedAccountId;
    /** Cartão do CashMe que recebe as compras (contas do banco do tipo CREDIT). */
    private UUID linkedCardId;

    /** Limite total e livre do cartão, e o fechamento e o vencimento da fatura atual, como o banco informou. */
    @Column(precision = 15, scale = 2)
    private BigDecimal creditLimit;
    @Column(precision = 15, scale = 2)
    private BigDecimal availableLimit;
    private LocalDate closeDate;
    private LocalDate dueDate;
    /** O usuário já escolheu a ligação: a automática não mexe mais. */
    private boolean linkDecided;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;
}
