package com.cashme.movement;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface InstallmentGroupRepository extends JpaRepository<InstallmentGroup, UUID> {

    Optional<InstallmentGroup> findByIdAndUserId(UUID id, UUID userId);
}
