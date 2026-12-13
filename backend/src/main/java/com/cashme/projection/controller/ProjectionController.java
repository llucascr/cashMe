package com.cashme.projection.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.common.Months;
import com.cashme.projection.dtos.ProjectionDtos.MonthSummary;
import com.cashme.projection.dtos.ProjectionDtos.ProjectionResponse;
import com.cashme.projection.dtos.ProjectionDtos.TodayResponse;
import com.cashme.projection.service.ProjectionService;
import com.cashme.security.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api")
@Tag(name = "Projeção")
public class ProjectionController {

    private final ProjectionService service;

    public ProjectionController(ProjectionService service) {
        this.service = service;
    }

    @GetMapping("/today")
    @Operation(summary = "Tela Hoje: diário disponível, saldo de hoje, fim do mês e próximos vencimentos")
    public TodayResponse today() {
        return service.today(CurrentUser.id());
    }

    @GetMapping("/projection")
    @Operation(summary = "Saldo projetado dia a dia; sem datas, de hoje até o fim do 12º mês à frente")
    public ProjectionResponse projection(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.projection(CurrentUser.id(), from, to);
    }

    @GetMapping("/summary/{month}")
    @Operation(summary = "Resumo do mês (AAAA-MM): entrou, saiu, economizado e gasto por tag")
    public MonthSummary summary(@PathVariable String month) {
        return service.summary(CurrentUser.id(), Months.parse(month));
    }
}
