package com.cashme.card.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.card.domain.entity.CardNumber;

public interface CardNumberRepository extends JpaRepository<CardNumber, UUID> {

    List<CardNumber> findByCardIdOrderByPositionAsc(UUID cardId);

    List<CardNumber> findByUserIdOrderByPositionAsc(UUID userId);

    Optional<CardNumber> findByIdAndUserId(UUID id, UUID userId);
}
