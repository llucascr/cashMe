package com.cashme.card.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.cashme.card.domain.entity.CreditCard;

import jakarta.persistence.LockModeType;

public interface CreditCardRepository extends JpaRepository<CreditCard, UUID> {

    List<CreditCard> findByUserIdOrderByArchivedAscNameAsc(UUID userId);

    Optional<CreditCard> findByIdAndUserId(UUID id, UUID userId);

    /** Cartões pagos por uma conta: o débito do valor da fatura nessa conta é o pagamento (Open Finance, RN-04). */
    List<CreditCard> findByUserIdAndPaymentAccountId(UUID userId, UUID paymentAccountId);

    Optional<CreditCard> findByUserIdAndBankKeyAndArchivedFalse(UUID userId, String bankKey);

    /** De todos os usuários: só para a organização feita pela própria API ao subir, nunca para responder a alguém. */
    List<CreditCard> findByBankKeyIsNullAndArchivedFalse();

    /** Trava os cadastros que vão ser juntados, sempre na mesma ordem. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CreditCard c where c.userId = ?1 and c.id in ?2 order by c.id")
    List<CreditCard> lockAll(UUID userId, Collection<UUID> ids);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Recurrence r set r.cardId = ?3 where r.userId = ?1 and r.cardId = ?2")
    void moveRecurrences(UUID userId, UUID from, UUID to);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update BankAccount b set b.linkedCardId = ?3 where b.userId = ?1 and b.linkedCardId = ?2")
    void moveBankLinks(UUID userId, UUID from, UUID to);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Movement m set m.chargedCardId = ?3 where m.userId = ?1 and m.chargedCardId = ?2")
    void moveChargedPurchases(UUID userId, UUID from, UUID to);
}
