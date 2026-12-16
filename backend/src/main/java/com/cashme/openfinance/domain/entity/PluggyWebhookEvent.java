package com.cashme.openfinance.domain.entity;

import java.time.Instant;
import java.util.UUID;

import com.cashme.openfinance.domain.enums.WebhookEventStatus;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Aviso (webhook) da Pluggy, gravado antes de responder e processado depois. */
@Entity
@Table(name = "pluggy_webhook_event")
@Getter
@Setter
public class PluggyWebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private String eventId;
    private String event;
    private String itemId;
    private String payload;

    @Enumerated(EnumType.STRING)
    private WebhookEventStatus status;
    private int attempts;
    private String lastError;
    private Instant receivedAt;
    private Instant processedAt;
}
