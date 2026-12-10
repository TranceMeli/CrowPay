package com.example.backend.merchant.service;

import com.example.backend.common.OneTimeCodes;
import com.example.backend.ledger.LedgerPostingService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

@Service
public class MerchantPayoutService {
    static final String DEMO_ACCOUNT = "CrowPay Demo Business Account";
    private static final String DEMO_ACCOUNT_HOLDER = "CrowPay Demo Merchant";
    private static final String DEMO_IBAN = "DE00 0000 0000 0000 0000 00";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient db;
    private final LedgerPostingService ledger;

    public MerchantPayoutService(JdbcClient db, LedgerPostingService ledger) {
        this.db = db;
        this.ledger = ledger;
    }

    @Transactional
    public Account account(UUID actor) {
        var access = requireOwner(actor);
        return demoAccount(verified(access.merchant()));
    }

    @Transactional
    public Challenge startVerification(UUID actor, String accountHolder, String iban) {
        var access = requireOwner(actor);
        if (!DEMO_ACCOUNT_HOLDER.equalsIgnoreCase(accountHolder.strip())
                || !DEMO_IBAN.replace(" ", "").equals(iban.replaceAll("\\s", "").toUpperCase(Locale.ROOT))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use the details shown on the demo bank card.");
        }
        String code = HexFormat.of().toHexDigits(RANDOM.nextInt());
        int changed = db.sql("""
                insert into merchant_payout_account(merchant_id, challenge_hash, challenge_expires_at)
                values (?, ?, clock_timestamp() + interval '10 minutes')
                on conflict (merchant_id) do update set challenge_hash = excluded.challenge_hash,
                    challenge_expires_at = excluded.challenge_expires_at
                where merchant_payout_account.verified_at is null
                """).param(access.merchant()).param(OneTimeCodes.hash(code)).update();
        if (changed == 0) throw conflict("The demo account is already verified.");
        return new Challenge(code);
    }

    @Transactional
    public Account confirm(UUID actor, String code) {
        var access = requireOwner(actor);
        int changed = db.sql("""
                update merchant_payout_account
                set verified_at = clock_timestamp(), challenge_hash = null, challenge_expires_at = null
                where merchant_id = ? and verified_at is null and challenge_hash = ?
                  and challenge_expires_at > clock_timestamp()
                """).param(access.merchant()).param(OneTimeCodes.hash(code)).update();
        if (changed == 0) throw conflict("The verification code is invalid or expired.");
        return demoAccount(true);
    }

    @Transactional
    public Receipt payOut(UUID actor, UUID requestId, BigDecimal amount) {
        var access = requireOwner(actor);
        if (!verified(access.merchant())) throw conflict("Verify the demo account before making a payout.");
        var existing = db.sql("""
                select posting_id, amount from merchant_payout where merchant_id = ? and request_id = ?
                """).param(access.merchant()).param(requestId).query((row, index) ->
                new Receipt(row.getObject("posting_id", UUID.class), row.getBigDecimal("amount").toPlainString(), "EUR"))
                .optional();
        if (existing.isPresent()) {
            var receipt = existing.get();
            if (new BigDecimal(receipt.amount()).compareTo(amount) != 0) throw conflict("The payout ID is already in use.");
            return receipt;
        }
        UUID posting = UUID.randomUUID();
        try {
            ledger.payOutFromWallet(posting, access.wallet(), amount);
        } catch (LedgerPostingService.InsufficientFunds failure) {
            throw conflict("The company wallet has insufficient funds.");
        }
        db.sql("""
                insert into merchant_payout(merchant_id, request_id, posting_id, created_by, amount)
                values (?, ?, ?, ?, ?)
                """).param(access.merchant()).param(requestId).param(posting).param(access.owner()).param(amount).update();
        return new Receipt(posting, amount.setScale(2).toPlainString(), "EUR");
    }

    private boolean verified(UUID merchant) {
        return db.sql("""
                select exists(select 1 from merchant_payout_account where merchant_id = ? and verified_at is not null)
                """).param(merchant).query(Boolean.class).single();
    }

    private Access requireOwner(UUID actor) {
        return db.sql("""
                select m.id as merchant_id, w.id as wallet_id, u.id as owner_id
                from app_user u join merchant_membership mm on mm.user_id = u.id
                join merchant m on m.id = mm.merchant_id join wallet w on w.merchant_id = m.id
                where u.payflow_id = ? and u.blocked_at is null and mm.role = 'OWNER'
                  and m.status = 'APPROVED' and m.blocked_at is null
                for share of u, mm for update of m
                """).param(actor).query((row, index) -> new Access(row.getObject("merchant_id", UUID.class),
                row.getObject("wallet_id", UUID.class), row.getObject("owner_id", UUID.class))).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Approved merchant ownership is required."));
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private record Access(UUID merchant, UUID wallet, UUID owner) {}
    private static Account demoAccount(boolean verified) {
        return new Account(DEMO_ACCOUNT, DEMO_ACCOUNT_HOLDER, DEMO_IBAN, verified);
    }

    public record Account(String name, String accountHolder, String iban, boolean verified) {}
    public record Challenge(String code) {
        @Override public String toString() { return "PayoutChallenge[redacted]"; }
    }
    public record Receipt(UUID postingId, String amount, String currency) {}
}
