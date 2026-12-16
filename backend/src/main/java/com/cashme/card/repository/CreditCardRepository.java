package com.cashme.card.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.card.domain.entity.CreditCard;

public interface CreditCardRepository extends JpaRepository<CreditCard, UUID> {

    List<CreditCard> findByUserIdOrderByArchivedAscNameAsc(UUID userId);

    Optional<CreditCard> findByIdAndUserId(UUID id, UUID userId);

    /** Cartões pagos por uma conta: o débito do valor da fatura nessa conta é o pagamento (Open Finance, RN-04). */
    List<CreditCard> findByUserIdAndPaymentAccountId(UUID userId, UUID paymentAccountId);
}
