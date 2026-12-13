package com.cashme.recurrence.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.recurrence.domain.entity.Recurrence;

public interface RecurrenceRepository extends JpaRepository<Recurrence, UUID> {

    List<Recurrence> findByUserIdOrderByDescriptionAsc(UUID userId);

    Optional<Recurrence> findByIdAndUserId(UUID id, UUID userId);

    List<Recurrence> findByActiveTrue();
}
