package com.cashme.card.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.account.service.AccountService;
import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.domain.entity.Invoice;
import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.card.dtos.CardDtos.InvoiceResponse;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.card.repository.InvoiceRepository;
import com.cashme.common.BusinessException;
import com.cashme.common.Money;
import com.cashme.common.NotFoundException;
import com.cashme.movement.domain.entity.Movement;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.domain.enums.MovementStatus;
import com.cashme.movement.repository.MovementRepository;

@Service
public class InvoiceService {

    private final InvoiceRepository invoices;
    private final CreditCardRepository cards;
    private final MovementRepository movements;
    private final AccountService accounts;

    public InvoiceService(InvoiceRepository invoices, CreditCardRepository cards, MovementRepository movements,
            AccountService accounts) {
        this.invoices = invoices;
        this.cards = cards;
        this.movements = movements;
        this.accounts = accounts;
    }

    /**
     * Paga a fatura inteira: cria uma saída realizada na conta (a de pagamento do cartão, se {@code accountId} for
     * nulo) na data {@code paidOn} e marca a fatura como paga (RN-04). Usado pela tela e pelo lançamento automático do
     * Open Finance. Devolve o lançamento do pagamento.
     */
    @Transactional
    public Movement pay(UUID userId, UUID invoiceId, UUID accountId, LocalDate paidOn) {
        Invoice invoice = invoices.findByIdAndUserId(invoiceId, userId)
                .orElseThrow(() -> new NotFoundException("Fatura não encontrada"));
        if (invoice.getStatus() == InvoiceStatus.PAID) {
            throw new BusinessException("Essa fatura já está paga");
        }
        BigDecimal total = invoices.totalOf(invoice.getId());
        if (total.signum() <= 0) {
            throw new BusinessException("A fatura está vazia");
        }
        CreditCard card = cards.findById(invoice.getCardId()).orElseThrow();
        UUID payFrom = accountId != null ? accountId : card.getPaymentAccountId();

        Movement payment = new Movement();
        payment.setUserId(userId);
        payment.setKind(MovementKind.EXPENSE);
        payment.setStatus(MovementStatus.DONE);
        payment.setAmount(total);
        payment.setOccurredOn(paidOn);
        payment.setDescription("Fatura " + card.getName() + " " + YearMonth.from(invoice.getReferenceMonth()));
        payment.setAccountId(accounts.get(userId, payFrom).getId());
        payment.setPaidInvoiceId(invoice.getId());
        movements.save(payment);
        invoice.setStatus(InvoiceStatus.PAID);
        invoices.flush();
        return payment;
    }

    /** Faturas para a resposta, com totais e pagamentos de todas as faturas em duas consultas. */
    public List<InvoiceResponse> toResponses(List<Invoice> list, LocalDate today) {
        if (list.isEmpty()) return List.of();
        List<UUID> ids = list.stream().map(Invoice::getId).toList();
        Map<UUID, Object[]> totals = new HashMap<>();
        for (Object[] row : invoices.totalsOf(ids)) totals.put((UUID) row[0], row);
        Map<UUID, UUID> payments = new HashMap<>();
        for (Object[] row : movements.paymentIdsOf(ids)) payments.put((UUID) row[0], (UUID) row[1]);
        return list.stream().map(i -> {
            BigDecimal total = (BigDecimal) totals.get(i.getId())[1];
            BigDecimal items = (BigDecimal) totals.get(i.getId())[2];
            return new InvoiceResponse(i.getId(), i.getCardId(), YearMonth.from(i.getReferenceMonth()).toString(),
                    i.getClosingDate(), i.getDueDate(), i.effectiveStatus(today), Money.toCents(total),
                    payments.get(i.getId()), i.isBankSynced(), Money.toCents(total.subtract(items)));
        }).toList();
    }

    /** A fatura do cartão que vence no mês; cria se ainda não existir. Paga ou não: é por onde o banco lança. */
    public Invoice invoiceDueIn(CreditCard card, YearMonth dueMonth) {
        return invoices.findByCardIdOrderByReferenceMonthAsc(card.getId()).stream()
                .filter(i -> YearMonth.from(i.getDueDate()).equals(dueMonth)).findFirst()
                .orElseGet(() -> create(card, InvoiceCalendar.referenceMonthDueIn(dueMonth, card.getClosingDay(),
                        card.getDueDay())));
    }

    /**
     * Troca os dias de fechamento e vencimento pelos do banco. Cada fatura continua no mês em que vence; as não pagas
     * ganham as datas novas. Se o fechamento passa para o outro lado do vencimento (28 e 5 viram 2 e 9), a competência
     * de todas anda um mês, para seguir sendo o mês em que a fatura fecha.
     */
    public void changeDays(CreditCard card, int closingDay, int dueDay) {
        if (card.getClosingDay() == closingDay && card.getDueDay() == dueDay) {
            return;
        }
        boolean before = card.getDueDay() > card.getClosingDay();
        boolean after = dueDay > closingDay;
        int shift = before == after ? 0 : after ? 1 : -1;
        card.setClosingDay((short) closingDay);
        card.setDueDay((short) dueDay);
        List<Invoice> list = new ArrayList<>(invoices.findByCardIdOrderByReferenceMonthAsc(card.getId()));
        if (shift > 0) {
            // da última para a primeira: duas faturas nunca ficam na mesma competência
            Collections.reverse(list);
        }
        for (Invoice i : list) {
            YearMonth ym = YearMonth.from(i.getReferenceMonth()).plusMonths(shift);
            i.setReferenceMonth(ym.atDay(1));
            if (i.getStatus() != InvoiceStatus.PAID) {
                i.setClosingDate(InvoiceCalendar.closingDate(ym, closingDay));
                i.setDueDate(InvoiceCalendar.dueDate(ym, closingDay, dueDay));
            }
            invoices.saveAndFlush(i);
        }
    }

    private Invoice create(CreditCard card, YearMonth ym) {
        Invoice i = new Invoice();
        i.setCardId(card.getId());
        i.setReferenceMonth(ym.atDay(1));
        i.setClosingDate(InvoiceCalendar.closingDate(ym, card.getClosingDay()));
        i.setDueDate(InvoiceCalendar.dueDate(ym, card.getClosingDay(), card.getDueDay()));
        return invoices.saveAndFlush(i);
    }

    /** Fatura onde entra uma compra feita no cartão em {@code purchaseDate}; cria se ainda não existir. */
    public Invoice invoiceFor(CreditCard card, LocalDate purchaseDate) {
        YearMonth ym = InvoiceCalendar.referenceMonthFor(purchaseDate, card.getClosingDay());
        Invoice invoice = invoices.findByCardIdAndReferenceMonth(card.getId(), ym.atDay(1))
                .orElseGet(() -> create(card, ym));
        if (invoice.getStatus() == InvoiceStatus.PAID) {
            throw new BusinessException("A fatura de " + ym + " do cartão " + card.getName()
                    + " já foi paga; desfaça o pagamento para lançar nela");
        }
        return invoice;
    }
}
