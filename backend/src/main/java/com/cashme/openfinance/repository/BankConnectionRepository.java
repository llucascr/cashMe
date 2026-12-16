package com.cashme.openfinance.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.openfinance.domain.entity.BankConnection;

public interface BankConnectionRepository extends JpaRepository<BankConnection, UUID> {

    Optional<BankConnection> findByIdAndUserId(UUID id, UUID userId);

    Optional<BankConnection> findByPluggyItemId(String pluggyItemId);

    List<BankConnection> findByUserIdOrderByCreatedAtAsc(UUID userId);
}
