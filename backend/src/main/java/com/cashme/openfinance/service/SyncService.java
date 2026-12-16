package com.cashme.openfinance.service;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.common.Money;
import com.cashme.openfinance.client.PluggyClient;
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

    private final PluggyClient pluggy;
    private final BankConnectionRepository connections;
    private final BankAccountRepository bankAccounts;
    private final BankTransactionRepository bankTransactions;
    private final ConnectionService connectionService;
    private final AutoPostingService autoPosting;
    private final AppUserRepository appUsers;
    private final UserService users;
    private final Clock clock;

    public SyncService(PluggyClient pluggy, BankConnectionRepository connections, BankAccountRepository bankAccounts,
            BankTransactionRepository bankTransactions, ConnectionService connectionService,
            AutoPostingService autoPosting, AppUserRepository appUsers, UserService users, Clock clock) {
        this.pluggy = pluggy;
        this.connections = connections;
        this.bankAccounts = bankAccounts;
        this.bankTransactions = bankTransactions;
        this.connectionService = connectionService;
        this.autoPosting = autoPosting;
        this.appUsers = appUsers;
        this.users = users;
        this.clock = clock;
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
            for (PluggyTransaction pt : pluggy.listTransactions(pa.id())) {
                upsertTransaction(a, pt, zone);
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
        connections.findByPluggyItemId(itemId).ifPresent(connections::delete);
    }

    /** O banco removeu transações: some só o que ainda não virou ou não foi reconhecido como lançamento. */
    @Transactional
    public void removeTransactions(List<String> pluggyTransactionIds) {
        if (pluggyTransactionIds == null || pluggyTransactionIds.isEmpty()) {
            return;
        }
        for (BankTransaction t : bankTransactions.findByPluggyTransactionIdIn(pluggyTransactionIds)) {
            if (t.getOutcome() != PostingOutcome.POSTED && t.getOutcome() != PostingOutcome.MATCHED) {
                bankTransactions.delete(t);
            }
        }
    }

    /**
     * A conexão do item. Se o aviso chegou antes do registro pela tela, ela é criada para o usuário que a Pluggy
     * guarda no item (RF-03).
     */
    private BankConnection connectionFor(PluggyItem item) {
        return connections.findByPluggyItemId(item.id()).orElseGet(() -> {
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
        return bankAccounts.saveAndFlush(a);
    }

    private void upsertTransaction(BankAccount a, PluggyTransaction pt, ZoneId zone) {
        BankTransaction t = bankTransactions.findByPluggyTransactionId(pt.id()).orElse(null);
        if (t != null && (t.getOutcome() == PostingOutcome.POSTED || t.getOutcome() == PostingOutcome.MATCHED)) {
            // já virou ou foi reconhecida como lançamento: o lançamento é a verdade (RF-16)
            return;
        }
        if (t == null) {
            t = new BankTransaction();
            t.setUserId(a.getUserId());
            t.setBankAccountId(a.getId());
            t.setPluggyTransactionId(pt.id());
        }
        t.setOccurredOn(BankTransactionRules.localDate(pt.date(), zone));
        t.setDescription(cut(pt.description(), 200));
        t.setAmount(BankTransactionRules.amount(pt.amount()));
        t.setDirection(BankTransactionRules.direction(a.getType(), pt.type(), pt.amount()));
        t.setBankStatus("PENDING".equalsIgnoreCase(pt.status()) ? BankTxBankStatus.PENDING : BankTxBankStatus.POSTED);
        CreditCardMetadata meta = pt.creditCardMetadata();
        t.setInstallmentNumber(meta == null || meta.installmentNumber() == null ? null
                : meta.installmentNumber().shortValue());
        t.setTotalInstallments(meta == null || meta.totalInstallments() == null ? null
                : meta.totalInstallments().shortValue());
        t.setPurchaseDate(meta == null || meta.purchaseDate() == null ? null
                : BankTransactionRules.localDate(meta.purchaseDate(), zone));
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
