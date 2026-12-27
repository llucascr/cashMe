package com.cashme.openfinance.service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.account.domain.entity.Account;
import com.cashme.account.domain.enums.AccountType;
import com.cashme.account.repository.AccountRepository;
import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.domain.entity.Invoice;
import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.card.repository.InvoiceRepository;
import com.cashme.card.service.InvoiceCalendar;
import com.cashme.card.service.InvoiceService;
import com.cashme.common.Money;
import com.cashme.movement.domain.entity.Movement;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.domain.enums.MovementStatus;
import com.cashme.movement.dtos.MovementDtos.MovementRequest;
import com.cashme.movement.repository.MovementRepository;
import com.cashme.movement.service.MovementService;
import com.cashme.openfinance.domain.entity.BankAccount;
import com.cashme.openfinance.domain.entity.BankConnection;
import com.cashme.openfinance.domain.entity.BankTransaction;
import com.cashme.openfinance.domain.enums.BankAccountType;
import com.cashme.openfinance.domain.enums.BankTxDirection;
import com.cashme.openfinance.domain.enums.PostingOutcome;
import com.cashme.openfinance.repository.BankAccountRepository;
import com.cashme.openfinance.repository.BankConnectionRepository;
import com.cashme.openfinance.repository.BankTransactionRepository;
import com.cashme.openfinance.service.MovementMatcher.Candidate;
import com.cashme.openfinance.service.MovementMatcher.Mode;
import com.cashme.openfinance.service.MovementMatcher.Target;

/**
 * Lançamento automático (US-04): cada transação do banco que pode virar lançamento é reconhecida como um lançamento
 * que já existe ou vira um lançamento realizado novo. O que já está lançado é a verdade: nada existente é alterado
 * (RF-10). Os lançamentos novos passam pelos caminhos de sempre ({@link MovementService#create} e
 * {@link InvoiceService#pay}), com as mesmas regras de fatura e de saldo.
 */
@Service
public class AutoPostingService {

    /** Até quantos dias do vencimento um débito do valor da fatura é o pagamento dela (RF-13). */
    static final int PAYMENT_DAYS = 5;
    private static final Logger log = LoggerFactory.getLogger(AutoPostingService.class);

    private final BankTransactionRepository bankTransactions;
    private final BankAccountRepository bankAccounts;
    private final BankConnectionRepository connections;
    private final AccountRepository accounts;
    private final CreditCardRepository cards;
    private final InvoiceRepository invoices;
    private final MovementRepository movements;
    private final MovementService movementService;
    private final InvoiceService invoiceService;

    public AutoPostingService(BankTransactionRepository bankTransactions, BankAccountRepository bankAccounts,
            BankConnectionRepository connections, AccountRepository accounts, CreditCardRepository cards,
            InvoiceRepository invoices, MovementRepository movements, MovementService movementService,
            InvoiceService invoiceService) {
        this.bankTransactions = bankTransactions;
        this.bankAccounts = bankAccounts;
        this.connections = connections;
        this.accounts = accounts;
        this.cards = cards;
        this.invoices = invoices;
        this.movements = movements;
        this.movementService = movementService;
        this.invoiceService = invoiceService;
    }

    /** Lança o que estiver pendente em todas as contas do banco do usuário. */
    @Transactional
    public void postPending(UUID userId) {
        new Run(userId).execute();
    }

    /** Uma passada do lançamento automático, com o estado que ela precisa. */
    private final class Run {

        private final UUID userId;
        private final Map<UUID, BankAccount> bankAccountById = new HashMap<>();
        private final Map<UUID, LocalDate> cutoffByConnection = new HashMap<>();
        private final Map<UUID, Optional<Account>> accountCache = new HashMap<>();
        private final Map<UUID, Optional<CreditCard>> cardCache = new HashMap<>();
        /** Lados já usados: "movementId:direção". */
        private final Set<String> used = new HashSet<>();
        private final Set<UUID> done = new HashSet<>();
        private List<BankTransaction> open;
        private int posted;
        private int matched;

        Run(UUID userId) {
            this.userId = userId;
        }

        void execute() {
            for (BankAccount a : bankAccounts.findByUserId(userId)) {
                bankAccountById.put(a.getId(), a);
            }
            if (bankAccountById.isEmpty()) {
                return;
            }
            for (BankConnection c : connections.findByUserIdOrderByCreatedAtAsc(userId)) {
                cutoffByConnection.put(c.getId(), c.getCutoffDate());
            }
            for (Object[] row : bankTransactions.linkedMovements(userId)) {
                used.add(key((UUID) row[0], (BankTxDirection) row[1]));
            }
            open = bankTransactions.lockOpenOf(bankAccountById.keySet());
            for (BankTransaction t : open) {
                if (done.contains(t.getId())) {
                    continue;
                }
                PostingOutcome blocked = eligibility(t);
                if (blocked != null) {
                    t.setOutcome(blocked);
                    continue;
                }
                post(t);
            }
            if (posted + matched > 0) {
                log.info("Open Finance: {} lançadas e {} reconhecidas", posted, matched);
            }
        }

        private PostingOutcome eligibility(BankTransaction t) {
            BankAccount a = bankAccountById.get(t.getBankAccountId());
            LocalDate cutoff = cutoffByConnection.get(a.getConnectionId());
            boolean invoiceTotal = a.getType() == BankAccountType.CREDIT && t.getDirection() == BankTxDirection.CREDIT
                    && linkedCard(a).map(card -> invoiceWithTotal(card, t).isPresent()).orElse(false);
            return BankTransactionRules.eligibility(t, a.getType(), cutoff, linkUsable(a), invoiceTotal);
        }

        private boolean linkUsable(BankAccount a) {
            if (a.getType() == BankAccountType.CREDIT) {
                return linkedCard(a).filter(c -> !c.isArchived()).isPresent();
            }
            return linkedAccount(a).filter(acc -> !acc.isArchived()).isPresent();
        }

        private void post(BankTransaction t) {
            BankAccount a = bankAccountById.get(t.getBankAccountId());
            if (a.getType() == BankAccountType.CREDIT) {
                postCardPurchase(t, linkedCard(a).orElseThrow());
                return;
            }
            Account account = linkedAccount(a).orElseThrow();
            if (counterpartWaitingLink(t)) {
                // a outra metade de uma possível economia está numa conta ainda sem ligação: espera, para virar uma
                // transferência só quando as duas contas estiverem ligadas
                t.setOutcome(PostingOutcome.WAITING_LINK);
                return;
            }
            Optional<BankTransaction> pair = transferPair(t, account);
            if (pair.isPresent()) {
                postTransfer(t, pair.get(), account);
                return;
            }
            if (t.getDirection() == BankTxDirection.DEBIT && tryInvoicePayment(t, account)) {
                return;
            }
            Target target = new Target(Mode.ACCOUNT,
                    t.getDirection() == BankTxDirection.DEBIT ? MovementKind.EXPENSE : MovementKind.INCOME,
                    t.getAmount(), t.getOccurredOn(), null);
            List<Movement> found = t.getDirection() == BankTxDirection.DEBIT
                    ? movements.findOutgoingCandidates(userId, account.getId(), t.getAmount(),
                            t.getOccurredOn().minusDays(MovementMatcher.MAX_DAYS),
                            t.getOccurredOn().plusDays(MovementMatcher.MAX_DAYS))
                    : movements.findIncomingCandidates(userId, account.getId(), t.getAmount(),
                            t.getOccurredOn().minusDays(MovementMatcher.MAX_DAYS),
                            t.getOccurredOn().plusDays(MovementMatcher.MAX_DAYS));
            if (matchAndLink(t, target, found)) {
                return;
            }
            UUID id = create(target.kind(), t, account.getId(), null, null);
            link(t, id, PostingOutcome.POSTED);
        }

        /**
         * A outra metade de uma economia (RF-14): débito numa conta e crédito de mesmo valor no mesmo dia numa outra
         * conta ligada, sendo exatamente uma delas reserva.
         */
        private Optional<BankTransaction> transferPair(BankTransaction t, Account account) {
            BankTxDirection other = t.getDirection() == BankTxDirection.DEBIT ? BankTxDirection.CREDIT
                    : BankTxDirection.DEBIT;
            for (BankTransaction o : open) {
                if (o == t || done.contains(o.getId()) || o.getDirection() != other
                        || !o.getOccurredOn().equals(t.getOccurredOn()) || o.getAmount().compareTo(t.getAmount()) != 0) {
                    continue;
                }
                BankAccount oa = bankAccountById.get(o.getBankAccountId());
                if (oa.getType() != BankAccountType.BANK || eligibility(o) != null) {
                    continue;
                }
                Account oAccount = linkedAccount(oa).orElseThrow();
                boolean oneReserve = (account.getType() == AccountType.RESERVE)
                        != (oAccount.getType() == AccountType.RESERVE);
                if (oneReserve && !oAccount.getId().equals(account.getId())) {
                    return Optional.of(o);
                }
            }
            return Optional.empty();
        }

        /**
         * Há, numa conta do banco do usuário ainda sem ligação, uma transação de mesmo valor, no mesmo dia e na direção
         * oposta, que já poderia virar lançamento se a conta estivesse ligada.
         */
        private boolean counterpartWaitingLink(BankTransaction t) {
            for (BankTransaction o : open) {
                if (o == t || done.contains(o.getId()) || o.getDirection() == t.getDirection()
                        || !o.getOccurredOn().equals(t.getOccurredOn()) || o.getAmount().compareTo(t.getAmount()) != 0) {
                    continue;
                }
                BankAccount oa = bankAccountById.get(o.getBankAccountId());
                if (oa.getType() == BankAccountType.BANK && eligibility(o) == PostingOutcome.WAITING_LINK) {
                    return true;
                }
            }
            return false;
        }

        private void postTransfer(BankTransaction t, BankTransaction pair, Account account) {
            BankTransaction debit = t.getDirection() == BankTxDirection.DEBIT ? t : pair;
            BankTransaction credit = debit == t ? pair : t;
            UUID from = debit == t ? account.getId()
                    : linkedAccount(bankAccountById.get(debit.getBankAccountId())).orElseThrow().getId();
            UUID to = credit == t ? account.getId()
                    : linkedAccount(bankAccountById.get(credit.getBankAccountId())).orElseThrow().getId();
            Target target = new Target(Mode.TRANSFER, MovementKind.TRANSFER, t.getAmount(), t.getOccurredOn(), null);
            List<Movement> found = movements.findTransferCandidates(userId, from, to, t.getAmount(),
                    t.getOccurredOn().minusDays(MovementMatcher.MAX_DAYS),
                    t.getOccurredOn().plusDays(MovementMatcher.MAX_DAYS));
            Optional<Candidate> hit = MovementMatcher.match(target, candidates(found, debit.getDirection()).stream()
                    .filter(c -> !used.contains(key(c.id(), credit.getDirection()))).toList());
            if (hit.isPresent()) {
                link(debit, hit.get().id(), PostingOutcome.MATCHED);
                link(credit, hit.get().id(), PostingOutcome.MATCHED);
                return;
            }
            UUID id = create(MovementKind.TRANSFER, debit, from, null, to);
            link(debit, id, PostingOutcome.POSTED);
            link(credit, id, PostingOutcome.POSTED);
        }

        /**
         * Débito na conta de pagamento de um cartão com o valor igual ao total de uma fatura que vence a até 5 dias
         * (RF-13): reconhece o pagamento que existe ou paga a fatura. Um lançamento comum de mesmo valor já lançado
         * na conta também é a verdade, e então nada é pago.
         */
        private boolean tryInvoicePayment(BankTransaction t, Account account) {
            for (CreditCard card : cards.findByUserIdAndPaymentAccountId(userId, account.getId())) {
                Optional<Invoice> invoice = invoiceWithTotal(card, t);
                if (invoice.isEmpty()) {
                    continue;
                }
                Invoice inv = invoice.get();
                if (inv.getStatus() == InvoiceStatus.PAID) {
                    Optional<Movement> payment = movements.findByPaidInvoiceId(inv.getId());
                    if (payment.isPresent() && !used.contains(key(payment.get().getId(), t.getDirection()))) {
                        link(t, payment.get().getId(), PostingOutcome.MATCHED);
                        return true;
                    }
                    continue;
                }
                List<Movement> manual = movements.findOutgoingCandidates(userId, account.getId(), t.getAmount(),
                        t.getOccurredOn().minusDays(MovementMatcher.MAX_DAYS),
                        t.getOccurredOn().plusDays(MovementMatcher.MAX_DAYS));
                Target target = new Target(Mode.ACCOUNT, MovementKind.EXPENSE, t.getAmount(), t.getOccurredOn(),
                        null);
                if (matchAndLink(t, target, manual)) {
                    return true;
                }
                Movement payment = invoiceService.pay(userId, inv.getId(), account.getId(), t.getOccurredOn());
                link(t, payment.getId(), PostingOutcome.POSTED);
                return true;
            }
            return false;
        }

        /** Fatura do cartão com o total igual ao valor da transação e vencimento a até 5 dias da data dela. */
        private Optional<Invoice> invoiceWithTotal(CreditCard card, BankTransaction t) {
            for (Invoice inv : invoices.findByCardIdOrderByReferenceMonthAsc(card.getId())) {
                long days = Math.abs(ChronoUnit.DAYS.between(inv.getDueDate(), t.getOccurredOn()));
                if (days <= PAYMENT_DAYS && invoices.totalOf(inv.getId()).compareTo(t.getAmount()) == 0) {
                    return Optional.of(inv);
                }
            }
            return Optional.empty();
        }

        /** Compra no cartão ligado (RF-12): reconhece a compra de mesmo valor na mesma fatura ou lança uma nova. */
        private void postCardPurchase(BankTransaction t, CreditCard card) {
            YearMonth ym = InvoiceCalendar.referenceMonthFor(t.getOccurredOn(), card.getClosingDay());
            Optional<Invoice> invoice = invoices.findByCardIdAndReferenceMonth(card.getId(), ym.atDay(1));
            if (invoice.isPresent()) {
                Target target = new Target(Mode.CARD, MovementKind.EXPENSE, t.getAmount(), t.getOccurredOn(),
                        invoice.get().getId());
                if (matchAndLink(t, target,
                        movements.findCardCandidates(userId, card.getId(), invoice.get().getId(), t.getAmount()))) {
                    return;
                }
                if (invoice.get().getStatus() == InvoiceStatus.PAID) {
                    // não dá para lançar numa fatura paga sem mexer nela: o usuário decide
                    t.setOutcome(PostingOutcome.NEEDS_ATTENTION);
                    return;
                }
            }
            UUID id = create(MovementKind.EXPENSE, t, null, card.getId(), null);
            link(t, id, PostingOutcome.POSTED);
        }

        private boolean matchAndLink(BankTransaction t, Target target, List<Movement> found) {
            Optional<Candidate> hit = MovementMatcher.match(target, candidates(found, t.getDirection()));
            hit.ifPresent(c -> link(t, c.id(), PostingOutcome.MATCHED));
            return hit.isPresent();
        }

        private List<Candidate> candidates(List<Movement> found, BankTxDirection side) {
            return found.stream().filter(m -> !used.contains(key(m.getId(), side)))
                    .map(m -> new Candidate(m.getId(), m.getKind(), m.getAmount(), m.getOccurredOn(),
                            m.getInvoiceId(), m.getPaidInvoiceId(), m.getCreatedAt()))
                    .toList();
        }

        private UUID create(MovementKind kind, BankTransaction t, UUID accountId, UUID cardId, UUID destinationId) {
            MovementRequest req = new MovementRequest(kind, MovementStatus.DONE, Money.toCents(t.getAmount()),
                    t.getOccurredOn(), t.getDescription(), accountId, cardId, destinationId, null, null, null, null);
            return movementService.create(userId, req).get(0).id();
        }

        private void link(BankTransaction t, UUID movementId, PostingOutcome outcome) {
            t.setMovementId(movementId);
            t.setOutcome(outcome);
            used.add(key(movementId, t.getDirection()));
            done.add(t.getId());
            if (outcome == PostingOutcome.POSTED) {
                posted++;
            } else {
                matched++;
            }
        }

        private Optional<Account> linkedAccount(BankAccount a) {
            if (a.getLinkedAccountId() == null) {
                return Optional.empty();
            }
            return accountCache.computeIfAbsent(a.getLinkedAccountId(),
                    id -> accounts.findByIdAndUserId(id, userId));
        }

        private Optional<CreditCard> linkedCard(BankAccount a) {
            if (a.getLinkedCardId() == null) {
                return Optional.empty();
            }
            return cardCache.computeIfAbsent(a.getLinkedCardId(), id -> cards.findByIdAndUserId(id, userId));
        }
    }

    private static String key(UUID movementId, BankTxDirection side) {
        return movementId + ":" + side;
    }
}
