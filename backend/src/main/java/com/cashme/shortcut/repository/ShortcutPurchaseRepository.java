package com.cashme.shortcut.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.shortcut.domain.entity.ShortcutPurchase;

/** Compras recebidas pelo atalho, só para não lançar a mesma duas vezes (spec 007, D-05). */
public interface ShortcutPurchaseRepository extends JpaRepository<ShortcutPurchase, UUID> {

    /** Grava a compra se ela ainda não chegou neste minuto; devolve o id gravado ou {@code null} se é repetida. */
    @Query(value = """
            insert into shortcut_purchase (key_id, amount, merchant, minute)
            values (?1, ?2, ?3, ?4)
            on conflict on constraint uq_shortcut_purchase do nothing
            returning id
            """, nativeQuery = true)
    UUID insertIfAbsent(UUID keyId, BigDecimal amount, String merchant, Instant minute);

    @Modifying
    @Query(value = "update shortcut_purchase set movement_id = ?2 where id = ?1", nativeQuery = true)
    void setMovement(UUID purchaseId, UUID movementId);
}
