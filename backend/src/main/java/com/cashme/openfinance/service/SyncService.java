package com.cashme.openfinance.service;

import java.math.RoundingMode;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.cashme.common.Money;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.card.service.BankName;
import com.cashme.openfinance.client.PluggyClient;
import com.cashme.openfinance.client.PluggyClient.CreditData;
import com.cashme.openfinance.client.PluggyClient.PluggyBill;
import com.cashme.openfinance.client.PluggyClient.PluggyException;
import com.cashme.openfinance.domain.entity.BankBill;
import com.cashme.openfinance.domain.enums.BankTxDirection;
import com.cashme.openfinance.repository.BankBillRepository;
import com.cashme.movement.service.MovementService;
import com.cashme.movement.repository.MovementRepository;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.openfinance.client.PluggyClient.CreditCardMetadata;
import com.cashme.openfinance.client.PluggyClient.PluggyAccount;
import com.cashme.openfinance.client.PluggyClient.PluggyItem;
import com.cashme.openfinance.client.PluggyClient.PluggyTransaction;
import com.cashme.openfinance.domain.entity.BankAccount;
import com.cashme.openfinance.domain.entity.BankConnection;
import com.cashme.openfinance.domain.entity.BankTransaction;
import com.cashme.openfinance.domain.enums.BankAccountType;
import com.cashme.openfinance.domain.enums.BankTxBankStatus;
import com.cashme.openfinance.domain.enums.PostingOutcome;
import com.cashme.openfinance.dtos.OpenFinanceDtos.ConnectionResponse;
import com.cashme.openfinance.repository.BankAccountRepository;
import com.cashme.openfinance.repository.BankConnectionRepository;
import com.cashme.openfinance.repository.BankTransactionRepository;
import com.cashme.user.repository.AppUserRepository;
import com.cashme.user.service.UserService;

/**
 * Sincroniza um item da Pluggy: status, contas e transações (US-02), e chama o lançamento automático (US-04). A cada
 * aviso o item inteiro é relido e gravado por upsert (D-07).
 */
@Service
public class SyncService {

    private static final Logger log = LoggerFactory.getLogger(SyncService.class);

    private final PluggyClient pluggy;
    private final BankConnectionRepository connections;
    private final BankAccountRepository bankAccounts;
    private final BankTransactionRepository bankTransactions;
    private final ConnectionService connectionService;
    private final AutoPostingService autoPosting;
    private final AppUserRepository appUsers;
    private final UserService users;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final BankInvoiceService bankInvoices;
    private final MovementService movementService;
    private final MovementRepository movements;
    private final BankBillRepository bankBills;
    private final CreditCardRepository cards;

    public SyncService(PluggyClient pluggy, BankConnectionRepository connections, BankAccountRepository bankAccounts,
            BankTransactionRepository bankTransactions, ConnectionService connectionService,
            AutoPostingService autoPosting, AppUserRepository appUsers, UserService users, Clock clock,
            PlatformTransactionManager txManager, BankInvoiceService bankInvoices,
            BankBillRepository bankBills, CreditCardRepository cards, MovementService movementService,
            MovementRepository movements) {
        this.movementService = movementService;
        this.movements = movements;
        this.bankInvoices = bankInvoices;
        this.bankBills = bankBills;
        this.cards = cards;
        this.pluggy = pluggy;
        this.connections = connections;
        this.bankAccounts = bankAccounts;
        this.bankTransactions = bankTransactions;
        this.connectionService = connectionService;
        this.autoPosting = autoPosting;
        this.appUsers = appUsers;
        this.users = users;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    /**
     * Registra a conexão depois do onSuccess do Pluggy Connect e já sincroniza, sem depender do aviso da Pluggy: as
     * contas do banco aparecem para ligar na resposta. Se a sincronização falhar, a conexão fica registrada e o aviso
     * ou a rotina de reserva a completam.
     */
    public ConnectionResponse registerAndSync(UUID userId, String itemId) {
        ConnectionResponse registered = connectionService.register(userId, itemId);
        return syncQuietly(itemId) ? connectionService.get(userId, registered.id()) : registered;
    }

    /**
     * Sincroniza na hora, numa transação própria, sem deixar a falha subir: usado logo depois de registrar a conexão
     * (as contas aparecem para ligar sem esperar o aviso da Pluggy) e pela rotina de reserva. Devolve se deu certo.
     */
    public boolean syncQuietly(String itemId) {
        try {
            tx.executeWithoutResult(status -> syncItem(itemId));
            return true;
        } catch (RuntimeException e) {
            log.warn("Sincronização do item {} falhou: {}: {}", itemId, e.getClass().getSimpleName(), e.getMessage());
            return false;
        }
    }

    /**
     * Rotina de reserva: relê todas as conexões de tempos em tempos, para que um aviso perdido da Pluggy não deixe
     * compras de fora, e logo depois de a API subir, para uma regra nova valer sem esperar. Só lê o que a Pluggy já tem; buscar de novo no banco é a atualização automática da Pluggy.
     */
    @Scheduled(initialDelayString = "${cashme.pluggy.first-resync:1m}",
            fixedDelayString = "${cashme.pluggy.resync-interval:6h}")
    public void resyncAll() {
        int ok = 0;
        List<BankConnection> all = connections.findAll();
        for (BankConnection c : all) {
            if (syncQuietly(c.getPluggyItemId())) {
                ok++;
            }
        }
        if (!all.isEmpty()) {
            log.info("Sincronização de reserva: {} de {} conexões", ok, all.size());
        }
    }

    /** Relê o item, as contas e as transações e lança o que puder. */
    @Transactional
    public void syncItem(String itemId) {
        PluggyItem item = pluggy.getItem(itemId);
        BankConnection c = connectionFor(item);
        ConnectionService.applyItem(c, item);
        ZoneId zone = ZoneId.of(users.get(c.getUserId()).getTimezone());
        for (PluggyAccount pa : pluggy.listAccounts(itemId)) {
            BankAccountType type = typeOf(pa.type());
            if (type == null) {
                continue;
            }
            BankAccount a = upsertAccount(c, pa, type);
            if (type == BankAccountType.CREDIT) {
                linkToSameBank(c, a);
                readBills(a);
            }
            List<PluggyTransaction> list = pluggy.listTransactions(pa.id());
            for (PluggyTransaction pt : list) {
                String invalid = BankTransactionRules.invalidReason(pt.date(), amountOf(pt));
                if (invalid != null) {
                    // uma transação fora do padrão não pode impedir as outras de entrar; volta a ser lida a cada
                    // sincronização, caso a Pluggy a corrija
                    log.warn("Transação {} da Pluggy ignorada: {}", pt.id(), invalid);
                    continue;
                }
                upsertTransaction(a, pt, zone);
            }
            if (type == BankAccountType.CREDIT) {
                forgetMissing(a, list);
            } else {
                forgetMissingPending(a, list);
            }
        }
        c.setLastSyncedAt(clock.instant());
        connections.saveAndFlush(c);
        bankTransactions.flush();
        autoPosting.postPending(c.getUserId());
    }

    /** Só atualiza o status da conexão (avisos de erro do item). */
    @Transactional
    public void refreshStatus(String itemId) {
        PluggyItem item = pluggy.getItem(itemId);
        BankConnection c = connectionFor(item);
        ConnectionService.applyItem(c, item);
        connections.save(c);
    }

    /** O item foi apagado na Pluggy: apaga a conexão com as contas e transações (os lançamentos ficam). */
    @Transactional
    public void deleteItem(String itemId) {
        connections.findByPluggyItemId(itemId).ifPresent(c -> {
            connections.delete(c);
            connections.flush();
            bankInvoices.sync(c.getUserId());
        });
    }

    /**
     * O banco removeu transações. No cartão, a compra sai do total da fatura; na conta, veja {@link #forgetOnAccount}.
     */
    @Transactional
    public void removeTransactions(List<String> pluggyTransactionIds) {
        if (pluggyTransactionIds == null || pluggyTransactionIds.isEmpty()) {
            return;
        }
        Set<UUID> users = new java.util.HashSet<>();
        for (BankTransaction t : bankTransactions.findByPluggyTransactionIdIn(pluggyTransactionIds)) {
            if (bankAccounts.findById(t.getBankAccountId()).orElseThrow().getType() == BankAccountType.CREDIT) {
                bankInvoices.remove(t);
            } else {
                forgetOnAccount(t);
                users.add(t.getUserId());
            }
        }
        // a outra metade de uma transferência desfeita volta a ser avaliada já
        users.forEach(autoPosting::postPending);
    }

    /**
     * Uma transação da conta saiu do banco (cancelada, ou pendente trocada por outra). O lançamento que ela criou é
     * apagado; o que ela só reconheceu fica como está, porque já existia (spec 007, RF-03). Se o lançamento apagado
     * era uma transferência, a outra metade volta a ser avaliada.
     */
    private void forgetOnAccount(BankTransaction t) {
        UUID movementId = t.getMovementId();
        bankTransactions.delete(t);
        bankTransactions.flush();
        if (t.getOutcome() == PostingOutcome.POSTED && movementId != null) {
            for (BankTransaction other : bankTransactions.findByMovementId(movementId)) {
                other.setMovementId(null);
                other.setOutcome(null);
            }
            bankTransactions.flush();
            movementService.delete(t.getUserId(), movementId);
            log.info("Lançamento {} apagado: a transação {} saiu do banco", movementId, t.getPluggyTransactionId());
        }
    }

    /**
     * Pendente da conta que a Pluggy não devolve mais saiu do banco. Se chegou uma transação nova de mesmo valor e
     * direção a até 3 dias (a definitiva com outro id), ela herda o lançamento, e o que o usuário mudou nele fica. Uma
     * lista vazia é falha da leitura.
     */
    private void forgetMissingPending(BankAccount a, List<PluggyTransaction> list) {
        if (list.isEmpty()) {
            return;
        }
        Set<String> ids = list.stream().map(PluggyTransaction::id).collect(Collectors.toSet());
        List<BankTransaction> all = bankTransactions.findByBankAccountId(a.getId());
        for (BankTransaction t : all) {
            if (t.getBankStatus() != BankTxBankStatus.PENDING || ids.contains(t.getPluggyTransactionId())) {
                continue;
            }
            Optional<BankTransaction> replacement = t.getOutcome() == PostingOutcome.POSTED && t.getMovementId() != null
                    ? all.stream().filter(n -> n != t && n.getMovementId() == null && n.getOutcome() == null
                            && ids.contains(n.getPluggyTransactionId()) && n.getDirection() == t.getDirection()
                            && n.getAmount().compareTo(t.getAmount()) == 0
                            && Math.abs(ChronoUnit.DAYS.between(n.getOccurredOn(), t.getOccurredOn()))
                                    <= MovementMatcher.MAX_DAYS)
                            .findFirst()
                    : Optional.empty();
            if (replacement.isEmpty()) {
                forgetOnAccount(t);
                continue;
            }
            UUID movementId = t.getMovementId();
            bankTransactions.delete(t);
            bankTransactions.flush();
            BankTransaction n = replacement.get();
            n.setMovementId(movementId);
            n.setOutcome(PostingOutcome.POSTED);
            follow(n, n.getAmount(), n.getOccurredOn());
            bankTransactions.flush();
        }
    }

    /**
     * O lançamento que a transação criou acompanha o valor e a data do banco, se o usuário não o mudou e se é uma
     * entrada ou saída simples (transferência e pagamento de fatura ficam como estão).
     */
    private void follow(BankTransaction t, BigDecimal amount, LocalDate date) {
        boolean changed = t.getAmount().compareTo(amount) != 0 || !t.getOccurredOn().equals(date);
        t.setAmount(amount);
        t.setOccurredOn(date);
        if (!changed || t.getMovementId() == null) {
            return;
        }
        movements.findById(t.getMovementId()).ifPresent(m -> {
            boolean simple = (m.getKind() == MovementKind.EXPENSE || m.getKind() == MovementKind.INCOME)
                    && m.getPaidInvoiceId() == null && m.getCardId() == null;
            boolean editedByUser = m.getUpdatedAt() != null && m.getCreatedAt() != null
                    && m.getUpdatedAt().isAfter(m.getCreatedAt().plusSeconds(1));
            if (simple && !editedByUser) {
                m.setAmount(amount);
                m.setOccurredOn(date);
            }
        });
    }

    /**
     * A conexão do item. Se o aviso chegou antes do registro pela tela, ela é criada para o usuário que a Pluggy
     * guarda no item (RF-03).
     */
    private BankConnection connectionFor(PluggyItem item) {
        return connections.lockByPluggyItemId(item.id()).orElseGet(() -> {
            UUID userId = parseUser(item.clientUserId());
            if (userId == null || !appUsers.existsById(userId)) {
                throw new IllegalStateException("Item da Pluggy sem usuário conhecido do CashMe");
            }
            return connections.saveAndFlush(connectionService.newConnection(userId, item));
        });
    }

    private BankAccount upsertAccount(BankConnection c, PluggyAccount pa, BankAccountType type) {
        BankAccount a = bankAccounts.findByPluggyAccountId(pa.id()).orElseGet(() -> {
            BankAccount n = new BankAccount();
            n.setUserId(c.getUserId());
            n.setConnectionId(c.getId());
            n.setPluggyAccountId(pa.id());
            return n;
        });
        a.setType(type);
        a.setSubtype(cut(pa.subtype(), 40));
        a.setName(cut(pa.name(), 120));
        a.setNumberEnding(pa.number() == null ? null
                : pa.number().length() <= 4 ? pa.number() : pa.number().substring(pa.number().length() - 4));
        // saldo só informativo (não entra em conta nenhuma); um valor com mais casas não deve travar a sincronização
        a.setBalance(pa.balance() == null ? null : pa.balance().setScale(Money.SCALE, RoundingMode.HALF_EVEN));
        a.setCurrencyCode(cut(pa.currencyCode(), 3));
        if (pa.creditData() != null) {
            CreditData credit = pa.creditData();
            a.setCreditLimit(cents(credit.creditLimit()));
            a.setAvailableLimit(cents(credit.availableCreditLimit()));
            a.setCloseDate(BankInvoiceRules.day(credit.balanceCloseDate()));
            a.setDueDate(BankInvoiceRules.day(credit.balanceDueDate()));
        }
        return bankAccounts.saveAndFlush(a);
    }

    /** Liga o cartão do banco à fatura do mesmo banco, se o usuário ainda não escolheu a ligação. */
    private void linkToSameBank(BankConnection c, BankAccount a) {
        if (a.isLinkDecided() || a.getLinkedCardId() != null) {
            return;
        }
        String known = BankName.inCardName(c.getConnectorName());
        String key = BankName.key(known != null ? known : c.getConnectorName());
        if (key != null) {
            cards.findByUserIdAndBankKeyAndArchivedFalse(c.getUserId(), key)
                    .ifPresent(card -> a.setLinkedCardId(card.getId()));
        }
    }

    /** Lê as faturas do banco. Nem todo banco as informa: sem elas, a fatura é a soma das compras. */
    private void readBills(BankAccount a) {
        List<PluggyBill> list;
        try {
            list = pluggy.listBills(a.getPluggyAccountId());
        } catch (PluggyException e) {
            log.warn("Faturas da conta {} não foram lidas: {}", a.getId(), e.getMessage());
            return;
        }
        Map<String, BankBill> current = bankBills.findByBankAccountIdIn(List.of(a.getId())).stream()
                .collect(Collectors.toMap(BankBill::getPluggyBillId, b -> b));
        for (PluggyBill pb : list) {
            LocalDate due = BankInvoiceRules.day(pb.dueDate());
            if (due == null || pb.totalAmount() == null) {
                continue;
            }
            BankBill b = current.getOrDefault(pb.id(), new BankBill());
            b.setBankAccountId(a.getId());
            b.setPluggyBillId(pb.id());
            b.setDueDate(due);
            b.setClosingDate(BankInvoiceRules.day(pb.billClosingDate()));
            b.setTotal(cents(pb.totalAmount()));
            bankBills.save(b);
        }
        bankBills.flush();
    }

    /** O que a Pluggy não devolve mais saiu do banco. Uma lista vazia é falha da leitura, não um cartão sem compras. */
    private void forgetMissing(BankAccount a, List<PluggyTransaction> list) {
        if (list.isEmpty()) {
            return;
        }
        Set<String> ids = list.stream().map(PluggyTransaction::id).collect(Collectors.toSet());
        for (BankTransaction t : bankTransactions.findByBankAccountId(a.getId())) {
            if (!ids.contains(t.getPluggyTransactionId())) {
                bankInvoices.remove(t);
            }
        }
    }

    private static BigDecimal amountOf(PluggyTransaction pt) {
        return BankTransactionRules.inAccountCurrency(pt.amount(), pt.amountInAccountCurrency());
    }

    private static BigDecimal cents(BigDecimal value) {
        return value == null ? null : value.setScale(Money.SCALE, RoundingMode.HALF_EVEN);
    }

    private void upsertTransaction(BankAccount a, PluggyTransaction pt, ZoneId zone) {
        BankTransaction t = bankTransactions.findByPluggyTransactionId(pt.id()).orElse(null);
        boolean credit = a.getType() == BankAccountType.CREDIT;
        if (!credit && t != null && (t.getOutcome() == PostingOutcome.POSTED || t.getOutcome() == PostingOutcome.MATCHED)) {
            // já virou ou foi reconhecida como lançamento: na conta, o lançamento é a verdade (RF-16). Só o status do
            // banco é atualizado, e o lançamento criado por ela acompanha valor e data (pendente liquidada por outro
            // valor, spec 007)
            t.setBankStatus("PENDING".equalsIgnoreCase(pt.status()) ? BankTxBankStatus.PENDING : BankTxBankStatus.POSTED);
            if (t.getOutcome() == PostingOutcome.POSTED) {
                follow(t, BankTransactionRules.amount(amountOf(pt)), BankTransactionRules.localDate(pt.date(), zone));
            }
            return;
        }
        if (t != null && t.getOutcome() == PostingOutcome.BEFORE_CUTOFF) {
            // a data pode ter mudado (correção do banco ou da regra de data): a elegibilidade é refeita
            t.setOutcome(null);
        }
        if (t == null) {
            t = new BankTransaction();
            t.setUserId(a.getUserId());
            t.setBankAccountId(a.getId());
            t.setPluggyTransactionId(pt.id());
        }
        t.setOccurredOn(BankTransactionRules.localDate(pt.date(), zone));
        t.setDescription(cut(pt.description(), 200));
        t.setAmount(BankTransactionRules.amount(amountOf(pt)));
        t.setDirection(BankTransactionRules.direction(a.getType(), pt.type(), pt.amount()));
        t.setBankStatus("PENDING".equalsIgnoreCase(pt.status()) ? BankTxBankStatus.PENDING : BankTxBankStatus.POSTED);
        CreditCardMetadata meta = pt.creditCardMetadata();
        t.setInstallmentNumber(meta == null || meta.installmentNumber() == null ? null
                : meta.installmentNumber().shortValue());
        t.setTotalInstallments(meta == null || meta.totalInstallments() == null ? null
                : meta.totalInstallments().shortValue());
        t.setPurchaseDate(meta == null || meta.purchaseDate() == null ? null
                : BankTransactionRules.localDate(meta.purchaseDate(), zone));
        if (credit) {
            t.setPluggyBillId(meta == null ? null : cut(meta.billId(), 64));
            t.setBillForecast(meta == null ? null : cut(meta.billForecastDate(), 7));
            t.setCardEnding(meta == null ? null : BankInvoiceRules.ending(meta.cardNumber()));
            t.setBillPayment(BankInvoiceRules.isBillPayment(t.getDirection() == BankTxDirection.CREDIT,
                    pt.operationType(), pt.description()));
        }
        bankTransactions.save(t);
    }

    private static BankAccountType typeOf(String pluggyType) {
        if ("BANK".equalsIgnoreCase(pluggyType)) {
            return BankAccountType.BANK;
        }
        if ("CREDIT".equalsIgnoreCase(pluggyType)) {
            return BankAccountType.CREDIT;
        }
        return null;
    }

    private static UUID parseUser(String clientUserId) {
        try {
            return clientUserId == null ? null : UUID.fromString(clientUserId);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
