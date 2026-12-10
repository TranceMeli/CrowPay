package com.example.backend.wallet;

import com.example.backend.common.OneTimeCodes;
import com.example.backend.ledger.LedgerPostingService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
class CustomerBankService {
    private static final String DEMO_ACCOUNT = "CrowPay Demo Personal Account";
    private final JdbcClient db;
    private final LedgerPostingService ledger;

    CustomerBankService(JdbcClient db, LedgerPostingService ledger) {
        this.db = db;
        this.ledger = ledger;
    }

    @Transactional
    public Account account(UUID actor) {
        var access = access(actor);
        var history = db.sql("""
                select posting_id, kind, amount, created_at from customer_bank_transaction
                where user_id = ? order by created_at desc, posting_id desc limit 25
                """).param(access.user()).query(this::receipt).list();
        return new Account(DEMO_ACCOUNT, verified(access.user()), history);
    }

    @Transactional
    public Challenge startVerification(UUID actor) {
        var access = access(actor);
        String code = OneTimeCodes.generate();
        int updated = db.sql("""
                insert into customer_bank_account(user_id, challenge_hash, challenge_expires_at)
                values (?, ?, clock_timestamp() + interval '10 minutes')
                on conflict (user_id) do update set challenge_hash = excluded.challenge_hash,
                    challenge_expires_at = excluded.challenge_expires_at
                where customer_bank_account.verified_at is null
                """).param(access.user()).param(OneTimeCodes.hash(code)).update();
        if (updated == 0) throw conflict("The demo account is already verified.");
        return new Challenge(code);
    }

    @Transactional
    public void confirm(UUID actor, String code) {
        var access = access(actor);
        int updated = db.sql("""
                update customer_bank_account
                set verified_at = clock_timestamp(), challenge_hash = null, challenge_expires_at = null
                where user_id = ? and verified_at is null and challenge_hash = ?
                    and challenge_expires_at > clock_timestamp()
                """).param(access.user()).param(OneTimeCodes.hash(code)).update();
        if (updated == 0) throw conflict("The verification code is invalid or expired.");
    }

    @Transactional
    public Receipt move(UUID actor, UUID requestId, Kind kind, BigDecimal amount) {
        var access = access(actor);
        if (!verified(access.user())) throw conflict("Verify your demo bank account first.");
        var existing = db.sql("""
                select posting_id, kind, amount, created_at from customer_bank_transaction
                where user_id = ? and request_id = ?
                """).param(access.user()).param(requestId).query(this::receipt).optional();
        if (existing.isPresent()) {
            var previous = existing.get();
            if (previous.kind() != kind || new BigDecimal(previous.amount()).compareTo(amount) != 0) {
                throw conflict("The request ID is already in use.");
            }
            return previous;
        }
        UUID posting = UUID.randomUUID();
        try {
            if (kind == Kind.DEPOSIT) ledger.creditFromSimulatedFunding(posting, access.wallet(), amount);
            else ledger.payOutFromWallet(posting, access.wallet(), amount);
        } catch (LedgerPostingService.InsufficientFunds failure) {
            throw conflict("Your personal wallet has insufficient funds.");
        }
        return db.sql("""
                insert into customer_bank_transaction(user_id, request_id, posting_id, kind, amount)
                values (?, ?, ?, ?, ?) returning posting_id, kind, amount, created_at
                """).param(access.user()).param(requestId).param(posting).param(kind.name()).param(amount)
                .query(this::receipt).single();
    }

    private boolean verified(UUID user) {
        return db.sql("""
                select exists(select 1 from customer_bank_account where user_id = ? and verified_at is not null)
                """).param(user).query(Boolean.class).single();
    }

    private Access access(UUID actor) {
        return db.sql("""
                select u.id as user_id, w.id as wallet_id from app_user u join wallet w on w.user_id = u.id
                where u.payflow_id = ? and u.role = 'USER' and u.blocked_at is null for update of u
                """).param(actor).query((row, i) -> new Access(row.getObject("user_id", UUID.class),
                row.getObject("wallet_id", UUID.class))).optional().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.FORBIDDEN, "An active personal wallet is required."));
    }

    private Receipt receipt(ResultSet row, int i) throws SQLException {
        return new Receipt(row.getObject("posting_id", UUID.class), Kind.valueOf(row.getString("kind")),
                row.getBigDecimal("amount").toPlainString(), "EUR", row.getTimestamp("created_at").toInstant());
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private record Access(UUID user, UUID wallet) {}
    enum Kind { DEPOSIT, WITHDRAWAL }
    record Account(String name, boolean verified, List<Receipt> transactions) {}
    record Receipt(UUID postingId, Kind kind, String amount, String currency, Instant createdAt) {}
    record Challenge(String code) {
        @Override public String toString() { return "CustomerBankChallenge[redacted]"; }
    }
}
