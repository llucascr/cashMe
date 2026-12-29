package com.cashme.shortcut.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.security.CurrentUser;
import com.cashme.shortcut.dtos.ShortcutDtos.ShortcutKeyCreated;
import com.cashme.shortcut.dtos.ShortcutDtos.ShortcutKeyRequest;
import com.cashme.shortcut.dtos.ShortcutDtos.ShortcutKeyResponse;
import com.cashme.shortcut.service.ShortcutKeyService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/shortcut-keys")
@Tag(name = "Atalho do iPhone")
public class ShortcutKeyController {

    private final ShortcutKeyService keys;

    public ShortcutKeyController(ShortcutKeyService keys) {
        this.keys = keys;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Gera uma chave do atalho para uma conta ou um cartão; a chave aparece só nesta resposta")
    public ShortcutKeyCreated create(@Valid @RequestBody ShortcutKeyRequest req) {
        return keys.create(CurrentUser.id(), req);
    }

    @GetMapping
    @Operation(summary = "Chaves do atalho (sem a chave em si)")
    public List<ShortcutKeyResponse> list() {
        return keys.list(CurrentUser.id());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Revoga a chave do atalho")
    public void revoke(@PathVariable UUID id) {
        keys.revoke(CurrentUser.id(), id);
    }
}
