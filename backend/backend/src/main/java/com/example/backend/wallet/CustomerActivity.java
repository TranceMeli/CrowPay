package com.example.backend.wallet;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
class CustomerActivity {
    private static final int PAGE_SIZE = 25;
    private final JdbcClient db;

    CustomerActivity(JdbcClient db) {
        this.db = db;
    }

    Page list(UUID actor, Kind kind, LocalDate from, LocalDate to, int page) {
        if (page < 0 || !validDate(from) || !validDate(to) || (from != null && to != null && from.isAfter(to))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid activity filters.");
        }
        var rows = db.sql("""
                with caller as (select id, payflow_id from app_user where payflow_id = :actor and blocked_at is null),
                activity as (
                    select 'TRANSFER' as kind, p.posting_id as reference, p.created_at, p.amount,
                           'OUTGOING' as direction, u.username as counterparty, null::text as description,
                           null::numeric as merchant_credit, null::uuid as wallet_posting_id,
                           null::uuid as restricted_posting_id
                    from peer_transfer p join caller c on c.id = p.sender_id
                    join app_user u on u.id = p.recipient_id
                    where :kind in ('ALL', 'TRANSFER')
                    union all
                    select 'TRANSFER', p.posting_id, p.created_at, p.amount, 'INCOMING', u.username,
                           null, null, null, null
                    from peer_transfer p join caller c on c.id = p.recipient_id
                    join app_user u on u.id = p.sender_id
                    where :kind in ('ALL', 'TRANSFER')
                    union all
                    select 'PAYMENT', p.id, p.created_at, p.amount, 'OUTGOING', m.name, r.description,
                           p.restricted_amount, p.wallet_posting_id, p.restricted_posting_id
                    from merchant_payment p join caller c on c.id = p.customer_id
                    join merchant m on m.id = p.merchant_id
                    left join merchant_payment_request r on r.payment_id = p.id
                    where :kind in ('ALL', 'PAYMENT')
                    union all
                    select 'VOUCHER', v.posting_id, v.redeemed_at, v.amount, 'INCOMING',
                           coalesce(m.name, 'CrowPay voucher'), null, null, null, null
                    from voucher v join caller c on c.id = v.redeemed_by
                    left join merchant m on m.id = v.merchant_id
                    where :kind in ('ALL', 'VOUCHER')
                    union all
                    select 'BANK', b.posting_id, b.created_at, b.amount,
                           case when b.kind = 'DEPOSIT' then 'INCOMING' else 'OUTGOING' end,
                           'CrowPay Demo Personal Account', null, null, null, null
                    from customer_bank_transaction b join caller c on c.id = b.user_id
                    where :kind in ('ALL', 'BANK')
                    union all
                    select 'ADMIN_CREDIT', a.posting_id, l.created_at, a.amount, 'INCOMING',
                           'CrowPay administration', null, null, null, null
                    from administration_credit a join caller c on c.payflow_id = a.recipient_id
                    join ledger_transaction l on l.id = a.posting_id
                    where :kind in ('ALL', 'ADMIN_CREDIT')
                )
                select * from activity
                where created_at >= coalesce(cast(:from as timestamptz), '-infinity'::timestamptz)
                  and created_at < coalesce(cast(:until as timestamptz), 'infinity'::timestamptz)
                order by created_at desc, kind, reference desc limit :size offset :offset
                """).param("actor", actor).param("kind", kind == null ? "ALL" : kind.name())
                .param("from", from == null ? null : from.atStartOfDay().atOffset(ZoneOffset.UTC))
                .param("until", to == null ? null : to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC))
                .param("size", PAGE_SIZE + 1).param("offset", (long) page * PAGE_SIZE)
                .query((row, i) -> {
                    var amount = row.getBigDecimal("amount");
                    var merchantCredit = row.getBigDecimal("merchant_credit");
                    return new Entry(Kind.valueOf(row.getString("kind")), row.getObject("reference", UUID.class),
                            row.getTimestamp("created_at").toInstant(), amount.toPlainString(), row.getString("direction"),
                            row.getString("counterparty"), row.getString("description"),
                            merchantCredit == null ? null : merchantCredit.toPlainString(),
                            merchantCredit == null ? null : amount.subtract(merchantCredit).toPlainString(),
                            row.getObject("wallet_posting_id", UUID.class), row.getObject("restricted_posting_id", UUID.class));
                }).list();
        return new Page(rows.subList(0, Math.min(PAGE_SIZE, rows.size())), page, rows.size() > PAGE_SIZE);
    }

    private static boolean validDate(LocalDate date) {
        return date == null || (date.getYear() >= 1 && date.getYear() <= 9999);
    }

    enum Kind { TRANSFER, PAYMENT, VOUCHER, BANK, ADMIN_CREDIT }
    record Entry(Kind kind, UUID reference, Instant createdAt, String amount, String direction, String counterparty,
                 String description, String merchantCredit, String walletAmount, UUID walletPostingId, UUID restrictedPostingId) {}
    record Page(List<Entry> entries, int page, boolean hasMore) {}
}
