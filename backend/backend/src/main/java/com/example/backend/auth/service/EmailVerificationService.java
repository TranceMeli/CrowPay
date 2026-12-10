package com.example.backend.auth.service;

import com.example.backend.common.OneTimeCodes;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

@Service
public class EmailVerificationService {
    private final JdbcClient db;

    public EmailVerificationService(JdbcClient db) {
        this.db = db;
    }

    public Optional<SimulatedEmail> request(UUID account, long credentialVersion) {
        String code = OneTimeCodes.generate();
        return db.sql("""
                update app_user set email_verification_hash = ?,
                    email_verification_expires_at = statement_timestamp() + interval '15 minutes'
                where payflow_id = ? and credential_version = ? and blocked_at is null and email_verified_at is null
                returning email
                """).param(OneTimeCodes.hash(code)).param(account).param(credentialVersion).query(String.class)
                .optional().map(email -> new SimulatedEmail(email, code));
    }

    public boolean confirm(UUID account, long credentialVersion, String code) {
        return db.sql("""
                update app_user set email_verified_at = statement_timestamp(),
                    email_verification_hash = null, email_verification_expires_at = null
                where payflow_id = ? and credential_version = ? and blocked_at is null and email_verified_at is null
                    and email_verification_hash = ? and email_verification_expires_at > statement_timestamp()
                """).param(account).param(credentialVersion).param(OneTimeCodes.hash(code)).update() == 1;
    }

    public record SimulatedEmail(String recipient, String code) {
        @Override public String toString() { return "SimulatedEmail[redacted]"; }
    }
}
