package com.cashme.card.controller;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.domain.entity.Invoice;
import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.card.dtos.CardDtos.CardNumberResponse;
import com.cashme.card.dtos.CardDtos.CardRequest;
import com.cashme.card.dtos.CardDtos.CardResponse;
import com.cashme.card.dtos.CardDtos.InvoiceMonthResponse;
import com.cashme.card.dtos.CardDtos.InvoiceResponse;
import com.cashme.card.dtos.CardDtos.MergeRequest;
import com.cashme.card.dtos.CardDtos.PayInvoiceRequest;
import com.cashme.card.repository.CardNumberRepository;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.card.repository.InvoiceRepository;
import com.cashme.card.service.CardMergeService;
import com.cashme.card.service.CardService;
import com.cashme.card.service.InvoiceMonthService;
import com.cashme.card.service.InvoiceService;
import com.cashme.common.Money;
import com.cashme.common.Months;
import com.cashme.common.NotFoundException;
import com.cashme.movement.domain.entity.Movement;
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
    private final CardNumberRepository numbers;
    private final CardService cardService;
    private final CardMergeService mergeService;
    private final InvoiceMonthService monthService;
    private final UserService users;
    private final InvoiceService invoiceService;

    public CardController(CreditCardRepository cards, InvoiceRepository invoices, MovementRepository movements,
            MovementService movementService, UserService users, InvoiceService invoiceService,
            CardNumberRepository numbers, CardService cardService, CardMergeService mergeService,
            InvoiceMonthService monthService) {
        this.numbers = numbers;
        this.cardService = cardService;
        this.mergeService = mergeService;
        this.monthService = monthService;
        this.invoiceService = invoiceService;
        this.cards = cards;
        this.invoices = invoices;
        this.movements = movements;
        this.movementService = movementService;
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
    @Operation(summary = "Cria a fatura de um banco com os cartões dela; só existe uma ativa por banco")
    public CardResponse create(@Valid @RequestBody CardRequest req) {
        return toResponse(cardService.create(CurrentUser.id(), req));
    }

    @PutMapping("/cards/{id}")
    @Transactional
    @Operation(summary = "Altera a fatura do banco. Fechamento e vencimento novos valem para faturas criadas daqui em diante")
    public CardResponse update(@PathVariable UUID id, @Valid @RequestBody CardRequest req) {
        return toResponse(cardService.update(CurrentUser.id(), id, req));
    }

    @PostMapping("/cards/{id}/merge")
    @Transactional
    @Operation(summary = "Junta esta fatura à de destino, do mesmo banco: move cartões, compras não pagas e assinaturas, "
            + "e arquiva esta. Não dá para desfazer")
    public CardResponse merge(@PathVariable UUID id, @Valid @RequestBody MergeRequest req) {
        mergeService.merge(CurrentUser.id(), id, req.targetCardId());
        return toResponse(findCard(req.targetCardId()));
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
        return invoiceService.toResponses(invoices.findByCardIdOrderByReferenceMonthAsc(card.getId()), today);
    }

    @GetMapping("/invoices")
    @Operation(summary = "Faturas de todos os cartões do usuário, numa chamada só")
    public List<InvoiceResponse> allInvoices() {
        UUID userId = CurrentUser.id();
        return invoiceService.toResponses(invoices.findAllOfUser(userId), users.today(userId));
    }

    @GetMapping("/invoices/month")
    @Operation(summary = "Faturas que vencem no mês, com as contas de cada uma e o total a pagar. "
            + "Sem mês, abre no da primeira fatura não paga")
    public InvoiceMonthResponse invoiceMonth(@RequestParam(required = false) String month) {
        return monthService.month(CurrentUser.id(), month == null ? null : Months.parse(month));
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
        LocalDate paidOn = req != null && req.paidOn() != null ? req.paidOn() : users.today(userId);
        invoiceService.pay(userId, id, req != null ? req.accountId() : null, paidOn);
        return toResponse(findInvoice(userId, id), users.today(userId));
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
        return cardService.find(CurrentUser.id(), id);
    }

    private Invoice findInvoice(UUID userId, UUID id) {
        return invoices.findByIdAndUserId(id, userId).orElseThrow(() -> new NotFoundException("Fatura não encontrada"));
    }

    private CardResponse toResponse(CreditCard c) {
        BigDecimal used = invoices.usedLimitOf(c.getId());
        return new CardResponse(c.getId(), c.getName(), Money.toCents(c.getLimitAmount()),
                Money.toCents(c.getLimitAmount().subtract(used)),
                c.getClosingDay(), c.getDueDay(), c.getPaymentAccountId(), c.isArchived(), c.getLastDigits(),
                c.getColor(), c.isVirtual(), c.getBank(), numbers.findByCardIdOrderByPositionAsc(c.getId()).stream()
                        .map(n -> new CardNumberResponse(n.getId(), n.getLastDigits(), n.isVirtual())).toList());
    }

    private InvoiceResponse toResponse(Invoice i, LocalDate today) {
        UUID paymentId = movements.findByPaidInvoiceId(i.getId()).map(Movement::getId).orElse(null);
        return new InvoiceResponse(i.getId(), i.getCardId(), YearMonth.from(i.getReferenceMonth()).toString(),
                i.getClosingDate(), i.getDueDate(), i.effectiveStatus(today), Money.toCents(invoices.totalOf(i.getId())),
                paymentId);
    }
}
