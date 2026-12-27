package com.cashme.card.service;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.card.domain.entity.CardNumber;
import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.domain.entity.Invoice;
import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.card.repository.CardNumberRepository;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.card.repository.InvoiceRepository;
import com.cashme.common.BusinessException;
import com.cashme.common.NotFoundException;
import com.cashme.movement.domain.entity.Movement;
import com.cashme.movement.repository.MovementRepository;

/**
 * Junta dois cadastros do mesmo banco (spec 005, US-03). O que ainda não foi pago passa para a fatura do destino, com
 * as datas dela (RN-03); as faturas pagas e os pagamentos ficam no cadastro de origem, que é arquivado.
 */
@Service
public class CardMergeService {

    private static final Logger log = LoggerFactory.getLogger(CardMergeService.class);

    private final CreditCardRepository cards;
    private final CardNumberRepository numbers;
    private final InvoiceRepository invoices;
    private final MovementRepository movements;
    private final InvoiceService invoiceService;
    private final CardService cardService;

    public CardMergeService(CreditCardRepository cards, CardNumberRepository numbers, InvoiceRepository invoices,
            MovementRepository movements, InvoiceService invoiceService, CardService cardService) {
        this.cards = cards;
        this.numbers = numbers;
        this.invoices = invoices;
        this.movements = movements;
        this.invoiceService = invoiceService;
        this.cardService = cardService;
    }

    /** Uma compra que cairia numa fatura já paga do destino recusa a junção, e nada muda. */
    @Transactional
    public void merge(UUID userId, UUID sourceId, UUID targetId) {
        if (sourceId.equals(targetId)) {
            throw new BusinessException("Escolha outra fatura para juntar");
        }
        List<CreditCard> locked = cards.lockAll(userId, List.of(sourceId, targetId));
        CreditCard source = pick(locked, sourceId);
        CreditCard target = pick(locked, targetId);
        if (source.isArchived() || target.isArchived()) {
            throw new BusinessException("Não dá para juntar uma fatura arquivada");
        }
        if (target.getBankKey() == null) {
            throw new BusinessException("Informe o banco da fatura que vai ficar antes de juntar");
        }
        if (source.getBankKey() != null && !source.getBankKey().equals(target.getBankKey())) {
            throw new BusinessException("Só dá para juntar faturas do mesmo banco");
        }

        List<Invoice> unpaid = invoices.findByCardIdOrderByReferenceMonthAsc(sourceId).stream()
                .filter(i -> i.getStatus() != InvoiceStatus.PAID).toList();
        int moved = 0;
        for (Invoice invoice : unpaid) {
            for (Movement m : movements.findByInvoiceIdOrderByOccurredOnAsc(invoice.getId())) {
                m.setInvoiceId(invoiceService.invoiceFor(target, m.getOccurredOn()).getId());
                m.setCardId(targetId);
                moved++;
            }
        }
        movements.flush();
        invoices.deleteAll(unpaid);

        int position = numbers.findByCardIdOrderByPositionAsc(targetId).size();
        for (CardNumber n : numbers.findByCardIdOrderByPositionAsc(sourceId)) {
            n.setCardId(targetId);
            n.setPosition((short) position++);
        }
        numbers.flush();
        source.setArchived(true);
        cardService.showFirstNumber(target);
        cards.moveRecurrences(userId, sourceId, targetId);
        cards.moveBankLinks(userId, sourceId, targetId);
        cards.moveChargedPurchases(userId, sourceId, targetId);
        log.info("Faturas juntadas: {} lançamentos movidos", moved);
    }

    private static CreditCard pick(List<CreditCard> list, UUID id) {
        return list.stream().filter(c -> c.getId().equals(id)).findFirst()
                .orElseThrow(() -> new NotFoundException("Cartão não encontrado"));
    }
}
