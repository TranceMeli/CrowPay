package com.example.backend.administration.service;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class LedgerReconciliation {
    private static final int PAGE_SIZE = 25;
    private static final String BALANCES = """
            with balances as (
                select w.id, case when w.user_id is not null then 'PERSONAL' else 'COMPANY' end as kind,
                       coalesce(u.username, m.name) as label, w.balance as stored, a.id as account_id
                from wallet w left join app_user u on u.id = w.user_id
                left join merchant m on m.id = w.merchant_id
                left join ledger_account a on a.wallet_id = w.id
                union all
                select c.id, 'MERCHANT_CREDIT', u.username || ' / ' || m.name, c.balance, a.id
                from merchant_credit c join app_user u on u.id = c.user_id
                join merchant m on m.id = c.merchant_id
                left join ledger_account a on a.merchant_credit_id = c.id
            ), totals as (
                select account_id,
                       sum(case when side = 'CREDIT' then amount else -amount end) as net
                from ledger_entry group by account_id
            ), reconciled as (
                select b.*, case when b.account_id is not null then coalesce(t.net, 0.00) end as calculated
                from balances b left join totals t on t.account_id = b.account_id
            )
            """;

    private final JdbcClient db;
    private final PlatformAdministration admin;

    public LedgerReconciliation(JdbcClient db, PlatformAdministration admin) {
        this.db = db;
        this.admin = admin;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Report report(UUID actor, int offset, boolean discrepanciesOnly) {
        admin.requireAdmin(actor);
        var counts = db.sql(BALANCES + """
                select count(*) as checked, count(*) filter (where stored is distinct from calculated) as discrepancies
                from reconciled
                """).query((row, i) -> new Counts(row.getLong("checked"), row.getLong("discrepancies"))).single();
        var rows = db.sql(BALANCES + """
                select * from reconciled
                where not ? or stored is distinct from calculated
                order by (stored is distinct from calculated) desc, kind, label, id limit ? offset ?
                """).param(discrepanciesOnly).param(PAGE_SIZE + 1).param(offset).query(this::balance).list();
        return new Report(counts.checked(), counts.discrepancies(), rows.subList(0, Math.min(PAGE_SIZE, rows.size())),
                rows.size() > PAGE_SIZE);
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Detail detail(UUID actor, Kind kind, UUID id, int offset) {
        admin.requireAdmin(actor);
        var balance = db.sql(BALANCES + "select * from reconciled where kind = ? and id = ?")
                .param(kind.name()).param(id).query(this::balance).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Balance not found."));
        if (balance.accountId() == null) return new Detail(balance, List.of(), false);
        var entries = db.sql("""
                select e.transaction_id, e.side, e.amount, t.created_at
                from ledger_entry e join ledger_transaction t on t.id = e.transaction_id
                where e.account_id = ? order by t.created_at desc, e.transaction_id desc limit ? offset ?
                """).param(balance.accountId()).param(PAGE_SIZE + 1).param(offset).query((row, i) ->
                new Entry(row.getObject("transaction_id", UUID.class), row.getString("side"),
                        row.getBigDecimal("amount").toPlainString(), row.getTimestamp("created_at").toInstant())).list();
        return new Detail(balance, entries.subList(0, Math.min(PAGE_SIZE, entries.size())), entries.size() > PAGE_SIZE);
    }

    private Balance balance(ResultSet row, int index) throws SQLException {
        var stored = row.getBigDecimal("stored");
        var calculated = row.getBigDecimal("calculated");
        return new Balance(row.getObject("id", UUID.class), row.getObject("account_id", UUID.class),
                Kind.valueOf(row.getString("kind")), row.getString("label"), stored.toPlainString(),
                calculated == null ? null : calculated.toPlainString(),
                calculated == null ? null : stored.subtract(calculated).toPlainString(),
                calculated == null || stored.compareTo(calculated) != 0);
    }

    private record Counts(long checked, long discrepancies) {}
    public enum Kind { PERSONAL, COMPANY, MERCHANT_CREDIT }
    public record Balance(UUID id, UUID accountId, Kind kind, String label, String stored,
                          String calculated, String difference, boolean mismatch) {}
    public record Entry(UUID reference, String side, String amount, Instant createdAt) {}
    public record Detail(Balance balance, List<Entry> entries, boolean hasMore) {}
    public record Report(long checked, long discrepancies, List<Balance> balances, boolean hasMore) {}
}
