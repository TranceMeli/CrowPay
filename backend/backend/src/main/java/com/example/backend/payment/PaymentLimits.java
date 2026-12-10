package com.example.backend.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

@Service
public class PaymentLimits {
    public enum Kind { P2P, MERCHANT }
    public record Limits(BigDecimal single, BigDecimal daily, BigDecimal monthly) {}

    private final JdbcClient db;
    private final Limits peerDefaults;
    private final Limits merchantDefaults = new Limits(new BigDecimal("500"), new BigDecimal("1000"), new BigDecimal("5000"));

    public PaymentLimits(JdbcClient db, @Value("${crowpay.p2p.single-limit:500}") BigDecimal single,
                         @Value("${crowpay.p2p.daily-limit:1000}") BigDecimal daily,
                         @Value("${crowpay.p2p.monthly-limit:5000}") BigDecimal monthly) {
        this.db = db;
        this.peerDefaults = new Limits(single, daily, monthly);
    }

    public Limits effective(Kind kind) {
        return db.sql("select single_limit, daily_limit, monthly_limit from payment_limit where kind = ?")
                .param(kind.name()).query((row, i) -> new Limits(row.getBigDecimal(1),
                        row.getBigDecimal(2), row.getBigDecimal(3))).optional()
                .orElse(kind == Kind.P2P ? peerDefaults : merchantDefaults);
    }

    // Both payment services hold the customer's transaction lock before checking totals.
    void check(Kind kind, UUID customer, BigDecimal amount) {
        Limits limits = effective(kind);
        String source = kind == Kind.P2P ? "peer_transfer where sender_id" : "merchant_payment where customer_id";
        var totals = db.sql("""
                select coalesce(sum(amount) filter (where created_at >= statement_timestamp() - interval '24 hours'), 0),
                       coalesce(sum(amount), 0)
                from %s = ? and created_at >= statement_timestamp() - interval '720 hours'
                """.formatted(source)).param(customer).query((row, i) ->
                new Totals(row.getBigDecimal(1), row.getBigDecimal(2))).single();
        if (amount.compareTo(limits.single()) > 0 || totals.daily().add(amount).compareTo(limits.daily()) > 0
                || totals.monthly().add(amount).compareTo(limits.monthly()) > 0) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "A payment limit was exceeded.");
        }
    }

    private record Totals(BigDecimal daily, BigDecimal monthly) {}
}
