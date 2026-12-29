package com.cashme.shortcut.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.common.Money;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.domain.enums.MovementStatus;
import com.cashme.movement.dtos.MovementDtos.MovementRequest;
import com.cashme.movement.service.MovementService;
import com.cashme.shortcut.domain.entity.ShortcutKey;
import com.cashme.shortcut.dtos.ShortcutDtos.ShortcutPurchaseRequest;
import com.cashme.shortcut.dtos.ShortcutDtos.ShortcutPurchaseResponse;
import com.cashme.shortcut.repository.ShortcutPurchaseRepository;
import com.cashme.user.service.UserService;

/**
 * Compra do Apple Pay enviada pelo atalho do iPhone (spec 007, D-05): vira uma saída realizada hoje, na conta ou no
 * cartão da chave. Quando a mesma compra chega depois pela Pluggy, o lançamento automático a reconhece.
 */
@Service
public class ShortcutPurchaseService {

    private final ShortcutKeyService keys;
    private final ShortcutPurchaseRepository purchases;
    private final MovementService movements;
    private final UserService users;
    private final Clock clock;

    public ShortcutPurchaseService(ShortcutKeyService keys, ShortcutPurchaseRepository purchases,
            MovementService movements, UserService users, Clock clock) {
        this.keys = keys;
        this.purchases = purchases;
        this.movements = movements;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public ShortcutPurchaseResponse record(String rawKey, ShortcutPurchaseRequest req) {
        ShortcutKey key = keys.authenticate(rawKey);
        BigDecimal amount = ShortcutAmount.parse(req.amount());
        String merchant = description(req);
        Instant now = clock.instant();
        UUID purchaseId = purchases.insertIfAbsent(key.getId(), amount, merchant, now.truncatedTo(ChronoUnit.MINUTES));
        if (purchaseId == null) {
            return new ShortcutPurchaseResponse(false, null);
        }
        MovementRequest movement = new MovementRequest(MovementKind.EXPENSE, MovementStatus.DONE,
                Money.toCents(amount), users.today(key.getUserId()), merchant, key.getAccountId(), key.getCardId(),
                null, null, null, null, null);
        UUID movementId = movements.create(key.getUserId(), movement).get(0).id();
        purchases.setMovement(purchaseId, movementId);
        key.setLastUsedAt(now);
        return new ShortcutPurchaseResponse(true, movementId);
    }

    private static String description(ShortcutPurchaseRequest req) {
        String merchant = req.merchant() == null ? "" : req.merchant().trim();
        if (!merchant.isEmpty()) {
            return merchant;
        }
        String card = req.card() == null ? "" : req.card().trim();
        return card.isEmpty() ? "Compra no Apple Pay" : "Compra no " + card;
    }
}
