package com.cashme.openfinance.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import com.cashme.openfinance.domain.entity.BankTransaction;
import com.cashme.openfinance.domain.enums.PostingOutcome;

import jakarta.persistence.LockModeType;

public interface BankTransactionRepository extends JpaRepository<BankTransaction, UUID> {

    Optional<BankTransaction> findByPluggyTransactionId(String pluggyTransactionId);

    List<BankTransaction> findByPluggyTransactionIdIn(Collection<String> pluggyTransactionIds);

    List<BankTransaction> findByUserIdAndBankAccountIdOrderByOccurredOnDescCreatedAtDesc(UUID userId,
            UUID bankAccountId);

    List<BankTransaction> findByUserIdAndBankAccountIdAndOutcomeOrderByOccurredOnDescCreatedAtDesc(UUID userId,
            UUID bankAccountId, PostingOutcome outcome);

    /** Transações das contas do banco que ainda podem virar lançamento, travadas para o lançamento automático. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select t from BankTransaction t
            where t.bankAccountId in ?1
              and (t.outcome is null or t.outcome not in (
                  com.cashme.openfinance.domain.enums.PostingOutcome.POSTED,
                  com.cashme.openfinance.domain.enums.PostingOutcome.MATCHED,
                  com.cashme.openfinance.domain.enums.PostingOutcome.BEFORE_CUTOFF))
            order by t.occurredOn, t.createdAt, t.id
            """)
    List<BankTransaction> lockOpenOf(Collection<UUID> bankAccountIds);

    /** Todas as transações das contas, travadas: a fatura do cartão é conferida por inteiro (spec 006). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from BankTransaction t where t.bankAccountId in ?1 order by t.occurredOn, t.createdAt, t.id")
    List<BankTransaction> lockAllOf(Collection<UUID> bankAccountIds);

    List<BankTransaction> findByBankAccountId(UUID bankAccountId);

    List<BankTransaction> findByMovementId(UUID movementId);

    /**
     * Lançamentos já vinculados a alguma transação do banco, com o lado (direção): um lançamento não é reconhecido de
     * novo pelo mesmo lado. Linhas [movementId, direction].
     */
    @Query("select t.movementId, t.direction from BankTransaction t where t.userId = ?1 and t.movementId is not null")
    List<Object[]> linkedMovements(UUID userId);

    long countByBankAccountIdAndOutcome(UUID bankAccountId, PostingOutcome outcome);
}
