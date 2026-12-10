package com.example.backend.auth.service;

import com.example.backend.config.AccessTokenConfig;
import com.example.backend.user.entity.AppUser;
import com.example.backend.user.repository.AppUserRepository;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class LoginService {
    public static final Duration TOKEN_LIFETIME = Duration.ofMinutes(10);
    private final AppUserRepository users;
    private final Argon2PasswordEncoder passwords;
    private final JwtEncoder tokens;
    private final String dummyHash;

    public LoginService(AppUserRepository users, Argon2PasswordEncoder passwords, JwtEncoder tokens) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        // An unknown username should still cost one password verification.
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    public AppUser authenticate(String username, String password) {
        var account = users.findByUsernameIgnoreCase(username.strip());
        boolean matches = account.map(user -> user.matchesPassword(password, passwords))
                .orElseGet(() -> passwords.matches(password, dummyHash));
        if (!matches || account.isEmpty() || account.get().getBlockedAt() != null) {
            throw new BadCredentialsException("Invalid credentials.");
        }
        return account.get();
    }

    public String accessToken(UUID payflowId, long credentialVersion) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(AccessTokenConfig.ISSUER)
                .subject(payflowId.toString()).issuedAt(now)
                .claim("credential_version", credentialVersion)
                .expiresAt(now.plus(TOKEN_LIFETIME)).id(UUID.randomUUID().toString()).build();
        return tokens.encode(JwtEncoderParameters.from(claims)).getTokenValue();
    }
}
