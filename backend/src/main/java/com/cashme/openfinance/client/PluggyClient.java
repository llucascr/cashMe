package com.cashme.openfinance.client;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * As chamadas que o CashMe faz à API da Pluggy. A implementação real é {@link PluggyHttpClient}; os testes usam um
 * fake, e nenhum teste chama a Pluggy de verdade.
 */
public interface PluggyClient {

    /**
     * Cria um connect token (válido por 30 min) para abrir o Pluggy Connect. {@code itemId} preenchido abre o Connect
     * para reconectar aquele item.
     */
    String createConnectToken(String clientUserId, String itemId);

    /** Item (conexão) com o status atual. */
    PluggyItem getItem(String itemId);

    /** Remove o item na Pluggy. Um item que não existe mais não é erro. */
    void deleteItem(String itemId);

    /**
     * Pede à Pluggy que busque o item no banco de novo ({@code PATCH /items/{id}}). Devolve {@code false} quando a Pluggy
     * recusa por ser cedo demais desde a última atualização (HTTP 409); o resultado chega depois pelo webhook.
     */
    boolean updateItem(String itemId);

    /** Contas e cartões do item. */
    List<PluggyAccount> listAccounts(String itemId);

    /** Todas as transações da conta, seguindo as páginas até o fim. */
    List<PluggyTransaction> listTransactions(String accountId);

    /** Faturas do cartão, seguindo as páginas até o fim. Só vêm de alguns bancos. */
    List<PluggyBill> listBills(String accountId);

    record PluggyItem(String id, String status, String executionStatus, String clientUserId, Connector connector,
            ItemError error) {
    }

    record Connector(String name, String imageUrl) {
    }

    record ItemError(String code, String message) {
    }

    record PluggyAccount(String id, String type, String subtype, String name, String number, BigDecimal balance,
            String currencyCode, CreditData creditData) {
    }

    /** Limites e datas da fatura atual. As datas vêm com ou sem hora. */
    record CreditData(String balanceCloseDate, String balanceDueDate, BigDecimal creditLimit,
            BigDecimal availableCreditLimit) {
    }

    record PluggyBill(String id, String dueDate, String billClosingDate, BigDecimal totalAmount) {
    }

    /** amountInAccountCurrency: valor em reais de uma compra em outra moeda. */
    record PluggyTransaction(String id, String accountId, Instant date, String description, BigDecimal amount,
            String type, String status, CreditCardMetadata creditCardMetadata, BigDecimal amountInAccountCurrency,
            String operationType) {
    }

    record CreditCardMetadata(Integer installmentNumber, Integer totalInstallments, BigDecimal totalAmount,
            Instant purchaseDate, String billId, String cardNumber, String billForecastDate) {
    }

    /** Falha ao falar com a Pluggy. */
    class PluggyException extends RuntimeException {
        public PluggyException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
