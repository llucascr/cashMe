package com.cashme.card;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CreditCardRepository extends JpaRepository<CreditCard, UUID> {

    List<CreditCard> findByUserIdOrderByArchivedAscNameAsc(UUID userId);

    Optional<CreditCard> findByIdAndUserId(UUID id, UUID userId);
}
