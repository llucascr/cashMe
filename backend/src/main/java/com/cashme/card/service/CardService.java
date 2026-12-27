package com.cashme.card.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.account.service.AccountService;
import com.cashme.card.domain.entity.CardNumber;
import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.dtos.CardDtos.CardNumberRequest;
import com.cashme.card.dtos.CardDtos.CardRequest;
import com.cashme.card.repository.CardNumberRepository;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.common.BusinessException;
import com.cashme.common.NotFoundException;

/** Cadastro da fatura do banco e dos cartões dela (spec 005). */
@Service
public class CardService {

    private final CreditCardRepository cards;
    private final CardNumberRepository numbers;
    private final AccountService accounts;

    public CardService(CreditCardRepository cards, CardNumberRepository numbers, AccountService accounts) {
        this.cards = cards;
        this.numbers = numbers;
        this.accounts = accounts;
    }

    public CreditCard find(UUID userId, UUID id) {
        return cards.findByIdAndUserId(id, userId).orElseThrow(() -> new NotFoundException("Cartão não encontrado"));
    }

    @Transactional
    public CreditCard create(UUID userId, CardRequest req) {
        CreditCard card = new CreditCard();
        card.setUserId(userId);
        return save(card, req);
    }

    @Transactional
    public CreditCard update(UUID userId, UUID id, CardRequest req) {
        return save(find(userId, id), req);
    }

    private CreditCard save(CreditCard card, CardRequest req) {
        // sem o campo (cliente antigo), o banco fica como está; vazio, sai
        String bank = req.bank() == null ? card.getBank() : req.bank().isBlank() ? null : req.bank().strip();
        String key = BankName.key(bank);
        if (key != null && !req.archived()) {
            cards.findByUserIdAndBankKeyAndArchivedFalse(card.getUserId(), key)
                    .filter(other -> !other.getId().equals(card.getId())).ifPresent(other -> {
                        throw new BusinessException("Já existe uma fatura do " + other.getBank()
                                + ". Coloque o cartão nela ou junte as duas.");
                    });
        }
        card.setBank(bank);
        card.setBankKey(key);
        card.setName(req.name().trim());
        card.setLimitAmount(req.limitAmount());
        card.setClosingDay((short) req.closingDay());
        card.setDueDay((short) req.dueDay());
        card.setPaymentAccountId(accounts.get(card.getUserId(), req.paymentAccountId()).getId());
        card.setArchived(req.archived());
        card.setLastDigits(req.lastDigits());
        card.setColor(req.color() != null ? req.color() : "VIOLET");
        card.setVirtual(req.virtual());
        cards.saveAndFlush(card);
        saveNumbers(card, req);
        return card;
    }

    private void saveNumbers(CreditCard card, CardRequest req) {
        List<CardNumber> current = numbers.findByCardIdOrderByPositionAsc(card.getId());
        if (req.numbers() == null) {
            // cliente antigo: o final informado é o do primeiro cartão
            if (req.lastDigits() != null) {
                CardNumber first = current.isEmpty() ? newNumber(card, 0) : current.getFirst();
                first.setLastDigits(req.lastDigits());
                first.setVirtual(req.virtual());
                numbers.saveAndFlush(first);
            }
            showFirstNumber(card);
            return;
        }
        Map<UUID, CardNumber> byId = new HashMap<>();
        current.forEach(n -> byId.put(n.getId(), n));
        List<CardNumber> wanted = new ArrayList<>();
        for (CardNumberRequest r : req.numbers()) {
            CardNumber n = r.id() == null ? newNumber(card, 0) : byId.remove(r.id());
            if (n == null) {
                throw new NotFoundException("Cartão não encontrado nesta fatura");
            }
            n.setPosition((short) wanted.size());
            n.setLastDigits(r.lastDigits());
            n.setVirtual(r.virtual());
            wanted.add(n);
        }
        // as compras do cartão removido ficam na fatura, sem o final (o banco zera a coluna)
        numbers.deleteAll(byId.values());
        numbers.saveAllAndFlush(wanted);
        showFirstNumber(card);
    }

    private static CardNumber newNumber(CreditCard card, int position) {
        CardNumber n = new CardNumber();
        n.setUserId(card.getUserId());
        n.setCardId(card.getId());
        n.setPosition((short) position);
        return n;
    }

    /** O cartão da fatura com este final; entra na lista se ainda não estiver nela. Sem final, o único da fatura. */
    public UUID numberFor(CreditCard card, String ending) {
        List<CardNumber> list = numbers.findByCardIdOrderByPositionAsc(card.getId());
        if (ending == null) {
            return list.size() == 1 ? list.getFirst().getId() : null;
        }
        return list.stream().filter(n -> n.getLastDigits().equals(ending)).findFirst().orElseGet(() -> {
            CardNumber n = newNumber(card, list.size());
            n.setLastDigits(ending);
            numbers.saveAndFlush(n);
            showFirstNumber(card);
            return n;
        }).getId();
    }

    /** lastDigits e virtual do cadastro são os do primeiro cartão, para o cliente que ainda não lê a lista. */
    void showFirstNumber(CreditCard card) {
        List<CardNumber> list = numbers.findByCardIdOrderByPositionAsc(card.getId());
        card.setLastDigits(list.isEmpty() ? null : list.getFirst().getLastDigits());
        if (!list.isEmpty()) {
            card.setVirtual(list.getFirst().isVirtual());
        }
        cards.saveAndFlush(card);
    }
}
