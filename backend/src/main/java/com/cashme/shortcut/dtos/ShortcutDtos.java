package com.cashme.shortcut.dtos;

import java.time.Instant;
import java.util.UUID;

import com.cashme.shortcut.domain.entity.ShortcutKey;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class ShortcutDtos {

    private ShortcutDtos() {
    }

    /** Chave nova: um nome e o destino, uma conta ou um cartão. */
    public record ShortcutKeyRequest(@NotBlank @Size(max = 60) String name, UUID accountId, UUID cardId) {
    }

    /** A chave aparece só nesta resposta. */
    public record ShortcutKeyCreated(UUID id, String name, String key, UUID accountId, UUID cardId) {
    }

    public record ShortcutKeyResponse(UUID id, String name, UUID accountId, UUID cardId, Instant createdAt,
            Instant lastUsedAt, boolean revoked) {

        public static ShortcutKeyResponse of(ShortcutKey k) {
            return new ShortcutKeyResponse(k.getId(), k.getName(), k.getAccountId(), k.getCardId(), k.getCreatedAt(),
                    k.getLastUsedAt(), k.getRevokedAt() != null);
        }
    }

    /** O que o atalho manda: o valor como o iPhone mostra ("R$ 14,90"), a loja e o nome do cartão. */
    public record ShortcutPurchaseRequest(@NotBlank @Size(max = 40) String amount, @Size(max = 200) String merchant,
            @Size(max = 100) String card) {
    }

    /** {@code recorded} é falso quando a mesma compra já chegou neste minuto. */
    public record ShortcutPurchaseResponse(boolean recorded, UUID movementId) {
    }
}
