package com.cashme.importer.controller;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.cashme.importer.dtos.ImportDtos.ConfirmRequest;
import com.cashme.importer.dtos.ImportDtos.ConfirmResult;
import com.cashme.importer.dtos.ImportDtos.DestinationChoice;
import com.cashme.importer.dtos.ImportDtos.Preview;
import com.cashme.importer.service.ImportService;
import com.cashme.security.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/imports/spreadsheet")
@Tag(name = "Importação de planilha")
public class ImportController {

    private final ImportService service;

    public ImportController(ImportService service) {
        this.service = service;
    }

    @PostMapping(path = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Lê a planilha (.xlsx) e mostra o que seria lançado, sem gravar nada",
            description = "year é o ano dos meses que vêm sem ano (o nome da aba, como 2026, também vale). Os ids "
                    + "escolhem para onde vai cada coluna; sem eles, vale a primeira conta corrente, carteira, reserva e cartão.")
    public Preview preview(@RequestPart("file") MultipartFile file, @RequestParam(required = false) Integer year,
            @RequestParam(required = false) UUID incomeAndExpenseAccountId,
            @RequestParam(required = false) UUID dailyAccountId, @RequestParam(required = false) UUID savingAccountId,
            @RequestParam(required = false) UUID cardId) {
        return service.preview(CurrentUser.id(), file, year,
                new DestinationChoice(incomeAndExpenseAccountId, dailyAccountId, savingAccountId, cardId));
    }

    @PostMapping("/confirm")
    @Operation(summary = "Cria os lançamentos escolhidos na prévia, pulando o que já existe")
    public ConfirmResult confirm(@Valid @RequestBody ConfirmRequest req) {
        return service.confirm(CurrentUser.id(), req);
    }
}
