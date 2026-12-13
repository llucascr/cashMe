package com.cashme.recurrence.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.recurrence.dtos.RecurrenceDtos.RecurrenceRequest;
import com.cashme.recurrence.dtos.RecurrenceDtos.RecurrenceResponse;
import com.cashme.recurrence.service.RecurrenceService;
import com.cashme.security.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/recurrences")
@Tag(name = "Recorrências")
public class RecurrenceController {

    private final RecurrenceService service;

    public RecurrenceController(RecurrenceService service) {
        this.service = service;
    }

    @GetMapping
    public List<RecurrenceResponse> list() {
        return service.list(CurrentUser.id());
    }

    @GetMapping("/{id}")
    public RecurrenceResponse get(@PathVariable UUID id) {
        return service.get(CurrentUser.id(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Cria a recorrência e já gera os previstos dos próximos 12 meses")
    public RecurrenceResponse create(@Valid @RequestBody RecurrenceRequest req) {
        return service.create(CurrentUser.id(), req);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Altera esta e as próximas: regenera os previstos de hoje em diante")
    public RecurrenceResponse update(@PathVariable UUID id, @Valid @RequestBody RecurrenceRequest req) {
        return service.update(CurrentUser.id(), id, req);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Encerra a recorrência e apaga os previstos futuros")
    public void delete(@PathVariable UUID id) {
        service.delete(CurrentUser.id(), id);
    }
}
