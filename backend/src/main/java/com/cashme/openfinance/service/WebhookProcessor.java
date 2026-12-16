package com.cashme.openfinance.service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.cashme.openfinance.domain.entity.PluggyWebhookEvent;
import com.cashme.openfinance.domain.enums.WebhookEventStatus;
import com.cashme.openfinance.dtos.OpenFinanceDtos.PluggyWebhookPayload;
import com.cashme.openfinance.repository.PluggyWebhookEventRepository;

import tools.jackson.databind.ObjectMapper;

/**
 * Processa os avisos da Pluggy gravados pelo webhook (D-04). Cada aviso roda numa transação própria; um aviso que
 * falha é tentado de novo nas próximas passadas, até 5 vezes (RNF-06).
 */
@Service
public class WebhookProcessor {

    static final int MAX_ATTEMPTS = 5;
    private static final int BATCH = 50;
    private static final Logger log = LoggerFactory.getLogger(WebhookProcessor.class);

    private final PluggyWebhookEventRepository events;
    private final SyncService sync;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final Clock clock;

    public WebhookProcessor(PluggyWebhookEventRepository events, SyncService sync, ObjectMapper json,
            PlatformTransactionManager txManager, Clock clock) {
        this.events = events;
        this.sync = sync;
        this.json = json;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${cashme.pluggy.process-delay:10s}",
            fixedDelayString = "${cashme.pluggy.process-delay:10s}")
    public void scheduled() {
        processPending();
    }

    /** Processa os avisos pendentes e devolve quantos foram processados com sucesso. */
    public int processPending() {
        int ok = 0;
        List<UUID> ids = events.idsToProcess(MAX_ATTEMPTS, BATCH);
        for (UUID id : ids) {
            long start = System.nanoTime();
            try {
                Boolean processed = tx.execute(status -> {
                    List<PluggyWebhookEvent> locked = events.lockForProcessing(id);
                    if (locked.isEmpty()) {
                        return false; // outro processamento está com ele
                    }
                    PluggyWebhookEvent e = locked.get(0);
                    if (e.getStatus() == WebhookEventStatus.DONE) {
                        return false;
                    }
                    dispatch(e);
                    e.setStatus(WebhookEventStatus.DONE);
                    e.setAttempts(e.getAttempts() + 1);
                    e.setLastError(null);
                    e.setProcessedAt(clock.instant());
                    events.save(e);
                    log.info("Aviso da Pluggy {} {} processado em {} ms", e.getEvent(), e.getEventId(),
                            (System.nanoTime() - start) / 1_000_000);
                    return true;
                });
                if (Boolean.TRUE.equals(processed)) {
                    ok++;
                }
            } catch (RuntimeException ex) {
                markFailed(id, ex);
            }
        }
        return ok;
    }

    private void dispatch(PluggyWebhookEvent e) {
        PluggyWebhookPayload p = json.readValue(e.getPayload(), PluggyWebhookPayload.class);
        String itemId = p.itemId();
        switch (e.getEvent()) {
            case "item/created", "item/updated", "item/login_succeeded", "transactions/created",
                    "transactions/updated" -> {
                if (itemId != null) {
                    sync.syncItem(itemId);
                }
            }
            case "item/error", "item/waiting_user_action", "item/waiting_user_input" -> {
                if (itemId != null) {
                    sync.refreshStatus(itemId);
                }
            }
            case "item/deleted" -> {
                if (itemId != null) {
                    sync.deleteItem(itemId);
                }
            }
            case "transactions/deleted" -> sync.removeTransactions(p.transactionIds());
            default -> {
                // outros eventos (pagamentos, conectores) não interessam ao CashMe
            }
        }
    }

    private void markFailed(UUID id, RuntimeException ex) {
        String message = ex.getClass().getSimpleName() + ": " + ex.getMessage();
        String error = message.length() > 500 ? message.substring(0, 500) : message;
        log.warn("Aviso da Pluggy {} falhou: {}", id, error);
        tx.executeWithoutResult(status -> events.findById(id).ifPresent(e -> {
            e.setStatus(WebhookEventStatus.FAILED);
            e.setAttempts(e.getAttempts() + 1);
            e.setLastError(error);
            events.save(e);
        }));
    }
}
