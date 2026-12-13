package com.cashme.plan.controller;

import java.time.YearMonth;
import java.util.UUID;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.common.Months;
import com.cashme.plan.domain.entity.MonthlyPlan;
import com.cashme.plan.repository.MonthlyPlanRepository;
import com.cashme.security.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;

@RestController
@RequestMapping("/api/plans")
@Tag(name = "Plano do mês")
public class PlanController {

    public record PlanRequest(@PositiveOrZero long savingsGoalCents) {
    }

    public record PlanResponse(String month, long savingsGoalCents) {
    }

    private final MonthlyPlanRepository plans;

    public PlanController(MonthlyPlanRepository plans) {
        this.plans = plans;
    }

    @GetMapping("/{month}")
    @Operation(summary = "Meta de sobra do mês (AAAA-MM); 0 se não definida")
    public PlanResponse get(@PathVariable String month) {
        YearMonth ym = Months.parse(month);
        long goal = plans.findByUserIdAndReferenceMonth(CurrentUser.id(), ym.atDay(1))
                .map(MonthlyPlan::getSavingsGoalCents).orElse(0L);
        return new PlanResponse(ym.toString(), goal);
    }

    @PutMapping("/{month}")
    @Transactional
    public PlanResponse put(@PathVariable String month, @Valid @RequestBody PlanRequest req) {
        YearMonth ym = Months.parse(month);
        UUID userId = CurrentUser.id();
        MonthlyPlan plan = plans.findByUserIdAndReferenceMonth(userId, ym.atDay(1)).orElseGet(() -> {
            MonthlyPlan p = new MonthlyPlan();
            p.setUserId(userId);
            p.setReferenceMonth(ym.atDay(1));
            return p;
        });
        plan.setSavingsGoalCents(req.savingsGoalCents());
        plans.save(plan);
        return new PlanResponse(ym.toString(), plan.getSavingsGoalCents());
    }
}
