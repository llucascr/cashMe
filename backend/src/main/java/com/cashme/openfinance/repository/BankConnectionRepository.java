package com.cashme.openfinance.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import com.cashme.openfinance.domain.entity.BankConnection;

import jakarta.persistence.LockModeType;

public interface BankConnectionRepository extends JpaRepository<BankConnection, UUID> {

    Optional<BankConnection> findByIdAndUserId(UUID id, UUID userId);

    Optional<BankConnection> findByPluggyItemId(String pluggyItemId);

    /** Trava a conexão: duas sincronizações do mesmo item não rodam juntas. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from BankConnection c where c.pluggyItemId = ?1")
    Optional<BankConnection> lockByPluggyItemId(String pluggyItemId);

    List<BankConnection> findByUserIdOrderByCreatedAtAsc(UUID userId);
}
