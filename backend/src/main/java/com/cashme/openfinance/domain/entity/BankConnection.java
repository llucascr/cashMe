package com.cashme.openfinance.domain.entity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.cashme.openfinance.domain.enums.ConnectionStatus;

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

/** Conexão de um usuário com um banco pelo Open Finance: um item da Pluggy. */
@Entity
@Table(name = "bank_connection")
@Getter
@Setter
public class BankConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;
    private String pluggyItemId;
    private String connectorName;
    private String connectorImageUrl;

    @Enumerated(EnumType.STRING)
    private ConnectionStatus status;
    private String statusMessage;

    /** Só transações deste dia em diante viram lançamento (RF-04). */
    private LocalDate cutoffDate;
    private Instant lastSyncedAt;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;
}
