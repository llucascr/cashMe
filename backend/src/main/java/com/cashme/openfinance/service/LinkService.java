package com.cashme.openfinance.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.account.domain.entity.Account;
import com.cashme.account.service.AccountService;
import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.common.BusinessException;
import com.cashme.common.NotFoundException;
import com.cashme.openfinance.domain.entity.BankAccount;
import com.cashme.openfinance.domain.enums.BankAccountType;
import com.cashme.openfinance.domain.enums.PostingOutcome;
import com.cashme.openfinance.dtos.OpenFinanceDtos.BankAccountResponse;
import com.cashme.openfinance.dtos.OpenFinanceDtos.LinkRequest;
import com.cashme.openfinance.repository.BankAccountRepository;
import com.cashme.openfinance.repository.BankTransactionRepository;

/** Liga cada conta do banco a uma conta, reserva ou cartão do CashMe (US-03, RF-08). */
@Service
public class LinkService {

    static final String WRONG_KIND = "Ligue cartões a cartões e contas a contas.";
    static final String ARCHIVED = "Esta conta do CashMe não pode receber lançamentos do banco.";

    private final BankAccountRepository bankAccounts;
    private final BankTransactionRepository bankTransactions;
    private final AccountService accounts;
    private final CreditCardRepository cards;
    private final AutoPostingService autoPosting;

    public LinkService(BankAccountRepository bankAccounts, BankTransactionRepository bankTransactions,
            AccountService accounts, CreditCardRepository cards, AutoPostingService autoPosting) {
        this.bankAccounts = bankAccounts;
        this.bankTransactions = bankTransactions;
        this.accounts = accounts;
        this.cards = cards;
        this.autoPosting = autoPosting;
    }

    /**
     * Grava a ligação e lança, na hora, as transações que esperavam por ela (da data de corte em diante). Os dois
     * campos nulos desfazem a ligação; o que já foi lançado fica onde está.
     */
    @Transactional
    public BankAccountResponse link(UUID userId, UUID bankAccountId, LinkRequest req) {
        BankAccount a = bankAccounts.findByIdAndUserId(bankAccountId, userId)
                .orElseThrow(() -> new NotFoundException("Conta do banco não encontrada"));
        UUID accountId = req == null ? null : req.accountId();
        UUID cardId = req == null ? null : req.cardId();
        if (accountId != null && cardId != null) {
            throw new BusinessException(WRONG_KIND);
        }
        if (a.getType() == BankAccountType.CREDIT && accountId != null
                || a.getType() == BankAccountType.BANK && cardId != null) {
            throw new BusinessException(WRONG_KIND);
        }
        if (accountId != null) {
            Account account = accounts.get(userId, accountId);
            if (account.isArchived()) {
                throw new BusinessException(ARCHIVED);
            }
        }
        if (cardId != null) {
            CreditCard card = cards.findByIdAndUserId(cardId, userId)
                    .orElseThrow(() -> new NotFoundException("Cartão não encontrado"));
            if (card.isArchived()) {
                throw new BusinessException(ARCHIVED);
            }
        }
        a.setLinkedAccountId(accountId);
        a.setLinkedCardId(cardId);
        a.setLinkDecided(true);
        bankAccounts.saveAndFlush(a);
        autoPosting.postPending(userId);
        return BankAccountResponse.of(a,
                bankTransactions.countByBankAccountIdAndOutcome(a.getId(), PostingOutcome.NEEDS_ATTENTION));
    }
}
