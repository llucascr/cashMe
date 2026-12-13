package com.cashme.card.service;

import java.time.LocalDate;
import java.time.YearMonth;

import org.springframework.stereotype.Service;

import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.domain.entity.Invoice;
import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.card.repository.InvoiceRepository;
import com.cashme.common.BusinessException;

@Service
public class InvoiceService {

    private final InvoiceRepository invoices;

    public InvoiceService(InvoiceRepository invoices) {
        this.invoices = invoices;
    }

    /** Fatura onde entra uma compra feita no cartão em {@code purchaseDate}; cria se ainda não existir. */
    public Invoice invoiceFor(CreditCard card, LocalDate purchaseDate) {
        YearMonth ym = InvoiceCalendar.referenceMonthFor(purchaseDate, card.getClosingDay());
        Invoice invoice = invoices.findByCardIdAndReferenceMonth(card.getId(), ym.atDay(1)).orElseGet(() -> {
            Invoice i = new Invoice();
            i.setCardId(card.getId());
            i.setReferenceMonth(ym.atDay(1));
            i.setClosingDate(InvoiceCalendar.closingDate(ym, card.getClosingDay()));
            i.setDueDate(InvoiceCalendar.dueDate(ym, card.getClosingDay(), card.getDueDay()));
            return invoices.saveAndFlush(i);
        });
        if (invoice.getStatus() == InvoiceStatus.PAID) {
            throw new BusinessException("A fatura de " + ym + " do cartão " + card.getName()
                    + " já foi paga; desfaça o pagamento para lançar nela");
        }
        return invoice;
    }
}
