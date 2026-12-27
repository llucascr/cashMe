package com.cashme.card.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.card.domain.entity.CardNumber;
import com.cashme.card.domain.entity.Invoice;
import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.card.dtos.CardDtos.InvoiceDetail;
import com.cashme.card.dtos.CardDtos.InvoiceMonthResponse;
import com.cashme.card.dtos.CardDtos.InvoiceResponse;
import com.cashme.card.dtos.CardDtos.NumberTotal;
import com.cashme.card.repository.CardNumberRepository;
import com.cashme.card.repository.InvoiceRepository;
import com.cashme.common.Money;
import com.cashme.movement.domain.entity.Movement;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.repository.MovementRepository;
import com.cashme.movement.service.MovementService;
import com.cashme.user.service.UserService;

/** A tela Faturas: as faturas que vencem num mês, com as contas de cada uma (spec 005, US-02). */
@Service
public class InvoiceMonthService {

    private final InvoiceRepository invoices;
    private final InvoiceService invoiceService;
    private final CardNumberRepository numbers;
    private final MovementRepository movements;
    private final MovementService movementService;
    private final UserService users;

    public InvoiceMonthService(InvoiceRepository invoices, InvoiceService invoiceService, CardNumberRepository numbers,
            MovementRepository movements, MovementService movementService, UserService users) {
        this.invoices = invoices;
        this.invoiceService = invoiceService;
        this.numbers = numbers;
        this.movements = movements;
        this.movementService = movementService;
        this.users = users;
    }

    /** Sem mês: o da primeira fatura com valor que ainda não foi paga ou, se não houver, o atual. */
    @Transactional(readOnly = true)
    public InvoiceMonthResponse month(UUID userId, YearMonth wanted) {
        LocalDate today = users.today(userId);
        YearMonth month = wanted;
        if (month == null) {
            LocalDate due = invoices.firstUnpaidDueDate(userId);
            month = YearMonth.from(due == null ? today : due);
        }
        List<Invoice> list = invoices.findDueBetween(userId, month.atDay(1), month.atEndOfMonth());
        Map<UUID, List<Movement>> items = list.isEmpty() ? Map.of()
                : movements.findByInvoiceIdInOrderByOccurredOnAscCreatedAtAsc(list.stream().map(Invoice::getId).toList())
                        .stream().collect(Collectors.groupingBy(Movement::getInvoiceId));
        Map<UUID, CardNumber> numberById = numbers.findByUserIdOrderByPositionAsc(userId).stream()
                .collect(Collectors.toMap(CardNumber::getId, n -> n));

        long toPayCents = 0;
        List<InvoiceDetail> details = new ArrayList<>();
        List<InvoiceResponse> responses = invoiceService.toResponses(list, today);
        for (int i = 0; i < list.size(); i++) {
            List<Movement> own = items.getOrDefault(list.get(i).getId(), List.of());
            if (own.isEmpty() && list.get(i).getBankTotal() == null) {
                continue;
            }
            if (list.get(i).getStatus() != InvoiceStatus.PAID) {
                toPayCents += Math.max(0, responses.get(i).totalCents());
            }
            details.add(new InvoiceDetail(responses.get(i), subtotals(list.get(i), own, numberById),
                    movementService.toResponses(own)));
        }
        return new InvoiceMonthResponse(month.toString(), toPayCents, details);
    }

    /** Subtotal de cada cartão que tem compra na fatura; as compras sem cartão informado ficam por último. */
    private static List<NumberTotal> subtotals(Invoice invoice, List<Movement> own, Map<UUID, CardNumber> numberById) {
        Map<UUID, List<Movement>> byNumber = new LinkedHashMap<>();
        for (Movement m : own) {
            byNumber.computeIfAbsent(m.getCardNumberId(), k -> new ArrayList<>()).add(m);
        }
        return byNumber.entrySet().stream()
                .sorted(Comparator.comparingInt(e -> e.getKey() == null ? Integer.MAX_VALUE
                        : numberById.get(e.getKey()).getPosition()))
                .map(e -> new NumberTotal(e.getKey(),
                        e.getKey() == null ? null : numberById.get(e.getKey()).getLastDigits(),
                        Money.toCents(sum(invoice, e.getValue())),
                        (int) e.getValue().stream().filter(m -> !m.outsideBank(invoice.isBankSynced())).count()))
                .toList();
    }

    /** A mesma regra da view invoice_amount, para uma parte da fatura. */
    private static BigDecimal sum(Invoice invoice, List<Movement> list) {
        return list.stream().filter(m -> !m.outsideBank(invoice.isBankSynced()))
                .map(m -> m.getKind() == MovementKind.INCOME ? m.getAmount().negate() : m.getAmount())
                .reduce(Money.ZERO, BigDecimal::add);
    }
}
