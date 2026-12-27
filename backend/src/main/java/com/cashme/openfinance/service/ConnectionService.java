package com.cashme.openfinance.service;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.common.BusinessException;
import com.cashme.common.NotFoundException;
import com.cashme.openfinance.client.PluggyClient;
import com.cashme.openfinance.client.PluggyClient.PluggyException;
import com.cashme.openfinance.client.PluggyClient.PluggyItem;
import com.cashme.openfinance.client.PluggyProperties;
import com.cashme.openfinance.domain.entity.BankConnection;
import com.cashme.openfinance.domain.entity.BankTransaction;
import com.cashme.openfinance.domain.enums.ConnectionStatus;
import com.cashme.openfinance.domain.enums.PostingOutcome;
import com.cashme.openfinance.dtos.OpenFinanceDtos.BankAccountResponse;
import com.cashme.openfinance.dtos.OpenFinanceDtos.BankTransactionResponse;
import com.cashme.openfinance.dtos.OpenFinanceDtos.ConnectTokenResponse;
import com.cashme.openfinance.dtos.OpenFinanceDtos.ConnectionResponse;
import com.cashme.openfinance.repository.BankAccountRepository;
import com.cashme.openfinance.repository.BankConnectionRepository;
import com.cashme.openfinance.repository.BankTransactionRepository;
import com.cashme.user.service.UserService;

/** Conexões com bancos: connect token, registro com data de corte, lista e desconexão (US-01, US-05). */
@Service
public class ConnectionService {

    static final String UNAVAILABLE = "Open Finance indisponível no momento.";
    private static final Logger log = LoggerFactory.getLogger(ConnectionService.class);

    private final PluggyClient pluggy;
    private final PluggyProperties props;
    private final BankConnectionRepository connections;
    private final BankAccountRepository bankAccounts;
    private final BankTransactionRepository bankTransactions;
    private final UserService users;
    private final BankInvoiceService bankInvoices;

    public ConnectionService(PluggyClient pluggy, PluggyProperties props, BankConnectionRepository connections,
            BankAccountRepository bankAccounts, BankTransactionRepository bankTransactions, UserService users, BankInvoiceService bankInvoices) {
        this.bankInvoices = bankInvoices;
        this.pluggy = pluggy;
        this.props = props;
        this.connections = connections;
        this.bankAccounts = bankAccounts;
        this.bankTransactions = bankTransactions;
        this.users = users;
    }

    /**
     * Connect token para o Pluggy Connect, sempre em nome do usuário do token (D-03). Com {@code connectionId}, o
     * Connect abre para reconectar aquela conexão (RF-18).
     */
    @Transactional(readOnly = true)
    public ConnectTokenResponse createConnectToken(UUID userId, UUID connectionId) {
        String itemId = connectionId == null ? null : find(userId, connectionId).getPluggyItemId();
        if (!props.enabled()) {
            throw new BusinessException(UNAVAILABLE);
        }
        try {
            return new ConnectTokenResponse(pluggy.createConnectToken(userId.toString(), itemId),
                    props.includeSandbox(), itemId);
        } catch (PluggyException e) {
            log.warn("Falha ao criar connect token: {}", e.getMessage());
            throw new BusinessException(UNAVAILABLE);
        }
    }

    /**
     * Registra a conexão depois do onSuccess do Pluggy Connect, conferindo na Pluggy que o item é do usuário. Se o
     * aviso da Pluggy já a criou, devolve a mesma.
     */
    @Transactional
    public ConnectionResponse register(UUID userId, String itemId) {
        BankConnection existing = connections.findByPluggyItemId(itemId).orElse(null);
        if (existing != null) {
            if (!existing.getUserId().equals(userId)) {
                throw new NotFoundException("Conexão não encontrada");
            }
            return toResponse(existing);
        }
        if (!props.enabled()) {
            throw new BusinessException(UNAVAILABLE);
        }
        PluggyItem item;
        try {
            item = pluggy.getItem(itemId);
        } catch (PluggyException e) {
            log.warn("Falha ao ler o item na Pluggy: {}", e.getMessage());
            throw new BusinessException(UNAVAILABLE);
        }
        if (item == null || !userId.toString().equals(item.clientUserId())) {
            throw new NotFoundException("Conexão não encontrada");
        }
        BankConnection c = newConnection(userId, item);
        connections.saveAndFlush(c);
        return toResponse(c);
    }

    /** Conexão nova com a data de corte de hoje no fuso do usuário (RF-04). */
    BankConnection newConnection(UUID userId, PluggyItem item) {
        BankConnection c = new BankConnection();
        c.setUserId(userId);
        c.setPluggyItemId(item.id());
        c.setStatus(ConnectionStatus.SYNCING);
        c.setCutoffDate(users.today(userId));
        applyItem(c, item);
        if (c.getStatus() == ConnectionStatus.UPDATED) {
            // os dados ainda não foram lidos: continua sincronizando até o processamento do aviso
            c.setStatus(ConnectionStatus.SYNCING);
        }
        return c;
    }

    /** Copia nome do banco e status do item (RF-17). */
    static void applyItem(BankConnection c, PluggyItem item) {
        if (item.connector() != null) {
            c.setConnectorName(item.connector().name());
            c.setConnectorImageUrl(item.connector().imageUrl());
        }
        c.setStatus(statusOf(item.status()));
        String message = item.error() != null ? item.error().message() : null;
        c.setStatusMessage(c.getStatus() == ConnectionStatus.UPDATED || message == null ? null
                : message.length() > 300 ? message.substring(0, 300) : message);
    }

    /** Status do item na Pluggy → status da conexão. */
    static ConnectionStatus statusOf(String pluggyStatus) {
        if (pluggyStatus == null) {
            return ConnectionStatus.SYNCING;
        }
        return switch (pluggyStatus) {
            case "UPDATED" -> ConnectionStatus.UPDATED;
            case "UPDATING", "CREATED" -> ConnectionStatus.SYNCING;
            case "LOGIN_ERROR", "OUTDATED", "WAITING_USER_INPUT", "WAITING_USER_ACTION" ->
                ConnectionStatus.NEEDS_RECONNECT;
            default -> ConnectionStatus.ERROR;
        };
    }

    @Transactional(readOnly = true)
    public List<ConnectionResponse> list(UUID userId) {
        return connections.findByUserIdOrderByCreatedAtAsc(userId).stream().map(this::toResponse).toList();
    }

    /**
     * Desconecta: remove o item na Pluggy e apaga a conexão com as contas e transações dela. Os lançamentos ficam
     * (RF-19, RNF-04).
     */
    @Transactional
    public void disconnect(UUID userId, UUID id) {
        BankConnection c = find(userId, id);
        if (props.enabled()) {
            try {
                pluggy.deleteItem(c.getPluggyItemId());
            } catch (PluggyException e) {
                log.warn("Falha ao remover o item na Pluggy: {}", e.getMessage());
                throw new BusinessException(UNAVAILABLE);
            }
        }
        connections.delete(c);
        connections.flush();
        // sem o banco, as faturas voltam a ser a soma do que está nelas
        bankInvoices.sync(userId);
    }

    /** Histórico de uma conta do banco: cada transação com o que o lançamento automático fez (RF-17). */
    @Transactional(readOnly = true)
    public List<BankTransactionResponse> transactions(UUID userId, UUID bankAccountId, PostingOutcome outcome) {
        bankAccounts.findByIdAndUserId(bankAccountId, userId)
                .orElseThrow(() -> new NotFoundException("Conta do banco não encontrada"));
        List<BankTransaction> list = outcome == null
                ? bankTransactions.findByUserIdAndBankAccountIdOrderByOccurredOnDescCreatedAtDesc(userId, bankAccountId)
                : bankTransactions.findByUserIdAndBankAccountIdAndOutcomeOrderByOccurredOnDescCreatedAtDesc(userId,
                        bankAccountId, outcome);
        return list.stream().map(BankTransactionResponse::of).toList();
    }

    /** A conexão do usuário, com as contas. */
    @Transactional(readOnly = true)
    public ConnectionResponse get(UUID userId, UUID id) {
        return toResponse(find(userId, id));
    }

    public BankConnection find(UUID userId, UUID id) {
        return connections.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException("Conexão não encontrada"));
    }

    ConnectionResponse toResponse(BankConnection c) {
        List<BankAccountResponse> accounts = bankAccounts.findByConnectionIdOrderByNameAsc(c.getId()).stream()
                .map(a -> BankAccountResponse.of(a,
                        bankTransactions.countByBankAccountIdAndOutcome(a.getId(), PostingOutcome.NEEDS_ATTENTION)))
                .toList();
        return ConnectionResponse.of(c, accounts);
    }
}
