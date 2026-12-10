package com.example.backend.auth.service;

import com.example.backend.common.OneTimeCodes;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Service
@Profile({"local-mail", "test"})
public class PasswordRecoveryService {
    private final JdbcClient db;
    private final PasswordChangeService passwords;
    private final Path mailbox;

    public PasswordRecoveryService(JdbcClient db, PasswordChangeService passwords,
            @Value("${payflow.mail-directory:${user.home}/.payflow/local-mail}") String mailbox) {
        this.db = db;
        this.passwords = passwords;
        this.mailbox = Path.of(mailbox);
    }

    @Transactional
    public void request(String email) {
        String code = OneTimeCodes.generate();
        var recipient = db.sql("""
                update app_user set password_reset_hash = ?,
                    password_reset_expires_at = statement_timestamp() + interval '15 minutes'
                where lower(email) = lower(?) and blocked_at is null and email_verified_at is not null
                returning payflow_id
                """).param(OneTimeCodes.hash(code)).param(email.strip()).query(UUID.class).optional();
        recipient.ifPresent(id -> deliver(id, code));
    }

    private void deliver(UUID recipient, String code) {
        try {
            Files.createDirectories(mailbox);
            Path draft = Files.createTempFile(mailbox, "delivery-", ".tmp");
            try {
                Files.writeString(draft, code);
                Files.move(draft, mailbox.resolve(recipient + ".txt"), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(draft);
            }
        } catch (IOException error) {
            throw new UncheckedIOException("Local mail delivery failed.", error);
        }
    }

    @Transactional
    public boolean confirm(String code, String newPassword) {
        var account = db.sql("""
                select id, credential_version from app_user
                where password_reset_hash = ? and password_reset_expires_at > clock_timestamp()
                    and blocked_at is null and email_verified_at is not null for update
                """).param(OneTimeCodes.hash(code)).query((row, index) ->
                new Account(row.getObject("id", UUID.class), row.getLong("credential_version"))).optional();
        account.ifPresent(user -> passwords.replace(user.id(), user.version(), newPassword));
        return account.isPresent();
    }

    private record Account(UUID id, long version) {}
}
