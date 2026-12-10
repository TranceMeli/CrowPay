package com.example.backend.payment;

import com.example.backend.ledger.LedgerPostingService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class PeerTransferService {
    private final JdbcClient db;
    private final LedgerPostingService ledger;
    private final PaymentLimits limits;

    public PeerTransferService(JdbcClient db, LedgerPostingService ledger, PaymentLimits limits) {
        this.db = db;
        this.ledger = ledger;
        this.limits = limits;
    }

    @Transactional
    public Receipt send(UUID actor, UUID requestId, UUID recipientId, BigDecimal amount) {
        if (actor.equals(recipientId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose another recipient.");
        }
        // A sender's retries and limit checks must see the previous committed transfer.
        db.sql("select true from pg_advisory_xact_lock(hashtextextended(?, 137021))")
                .param(actor.toString()).query(Boolean.class).single();
        Account sender = activeWallet(actor, HttpStatus.CONFLICT);
        var existing = db.sql("""
                select p.posting_id, u.payflow_id, p.amount, p.created_at
                from peer_transfer p join app_user u on u.id = p.recipient_id
                where p.sender_id = ? and p.request_id = ?
                """).param(sender.userId()).param(requestId).query((row, i) -> new Receipt(
                row.getObject("posting_id", UUID.class), row.getObject("payflow_id", UUID.class),
                row.getBigDecimal("amount").toPlainString(), "EUR", row.getTimestamp("created_at").toInstant())).optional();
        if (existing.isPresent()) {
            Receipt receipt = existing.get();
            if (!receipt.recipientId().equals(recipientId) || new BigDecimal(receipt.amount()).compareTo(amount) != 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The request ID is already in use.");
            }
            return receipt;
        }

        Account recipient = activeWallet(recipientId, HttpStatus.NOT_FOUND);
        limits.check(PaymentLimits.Kind.P2P, sender.userId(), amount);
        UUID posting = ledger.transfer(UUID.randomUUID(), sender.walletId(), recipient.walletId(), amount);
        return db.sql("""
                insert into peer_transfer(posting_id, sender_id, recipient_id, request_id, amount)
                values (?, ?, ?, ?, ?) returning amount, created_at
                """).param(posting).param(sender.userId()).param(recipient.userId()).param(requestId).param(amount)
                .query((row, i) -> new Receipt(posting, recipientId, row.getBigDecimal("amount").toPlainString(),
                        "EUR", row.getTimestamp("created_at").toInstant())).single();
    }

    public Recipient recipient(UUID actor, String query) {
        return db.sql("""
                select u.payflow_id, u.username from app_user u join wallet w on w.user_id = u.id
                where u.blocked_at is null and u.payflow_id <> :actor
                  and (lower(u.username) = lower(:query) or cast(u.payflow_id as text) = lower(:query))
                order by (cast(u.payflow_id as text) = lower(:query)) desc
                limit 1
                """).param("actor", actor).param("query", query).query((row, i) ->
                new Recipient(row.getObject("payflow_id", UUID.class), row.getString("username")))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Recipient is unavailable."));
    }

    public List<HistoryEntry> history(UUID actor) {
        return db.sql("""
                with caller as (
                    select id from app_user where payflow_id = :actor and blocked_at is null
                ), transfers as (
                    select p.*, 'OUTGOING' as direction, p.recipient_id as counterparty_id
                    from peer_transfer p join caller c on p.sender_id = c.id
                    union all
                    select p.*, 'INCOMING' as direction, p.sender_id as counterparty_id
                    from peer_transfer p join caller c on p.recipient_id = c.id
                )
                select t.posting_id, t.direction, t.amount, t.created_at, u.username, u.payflow_id
                from transfers t join app_user u on u.id = t.counterparty_id
                order by t.created_at desc, t.posting_id desc limit 25
                """).param("actor", actor).query((row, i) -> new HistoryEntry(
                row.getObject("posting_id", UUID.class), row.getString("direction"),
                row.getBigDecimal("amount").toPlainString(), "EUR", row.getTimestamp("created_at").toInstant(),
                row.getString("username"), row.getObject("payflow_id", UUID.class))).list();
    }

    private Account activeWallet(UUID payflowId, HttpStatus missingStatus) {
        return db.sql("""
                select u.id, w.id as wallet_id from app_user u join wallet w on w.user_id = u.id
                where u.payflow_id = ? and u.blocked_at is null for share of u
                """).param(payflowId).query((row, i) -> new Account(row.getObject("id", UUID.class),
                row.getObject("wallet_id", UUID.class))).optional().orElseThrow(() ->
                new ResponseStatusException(missingStatus, "Personal wallet is unavailable."));
    }

    private record Account(UUID userId, UUID walletId) {}
    public record Receipt(UUID postingId, UUID recipientId, String amount, String currency, Instant createdAt) {}
    public record Recipient(UUID id, String username) {}
    public record HistoryEntry(UUID postingId, String direction, String amount, String currency, Instant createdAt,
                               String counterpartyName, UUID counterpartyId) {}
}
