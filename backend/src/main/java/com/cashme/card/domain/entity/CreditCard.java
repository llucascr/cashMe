package com.cashme.card.domain.entity;

import java.math.BigDecimal;
import java.time.Instant;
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

/** A fatura de um banco: limite, fechamento, vencimento e conta de pagamento valem para todos os cartões dela. */
@Entity
@Table(name = "credit_card")
@Getter
@Setter
public class CreditCard {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;
    private String name;
    /** Nome do banco; nulo nos cadastros antigos até o usuário informar. */
    private String bank;
    /** {@code bank} normalizado: só existe uma fatura ativa por banco (spec 005, RF-01). */
    private String bankKey;
    @Column(precision = 15, scale = 2)
    private BigDecimal limitAmount;
    /** Limite livre informado pelo banco conectado; nulo sem conexão (vale limite menos faturas não pagas). */
    @Column(precision = 15, scale = 2)
    private BigDecimal bankAvailableLimit;
    private short closingDay;
    private short dueDay;
    private UUID paymentAccountId;
    private boolean archived;
    private String lastDigits;
    private String color = "VIOLET";
    private boolean virtual;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;
}
