package com.cashme.account.service;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.cashme.account.domain.entity.Account;
import com.cashme.account.repository.AccountRepository;
import com.cashme.common.BusinessException;
import com.cashme.common.NotFoundException;

@Service
public class AccountService {

    private final AccountRepository accounts;

    public AccountService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public Account get(UUID userId, UUID accountId) {
        return accounts.findByIdAndUserId(accountId, userId)
                .orElseThrow(() -> new NotFoundException("Conta não encontrada"));
    }

    /** Conta do usuário que pode receber lançamentos novos. */
    public Account getActive(UUID userId, UUID accountId) {
        Account account = get(userId, accountId);
        if (account.isArchived()) {
            throw new BusinessException("A conta " + account.getName() + " está arquivada");
        }
        return account;
    }
}
