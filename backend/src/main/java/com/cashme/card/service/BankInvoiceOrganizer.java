package com.cashme.card.service;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.repository.CreditCardRepository;

/**
 * Deixa uma fatura por banco nos cadastros que ainda não têm banco (spec 005, RF-09): descobre o banco pelo nome do
 * cartão e junta os do mesmo banco e mesmo vencimento. Roda ao subir a API; quem já tem banco não é tocado.
 */
@Service
public class BankInvoiceOrganizer {

    private static final Logger log = LoggerFactory.getLogger(BankInvoiceOrganizer.class);

    private final CreditCardRepository cards;
    private final CardMergeService mergeService;
    private final TransactionTemplate transaction;

    public BankInvoiceOrganizer(CreditCardRepository cards, CardMergeService mergeService,
            TransactionTemplate transaction) {
        this.cards = cards;
        this.mergeService = mergeService;
        this.transaction = transaction;
    }

    /** Cada cadastro tem a própria transação: o que não puder ser juntado fica como está, para o usuário resolver. */
    @EventListener(ApplicationReadyEvent.class)
    public void organize() {
        // o cartão físico vem antes: são o fechamento e a conta dele que ficam na fatura
        List<UUID> pending = cards.findByBankKeyIsNullAndArchivedFalse().stream()
                .filter(c -> BankName.inCardName(c.getName()) != null)
                .sorted(Comparator.comparing(CreditCard::isVirtual).thenComparing(CreditCard::getCreatedAt))
                .map(CreditCard::getId).toList();
        for (UUID id : pending) {
            try {
                transaction.executeWithoutResult(t -> organize(id));
            } catch (RuntimeException e) {
                log.warn("Cadastro {} ficou sem banco: {}", id, e.getMessage());
            }
        }
    }

    private void organize(UUID id) {
        CreditCard card = cards.findById(id).orElseThrow();
        if (card.getBankKey() != null || card.isArchived()) {
            return;
        }
        String bank = BankName.inCardName(card.getName());
        String key = BankName.key(bank);
        CreditCard invoice = cards.findByUserIdAndBankKeyAndArchivedFalse(card.getUserId(), key).orElse(null);
        if (invoice == null) {
            card.setName(bank);
            card.setBank(bank);
            card.setBankKey(key);
        } else if (invoice.getDueDay() == card.getDueDay()) {
            // o limite é do banco; o do cartão virtual costuma ser uma parte dele
            invoice.setLimitAmount(invoice.getLimitAmount().max(card.getLimitAmount()));
            mergeService.merge(card.getUserId(), id, invoice.getId());
        }
    }
}
