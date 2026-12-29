package com.cashme.openfinance;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import com.cashme.openfinance.client.PluggyClient;

/**
 * Pluggy de mentira para os testes: nenhum teste chama a Pluggy de verdade. Os testes montam itens, contas e
 * transações e conferem os connect tokens pedidos.
 */
@Component
@Primary
public class FakePluggyClient implements PluggyClient {

    public record TokenCall(String clientUserId, String itemId) {
    }

    public final List<TokenCall> tokenCalls = new ArrayList<>();
    public final Map<String, PluggyItem> items = new LinkedHashMap<>();
    public final Map<String, List<PluggyAccount>> accounts = new LinkedHashMap<>();
    public final Map<String, List<PluggyTransaction>> transactions = new LinkedHashMap<>();
    public final Map<String, List<PluggyBill>> bills = new LinkedHashMap<>();
    public final Set<String> deleted = new HashSet<>();
    /** Itens com atualização pedida, em ordem. */
    public final List<String> updates = new ArrayList<>();
    /** Itens para os quais a Pluggy responde 409 (cedo demais). */
    public final Set<String> tooSoon = new HashSet<>();
    public boolean failing;
    /** Quando preenchido, as chamadas vão para ele (o cliente HTTP de verdade contra uma Pluggy simulada). */
    public PluggyClient delegate;

    public synchronized void reset() {
        tokenCalls.clear();
        items.clear();
        accounts.clear();
        transactions.clear();
        bills.clear();
        deleted.clear();
        updates.clear();
        tooSoon.clear();
        failing = false;
        delegate = null;
    }

    @Override
    public synchronized String createConnectToken(String clientUserId, String itemId) {
        if (delegate != null) {
            return delegate.createConnectToken(clientUserId, itemId);
        }
        failIfNeeded();
        tokenCalls.add(new TokenCall(clientUserId, itemId));
        return "token-de-teste-" + tokenCalls.size();
    }

    @Override
    public synchronized PluggyItem getItem(String itemId) {
        if (delegate != null) {
            return delegate.getItem(itemId);
        }
        failIfNeeded();
        PluggyItem item = items.get(itemId);
        if (item == null) {
            throw new PluggyException("Pluggy respondeu HTTP 404", null);
        }
        return item;
    }

    @Override
    public synchronized void deleteItem(String itemId) {
        failIfNeeded();
        deleted.add(itemId);
        items.remove(itemId);
    }

    @Override
    public synchronized boolean updateItem(String itemId) {
        if (delegate != null) {
            return delegate.updateItem(itemId);
        }
        failIfNeeded();
        updates.add(itemId);
        return !tooSoon.contains(itemId);
    }

    @Override
    public synchronized List<PluggyAccount> listAccounts(String itemId) {
        if (delegate != null) {
            return delegate.listAccounts(itemId);
        }
        failIfNeeded();
        return List.copyOf(accounts.getOrDefault(itemId, List.of()));
    }

    @Override
    public synchronized List<PluggyTransaction> listTransactions(String accountId) {
        if (delegate != null) {
            return delegate.listTransactions(accountId);
        }
        failIfNeeded();
        return List.copyOf(transactions.getOrDefault(accountId, List.of()));
    }

    @Override
    public synchronized List<PluggyBill> listBills(String accountId) {
        if (delegate != null) {
            return delegate.listBills(accountId);
        }
        failIfNeeded();
        return List.copyOf(bills.getOrDefault(accountId, List.of()));
    }

    private void failIfNeeded() {
        if (failing) {
            throw new PluggyException("Pluggy fora do ar (teste)", null);
        }
    }
}
