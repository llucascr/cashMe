package com.cashme.openfinance.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.domain.entity.Invoice;
import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.card.repository.InvoiceRepository;
import com.cashme.card.service.CardService;
import com.cashme.card.service.InvoiceService;
import com.cashme.movement.domain.entity.InstallmentGroup;
import com.cashme.movement.domain.entity.Movement;
import com.cashme.movement.domain.enums.BankState;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.domain.enums.MovementStatus;
import com.cashme.movement.repository.InstallmentGroupRepository;
import com.cashme.movement.repository.MovementRepository;
import com.cashme.openfinance.domain.entity.BankAccount;
import com.cashme.openfinance.domain.entity.BankBill;
import com.cashme.openfinance.domain.entity.BankConnection;
import com.cashme.openfinance.domain.entity.BankTransaction;
import com.cashme.openfinance.domain.enums.BankAccountType;
import com.cashme.openfinance.domain.enums.BankTxDirection;
import com.cashme.openfinance.domain.enums.PostingOutcome;
import com.cashme.openfinance.repository.BankAccountRepository;
import com.cashme.openfinance.repository.BankBillRepository;
import com.cashme.openfinance.repository.BankConnectionRepository;
import com.cashme.openfinance.repository.BankTransactionRepository;
import com.cashme.user.service.UserService;

/**
 * Deixa a fatura ligada a um cartão do banco igual à do banco (spec 006): limite, datas, compras (inclusive pendentes,
 * parcelas futuras e as de antes da conexão), estornos e o total da fatura fechada. O banco é a verdade; o que só
 * existe no CashMe fica na fatura sem somar, e nada é apagado.
 */
@Service
public class BankInvoiceService {

    /** Diferença aceita entre a parcela do banco e a do CashMe: a divisão põe os centavos que sobram na primeira. */
    private static final BigDecimal INSTALLMENT_CENTS = new BigDecimal("0.99");
    private static final int MAX_DAYS = 3;
    private static final Logger log = LoggerFactory.getLogger(BankInvoiceService.class);

    private final BankAccountRepository bankAccounts;
    private final BankBillRepository bills;
    private final BankTransactionRepository transactions;
    private final BankConnectionRepository connections;
    private final CreditCardRepository cards;
    private final InvoiceRepository invoices;
    private final MovementRepository movements;
    private final InstallmentGroupRepository groups;
    private final InvoiceService invoiceService;
    private final CardService cardService;
    private final UserService users;

    public BankInvoiceService(BankAccountRepository bankAccounts, BankBillRepository bills,
            BankTransactionRepository transactions, BankConnectionRepository connections, CreditCardRepository cards,
            InvoiceRepository invoices, MovementRepository movements, InstallmentGroupRepository groups,
            InvoiceService invoiceService, CardService cardService, UserService users) {
        this.bankAccounts = bankAccounts;
        this.bills = bills;
        this.transactions = transactions;
        this.connections = connections;
        this.cards = cards;
        this.invoices = invoices;
        this.movements = movements;
        this.groups = groups;
        this.invoiceService = invoiceService;
        this.cardService = cardService;
        this.users = users;
    }

    /** Confere todas as faturas do usuário com o que já foi lido do banco. */
    @Transactional
    public void sync(UUID userId) {
        List<CreditCard> all = cards.findByUserIdOrderByArchivedAscNameAsc(userId);
        Map<UUID, List<BankAccount>> byCard = new HashMap<>();
        List<UUID> waiting = new ArrayList<>();
        Set<UUID> active = all.stream().filter(c -> !c.isArchived()).map(CreditCard::getId).collect(Collectors.toSet());
        for (BankAccount a : bankAccounts.findByUserId(userId)) {
            if (a.getType() != BankAccountType.CREDIT) {
                continue;
            }
            if (a.getLinkedCardId() != null && active.contains(a.getLinkedCardId())) {
                byCard.computeIfAbsent(a.getLinkedCardId(), k -> new ArrayList<>()).add(a);
            } else {
                waiting.add(a.getId());
            }
        }
        if (!waiting.isEmpty()) {
            transactions.lockAllOf(waiting).stream().filter(t -> !linked(t))
                    .forEach(t -> t.setOutcome(PostingOutcome.WAITING_LINK));
        }
        if (!byCard.isEmpty()) {
            cards.lockAll(userId, byCard.keySet());
        }
        for (CreditCard card : all) {
            List<BankAccount> own = byCard.get(card.getId());
            if (own != null) {
                new Run(userId, card, own).execute();
            } else {
                release(card);
            }
        }
        movements.flush();
        invoices.flush();
    }

    /** O banco retirou a transação: o lançamento que ela criou fica guardado sem somar, e o manual volta a ser manual. */
    @Transactional
    public void remove(BankTransaction t) {
        if (t.getMovementId() != null) {
            movements.findById(t.getMovementId()).ifPresent(m -> m.setBankState(
                    t.getOutcome() == PostingOutcome.POSTED ? BankState.REMOVED : BankState.NONE));
        }
        transactions.delete(t);
    }

    /** Sem banco ligado, a fatura volta a ser a soma do que está nela. */
    private void release(CreditCard card) {
        card.setBankAvailableLimit(null);
        for (Invoice i : invoices.findByCardIdOrderByReferenceMonthAsc(card.getId())) {
            i.setBankSynced(false);
            i.setBankTotal(null);
        }
    }

    private static boolean linked(BankTransaction t) {
        return t.getOutcome() == PostingOutcome.POSTED || t.getOutcome() == PostingOutcome.MATCHED;
    }

    private static MovementKind kindOf(BankTransaction t) {
        return t.getDirection() == BankTxDirection.DEBIT ? MovementKind.EXPENSE : MovementKind.INCOME;
    }

    /** A conferência de uma fatura (um banco), com os cartões do banco ligados a ela. */
    private final class Run {

        private final UUID userId;
        private final CreditCard card;
        private final List<BankAccount> accounts;
        /** Com mais de um cartão do banco na mesma fatura, os totais e limites de cada um não valem para ela toda. */
        private final boolean single;
        private final LocalDate today;
        private final Map<String, BankBill> billById = new HashMap<>();
        /** Por cartão do banco: mês do vencimento → fechamento informado. */
        private final Map<UUID, Map<YearMonth, LocalDate>> closings = new HashMap<>();
        /** Meses entre o mês previsto pela Pluggy e o do vencimento, visto nas compras que têm os dois. */
        private final Map<UUID, Long> forecastShift = new HashMap<>();
        private final Map<YearMonth, Invoice> invoiceByDue = new HashMap<>();
        private final Set<UUID> created = new HashSet<>();
        private int posted;
        private int matched;

        Run(UUID userId, CreditCard card, List<BankAccount> accounts) {
            this.userId = userId;
            this.card = card;
            this.accounts = accounts;
            this.single = accounts.size() == 1;
            this.today = users.today(userId);
        }

        void execute() {
            List<UUID> ids = accounts.stream().map(BankAccount::getId).toList();
            List<BankBill> bankBills = bills.findByBankAccountIdIn(ids).stream()
                    .sorted(Comparator.comparing(BankBill::getDueDate)).toList();
            List<BankTransaction> all = transactions.lockAllOf(ids);
            readCard(bankBills);
            for (BankBill b : bankBills) {
                billById.put(b.getPluggyBillId(), b);
                if (b.getClosingDate() != null) {
                    closingsOf(b.getBankAccountId()).put(YearMonth.from(b.getDueDate()), b.getClosingDate());
                }
            }
            for (BankAccount a : accounts) {
                if (a.getCloseDate() != null && a.getDueDate() != null) {
                    closingsOf(a.getId()).putIfAbsent(YearMonth.from(a.getDueDate()), a.getCloseDate());
                }
            }
            for (BankTransaction t : all) {
                BankBill b = t.getPluggyBillId() == null ? null : billById.get(t.getPluggyBillId());
                YearMonth forecast = BankInvoiceRules.month(t.getBillForecast());
                if (b != null && forecast != null) {
                    forecastShift.put(t.getBankAccountId(),
                            ChronoUnit.MONTHS.between(forecast, YearMonth.from(b.getDueDate())));
                }
            }
            for (Invoice i : invoices.findByCardIdOrderByReferenceMonthAsc(card.getId())) {
                invoiceByDue.put(YearMonth.from(i.getDueDate()), i);
            }
            post(all);
            applyBills(bankBills, all);
            if (posted + matched > 0) {
                log.info("Fatura do banco: {} lançadas e {} reconhecidas", posted, matched);
            }
        }

        private Map<YearMonth, LocalDate> closingsOf(UUID bankAccountId) {
            return closings.computeIfAbsent(bankAccountId, k -> new HashMap<>());
        }

        /** Limite e dias de fechamento e vencimento. */
        private void readCard(List<BankBill> bankBills) {
            if (!single) {
                card.setBankAvailableLimit(null);
                return;
            }
            BankAccount a = accounts.getFirst();
            if (a.getCreditLimit() != null) {
                card.setLimitAmount(a.getCreditLimit());
            }
            card.setBankAvailableLimit(a.getAvailableLimit());
            LocalDate closing = a.getCloseDate();
            LocalDate due = a.getDueDate();
            if (closing == null || due == null) {
                BankBill last = bankBills.stream().filter(b -> b.getClosingDate() != null)
                        .reduce((x, y) -> y).orElse(null);
                if (last == null) {
                    return;
                }
                closing = last.getClosingDate();
                due = last.getDueDate();
            }
            // fechamento e vencimento a mais de um mês um do outro não cabem no calendário das faturas
            if (closing.isBefore(due) && closing.plusMonths(1).isAfter(due)) {
                invoiceService.changeDays(card, closing.getDayOfMonth(), due.getDayOfMonth());
            }
        }

        /** Em que fatura a transação cai: a que o banco disse, a que ele prevê ou a da data. */
        private YearMonth dueMonth(BankTransaction t) {
            BankBill b = t.getPluggyBillId() == null ? null : billById.get(t.getPluggyBillId());
            if (b != null) {
                return YearMonth.from(b.getDueDate());
            }
            YearMonth forecast = BankInvoiceRules.month(t.getBillForecast());
            if (forecast != null) {
                return forecast.plusMonths(forecastShift.getOrDefault(t.getBankAccountId(), 0L));
            }
            return byDate(t.getBankAccountId(), BankInvoiceRules.effectiveDate(t));
        }

        private YearMonth byDate(UUID bankAccountId, LocalDate date) {
            return BankInvoiceRules.dueMonth(date, card.getClosingDay(), card.getDueDay(), closingsOf(bankAccountId));
        }

        private Invoice invoiceDueIn(YearMonth due) {
            return invoiceByDue.computeIfAbsent(due, d -> {
                Invoice i = invoiceService.invoiceDueIn(card, d);
                created.add(i.getId());
                return i;
            });
        }

        private void post(List<BankTransaction> all) {
            Map<UUID, Movement> own = movements.findByUserIdAndCardId(userId, card.getId()).stream()
                    .collect(Collectors.toMap(Movement::getId, m -> m));
            Set<UUID> used = transactions.linkedMovements(userId).stream().map(row -> (UUID) row[0])
                    .collect(Collectors.toCollection(HashSet::new));
            List<BankTransaction> open = new ArrayList<>();
            for (BankTransaction t : all) {
                if (linked(t)) {
                    // sem lançamento, o usuário o excluiu: não volta
                    if (t.getMovementId() != null && own.containsKey(t.getMovementId())) {
                        follow(t, own.get(t.getMovementId()));
                    }
                } else if (t.isBillPayment() || paysAnInvoice(t) || t.getAmount().signum() == 0) {
                    // o pagamento é lançado pelo lado da conta
                    t.setOutcome(PostingOutcome.NOT_POSTABLE);
                } else {
                    open.add(t);
                }
            }
            Map<UUID, Short> counts = groups
                    .findAllById(own.values().stream().map(Movement::getInstallmentGroupId).filter(Objects::nonNull)
                            .collect(Collectors.toSet()))
                    .stream().collect(Collectors.toMap(InstallmentGroup::getId, InstallmentGroup::getInstallmentsCount));
            // primeiro o que é igual na mesma fatura, para uma compra parecida não tomar o lugar da certa
            recognize(open, own.values(), used, t -> {
                Invoice i = invoiceByDue.get(dueMonth(t));
                return m -> i != null && i.getId().equals(m.getInvoiceId()) && m.getAmount().compareTo(t.getAmount()) == 0;
            });
            recognize(open, own.values(), used, t -> {
                Invoice i = invoiceByDue.get(dueMonth(t));
                return m -> i != null && i.getId().equals(m.getInvoiceId()) && t.getInstallmentNumber() != null
                        && t.getInstallmentNumber().equals(m.getInstallmentNumber())
                        && Objects.equals(t.getTotalInstallments(), counts.get(m.getInstallmentGroupId()))
                        && m.getAmount().subtract(t.getAmount()).abs().compareTo(INSTALLMENT_CENTS) <= 0;
            });
            recognize(open, own.values(), used, t -> m -> m.getBankState() != BankState.IN_BANK
                    && m.getAmount().compareTo(t.getAmount()) == 0 && days(t, m) <= MAX_DAYS);
            for (BankTransaction t : open) {
                create(t);
            }
        }

        /** Crédito sem identificação no valor de uma fatura que vence por perto: é o pagamento dela, não um estorno. */
        private boolean paysAnInvoice(BankTransaction t) {
            if (t.getDirection() != BankTxDirection.CREDIT) {
                return false;
            }
            return billById.values().stream().anyMatch(b -> near(b.getDueDate(), t) && same(b.getTotal(), t))
                    || invoiceByDue.values().stream()
                            .anyMatch(i -> near(i.getDueDate(), t) && same(invoices.totalOf(i.getId()), t));
        }

        private static boolean near(LocalDate due, BankTransaction t) {
            return Math.abs(ChronoUnit.DAYS.between(due, t.getOccurredOn())) <= AutoPostingService.PAYMENT_DAYS;
        }

        private static boolean same(BigDecimal total, BankTransaction t) {
            return total.compareTo(t.getAmount()) == 0;
        }

        private void recognize(List<BankTransaction> open, Collection<Movement> own, Set<UUID> used,
                Function<BankTransaction, Predicate<Movement>> sameAs) {
            open.removeIf(t -> {
                Movement hit = own.stream()
                        .filter(m -> m.getKind() == kindOf(t) && !used.contains(m.getId())).filter(sameAs.apply(t))
                        .min(Comparator.<Movement>comparingLong(m -> days(t, m)).thenComparing(Movement::getCreatedAt)
                                .thenComparing(Movement::getId)).orElse(null);
                if (hit == null) {
                    return false;
                }
                used.add(hit.getId());
                t.setMovementId(hit.getId());
                // o que veio do banco e ele tinha retirado continua sendo do banco
                t.setOutcome(hit.getBankState() == BankState.REMOVED ? PostingOutcome.POSTED : PostingOutcome.MATCHED);
                matched++;
                follow(t, hit);
                return true;
            });
        }

        private static long days(BankTransaction t, Movement m) {
            return Math.abs(ChronoUnit.DAYS.between(BankInvoiceRules.effectiveDate(t), m.getOccurredOn()));
        }

        /** O lançamento acompanha o banco no valor e na fatura; descrição, tags e a data do manual ficam. */
        private void follow(BankTransaction t, Movement m) {
            m.setBankState(BankState.IN_BANK);
            m.setStatus(MovementStatus.DONE);
            m.setAmount(t.getAmount());
            m.setInvoiceId(invoiceDueIn(dueMonth(t)).getId());
            if (t.getOutcome() == PostingOutcome.POSTED) {
                m.setOccurredOn(BankInvoiceRules.effectiveDate(t));
                m.setKind(kindOf(t));
            }
            if (m.getCardNumberId() == null) {
                m.setCardNumberId(cardService.numberFor(card, t.getCardEnding()));
            }
        }

        private void create(BankTransaction t) {
            Movement m = new Movement();
            m.setUserId(userId);
            m.setCardId(card.getId());
            m.setKind(kindOf(t));
            m.setDescription(describe(t));
            t.setOutcome(PostingOutcome.POSTED);
            follow(t, m);
            t.setMovementId(movements.save(m).getId());
            posted++;
        }

        private static String describe(BankTransaction t) {
            String text = t.getDescription() == null ? "Compra" : t.getDescription();
            if (t.getTotalInstallments() == null || t.getTotalInstallments() < 2 || t.getInstallmentNumber() == null
                    || text.contains(t.getInstallmentNumber() + "/" + t.getTotalInstallments())) {
                return text;
            }
            String suffix = " (" + t.getInstallmentNumber() + "/" + t.getTotalInstallments() + ")";
            return text.substring(0, Math.min(text.length(), 200 - suffix.length())) + suffix;
        }

        /** Datas, total e situação de cada fatura. */
        private void applyBills(List<BankBill> bankBills, List<BankTransaction> all) {
            YearMonth openDue = accounts.stream().map(a -> byDate(a.getId(), today)).max(Comparator.naturalOrder())
                    .orElseThrow();
            // a fatura da primeira compra que a Pluggy guarda pode ter começado antes dela: não dá para dizer que é igual
            YearMonth first = accounts.stream()
                    .map(a -> all.stream().filter(t -> t.getBankAccountId().equals(a.getId())).findFirst()
                            .map(t -> byDate(a.getId(), t.getOccurredOn())).orElse(null))
                    .filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
            Map<YearMonth, BankBill> billByDue = new HashMap<>();
            for (BankBill b : bankBills) {
                YearMonth due = YearMonth.from(b.getDueDate());
                billByDue.put(due, b);
                dates(invoiceDueIn(due), b.getClosingDate(), b.getDueDate());
            }
            if (single) {
                BankAccount a = accounts.getFirst();
                if (a.getCloseDate() != null && a.getDueDate() != null) {
                    Invoice current = invoiceByDue.get(YearMonth.from(a.getDueDate()));
                    if (current != null && !billByDue.containsKey(YearMonth.from(a.getDueDate()))) {
                        dates(current, a.getCloseDate(), a.getDueDate());
                    }
                }
            }
            for (Map.Entry<YearMonth, Invoice> e : invoiceByDue.entrySet()) {
                YearMonth due = e.getKey();
                Invoice i = e.getValue();
                BankBill bill = single ? billByDue.get(due) : null;
                boolean closedBill = bill != null && !today.isBefore(i.getClosingDate());
                i.setBankTotal(closedBill ? bill.getTotal() : null);
                i.setBankSynced(closedBill || first != null && (due.equals(openDue)
                        || due.isAfter(first) && due.isBefore(openDue)));
            }
            movements.flush();
            invoices.flush();
            settle(openDue, first, all);
        }

        private static void dates(Invoice i, LocalDate closing, LocalDate due) {
            if (closing != null && !closing.isAfter(due)) {
                i.setClosingDate(closing);
            } else if (i.getClosingDate().isAfter(due)) {
                i.setClosingDate(due);
            }
            i.setDueDate(due);
        }

        /**
         * As faturas de antes da conexão que o banco já deu por pagas. Fatura que acabou de ser criada fica paga sem
         * saída, porque o saldo da conta já está sem esse dinheiro; a que já estava no CashMe ganha o pagamento no
         * vencimento, e assim o saldo projetado não muda. Depois da conexão, quem paga é o débito na conta (RF-13).
         */
        private void settle(YearMonth openDue, YearMonth first, List<BankTransaction> all) {
            LocalDate cutoff = connections.findAllById(accounts.stream().map(BankAccount::getConnectionId).toList())
                    .stream().map(BankConnection::getCutoffDate).max(Comparator.naturalOrder()).orElseThrow();
            for (Map.Entry<YearMonth, Invoice> e : invoiceByDue.entrySet()) {
                Invoice i = e.getValue();
                YearMonth due = e.getKey();
                boolean fromBank = i.isBankSynced() || due.equals(first);
                if (i.getStatus() == InvoiceStatus.PAID || !fromBank || !due.isBefore(openDue)) {
                    continue;
                }
                BigDecimal total = invoices.totalOf(i.getId());
                boolean overdue = i.getDueDate().isBefore(cutoff);
                // o que não foi pago vai para a fatura seguinte: uma fatura vencida com outra já fechada não se paga mais
                boolean rolled = overdue && due.isBefore(openDue.minusMonths(1));
                boolean paid = all.stream().anyMatch(t -> t.isBillPayment() && t.getOccurredOn().isBefore(cutoff)
                        && !t.getOccurredOn().isBefore(i.getClosingDate())
                        && (overdue || t.getAmount().compareTo(total) >= 0));
                if (!rolled && !paid) {
                    continue;
                }
                if (created.contains(i.getId()) || total.signum() <= 0) {
                    i.setStatus(InvoiceStatus.PAID);
                } else {
                    invoiceService.pay(userId, i.getId(), null, i.getDueDate());
                }
            }
        }
    }
}
