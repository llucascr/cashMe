package com.cashme.user.dtos;

import java.util.UUID;

import com.cashme.user.domain.entity.AppUser;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @Size(max = 64) String timezone) {
    }

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {
    }

    public record RefreshRequest(@NotBlank String refreshToken) {
    }

    public record UpdateMeRequest(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 64) String timezone) {
    }

    public record UserResponse(UUID id, String name, String email, String timezone, String currency) {
        public static UserResponse of(AppUser u) {
            return new UserResponse(u.getId(), u.getName(), u.getEmail(), u.getTimezone(), u.getCurrency());
        }
    }

    public record AuthResponse(String accessToken, String refreshToken, long expiresIn, UserResponse user) {
    }
}
