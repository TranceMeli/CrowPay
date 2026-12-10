package com.example.backend.auth.service;

import com.example.backend.user.entity.AppUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

@Service
public class RefreshSessions {
    private static final Duration LIFETIME = Duration.ofDays(7);
    private final SecureRandom random = new SecureRandom();
    private final JdbcClient db;
    private final LoginService login;

    public RefreshSessions(JdbcClient db, LoginService login) {
        this.db = db;
        this.login = login;
    }

    @Transactional(noRollbackFor = org.springframework.security.authentication.BadCredentialsException.class)
    public Tokens start(AppUser user) {
        // A password change may have committed since the login password check.
        var version = db.sql("select credential_version from app_user where id = ? and blocked_at is null for share")
                .param(user.getId()).query(Long.class).optional();
        if (version.isEmpty() || version.get() != user.getCredentialVersion()) {
            throw new org.springframework.security.authentication.BadCredentialsException("Sign in again.");
        }
        UUID session = UUID.randomUUID();
        var expires = OffsetDateTime.now().plus(LIFETIME);
        db.sql("insert into refresh_session(id, user_id, expires_at) values (?, ?, ?)")
                .param(session).param(user.getId()).param(expires).update();
        return issue(session, 0, user.getPayflowId(), user.getCredentialVersion(), expires.toInstant());
    }

    @Transactional
    public Optional<Tokens> rotate(String cookie) {
        if (cookie == null || cookie.length() != 43) return Optional.empty();
        // All generations lock the same session row, including requests from two browser tabs.
        var match = db.sql("""
                select s.id, s.generation, t.generation as presented, s.expires_at, u.payflow_id, u.blocked_at, u.credential_version
                from refresh_token t join refresh_session s on s.id = t.session_id
                join app_user u on u.id = s.user_id where t.token_hash = ? for update of s
                """).param(hash(cookie)).query((rs, row) -> new Session(
                rs.getObject("id", UUID.class), rs.getLong("generation"), rs.getLong("presented"),
                rs.getTimestamp("expires_at").toInstant(), rs.getObject("payflow_id", UUID.class),
                rs.getTimestamp("blocked_at") != null, rs.getLong("credential_version"))).optional();
        if (match.isEmpty()) return Optional.empty();
        var session = match.get();
        if (session.blocked || !session.expires.isAfter(Instant.now()) || session.presented != session.generation) {
            db.sql("delete from refresh_session where id = ?").param(session.id).update();
            return Optional.empty();
        }
        db.sql("update refresh_session set generation = generation + 1 where id = ?").param(session.id).update();
        return Optional.of(issue(session.id, session.generation + 1, session.payflowId, session.credentialVersion, session.expires));
    }

    @Transactional
    public void revoke(String cookie) {
        if (cookie == null || cookie.length() != 43) return;
        db.sql("delete from refresh_session where id = (select session_id from refresh_token where token_hash = ?)")
                .param(hash(cookie)).update();
    }

    private Tokens issue(UUID session, long generation, UUID payflowId, long credentialVersion, Instant expires) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        db.sql("insert into refresh_token(token_hash, session_id, generation) values (?, ?, ?)")
                .param(hash(secret)).param(session).param(generation).update();
        return new Tokens(login.accessToken(payflowId, credentialVersion), secret, expires);
    }

    private static byte[] hash(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Session(UUID id, long generation, long presented, Instant expires, UUID payflowId, boolean blocked,
                           long credentialVersion) {}

    public record Tokens(String access, String refresh, Instant expires) {
        @Override public String toString() { return "Tokens[redacted]"; }
    }
}
