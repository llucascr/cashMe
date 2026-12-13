package com.cashme.tag.service;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.cashme.common.BusinessException;
import com.cashme.tag.repository.TagRepository;

@Service
public class TagService {

    private final TagRepository tags;

    public TagService(TagRepository tags) {
        this.tags = tags;
    }

    /** Confere que todas as tags pertencem ao usuário. */
    public Set<UUID> validate(UUID userId, Set<UUID> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            return new HashSet<>();
        }
        if (tags.countByUserIdAndIdIn(userId, tagIds) != tagIds.size()) {
            throw new BusinessException("Alguma das tags informadas não existe");
        }
        return new HashSet<>(tagIds);
    }
}
