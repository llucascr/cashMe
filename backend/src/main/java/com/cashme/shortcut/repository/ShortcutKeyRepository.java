package com.cashme.shortcut.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.shortcut.domain.entity.ShortcutKey;

public interface ShortcutKeyRepository extends JpaRepository<ShortcutKey, UUID> {

    Optional<ShortcutKey> findByKeyHashAndRevokedAtIsNull(String keyHash);

    Optional<ShortcutKey> findByIdAndUserId(UUID id, UUID userId);

    List<ShortcutKey> findByUserIdOrderByCreatedAtAsc(UUID userId);
}
