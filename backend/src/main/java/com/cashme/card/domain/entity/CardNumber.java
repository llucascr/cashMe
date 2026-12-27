package com.cashme.card.domain.entity;

import java.time.Instant;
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

/** Um cartão (físico ou virtual) da fatura do banco: só o final e a marca de virtual (spec 005). */
@Entity
@Table(name = "card_number")
@Getter
@Setter
public class CardNumber {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;
    private UUID cardId;
    /** Ordem na tela. */
    private short position;
    private String lastDigits;
    private boolean virtual;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
}
