package com.cashme.user.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.cashme.common.NotFoundException;
import com.cashme.user.domain.entity.AppUser;
import com.cashme.user.repository.AppUserRepository;

@Service
public class UserService {

    private final AppUserRepository users;
    private final Clock clock;

    public UserService(AppUserRepository users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    public AppUser get(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new NotFoundException("Usuário não encontrado"));
    }

    /** "Hoje" no fuso do usuário: é a data que separa passado de projeção. */
    public LocalDate today(UUID userId) {
        return LocalDate.now(clock.withZone(ZoneId.of(get(userId).getTimezone())));
    }
}
