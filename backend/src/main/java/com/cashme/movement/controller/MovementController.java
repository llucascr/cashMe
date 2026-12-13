package com.cashme.movement.controller;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.domain.enums.MovementStatus;
import com.cashme.movement.dtos.MovementDtos.ConfirmRequest;
import com.cashme.movement.dtos.MovementDtos.MovementRequest;
import com.cashme.movement.dtos.MovementDtos.MovementResponse;
import com.cashme.movement.dtos.MovementDtos.MovementUpdateRequest;
import com.cashme.movement.service.MovementService;
import com.cashme.security.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api")
@Tag(name = "Lançamentos")
public class MovementController {

    private final MovementService service;

    public MovementController(MovementService service) {
        this.service = service;
    }

    @GetMapping("/movements")
    public List<MovementResponse> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID accountId,
            @RequestParam(required = false) UUID cardId,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) MovementStatus status,
            @RequestParam(required = false) MovementKind kind,
            @RequestParam(required = false) UUID tagId,
            @RequestParam(required = false) UUID recurrenceId) {
        return service.list(CurrentUser.id(),
                new MovementService.Filter(from, to, accountId, cardId, invoiceId, status, kind, tagId, recurrenceId));
    }

    @GetMapping("/movements/pending")
    @Operation(summary = "Previstos com data até hoje, esperando confirmação")
    public List<MovementResponse> pending() {
        return service.pending(CurrentUser.id());
    }

    @GetMapping("/movements/{id}")
    public MovementResponse get(@PathVariable UUID id) {
        return service.get(CurrentUser.id(), id);
    }

    @PostMapping("/movements")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Cria um lançamento; parcelado devolve uma linha por parcela")
    public List<MovementResponse> create(@Valid @RequestBody MovementRequest req) {
        return service.create(CurrentUser.id(), req);
    }

    @PutMapping("/movements/{id}")
    public MovementResponse update(@PathVariable UUID id, @Valid @RequestBody MovementUpdateRequest req) {
        return service.update(CurrentUser.id(), id, req);
    }

    @PostMapping("/movements/{id}/confirm")
    @Operation(summary = "Marca um previsto como realizado, ajustando valor e data se preciso")
    public MovementResponse confirm(@PathVariable UUID id, @Valid @RequestBody(required = false) ConfirmRequest req) {
        return service.confirm(CurrentUser.id(), id, req);
    }

    @DeleteMapping("/movements/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(CurrentUser.id(), id);
    }

    @DeleteMapping("/installment-groups/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Apaga todas as parcelas de uma compra parcelada")
    public void deleteGroup(@PathVariable UUID id) {
        service.deleteInstallmentGroup(CurrentUser.id(), id);
    }
}
