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
public class MerchantPaymentService {
    private final JdbcClient db;
    private final LedgerPostingService ledger;
    private final PaymentLimits limits;

    public MerchantPaymentService(JdbcClient db, LedgerPostingService ledger, PaymentLimits limits) {
        this.db = db;
        this.ledger = ledger;
        this.limits = limits;
    }

    public List<Shop> shops() {
        return db.sql("""
                select m.id, m.name from merchant m join wallet w on w.merchant_id = m.id
                where m.status = 'APPROVED' and m.blocked_at is null order by m.name, m.id
                """).query((row, i) -> new Shop(row.getObject("id", UUID.class), row.getString("name"))).list();
    }

    @Transactional
    public Receipt pay(UUID actor, UUID requestId, UUID merchantId, BigDecimal amount) {
        db.sql("select true from pg_advisory_xact_lock(hashtextextended(?, 137021))")
                .param(actor.toString()).query(Boolean.class).single();
        var buyer = db.sql("""
                select u.id, w.id as wallet_id from app_user u join wallet w on w.user_id = u.id
                where u.payflow_id = ? and u.blocked_at is null for share of u
                """).param(actor).query((row, i) -> new Buyer(row.getObject("id", UUID.class),
                row.getObject("wallet_id", UUID.class))).optional().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "A personal wallet is required."));
        var existing = db.sql("""
                select id, merchant_id, amount, restricted_amount from merchant_payment
                where customer_id = ? and request_id = ?
                """).param(buyer.id()).param(requestId).query((row, i) -> receipt(
                row.getObject("id", UUID.class), row.getObject("merchant_id", UUID.class),
                row.getBigDecimal("amount"), row.getBigDecimal("restricted_amount"))).optional();
        if (existing.isPresent()) {
            Receipt previous = existing.get();
            if (!previous.merchantId().equals(merchantId) || new BigDecimal(previous.amount()).compareTo(amount) != 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The request ID is already in use.");
            }
            return previous;
        }

        UUID merchantWallet = db.sql("""
                select w.id from merchant m join wallet w on w.merchant_id = m.id
                where m.id = ? and m.status = 'APPROVED' and m.blocked_at is null for share of m
                """).param(merchantId).query(UUID.class).optional().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Merchant is unavailable."));
        limits.check(PaymentLimits.Kind.MERCHANT, buyer.id(), amount);
        // Match the ledger's wallet lock order before locking restricted credit.
        db.sql("select id from wallet where id in (?, ?) order by id for update")
                .param(buyer.wallet()).param(merchantWallet).query(UUID.class).list();
        var credit = db.sql("""
                select id, balance from merchant_credit where user_id = ? and merchant_id = ? for update
                """).param(buyer.id()).param(merchantId).query((row, i) ->
                new Credit(row.getObject("id", UUID.class), row.getBigDecimal("balance"))).optional();
        BigDecimal value = amount.setScale(2);
        BigDecimal restricted = credit.map(c -> c.balance().min(value)).orElse(new BigDecimal("0.00"));
        BigDecimal remainder = value.subtract(restricted);
        UUID walletPosting = remainder.signum() > 0
                ? ledger.transfer(UUID.randomUUID(), buyer.wallet(), merchantWallet, remainder) : null;
        UUID restrictedPosting = restricted.signum() > 0
                ? ledger.spendMerchantCredit(UUID.randomUUID(), credit.orElseThrow().id(), merchantWallet, restricted) : null;
        UUID payment = db.sql("""
                insert into merchant_payment(customer_id, merchant_id, request_id, amount, restricted_amount,
                    wallet_posting_id, restricted_posting_id) values (?, ?, ?, ?, ?, ?, ?) returning id
                """).param(buyer.id()).param(merchantId).param(requestId).param(value).param(restricted)
                .param(walletPosting).param(restrictedPosting).query(UUID.class).single();
        return receipt(payment, merchantId, value, restricted);
    }

    public List<HistoryItem> history(UUID actor) {
        return db.sql("""
                with caller as (select id from app_user where payflow_id = ? and blocked_at is null),
                activity as (
                    select p.*, 'PURCHASE' as direction, m.name as counterparty
                    from merchant_payment p join caller c on c.id = p.customer_id join merchant m on m.id = p.merchant_id
                    union all
                    select p.*, 'SALE' as direction, u.username as counterparty
                    from merchant_payment p join merchant_membership mm on mm.merchant_id = p.merchant_id
                    join caller c on c.id = mm.user_id join app_user u on u.id = p.customer_id
                    where mm.role in ('OWNER', 'MANAGER')
                )
                select a.*, r.description from activity a
                left join merchant_payment_request r on r.payment_id = a.id
                order by a.created_at desc, a.id desc, a.direction limit 25
                """).param(actor).query((row, i) -> new HistoryItem(row.getObject("id", UUID.class),
                row.getString("direction"), row.getString("counterparty"), row.getString("description"),
                row.getBigDecimal("amount").toPlainString(), row.getBigDecimal("restricted_amount").toPlainString(),
                row.getTimestamp("created_at").toInstant())).list();
    }

    Receipt receiptForPayment(UUID paymentId) {
        return db.sql("select merchant_id, amount, restricted_amount from merchant_payment where id = ?")
                .param(paymentId).query((row, i) -> receipt(paymentId, row.getObject("merchant_id", UUID.class),
                row.getBigDecimal("amount"), row.getBigDecimal("restricted_amount"))).single();
    }

    private Receipt receipt(UUID payment, UUID merchant, BigDecimal amount, BigDecimal restricted) {
        return new Receipt(payment, merchant, amount.toPlainString(), restricted.toPlainString(),
                amount.subtract(restricted).toPlainString(), "EUR");
    }

    private record Buyer(UUID id, UUID wallet) {}
    private record Credit(UUID id, BigDecimal balance) {}
    public record Shop(UUID id, String name) {}
    public record HistoryItem(UUID id, String direction, String counterparty, String description, String amount,
                              String merchantCredit, Instant createdAt) {}
    public record Receipt(UUID paymentId, UUID merchantId, String amount, String merchantCredit, String walletAmount,
                          String currency) {}
}
