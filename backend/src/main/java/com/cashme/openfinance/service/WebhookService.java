package com.cashme.openfinance.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.common.UnauthorizedException;
import com.cashme.openfinance.client.PluggyProperties;
import com.cashme.openfinance.dtos.OpenFinanceDtos.PluggyWebhookPayload;
import com.cashme.openfinance.repository.PluggyWebhookEventRepository;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Recebe os avisos da Pluggy: confere o segredo, grava e volta. Nada de chamada externa aqui, para responder bem
 * antes dos 5 s (RF-05, D-04); o {@link WebhookProcessor} processa depois.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final PluggyProperties props;
    private final PluggyWebhookEventRepository events;
    private final ObjectMapper json;
    private final Clock clock;

    public WebhookService(PluggyProperties props, PluggyWebhookEventRepository events, ObjectMapper json,
            Clock clock) {
        this.props = props;
        this.events = events;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public void receive(String secretHeader, String rawBody) {
        if (!props.webhookEnabled() || secretHeader == null || !MessageDigest.isEqual(
                secretHeader.getBytes(StandardCharsets.UTF_8), props.webhookSecret().getBytes(StandardCharsets.UTF_8))) {
            throw new UnauthorizedException("Aviso sem o segredo combinado");
        }
        PluggyWebhookPayload payload;
        try {
            payload = json.readValue(rawBody, PluggyWebhookPayload.class);
        } catch (JacksonException e) {
            // corpo que não é JSON não é um aviso da Pluggy: grava nada e responde 200, para não haver novas tentativas
            log.warn("Aviso da Pluggy ignorado: corpo inválido");
            return;
        }
        if (payload.event() == null || payload.eventId() == null) {
            log.warn("Aviso da Pluggy ignorado: sem event ou eventId");
            return;
        }
        if (payload.clientId() != null && props.clientId() != null && !props.clientId().isBlank()
                && !props.clientId().equals(payload.clientId())) {
            log.warn("Aviso da Pluggy ignorado: de outra aplicação");
            return;
        }
        int inserted = events.insertIfAbsent(payload.eventId(), payload.event(), payload.itemId(), rawBody,
                clock.instant());
        log.info("Aviso da Pluggy {} {} {}", payload.event(), payload.eventId(), inserted == 1 ? "gravado" : "repetido");
    }
}
