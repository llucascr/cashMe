package com.cashme.account.controller;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.account.domain.entity.Account;
import com.cashme.account.dtos.AccountDtos.AccountRequest;
import com.cashme.account.dtos.AccountDtos.AccountResponse;
import com.cashme.account.repository.AccountRepository;
import com.cashme.account.service.AccountService;
import com.cashme.common.Money;
import com.cashme.projection.service.ProjectionService;
import com.cashme.security.CurrentUser;
import com.cashme.user.service.UserService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/accounts")
@Tag(name = "Contas")
public class AccountController {

    private final AccountRepository accounts;
    private final AccountService accountService;
    private final ProjectionService projection;
    private final UserService users;

    public AccountController(AccountRepository accounts, AccountService accountService, ProjectionService projection,
            UserService users) {
        this.accounts = accounts;
        this.accountService = accountService;
        this.projection = projection;
        this.users = users;
    }

    @GetMapping
    @Operation(summary = "Lista as contas com o saldo de hoje de cada uma")
    public List<AccountResponse> list() {
        UUID userId = CurrentUser.id();
        LocalDate today = users.today(userId);
        Map<UUID, BigDecimal> balances = projection.accountBalances(userId, today);
        return accounts.findByUserIdOrderByArchivedAscNameAsc(userId).stream()
                .map(a -> toResponse(a, balances.getOrDefault(a.getId(), a.getInitialBalance())))
                .toList();
    }

    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable UUID id) {
        UUID userId = CurrentUser.id();
        Account account = accountService.get(userId, id);
        return toResponse(account, projection.accountBalances(userId, users.today(userId))
                .getOrDefault(id, account.getInitialBalance()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public AccountResponse create(@Valid @RequestBody AccountRequest req) {
        UUID userId = CurrentUser.id();
        Account account = new Account();
        account.setUserId(userId);
        apply(account, req, users.today(userId));
        accounts.save(account);
        return get(account.getId());
    }

    @PutMapping("/{id}")
    @Transactional
    public AccountResponse update(@PathVariable UUID id, @Valid @RequestBody AccountRequest req) {
        UUID userId = CurrentUser.id();
        Account account = accountService.get(userId, id);
        apply(account, req, users.today(userId));
        accounts.flush();
        return get(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Arquiva a conta (o histórico continua existindo)")
    @Transactional
    public void archive(@PathVariable UUID id) {
        accountService.get(CurrentUser.id(), id).setArchived(true);
    }

    private static void apply(Account account, AccountRequest req, LocalDate today) {
        account.setName(req.name().trim());
        account.setType(req.type());
        account.setInitialBalance(req.initialBalance());
        account.setInitialBalanceDate(req.initialBalanceDate() != null ? req.initialBalanceDate() : today);
        account.setArchived(req.archived());
        account.setGoal(req.goal());
        account.setDescription(req.description() != null && !req.description().isBlank() ? req.description().trim() : null);
    }

    private static AccountResponse toResponse(Account a, BigDecimal balance) {
        return new AccountResponse(a.getId(), a.getName(), a.getType(), Money.toCents(a.getInitialBalance()),
                a.getInitialBalanceDate(), a.isArchived(), Money.toCents(balance), Money.toCentsOrNull(a.getGoal()),
                a.getDescription());
    }
}
