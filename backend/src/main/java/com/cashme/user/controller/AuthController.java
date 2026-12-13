package com.cashme.user.controller;

import java.time.DateTimeException;
import java.time.ZoneId;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.common.BusinessException;
import com.cashme.common.UnauthorizedException;
import com.cashme.security.CurrentUser;
import com.cashme.user.domain.entity.AppUser;
import com.cashme.user.dtos.AuthDtos.AuthResponse;
import com.cashme.user.dtos.AuthDtos.LoginRequest;
import com.cashme.user.dtos.AuthDtos.RefreshRequest;
import com.cashme.user.dtos.AuthDtos.RegisterRequest;
import com.cashme.user.dtos.AuthDtos.UpdateMeRequest;
import com.cashme.user.dtos.AuthDtos.UserResponse;
import com.cashme.user.repository.AppUserRepository;
import com.cashme.user.service.TokenService;
import com.cashme.user.service.UserService;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@Tag(name = "Autenticação")
public class AuthController {

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final UserService userService;

    public AuthController(AppUserRepository users, PasswordEncoder passwordEncoder, TokenService tokens,
            UserService userService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.userService = userService;
    }

    @PostMapping("/api/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public AuthResponse register(@Valid @RequestBody RegisterRequest req) {
        if (users.findByEmail(req.email()).isPresent()) {
            throw new BusinessException("Já existe uma conta com esse email");
        }
        AppUser user = new AppUser();
        user.setName(req.name().trim());
        user.setEmail(req.email().trim());
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        if (req.timezone() != null && !req.timezone().isBlank()) {
            user.setTimezone(validZone(req.timezone()));
        }
        users.save(user);
        return tokens.issue(user);
    }

    @PostMapping("/api/auth/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req) {
        AppUser user = users.findByEmail(req.email().trim())
                .filter(u -> u.getPasswordHash() != null && passwordEncoder.matches(req.password(), u.getPasswordHash()))
                .orElseThrow(() -> new UnauthorizedException("Email ou senha incorretos"));
        return tokens.issue(user);
    }

    @PostMapping("/api/auth/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshRequest req) {
        return tokens.refresh(req.refreshToken());
    }

    @PostMapping("/api/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshRequest req) {
        tokens.revoke(req.refreshToken());
    }

    @GetMapping("/api/me")
    public UserResponse me() {
        return UserResponse.of(userService.get(CurrentUser.id()));
    }

    @PutMapping("/api/me")
    @Transactional
    public UserResponse updateMe(@Valid @RequestBody UpdateMeRequest req) {
        AppUser user = userService.get(CurrentUser.id());
        user.setName(req.name().trim());
        user.setTimezone(validZone(req.timezone()));
        return UserResponse.of(user);
    }

    private static String validZone(String zone) {
        try {
            return ZoneId.of(zone).getId();
        } catch (DateTimeException e) {
            throw new BusinessException("Fuso horário inválido: " + zone);
        }
    }
}
