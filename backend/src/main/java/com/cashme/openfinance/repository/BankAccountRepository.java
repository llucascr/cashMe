package com.cashme.openfinance.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.openfinance.domain.entity.BankAccount;

public interface BankAccountRepository extends JpaRepository<BankAccount, UUID> {

    Optional<BankAccount> findByIdAndUserId(UUID id, UUID userId);

    Optional<BankAccount> findByPluggyAccountId(String pluggyAccountId);

    List<BankAccount> findByConnectionIdOrderByNameAsc(UUID connectionId);

    List<BankAccount> findByConnectionIdIn(Collection<UUID> connectionIds);

    List<BankAccount> findByUserId(UUID userId);
}
