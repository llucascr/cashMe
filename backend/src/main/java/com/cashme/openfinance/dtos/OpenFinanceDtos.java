package com.cashme.openfinance.dtos;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.cashme.common.Money;
import com.cashme.openfinance.domain.entity.BankAccount;
import com.cashme.openfinance.domain.entity.BankConnection;
import com.cashme.openfinance.domain.entity.BankTransaction;
import com.cashme.openfinance.domain.enums.BankAccountType;
import com.cashme.openfinance.domain.enums.BankTxBankStatus;
import com.cashme.openfinance.domain.enums.BankTxDirection;
import com.cashme.openfinance.domain.enums.ConnectionStatus;
import com.cashme.openfinance.domain.enums.PostingOutcome;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** DTOs do Open Finance (spec 002). Dinheiro em centavos só aqui, convertido por {@link Money}. */
public final class OpenFinanceDtos {

    private OpenFinanceDtos() {
    }

    /** Pedido de connect token. Com connectionId, abre o Pluggy Connect para reconectar aquela conexão. */
    public record ConnectTokenRequest(UUID connectionId) {
    }

    /**
     * Token para abrir o Pluggy Connect (vale 30 min), se o banco de teste deve aparecer e, ao reconectar, o item que
     * o Connect deve atualizar ({@code updateItem}).
     */
    public record ConnectTokenResponse(String accessToken, boolean includeSandbox, String updateItem) {
    }

    /** Registro da conexão depois do onSuccess do Pluggy Connect. */
    public record RegisterConnectionRequest(@NotBlank @Size(max = 64) String itemId) {
    }

    public record ConnectionResponse(UUID id, String connectorName, String connectorImageUrl, ConnectionStatus status,
            String statusMessage, LocalDate cutoffDate, Instant lastSyncedAt, List<BankAccountResponse> accounts) {

        public static ConnectionResponse of(BankConnection c, List<BankAccountResponse> accounts) {
            return new ConnectionResponse(c.getId(), c.getConnectorName(), c.getConnectorImageUrl(), c.getStatus(),
                    c.getStatusMessage(), c.getCutoffDate(), c.getLastSyncedAt(), accounts);
        }
    }

    public record BankAccountResponse(UUID id, BankAccountType type, String subtype, String name, String numberEnding,
            Long balanceCents, UUID linkedAccountId, UUID linkedCardId, long needsAttentionCount) {

        public static BankAccountResponse of(BankAccount a, long needsAttentionCount) {
            return new BankAccountResponse(a.getId(), a.getType(), a.getSubtype(), a.getName(), a.getNumberEnding(),
                    Money.toCentsOrNull(a.getBalance()), a.getLinkedAccountId(), a.getLinkedCardId(),
                    needsAttentionCount);
        }
    }

    /**
     * Ligação de uma conta do banco ao CashMe: conta corrente/poupança a uma conta ou reserva (accountId), cartão a um
     * cartão (cardId). Os dois nulos desfazem a ligação.
     */
    public record LinkRequest(UUID accountId, UUID cardId) {
    }

    public record BankTransactionResponse(UUID id, UUID bankAccountId, LocalDate occurredOn, String description,
            long amountCents, BankTxDirection direction, BankTxBankStatus bankStatus, PostingOutcome outcome,
            UUID movementId, Short installmentNumber, Short totalInstallments) {

        public static BankTransactionResponse of(BankTransaction t) {
            return new BankTransactionResponse(t.getId(), t.getBankAccountId(), t.getOccurredOn(), t.getDescription(),
                    Money.toCents(t.getAmount()), t.getDirection(), t.getBankStatus(), t.getOutcome(),
                    t.getMovementId(), t.getInstallmentNumber(), t.getTotalInstallments());
        }
    }

    /** Corpo do aviso da Pluggy. Campos desconhecidos são ignorados. */
    public record PluggyWebhookPayload(String event, String eventId, String clientId, String itemId,
            String triggeredBy, String clientUserId, List<String> transactionIds, String accountId) {
    }

    /** Resposta ao aviso da Pluggy. */
    public record WebhookAck(boolean received) {
    }
}
