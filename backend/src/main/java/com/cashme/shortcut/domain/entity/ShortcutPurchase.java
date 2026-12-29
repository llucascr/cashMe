package com.cashme.shortcut.domain.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Compra recebida pelo atalho; existe para não lançar a mesma duas vezes no mesmo minuto (spec 007, D-05). */
@Entity
@Table(name = "shortcut_purchase")
@Getter
@Setter
public class ShortcutPurchase {

    @Id
    private UUID id;

    private UUID keyId;
    private BigDecimal amount;
    private String merchant;
    private Instant minute;
    private UUID movementId;
    private Instant createdAt;
}
