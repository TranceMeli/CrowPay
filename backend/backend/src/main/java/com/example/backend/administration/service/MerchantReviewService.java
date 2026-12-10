package com.example.backend.administration.service;

import com.example.backend.wallet.WalletService;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class MerchantReviewService {
    private final JdbcClient db;
    private final WalletService wallets;

    public MerchantReviewService(JdbcClient db, WalletService wallets) {
        this.db = db;
        this.wallets = wallets;
    }

    @Transactional
    public List<Application> pending(UUID actor) {
        requireAdmin(actor);
        return db.sql("""
                select id, name, created_at from merchant where status = 'PENDING'
                order by created_at, id
                """).query((row, i) -> new Application(row.getObject("id", UUID.class),
                row.getString("name"), row.getTimestamp("created_at").toInstant())).list();
    }

    @Transactional
    public Review decide(UUID actor, UUID merchantId, Decision decision) {
        UUID reviewer = requireAdmin(actor);
        int changed = db.sql("update merchant set status = ? where id = ? and status = 'PENDING'")
                .param(decision.name()).param(merchantId).update();
        if (changed == 0) {
            if (!db.sql("select exists(select 1 from merchant where id = ?)").param(merchantId)
                    .query(Boolean.class).single()) throw new UnknownMerchant();
            throw new AlreadyReviewed();
        }
        Instant reviewedAt = db.sql("""
                insert into merchant_review(merchant_id, reviewer_id, decision) values (?, ?, ?)
                returning reviewed_at
                """).param(merchantId).param(reviewer).param(decision.name())
                .query((row, i) -> row.getTimestamp("reviewed_at").toInstant()).single();
        if (decision == Decision.APPROVED) {
            wallets.createMerchantWallet(merchantId);
        }
        return new Review(merchantId, decision, reviewedAt);
    }

    private UUID requireAdmin(UUID actor) {
        // Keep the permission check valid until the review transaction commits.
        return db.sql("select id from app_user where payflow_id = ? and role = 'ADMIN' and blocked_at is null for share")
                .param(actor).query(UUID.class).optional()
                .orElseThrow(() -> new AccessDeniedException("Administrator access required."));
    }

    public enum Decision { APPROVED, REJECTED }
    public record Application(UUID id, String name, Instant createdAt) {}
    public record Review(UUID id, Decision status, Instant reviewedAt) {}
    public static class UnknownMerchant extends RuntimeException {}
    public static class AlreadyReviewed extends RuntimeException {}
}
