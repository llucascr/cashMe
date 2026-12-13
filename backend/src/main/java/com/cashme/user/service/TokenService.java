package com.cashme.user.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.common.UnauthorizedException;
import com.cashme.security.JwtProperties;
import com.cashme.user.domain.entity.AppUser;
import com.cashme.user.domain.entity.RefreshToken;
import com.cashme.user.dtos.AuthDtos.AuthResponse;
import com.cashme.user.dtos.AuthDtos.UserResponse;
import com.cashme.user.repository.AppUserRepository;
import com.cashme.user.repository.RefreshTokenRepository;

@Service
public class TokenService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JwtEncoder encoder;
    private final JwtProperties props;
    private final RefreshTokenRepository refreshTokens;
    private final AppUserRepository users;
    private final Clock clock;

    public TokenService(JwtEncoder encoder, JwtProperties props, RefreshTokenRepository refreshTokens,
            AppUserRepository users, Clock clock) {
        this.encoder = encoder;
        this.props = props;
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public AuthResponse issue(AppUser user) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("cashme")
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(props.accessTokenTtl()))
                .claim("name", user.getName())
                .build();
        String access = encoder
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();

        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        RefreshToken token = new RefreshToken();
        token.setUserId(user.getId());
        token.setTokenHash(sha256(refresh));
        token.setExpiresAt(now.plus(props.refreshTokenTtl()));
        refreshTokens.save(token);

        return new AuthResponse(access, refresh, props.accessTokenTtl().toSeconds(), UserResponse.of(user));
    }

    /** Troca um refresh token por um par novo. Reuso de token revogado derruba todas as sessões do usuário. */
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public AuthResponse refresh(String refreshToken) {
        Instant now = clock.instant();
        RefreshToken token = refreshTokens.findByTokenHash(sha256(refreshToken))
                .orElseThrow(() -> new UnauthorizedException("Refresh token inválido"));
        if (token.getRevokedAt() != null) {
            refreshTokens.revokeAllOfUser(token.getUserId(), now);
            throw new UnauthorizedException("Refresh token já usado; faça login de novo");
        }
        if (token.getExpiresAt().isBefore(now)) {
            throw new UnauthorizedException("Refresh token expirado");
        }
        token.setRevokedAt(now);
        AppUser user = users.findById(token.getUserId())
                .orElseThrow(() -> new UnauthorizedException("Usuário não existe mais"));
        return issue(user);
    }

    @Transactional
    public void revoke(String refreshToken) {
        refreshTokens.findByTokenHash(sha256(refreshToken)).ifPresent(t -> {
            if (t.getRevokedAt() == null) {
                t.setRevokedAt(clock.instant());
            }
        });
    }

    static String sha256(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
