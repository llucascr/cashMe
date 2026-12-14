package com.cashme.card.controller;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.account.service.AccountService;
import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.domain.entity.Invoice;
import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.card.dtos.CardDtos.CardRequest;
import com.cashme.card.dtos.CardDtos.CardResponse;
import com.cashme.card.dtos.CardDtos.InvoiceResponse;
import com.cashme.card.dtos.CardDtos.PayInvoiceRequest;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.card.repository.InvoiceRepository;
import com.cashme.common.BusinessException;
import com.cashme.common.Money;
import com.cashme.common.NotFoundException;
import com.cashme.movement.domain.entity.Movement;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.domain.enums.MovementStatus;
import com.cashme.movement.dtos.MovementDtos.MovementResponse;
import com.cashme.movement.repository.MovementRepository;
import com.cashme.movement.service.MovementService;
import com.cashme.security.CurrentUser;
import com.cashme.user.service.UserService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api")
@Tag(name = "Cartões e faturas")
public class CardController {

    private final CreditCardRepository cards;
    private final InvoiceRepository invoices;
    private final MovementRepository movements;
    private final MovementService movementService;
    private final AccountService accounts;
    private final UserService users;

    public CardController(CreditCardRepository cards, InvoiceRepository invoices, MovementRepository movements,
            MovementService movementService, AccountService accounts, UserService users) {
        this.cards = cards;
        this.invoices = invoices;
        this.movements = movements;
        this.movementService = movementService;
        this.accounts = accounts;
        this.users = users;
    }

    @GetMapping("/cards")
    public List<CardResponse> list() {
        return cards.findByUserIdOrderByArchivedAscNameAsc(CurrentUser.id()).stream().map(this::toResponse).toList();
    }

    @GetMapping("/cards/{id}")
    public CardResponse get(@PathVariable UUID id) {
        return toResponse(findCard(id));
    }

    @PostMapping("/cards")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public CardResponse create(@Valid @RequestBody CardRequest req) {
        CreditCard card = new CreditCard();
        card.setUserId(CurrentUser.id());
        apply(card, req);
        return toResponse(cards.save(card));
    }

    @PutMapping("/cards/{id}")
    @Transactional
    @Operation(summary = "Altera o cartão. Fechamento e vencimento novos valem para faturas criadas daqui em diante")
    public CardResponse update(@PathVariable UUID id, @Valid @RequestBody CardRequest req) {
        CreditCard card = findCard(id);
        apply(card, req);
        return toResponse(card);
    }

    @DeleteMapping("/cards/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    @Operation(summary = "Arquiva o cartão")
    public void archive(@PathVariable UUID id) {
        findCard(id).setArchived(true);
    }

    @GetMapping("/cards/{id}/invoices")
    public List<InvoiceResponse> invoices(@PathVariable UUID id) {
        CreditCard card = findCard(id);
        LocalDate today = users.today(card.getUserId());
        return toResponses(invoices.findByCardIdOrderByReferenceMonthAsc(card.getId()), today);
    }

    @GetMapping("/invoices")
    @Operation(summary = "Faturas de todos os cartões do usuário, numa chamada só")
    public List<InvoiceResponse> allInvoices() {
        UUID userId = CurrentUser.id();
        return toResponses(invoices.findAllOfUser(userId), users.today(userId));
    }

    @GetMapping("/invoices/{id}")
    public InvoiceResponse invoice(@PathVariable UUID id) {
        UUID userId = CurrentUser.id();
        return toResponse(findInvoice(userId, id), users.today(userId));
    }

    @GetMapping("/invoices/{id}/movements")
    public List<MovementResponse> invoiceMovements(@PathVariable UUID id) {
        Invoice invoice = findInvoice(CurrentUser.id(), id);
        return movementService.toResponses(movements.findByInvoiceIdOrderByOccurredOnAsc(invoice.getId()));
    }

    @PostMapping("/invoices/{id}/payment")
    @Transactional
    @Operation(summary = "Paga a fatura inteira: cria uma saída realizada na conta e marca a fatura como paga")
    public InvoiceResponse pay(@PathVariable UUID id, @RequestBody(required = false) PayInvoiceRequest req) {
        UUID userId = CurrentUser.id();
        Invoice invoice = findInvoice(userId, id);
        if (invoice.getStatus() == InvoiceStatus.PAID) {
            throw new BusinessException("Essa fatura já está paga");
        }
        BigDecimal total = invoices.totalOf(invoice.getId());
        if (total.signum() <= 0) {
            throw new BusinessException("A fatura está vazia");
        }
        CreditCard card = cards.findById(invoice.getCardId()).orElseThrow();
        UUID accountId = req != null && req.accountId() != null ? req.accountId() : card.getPaymentAccountId();
        LocalDate paidOn = req != null && req.paidOn() != null ? req.paidOn() : users.today(userId);

        Movement payment = new Movement();
        payment.setUserId(userId);
        payment.setKind(MovementKind.EXPENSE);
        payment.setStatus(MovementStatus.DONE);
        payment.setAmount(total);
        payment.setOccurredOn(paidOn);
        payment.setDescription("Fatura " + card.getName() + " " + YearMonth.from(invoice.getReferenceMonth()));
        payment.setAccountId(accounts.get(userId, accountId).getId());
        payment.setPaidInvoiceId(invoice.getId());
        movements.save(payment);
        invoice.setStatus(InvoiceStatus.PAID);
        invoices.flush();
        return toResponse(invoice, users.today(userId));
    }

    @DeleteMapping("/invoices/{id}/payment")
    @Transactional
    @Operation(summary = "Desfaz o pagamento: apaga a saída e reabre a fatura")
    public InvoiceResponse unpay(@PathVariable UUID id) {
        UUID userId = CurrentUser.id();
        Invoice invoice = findInvoice(userId, id);
        movements.findByPaidInvoiceId(invoice.getId()).ifPresent(movements::delete);
        invoice.setStatus(InvoiceStatus.OPEN);
        invoices.flush();
        return toResponse(invoice, users.today(userId));
    }

    private CreditCard findCard(UUID id) {
        return cards.findByIdAndUserId(id, CurrentUser.id())
                .orElseThrow(() -> new NotFoundException("Cartão não encontrado"));
    }

    private Invoice findInvoice(UUID userId, UUID id) {
        return invoices.findByIdAndUserId(id, userId).orElseThrow(() -> new NotFoundException("Fatura não encontrada"));
    }

    private void apply(CreditCard card, CardRequest req) {
        card.setName(req.name().trim());
        card.setLimitAmount(req.limitAmount());
        card.setClosingDay((short) req.closingDay());
        card.setDueDay((short) req.dueDay());
        card.setPaymentAccountId(accounts.get(card.getUserId(), req.paymentAccountId()).getId());
        card.setArchived(req.archived());
        card.setLastDigits(req.lastDigits());
        card.setColor(req.color() != null ? req.color() : "VIOLET");
        card.setVirtual(req.virtual());
    }

    private CardResponse toResponse(CreditCard c) {
        BigDecimal used = c.getId() == null ? Money.ZERO : invoices.usedLimitOf(c.getId());
        return new CardResponse(c.getId(), c.getName(), Money.toCents(c.getLimitAmount()),
                Money.toCents(c.getLimitAmount().subtract(used)),
                c.getClosingDay(), c.getDueDay(), c.getPaymentAccountId(), c.isArchived(), c.getLastDigits(),
                c.getColor(), c.isVirtual());
    }

    /** Como toResponse, mas com totais e pagamentos de todas as faturas em duas consultas. */
    private List<InvoiceResponse> toResponses(List<Invoice> list, LocalDate today) {
        if (list.isEmpty()) return List.of();
        List<UUID> ids = list.stream().map(Invoice::getId).toList();
        Map<UUID, BigDecimal> totals = new HashMap<>();
        for (Object[] row : invoices.totalsOf(ids)) totals.put((UUID) row[0], (BigDecimal) row[1]);
        Map<UUID, UUID> payments = new HashMap<>();
        for (Object[] row : movements.paymentIdsOf(ids)) payments.put((UUID) row[0], (UUID) row[1]);
        return list.stream().map(i -> new InvoiceResponse(i.getId(), i.getCardId(),
                YearMonth.from(i.getReferenceMonth()).toString(), i.getClosingDate(), i.getDueDate(),
                i.effectiveStatus(today), Money.toCents(totals.getOrDefault(i.getId(), Money.ZERO)),
                payments.get(i.getId()))).toList();
    }

    private InvoiceResponse toResponse(Invoice i, LocalDate today) {
        UUID paymentId = movements.findByPaidInvoiceId(i.getId()).map(Movement::getId).orElse(null);
        return new InvoiceResponse(i.getId(), i.getCardId(), YearMonth.from(i.getReferenceMonth()).toString(),
                i.getClosingDate(), i.getDueDate(), i.effectiveStatus(today), Money.toCents(invoices.totalOf(i.getId())),
                paymentId);
    }
}
