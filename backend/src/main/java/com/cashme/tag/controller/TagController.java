package com.cashme.tag.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.common.NotFoundException;
import com.cashme.security.CurrentUser;
import com.cashme.tag.domain.entity.Tag;
import com.cashme.tag.repository.TagRepository;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/tags")
@io.swagger.v3.oas.annotations.tags.Tag(name = "Etiquetas")
public class TagController {

    public record TagRequest(@NotBlank @Size(max = 40) String name,
            @Pattern(regexp = "^#[0-9A-Fa-f]{6}$") String color) {
    }

    public record TagResponse(UUID id, String name, String color) {
        static TagResponse of(Tag t) {
            return new TagResponse(t.getId(), t.getName(), t.getColor());
        }
    }

    private final TagRepository tags;

    public TagController(TagRepository tags) {
        this.tags = tags;
    }

    @GetMapping
    public List<TagResponse> list() {
        return tags.findByUserIdOrderByNameAsc(CurrentUser.id()).stream().map(TagResponse::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public TagResponse create(@Valid @RequestBody TagRequest req) {
        Tag tag = new Tag();
        tag.setUserId(CurrentUser.id());
        apply(tag, req);
        return TagResponse.of(tags.saveAndFlush(tag));
    }

    @PutMapping("/{id}")
    @Transactional
    public TagResponse update(@PathVariable UUID id, @Valid @RequestBody TagRequest req) {
        Tag tag = find(id);
        apply(tag, req);
        return TagResponse.of(tags.saveAndFlush(tag));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable UUID id) {
        tags.delete(find(id));
    }

    private Tag find(UUID id) {
        return tags.findByIdAndUserId(id, CurrentUser.id()).orElseThrow(() -> new NotFoundException("Tag não encontrada"));
    }

    private static void apply(Tag tag, TagRequest req) {
        tag.setName(req.name().trim());
        if (req.color() != null) {
            tag.setColor(req.color().toUpperCase());
        }
    }
}
