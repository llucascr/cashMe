package com.cashme.openfinance.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.cashme.openfinance.domain.entity.PluggyWebhookEvent;

public interface PluggyWebhookEventRepository extends JpaRepository<PluggyWebhookEvent, UUID> {

    /** Grava o aviso; o mesmo eventId recebido de novo é ignorado (RF-05). Devolve 1 se gravou, 0 se já existia. */
    @Modifying
    @Query(value = """
            insert into pluggy_webhook_event (event_id, event, item_id, payload, status, attempts, received_at)
            values (?1, ?2, ?3, ?4, 'PENDING', 0, ?5)
            on conflict (event_id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(String eventId, String event, String itemId, String payload, Instant receivedAt);

    /** Ids dos avisos a processar (pendentes ou que falharam menos de {@code maxAttempts} vezes), mais antigos primeiro. */
    @Query(value = """
            select id from pluggy_webhook_event
            where status = 'PENDING' or (status = 'FAILED' and attempts < ?1)
            order by received_at
            limit ?2
            """, nativeQuery = true)
    List<UUID> idsToProcess(int maxAttempts, int limit);

    /** Trava um aviso para processar; outro processamento que já o travou faz este pular (skip locked). */
    @Query(value = "select * from pluggy_webhook_event where id = ?1 for update skip locked", nativeQuery = true)
    List<PluggyWebhookEvent> lockForProcessing(UUID id);
}
