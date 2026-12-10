package com.example.backend.payment;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class MerchantPaymentRequestService {
    private final JdbcClient db;
    private final MerchantPaymentService payments;

    public MerchantPaymentRequestService(JdbcClient db, MerchantPaymentService payments) {
        this.db = db;
        this.payments = payments;
    }

    @Transactional
    public UUID create(UUID actor, UUID customer, BigDecimal amount, String description) {
        Issuer issuer = requireIssuer(actor);
        return db.sql("""
                insert into merchant_payment_request(merchant_id, customer_id, created_by, amount, description)
                select ?, u.id, ?, ?, ? from app_user u join wallet w on w.user_id = u.id
                where u.payflow_id = ? and u.blocked_at is null
                returning id
                """).param(issuer.merchantId()).param(issuer.userId()).param(amount).param(description)
                .param(customer).query(UUID.class).optional().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer is unavailable."));
    }

    @Transactional
    public List<SentRequest> sent(UUID actor) {
        return db.sql("""
                select r.id, u.username, r.description, r.amount, r.created_at, p.created_at as paid_at, r.cancelled_at
                from merchant_payment_request r join app_user u on u.id = r.customer_id
                left join merchant_payment p on p.id = r.payment_id
                where r.merchant_id = ? order by r.created_at desc, r.id desc limit 25
                """).param(requireIssuer(actor).merchantId()).query((row, i) -> {
            Instant paidAt = instant(row, "paid_at");
            Instant cancelledAt = instant(row, "cancelled_at");
            return new SentRequest(row.getObject("id", UUID.class), row.getString("username"),
                    row.getString("description"), row.getBigDecimal("amount").toPlainString(),
                    row.getTimestamp("created_at").toInstant(), paidAt, status(paidAt != null, cancelledAt), cancelledAt);
        }).list();
    }

    private Issuer requireIssuer(UUID actor) {
        return db.sql("""
                select u.id, m.id as merchant_id
                from app_user u join merchant_membership mm on mm.user_id = u.id
                join merchant m on m.id = mm.merchant_id join wallet w on w.merchant_id = m.id
                where u.payflow_id = ? and u.blocked_at is null and m.status = 'APPROVED' and m.blocked_at is null
                  and mm.role in ('OWNER', 'MANAGER')
                for share of u, mm, m
                """).param(actor).query((row, i) -> new Issuer(row.getObject("id", UUID.class),
                row.getObject("merchant_id", UUID.class))).optional().orElseThrow(() ->
                new AccessDeniedException("An approved merchant owner or manager is required."));
    }

    public List<RequestView> inbox(UUID actor) {
        return db.sql("""
                select r.id, r.merchant_id, m.name, r.amount, r.description, r.created_at, r.payment_id, r.cancelled_at
                from merchant_payment_request r join merchant m on m.id = r.merchant_id
                join app_user u on u.id = r.customer_id
                where u.payflow_id = ? and u.blocked_at is null
                order by r.created_at desc, r.id desc limit 25
                """).param(actor).query((row, i) -> {
            boolean paid = row.getObject("payment_id", UUID.class) != null;
            Instant cancelledAt = instant(row, "cancelled_at");
            return new RequestView(row.getObject("id", UUID.class), row.getObject("merchant_id", UUID.class),
                    row.getString("name"), row.getBigDecimal("amount").toPlainString(),
                    row.getString("description"), row.getTimestamp("created_at").toInstant(),
                    paid, status(paid, cancelledAt), cancelledAt);
        }).list();
    }

    @Transactional
    public MerchantPaymentService.Receipt confirm(UUID actor, UUID requestId) {
        // The second confirmation waits for the receipt saved by the first transaction.
        var request = db.sql("""
                select r.merchant_id, r.amount, r.payment_id, r.cancelled_at
                from merchant_payment_request r join app_user u on u.id = r.customer_id
                where r.id = ? and u.payflow_id = ? and u.blocked_at is null for update of r
                """).param(requestId).param(actor).query((row, i) -> new Pending(
                row.getObject("merchant_id", UUID.class), row.getBigDecimal("amount"),
                row.getObject("payment_id", UUID.class), instant(row, "cancelled_at"))).optional().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment request was not found."));
        if (request.paymentId() != null) return payments.receiptForPayment(request.paymentId());
        if (request.cancelledAt() != null) throw new RequestConflict("REQUEST_CANCELLED",
                "This payment request was cancelled by the merchant.");
        var receipt = payments.pay(actor, UUID.randomUUID(), request.merchantId(), request.amount());
        db.sql("update merchant_payment_request set payment_id = ? where id = ?")
                .param(receipt.paymentId()).param(requestId).update();
        return receipt;
    }

    @Transactional
    public void cancel(UUID actor, UUID requestId) {
        var issuer = requireIssuer(actor);
        // Confirmation locks the same row until both the booking and its request are committed.
        var request = db.sql("""
                select payment_id, cancelled_at from merchant_payment_request
                where id = ? and merchant_id = ? for update
                """).param(requestId).param(issuer.merchantId()).query((row, i) ->
                status(row.getObject("payment_id", UUID.class) != null, instant(row, "cancelled_at")))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Payment request was not found."));
        if (request == Status.COMPLETED) throw new RequestConflict("REQUEST_COMPLETED",
                "A completed payment request cannot be cancelled.");
        if (request == Status.PENDING) {
            db.sql("update merchant_payment_request set cancelled_at = clock_timestamp() where id = ?")
                    .param(requestId).update();
        }
    }

    private static Instant instant(java.sql.ResultSet row, String column) throws java.sql.SQLException {
        var value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Status status(boolean paid, Instant cancelledAt) {
        return paid ? Status.COMPLETED : cancelledAt == null ? Status.PENDING : Status.CANCELLED;
    }

    private record Issuer(UUID userId, UUID merchantId) {}
    private record Pending(UUID merchantId, BigDecimal amount, UUID paymentId, Instant cancelledAt) {}
    public enum Status { PENDING, COMPLETED, CANCELLED }
    public static final class RequestConflict extends RuntimeException {
        private final String code;

        RequestConflict(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() { return code; }
    }
    public record RequestView(UUID id, UUID merchantId, String merchantName, String amount, String description,
                              Instant createdAt, boolean paid, Status status, Instant cancelledAt) {}
    public record SentRequest(UUID id, String customerName, String description, String amount,
                              Instant createdAt, Instant paidAt, Status status, Instant cancelledAt) {}
}
