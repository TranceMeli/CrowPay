package com.example.backend.merchant.service;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class MerchantHistoryService {
    private static final int PAGE_SIZE = 25;
    private final JdbcClient db;

    public MerchantHistoryService(JdbcClient db) {
        this.db = db;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page history(UUID actor, Kind kind, LocalDate from, LocalDate to, int page) {
        if (page < 0 || page > Integer.MAX_VALUE / PAGE_SIZE || !validDate(from) || !validDate(to)
                || (from != null && to != null && from.isAfter(to))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid transaction filters.");
        }

        UUID merchant = db.sql("""
                select m.id from app_user u
                join merchant_membership mm on mm.user_id = u.id
                join merchant m on m.id = mm.merchant_id
                where u.payflow_id = ? and u.blocked_at is null
                  and mm.role in ('OWNER', 'MANAGER')
                  and m.status = 'APPROVED' and m.blocked_at is null
                """).param(actor).query(UUID.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Merchant history is unavailable."));

        var rows = db.sql("""
                select * from (
                    select 'PAYMENT' as kind, p.id as reference, p.created_at, p.amount,
                           u.username as counterparty, r.description, p.wallet_posting_id, p.restricted_posting_id
                    from merchant_payment p join app_user u on u.id = p.customer_id
                    left join merchant_payment_request r on r.payment_id = p.id
                    where p.merchant_id = :merchant and :kind in ('ALL', 'PAYMENT')
                    union all
                    select 'PAYOUT' as kind, p.posting_id, p.created_at, p.amount,
                           :demoAccount, null, null, null
                    from merchant_payout p
                    where p.merchant_id = :merchant and :kind in ('ALL', 'PAYOUT')
                ) transactions
                where created_at >= coalesce(cast(:from as timestamptz), '-infinity'::timestamptz)
                  and created_at < coalesce(cast(:until as timestamptz), 'infinity'::timestamptz)
                order by created_at desc, kind, reference desc
                limit :size offset :offset
                """).param("merchant", merchant).param("kind", kind == null ? "ALL" : kind.name())
                .param("demoAccount", MerchantPayoutService.DEMO_ACCOUNT)
                .param("from", from == null ? null : from.atStartOfDay().atOffset(ZoneOffset.UTC))
                .param("until", to == null ? null : to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC))
                .param("size", PAGE_SIZE + 1).param("offset", page * PAGE_SIZE)
                .query((row, index) -> new Entry(Kind.valueOf(row.getString("kind")),
                        row.getObject("reference", UUID.class), row.getTimestamp("created_at").toInstant(),
                        row.getBigDecimal("amount").toPlainString(), row.getString("counterparty"),
                        row.getString("description"), row.getObject("wallet_posting_id", UUID.class),
                        row.getObject("restricted_posting_id", UUID.class))).list();
        return new Page(rows.subList(0, Math.min(rows.size(), PAGE_SIZE)), page, rows.size() > PAGE_SIZE);
    }

    private boolean validDate(LocalDate date) {
        return date == null || (date.getYear() >= 1 && date.getYear() <= 9999);
    }

    public enum Kind { PAYMENT, PAYOUT }
    public record Entry(Kind kind, UUID reference, Instant createdAt, String amount, String counterparty,
                        String description, UUID walletPostingId, UUID restrictedPostingId) {}
    public record Page(List<Entry> entries, int page, boolean hasMore) {}
}
