package com.example.backend.auth.service;

import com.example.backend.user.repository.AppUserRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class PasswordChangeService {
    private final AppUserRepository users;
    private final Argon2PasswordEncoder passwords;
    private final JdbcClient db;

    public PasswordChangeService(AppUserRepository users, Argon2PasswordEncoder passwords, JdbcClient db) {
        this.users = users;
        this.passwords = passwords;
        this.db = db;
    }

    @Transactional
    public void change(UUID payflowId, long version, String currentPassword, String newPassword) {
        var user = users.findByPayflowId(payflowId)
                .filter(account -> account.getBlockedAt() == null && account.getCredentialVersion() == version)
                .filter(account -> account.matchesPassword(currentPassword, passwords))
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials."));
        // A concurrent change can win after verification. Only the verified version may be updated.
        replace(user.getId(), version, newPassword);
    }

    void replace(UUID internalId, long version, String newPassword) {
        int changed = db.sql("""
                update app_user set password_hash = ?, credential_version = credential_version + 1,
                    password_reset_hash = null, password_reset_expires_at = null
                where id = ? and credential_version = ? and blocked_at is null
                """).param(passwords.encode(newPassword)).param(internalId).param(version).update();
        if (changed != 1) throw new BadCredentialsException("Sign in again.");
        db.sql("delete from refresh_session where user_id = ?").param(internalId).update();
    }
}
