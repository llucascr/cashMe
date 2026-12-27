package com.cashme.openfinance.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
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

import com.cashme.openfinance.domain.enums.PostingOutcome;
import com.cashme.openfinance.dtos.OpenFinanceDtos.BankAccountResponse;
import com.cashme.openfinance.dtos.OpenFinanceDtos.BankTransactionResponse;
import com.cashme.openfinance.dtos.OpenFinanceDtos.ConnectTokenRequest;
import com.cashme.openfinance.dtos.OpenFinanceDtos.ConnectTokenResponse;
import com.cashme.openfinance.dtos.OpenFinanceDtos.ConnectionResponse;
import com.cashme.openfinance.dtos.OpenFinanceDtos.LinkRequest;
import com.cashme.openfinance.dtos.OpenFinanceDtos.RegisterConnectionRequest;
import com.cashme.openfinance.service.ConnectionService;
import com.cashme.openfinance.service.SyncService;
import com.cashme.openfinance.service.LinkService;
import com.cashme.security.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/open-finance")
@Tag(name = "Open Finance")
public class OpenFinanceController {

    private final ConnectionService connections;
    private final LinkService links;
    private final SyncService sync;

    public OpenFinanceController(ConnectionService connections, LinkService links, SyncService sync) {
        this.connections = connections;
        this.links = links;
        this.sync = sync;
    }

    @PostMapping("/connect-token")
    @Operation(summary = "Token (30 min) para abrir o Pluggy Connect; com connectionId, reconecta aquela conexão")
    public ConnectTokenResponse connectToken(@RequestBody(required = false) ConnectTokenRequest req) {
        return connections.createConnectToken(CurrentUser.id(), req == null ? null : req.connectionId());
    }

    @PostMapping("/connections")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Registra a conexão (onSuccess do Pluggy Connect) e já traz as contas; corte hoje")
    public ConnectionResponse register(@Valid @RequestBody RegisterConnectionRequest req) {
        return sync.registerAndSync(CurrentUser.id(), req.itemId().trim());
    }

    @GetMapping("/connections")
    @Operation(summary = "Bancos conectados, com status, data de corte e contas")
    public List<ConnectionResponse> list() {
        return connections.list(CurrentUser.id());
    }

    @DeleteMapping("/connections/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Desconecta: apaga a conexão, as contas e as transações do banco; os lançamentos ficam")
    public void disconnect(@PathVariable UUID id) {
        connections.disconnect(CurrentUser.id(), id);
    }

    @PutMapping("/accounts/{id}/link")
    @Operation(summary = "Liga a conta do banco a uma conta ou reserva (accountId) ou a um cartão (cardId)")
    public BankAccountResponse link(@PathVariable UUID id, @RequestBody LinkRequest req) {
        return links.link(CurrentUser.id(), id, req);
    }

    @GetMapping("/transactions")
    @Operation(summary = "Histórico de uma conta do banco: o que o lançamento automático fez com cada transação")
    public List<BankTransactionResponse> transactions(@RequestParam UUID bankAccountId,
            @RequestParam(required = false) PostingOutcome outcome) {
        return connections.transactions(CurrentUser.id(), bankAccountId, outcome);
    }
}
