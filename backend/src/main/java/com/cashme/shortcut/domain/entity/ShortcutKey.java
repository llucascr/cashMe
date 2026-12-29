package com.cashme.shortcut.domain.entity;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Chave pessoal do atalho do iPhone: só lança compras, na conta ou no cartão dela (spec 007, D-04). */
@Entity
@Table(name = "shortcut_key")
@Getter
@Setter
public class ShortcutKey {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;
    private String name;
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 64)
    private String keyHash;
    private UUID accountId;
    private UUID cardId;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
    private Instant lastUsedAt;
    private Instant revokedAt;
}
