package com.example.backend.administration.service;

import com.example.backend.ledger.LedgerPostingService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

@Service
public class ManualCredit {
    private final JdbcClient db;
    private final PlatformAdministration admin;
    private final LedgerPostingService ledger;

    ManualCredit(JdbcClient db, PlatformAdministration admin, LedgerPostingService ledger) {
        this.db = db;
        this.admin = admin;
        this.ledger = ledger;
    }

    @Transactional
    public Recipient find(UUID actor, String query) {
        admin.requireAdmin(actor);
        return db.sql("""
                select u.payflow_id, u.username
                from app_user u join wallet w on w.user_id = u.id
                where u.role = 'USER' and u.blocked_at is null
                  and (lower(u.username) = lower(:query) or cast(u.payflow_id as text) = lower(:query))
                order by (cast(u.payflow_id as text) = lower(:query)) desc
                limit 1
                """).param("query", query).query((row, i) -> new Recipient(
                row.getObject("payflow_id", UUID.class), row.getString("username"))).optional()
                .orElseThrow(ManualCredit::unavailable);
    }

    @Transactional
    public Receipt credit(UUID actor, UUID requestId, UUID recipientId, BigDecimal amount, String reason) {
        UUID administrator = admin.requireAdmin(actor);
        // Serialize retries for the same administrator and request before deciding whether to post.
        db.sql("select pg_advisory_xact_lock(hashtextextended(?, 0))")
                .param("manual-credit:" + administrator + ":" + requestId).query((row, i) -> true).single();
        var previous = db.sql("""
                select c.recipient_id, u.username, c.posting_id, c.amount, c.reason
                from administration_credit c join app_user u on u.payflow_id = c.recipient_id
                where c.administrator_id = ? and c.request_id = ?
                """).param(administrator).param(requestId).query((row, i) -> new Receipt(
                row.getObject("recipient_id", UUID.class), row.getString("username"),
                row.getObject("posting_id", UUID.class), row.getBigDecimal("amount").toPlainString(),
                row.getString("reason"), "EUR")).optional();
        if (previous.isPresent()) {
            var receipt = previous.get();
            if (!receipt.recipientId().equals(recipientId) || !receipt.reason().equals(reason)
                    || new BigDecimal(receipt.amount()).compareTo(amount) != 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The request ID is already in use.");
            }
            return receipt;
        }

        var recipient = db.sql("""
                select w.id, u.username from app_user u join wallet w on w.user_id = u.id
                where u.payflow_id = ? and u.role = 'USER' and u.blocked_at is null for share of u
                """).param(recipientId).query((row, i) -> new Wallet(
                row.getObject("id", UUID.class), row.getString("username"))).optional()
                .orElseThrow(ManualCredit::unavailable);
        UUID postingId = ledger.creditFromSimulatedFunding(UUID.randomUUID(), recipient.id(), amount);
        String creditedAmount = amount.setScale(2).toPlainString();
        db.sql("""
                insert into administration_credit(administrator_id, request_id, recipient_id, posting_id, amount, reason)
                values (?, ?, ?, ?, ?, ?)
                """).param(administrator).param(requestId).param(recipientId).param(postingId)
                .param(amount).param(reason).update();
        db.sql("""
                insert into administration_event(actor_id, action, target, details)
                values (?, 'MANUAL_CREDIT', ?, jsonb_build_object(
                    'amount', cast(? as text), 'currency', 'EUR', 'reason', cast(? as text),
                    'postingId', cast(? as text)))
                """).param(administrator).param(recipientId.toString()).param(creditedAmount)
                .param(reason).param(postingId.toString()).update();
        return new Receipt(recipientId, recipient.username(), postingId, creditedAmount, reason, "EUR");
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Eligible personal wallet not found.");
    }

    private record Wallet(UUID id, String username) {}
    public record Recipient(UUID recipientId, String username) {}
    public record Receipt(UUID recipientId, String username, UUID postingId, String amount, String reason, String currency) {}
}
