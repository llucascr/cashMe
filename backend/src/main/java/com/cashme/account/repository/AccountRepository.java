package com.cashme.account.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.account.domain.entity.Account;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    List<Account> findByUserIdOrderByArchivedAscNameAsc(UUID userId);

    Optional<Account> findByIdAndUserId(UUID id, UUID userId);
}
