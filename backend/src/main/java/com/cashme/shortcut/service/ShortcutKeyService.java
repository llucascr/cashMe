package com.cashme.shortcut.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.account.service.AccountService;
import com.cashme.card.service.CardService;
import com.cashme.common.BusinessException;
import com.cashme.common.NotFoundException;
import com.cashme.common.UnauthorizedException;
import com.cashme.shortcut.domain.entity.ShortcutKey;
import com.cashme.shortcut.dtos.ShortcutDtos.ShortcutKeyCreated;
import com.cashme.shortcut.dtos.ShortcutDtos.ShortcutKeyRequest;
import com.cashme.shortcut.dtos.ShortcutDtos.ShortcutKeyResponse;
import com.cashme.shortcut.repository.ShortcutKeyRepository;

/**
 * Chaves do atalho do iPhone (spec 007, D-04): 32 bytes aleatórios com o prefixo {@code cm_}, mostrados uma vez e
 * guardados só como SHA-256. Cada chave tem um destino fixo, uma conta ou um cartão do próprio usuário.
 */
@Service
public class ShortcutKeyService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final ShortcutKeyRepository keys;
    private final AccountService accounts;
    private final CardService cards;
    private final Clock clock;

    public ShortcutKeyService(ShortcutKeyRepository keys, AccountService accounts, CardService cards, Clock clock) {
        this.keys = keys;
        this.accounts = accounts;
        this.cards = cards;
        this.clock = clock;
    }

    @Transactional
    public ShortcutKeyCreated create(UUID userId, ShortcutKeyRequest req) {
        if ((req.accountId() == null) == (req.cardId() == null)) {
            throw new BusinessException("Escolha uma conta ou um cartão para o atalho.");
        }
        if (req.accountId() != null) {
            accounts.getActive(userId, req.accountId());
        } else {
            cards.find(userId, req.cardId());
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String raw = "cm_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ShortcutKey k = new ShortcutKey();
        k.setUserId(userId);
        k.setName(req.name().trim());
        k.setKeyHash(hash(raw));
        k.setAccountId(req.accountId());
        k.setCardId(req.cardId());
        keys.saveAndFlush(k);
        return new ShortcutKeyCreated(k.getId(), k.getName(), raw, k.getAccountId(), k.getCardId());
    }

    @Transactional(readOnly = true)
    public List<ShortcutKeyResponse> list(UUID userId) {
        return keys.findByUserIdOrderByCreatedAtAsc(userId).stream().map(ShortcutKeyResponse::of).toList();
    }

    @Transactional
    public void revoke(UUID userId, UUID id) {
        ShortcutKey k = keys.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException("Chave do atalho não encontrada"));
        if (k.getRevokedAt() == null) {
            k.setRevokedAt(clock.instant());
        }
    }

    /** A chave ativa que corresponde ao texto recebido; sem ela, 401. */
    @Transactional(readOnly = true)
    public ShortcutKey authenticate(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new UnauthorizedException("Chave do atalho ausente");
        }
        return keys.findByKeyHashAndRevokedAtIsNull(hash(raw.trim()))
                .orElseThrow(() -> new UnauthorizedException("Chave do atalho inválida"));
    }

    static String hash(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
