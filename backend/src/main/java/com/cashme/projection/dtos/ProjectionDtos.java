package com.cashme.projection.dtos;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ProjectionDtos {

    private ProjectionDtos() {
    }

    public record DayBalance(LocalDate date, long balanceCents) {
    }

    public record MonthBalance(String month, long endBalanceCents, long minBalanceCents, LocalDate minBalanceDate) {
    }

    public record ProjectionResponse(LocalDate from, LocalDate to, List<DayBalance> days, List<MonthBalance> months,
            LocalDate firstNegativeDate) {
    }

    public record UpcomingItem(LocalDate date, String type, String description, long amountCents, String kind,
            UUID id) {
    }

    /**
     * Tela Hoje. dailyAvailableCents = (saldo previsto no fim do mês + o que já saiu das contas hoje - meta de sobra)
     * / dias restantes contando hoje. remainingTodayCents = diário disponível - gasto de hoje.
     */
    public record TodayResponse(LocalDate today, long balanceTodayCents, long endOfMonthBalanceCents,
            long savingsGoalCents, int daysRemaining, long dailyAvailableCents, long spentTodayCents,
            long remainingTodayCents, LocalDate firstNegativeDate, int pendingCount, List<UpcomingItem> upcoming) {
    }

    public record TagTotal(UUID tagId, String name, String color, long totalCents) {
    }

    public record MonthSummary(String month, long incomeCents, long expenseCents, long savedCents,
            long savingsGoalCents, long reserveNetCents, List<TagTotal> expensesByTag, long untaggedExpenseCents) {
    }
}
