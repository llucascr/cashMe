package com.cashme.movement.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.movement.domain.entity.InstallmentGroup;

public interface InstallmentGroupRepository extends JpaRepository<InstallmentGroup, UUID> {

    Optional<InstallmentGroup> findByIdAndUserId(UUID id, UUID userId);
}
