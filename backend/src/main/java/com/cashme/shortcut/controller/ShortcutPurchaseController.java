package com.cashme.shortcut.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.shortcut.dtos.ShortcutDtos.ShortcutPurchaseRequest;
import com.cashme.shortcut.dtos.ShortcutDtos.ShortcutPurchaseResponse;
import com.cashme.shortcut.service.ShortcutPurchaseService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Recebe as compras do atalho do iPhone. Sem JWT: a chave do atalho vai no header {@code X-CashMe-Key}. */
@RestController
@RequestMapping("/api/shortcut")
@Tag(name = "Atalho do iPhone")
public class ShortcutPurchaseController {

    private final ShortcutPurchaseService purchases;

    public ShortcutPurchaseController(ShortcutPurchaseService purchases) {
        this.purchases = purchases;
    }

    @PostMapping("/purchases")
    @Operation(summary = "Lança uma compra do Apple Pay enviada pelo atalho (header X-CashMe-Key)")
    public ShortcutPurchaseResponse record(@RequestHeader(name = "X-CashMe-Key", required = false) String key,
            @Valid @RequestBody ShortcutPurchaseRequest req) {
        return purchases.record(key, req);
    }
}
