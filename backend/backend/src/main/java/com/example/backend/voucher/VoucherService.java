package com.example.backend.voucher;

import com.example.backend.common.OneTimeCodes;
import com.example.backend.ledger.LedgerPostingService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class VoucherService {
    private static final Set<Integer> DENOMINATIONS = Set.of(10, 25, 50, 100);
    private final JdbcClient db;
    private final LedgerPostingService ledger;

    public VoucherService(JdbcClient db, LedgerPostingService ledger) {
        this.db = db;
        this.ledger = ledger;
    }

    @Transactional
    public List<Issued> issue(UUID actor, int euros, int quantity, int validDays) {
        return issue(actor, euros, quantity, validDays, Kind.TOP_UP, null);
    }

    @Transactional
    public List<Issued> issue(UUID actor, int euros, int quantity, int validDays, Kind kind, UUID merchantId) {
        UUID issuer = requireAdmin(actor);
        if (quantity < 1 || quantity > 50 || validDays < 1 || validDays > 365) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid voucher settings.");
        }
        validateVoucher(euros, kind, merchantId);
        var amount = BigDecimal.valueOf(euros).setScale(2);
        var expiry = OffsetDateTime.now().plusDays(validDays);
        var result = new ArrayList<Issued>(quantity);
        for (int i = 0; i < quantity; i++) {
            result.add(createVoucher(issuer, amount, expiry, kind, merchantId));
        }
        return result;
    }

    @Transactional
    public Issued simulatePurchase(UUID actor, int euros, Kind kind, UUID merchantId) {
        UUID buyer = db.sql("""
                select u.id from app_user u join wallet w on w.user_id = u.id
                where u.payflow_id = ? and u.role = 'USER' and u.blocked_at is null for share of u
                """).param(actor).query(UUID.class).optional()
                .orElseThrow(() -> new AccessDeniedException("An active personal wallet is required."));
        validateVoucher(euros, kind, merchantId);
        return createVoucher(buyer, BigDecimal.valueOf(euros).setScale(2),
                OffsetDateTime.now().plusDays(30), kind, merchantId);
    }

    private void validateVoucher(int euros, Kind kind, UUID merchantId) {
        if (!DENOMINATIONS.contains(euros)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported voucher amount.");
        }
        if (kind == null || (kind == Kind.MERCHANT) != (merchantId != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid voucher destination.");
        }
        if (merchantId != null) approvedMerchant(merchantId);
    }

    private Issued createVoucher(UUID issuer, BigDecimal amount, OffsetDateTime expiry, Kind kind, UUID merchantId) {
        String code = OneTimeCodes.generate();
        UUID id = db.sql("""
                insert into voucher(code_hash, amount, issued_by, expires_at, kind, merchant_id)
                values (?, ?, ?, ?, ?, ?) returning id
                """).param(OneTimeCodes.hash(code)).param(amount).param(issuer).param(expiry)
                .param(kind.name()).param(merchantId).query(UUID.class).single();
        return new Issued(id, code, amount.toPlainString(), expiry, kind, merchantId);
    }

    @Transactional
    public void block(UUID actor, UUID voucherId) {
        requireAdmin(actor);
        int changed = db.sql("""
                update voucher set blocked_at = clock_timestamp()
                where id = ? and blocked_at is null and redeemed_at is null and expires_at > clock_timestamp()
                """).param(voucherId).update();
        if (changed == 0) throw unavailable();
    }

    @Transactional
    public Redemption redeem(UUID actor, String code) {
        var recipient = db.sql("""
                select u.id, w.id as wallet_id from app_user u join wallet w on w.user_id = u.id
                where u.payflow_id = ? and u.blocked_at is null for share of u
                """).param(actor).query((row, i) -> new Recipient(row.getObject("id", UUID.class),
                row.getObject("wallet_id", UUID.class))).optional().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "A personal wallet is required."));
        // Lock the voucher before posting so a concurrent redemption cannot credit another wallet.
        var voucher = db.sql("""
                select id, amount, merchant_id from voucher where code_hash = ? and blocked_at is null
                  and redeemed_at is null and expires_at > clock_timestamp() for update
                """).param(OneTimeCodes.hash(code)).query((row, i) -> new AvailableVoucher(
                row.getObject("id", UUID.class), row.getBigDecimal("amount"),
                row.getObject("merchant_id", UUID.class))).optional()
                .orElseThrow(VoucherService::unavailable);
        String merchantName = null;
        UUID posting;
        if (voucher.merchantId() == null) {
            posting = ledger.creditFromSimulatedFunding(voucher.id(), recipient.walletId(), voucher.amount());
        } else {
            merchantName = approvedMerchant(voucher.merchantId());
            UUID credit = db.sql("""
                    insert into merchant_credit(user_id, merchant_id) values (?, ?)
                    on conflict (user_id, merchant_id) do update set merchant_id = excluded.merchant_id
                    returning id
                    """).param(recipient.userId()).param(voucher.merchantId()).query(UUID.class).single();
            db.sql("insert into ledger_account(merchant_credit_id) values (?) on conflict (merchant_credit_id) do nothing")
                    .param(credit).update();
            posting = ledger.creditMerchantBalance(voucher.id(), credit, voucher.amount());
        }
        db.sql("update voucher set redeemed_by = ?, redeemed_at = clock_timestamp(), posting_id = ? where id = ?")
                .param(recipient.userId()).param(posting).param(voucher.id()).update();
        return new Redemption(posting, voucher.amount().toPlainString(), "EUR", merchantName);
    }

    public List<MerchantBalance> merchantBalances(UUID actor) {
        return db.sql("""
                select m.id, m.name, c.balance from merchant_credit c
                join merchant m on m.id = c.merchant_id join app_user u on u.id = c.user_id
                where u.payflow_id = ? and u.blocked_at is null order by m.name, m.id
                """).param(actor).query((row, i) -> new MerchantBalance(row.getObject("id", UUID.class),
                row.getString("name"), row.getBigDecimal("balance").toPlainString(), "EUR")).list();
    }

    private String approvedMerchant(UUID merchantId) {
        return db.sql("select name from merchant where id = ? and status = 'APPROVED' and blocked_at is null for share")
                .param(merchantId).query(String.class).optional().orElseThrow(VoucherService::unavailable);
    }

    private UUID requireAdmin(UUID actor) {
        return db.sql("select id from app_user where payflow_id = ? and role = 'ADMIN' and blocked_at is null for share")
                .param(actor).query(UUID.class).optional()
                .orElseThrow(() -> new AccessDeniedException("Administrator access required."));
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Voucher is unavailable.");
    }

    private record Recipient(UUID userId, UUID walletId) {}
    private record AvailableVoucher(UUID id, BigDecimal amount, UUID merchantId) {}
    public enum Kind { TOP_UP, MERCHANT }
    public record MerchantBalance(UUID merchantId, String merchantName, String balance, String currency) {}
    public record Redemption(UUID postingId, String amount, String currency, String merchantName) {}
    public record Issued(UUID id, String code, String amount, OffsetDateTime expiresAt, Kind kind, UUID merchantId) {
        @Override public String toString() { return "IssuedVoucher[redacted]"; }
    }
}
