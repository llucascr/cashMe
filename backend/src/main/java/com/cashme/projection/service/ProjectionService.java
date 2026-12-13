package com.cashme.projection.service;

import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.common.BusinessException;
import com.cashme.movement.repository.MovementRepository;
import com.cashme.plan.domain.entity.MonthlyPlan;
import com.cashme.plan.repository.MonthlyPlanRepository;
import com.cashme.projection.dtos.ProjectionDtos.DayBalance;
import com.cashme.projection.dtos.ProjectionDtos.MonthBalance;
import com.cashme.projection.dtos.ProjectionDtos.MonthSummary;
import com.cashme.projection.dtos.ProjectionDtos.ProjectionResponse;
import com.cashme.projection.dtos.ProjectionDtos.TagTotal;
import com.cashme.projection.dtos.ProjectionDtos.TodayResponse;
import com.cashme.projection.dtos.ProjectionDtos.UpcomingItem;
import com.cashme.recurrence.service.RecurrenceService;
import com.cashme.user.service.UserService;

/**
 * O motor do CashMe: saldo projetado dia a dia e diário disponível.
 *
 * <p>
 * Saldo(d) = soma dos saldos iniciais das contas que não são reserva + entradas - saídas até d (previstas e
 * realizadas). Compras no cartão não saem na data da compra: a fatura não paga vira saída na conta de pagamento no
 * vencimento. Transferência para uma reserva conta como saída do saldo.
 */
@Service
public class ProjectionService {

    /** Fluxos diários das contas que entram no saldo; é o SQL de projecao_saldo.sql. */
    private static final String FLOWS_CTE = """
            with contas as (
                select id, initial_balance_cents, initial_balance_date
                from account
                where user_id = :userId and type <> 'RESERVE' and not archived
            ),
            fluxos as (
                select m.occurred_on as dia,
                       case m.kind when 'INCOME' then m.amount_cents else -m.amount_cents end as valor
                from movement m join contas c on c.id = m.account_id
                where m.kind in ('INCOME', 'EXPENSE') and m.occurred_on >= c.initial_balance_date
                union all
                select m.occurred_on, -m.amount_cents
                from movement m join contas c on c.id = m.account_id
                where m.kind = 'TRANSFER' and m.occurred_on >= c.initial_balance_date
                union all
                select m.occurred_on, m.amount_cents
                from movement m join contas c on c.id = m.destination_account_id
                where m.kind = 'TRANSFER' and m.occurred_on >= c.initial_balance_date
                union all
                select i.due_date, -sum(m.amount_cents)
                from invoice i
                join credit_card cc on cc.id = i.card_id and cc.payment_account_id in (select id from contas)
                join movement m on m.invoice_id = i.id
                where i.status <> 'PAID'
                  and not exists (select 1 from movement p where p.paid_invoice_id = i.id)
                group by i.id, i.due_date
            )
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final UserService users;
    private final MonthlyPlanRepository plans;
    private final MovementRepository movements;

    public ProjectionService(NamedParameterJdbcTemplate jdbc, UserService users, MonthlyPlanRepository plans,
            MovementRepository movements) {
        this.jdbc = jdbc;
        this.users = users;
        this.plans = plans;
        this.movements = movements;
    }

    /** Saldo consolidado no fim de cada dia entre from e to. */
    @Transactional(readOnly = true)
    public List<DayBalance> dailyBalances(UUID userId, LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new BusinessException("A data final é anterior à inicial");
        }
        if (ChronoUnit.DAYS.between(from, to) > 3 * 366) {
            throw new BusinessException("Período longo demais: no máximo 3 anos");
        }
        MapSqlParameterSource params = new MapSqlParameterSource("userId", userId).addValue("to", Date.valueOf(to));
        Long base = jdbc.queryForObject("""
                select coalesce(sum(initial_balance_cents), 0) from account
                where user_id = :userId and type <> 'RESERVE' and not archived
                """, params, Long.class);

        TreeMap<LocalDate, Long> flows = new TreeMap<>();
        jdbc.query(FLOWS_CTE + "select dia, sum(valor) as total from fluxos where dia <= :to group by dia",
                params, rs -> {
                    flows.put(rs.getDate("dia").toLocalDate(), rs.getLong("total"));
                });

        long balance = base == null ? 0 : base;
        for (long v : flows.headMap(from, false).values()) {
            balance += v;
        }
        List<DayBalance> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            balance += flows.getOrDefault(d, 0L);
            days.add(new DayBalance(d, balance));
        }
        return days;
    }

    @Transactional(readOnly = true)
    public ProjectionResponse projection(UUID userId, LocalDate from, LocalDate to) {
        LocalDate today = users.today(userId);
        LocalDate start = from != null ? from : today;
        LocalDate end = to != null ? to : YearMonth.from(today).plusMonths(RecurrenceService.HORIZON_MONTHS).atEndOfMonth();
        List<DayBalance> days = dailyBalances(userId, start, end);

        Map<YearMonth, MonthBalance> months = new TreeMap<>();
        for (DayBalance d : days) {
            YearMonth ym = YearMonth.from(d.date());
            MonthBalance prev = months.get(ym);
            if (prev == null || d.balanceCents() < prev.minBalanceCents()) {
                months.put(ym, new MonthBalance(ym.toString(), d.balanceCents(), d.balanceCents(), d.date()));
            }
            MonthBalance cur = months.get(ym);
            months.put(ym, new MonthBalance(ym.toString(), d.balanceCents(), cur.minBalanceCents(), cur.minBalanceDate()));
        }
        LocalDate firstNegative = days.stream().filter(d -> d.balanceCents() < 0).map(DayBalance::date).findFirst()
                .orElse(null);
        return new ProjectionResponse(start, end, days, List.copyOf(months.values()), firstNegative);
    }

    @Transactional(readOnly = true)
    public TodayResponse today(UUID userId) {
        LocalDate today = users.today(userId);
        YearMonth month = YearMonth.from(today);
        LocalDate monthEnd = month.atEndOfMonth();
        LocalDate horizon = month.plusMonths(RecurrenceService.HORIZON_MONTHS).atEndOfMonth();

        List<DayBalance> days = dailyBalances(userId, today, horizon);
        long balanceToday = days.getFirst().balanceCents();
        long endOfMonth = days.stream().filter(d -> d.date().equals(monthEnd)).findFirst().orElseThrow()
                .balanceCents();
        LocalDate firstNegative = days.stream().filter(d -> d.balanceCents() < 0).map(DayBalance::date).findFirst()
                .orElse(null);

        long goal = plans.findByUserIdAndReferenceMonth(userId, month.atDay(1)).map(MonthlyPlan::getSavingsGoalCents)
                .orElse(0L);
        int daysRemaining = (int) ChronoUnit.DAYS.between(today, monthEnd) + 1;

        MapSqlParameterSource p = new MapSqlParameterSource("userId", userId).addValue("day", Date.valueOf(today));
        String spentSql = """
                select coalesce(sum(m.amount_cents), 0)
                from movement m left join account a on a.id = m.account_id
                where m.user_id = :userId and m.kind = 'EXPENSE' and m.status = 'DONE' and m.occurred_on = :day
                  and m.paid_invoice_id is null and m.recurrence_id is null
                  and (m.installment_number is null or m.installment_number = 1)
                """;
        long spentToday = jdbc.queryForObject(spentSql + " and (m.card_id is not null or a.type <> 'RESERVE')", p,
                Long.class);
        long spentTodayFromAccounts = jdbc.queryForObject(
                spentSql + " and a.type <> 'RESERVE' and not a.archived", p, Long.class);

        // o gasto de hoje nas contas já está descontado do fim do mês; soma de volta para o diário não mudar ao lançar
        long dailyAvailable = Math.floorDiv(endOfMonth + spentTodayFromAccounts - goal, daysRemaining);
        int pendingCount = movements.findPending(userId, today).size();

        return new TodayResponse(today, balanceToday, endOfMonth, goal, daysRemaining, dailyAvailable, spentToday,
                dailyAvailable - spentToday, firstNegative, pendingCount, upcoming(userId, today, today.plusDays(7)));
    }

    /** Previstos nas contas e faturas a vencer nos próximos dias. */
    private List<UpcomingItem> upcoming(UUID userId, LocalDate today, LocalDate until) {
        List<UpcomingItem> items = new ArrayList<>();
        movements.findUpcoming(userId, today, until).forEach(m -> items.add(new UpcomingItem(m.getOccurredOn(),
                "MOVEMENT", m.getDescription(), m.getAmountCents(), m.getKind().name(), m.getId())));
        MapSqlParameterSource p = new MapSqlParameterSource("userId", userId).addValue("from", Date.valueOf(today))
                .addValue("until", Date.valueOf(until));
        jdbc.query("""
                select i.id, i.due_date, cc.name, i.reference_month, coalesce(sum(m.amount_cents), 0) as total
                from invoice i
                join credit_card cc on cc.id = i.card_id
                left join movement m on m.invoice_id = i.id
                where cc.user_id = :userId and i.status <> 'PAID' and i.due_date between :from and :until
                group by i.id, i.due_date, cc.name, i.reference_month
                having coalesce(sum(m.amount_cents), 0) > 0
                """, p, rs -> {
                    items.add(new UpcomingItem(rs.getDate("due_date").toLocalDate(), "INVOICE",
                            "Fatura " + rs.getString("name") + " "
                                    + YearMonth.from(rs.getDate("reference_month").toLocalDate()),
                            rs.getLong("total"), "EXPENSE", rs.getObject("id", UUID.class)));
                });
        items.sort((a, b) -> a.date().compareTo(b.date()));
        return items;
    }

    /** Resumo do mês, contando previstos e realizados. Compras no cartão entram na data da compra. */
    @Transactional(readOnly = true)
    public MonthSummary summary(UUID userId, YearMonth month) {
        MapSqlParameterSource p = new MapSqlParameterSource("userId", userId)
                .addValue("from", Date.valueOf(month.atDay(1)))
                .addValue("to", Date.valueOf(month.atEndOfMonth()));
        String base = """
                with mov as (
                    select m.* from movement m
                    where m.user_id = :userId and m.occurred_on between :from and :to
                ),
                gastos as (
                    select m.* from mov m left join account a on a.id = m.account_id
                    where m.kind = 'EXPENSE' and m.paid_invoice_id is null
                      and (m.card_id is not null or a.type <> 'RESERVE')
                )
                """;
        Map<String, Object> totals = jdbc.queryForMap(base + """
                select
                  (select coalesce(sum(m.amount_cents), 0) from mov m join account a on a.id = m.account_id
                    where m.kind = 'INCOME' and a.type <> 'RESERVE') as income,
                  (select coalesce(sum(amount_cents), 0) from gastos) as expense,
                  (select coalesce(sum(case when d.type = 'RESERVE' then m.amount_cents else -m.amount_cents end), 0)
                     from mov m join account a on a.id = m.account_id join account d on d.id = m.destination_account_id
                    where m.kind = 'TRANSFER' and (a.type = 'RESERVE') <> (d.type = 'RESERVE')) as reserve_net,
                  (select coalesce(sum(amount_cents), 0) from gastos g
                    where not exists (select 1 from movement_tag mt where mt.movement_id = g.id)) as untagged
                """, p);
        List<TagTotal> byTag = jdbc.query(base + """
                select t.id, t.name, t.color, sum(g.amount_cents) as total
                from gastos g join movement_tag mt on mt.movement_id = g.id join tag t on t.id = mt.tag_id
                group by t.id, t.name, t.color
                order by total desc
                """, p, (rs, i) -> new TagTotal(rs.getObject("id", UUID.class), rs.getString("name"),
                rs.getString("color"), rs.getLong("total")));

        long income = ((Number) totals.get("income")).longValue();
        long expense = ((Number) totals.get("expense")).longValue();
        long goal = plans.findByUserIdAndReferenceMonth(userId, month.atDay(1)).map(MonthlyPlan::getSavingsGoalCents)
                .orElse(0L);
        return new MonthSummary(month.toString(), income, expense, income - expense, goal,
                ((Number) totals.get("reserve_net")).longValue(), byTag,
                ((Number) totals.get("untagged")).longValue());
    }

    /** Saldo de cada conta no fim do dia {@code day} (todas, inclusive reservas e arquivadas). */
    @Transactional(readOnly = true)
    public Map<UUID, Long> accountBalances(UUID userId, LocalDate day) {
        Map<UUID, Long> result = new HashMap<>();
        jdbc.query("""
                select a.id, a.initial_balance_cents + coalesce((
                    select sum(case
                                 when m.kind = 'TRANSFER' and m.destination_account_id = a.id then m.amount_cents
                                 when m.kind = 'INCOME' then m.amount_cents
                                 else -m.amount_cents end)
                    from movement m
                    where (m.account_id = a.id or m.destination_account_id = a.id)
                      and m.occurred_on >= a.initial_balance_date and m.occurred_on <= :day), 0) as balance
                from account a
                where a.user_id = :userId
                """, new MapSqlParameterSource("userId", userId).addValue("day", Date.valueOf(day)),
                rs -> {
                    result.put(rs.getObject("id", UUID.class), rs.getLong("balance"));
                });
        return result;
    }
}
