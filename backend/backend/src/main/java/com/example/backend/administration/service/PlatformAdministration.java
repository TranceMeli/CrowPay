package com.example.backend.administration.service;

import com.example.backend.payment.PaymentLimits;
import com.example.backend.payment.PaymentLimits.Kind;
import com.example.backend.payment.PaymentLimits.Limits;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PlatformAdministration {
    public enum Section { USERS, MERCHANTS, VOUCHERS, TRANSACTIONS, AUDIT }

    private final JdbcClient db;
    private final PaymentLimits limits;

    public PlatformAdministration(JdbcClient db, PaymentLimits limits) {
        this.db = db;
        this.limits = limits;
    }

    @Transactional
    public List<Map<String, Object>> list(UUID actor, Section section, int offset) {
        requireAdmin(actor);
        String query = switch (section) {
            case USERS -> """
                    select payflow_id as id, username, email, role, blocked_at is not null as blocked
                    from app_user order by created_at desc, id
                    """;
            case MERCHANTS -> """
                    select id, name, status, blocked_at is not null as blocked
                    from merchant order by created_at desc, id
                    """;
            case VOUCHERS -> """
                    select v.id, v.kind, m.name as merchant, cast(v.amount as text) as amount, v.expires_at,
                        case when v.redeemed_at is not null then 'REDEEMED' when v.blocked_at is not null then 'BLOCKED'
                             when v.expires_at <= statement_timestamp() then 'EXPIRED' else 'ACTIVE' end as status
                    from voucher v left join merchant m on m.id = v.merchant_id order by v.issued_at desc, v.id
                    """;
            case TRANSACTIONS -> """
                    select t.id, t.created_at, cast(d.amount as text) as amount,
                           d.account_id as debit_account, c.account_id as credit_account
                    from ledger_transaction t
                    join ledger_entry d on d.transaction_id=t.id and d.side='DEBIT'
                    join ledger_entry c on c.transaction_id=t.id and c.side='CREDIT'
                    order by t.created_at desc, t.id
                    """;
            case AUDIT -> """
                    select e.created_at, u.username as administrator, e.action, e.target, cast(e.details as text) as details
                    from administration_event e join app_user u on u.id=e.actor_id order by e.id desc
                    """;
        };
        return db.sql(query + " limit 50 offset ?").param(offset).query().listOfRows();
    }

    @Transactional
    public void blockUser(UUID actor, UUID target, boolean blocked) {
        UUID admin = requireAdmin(actor);
        if (actor.equals(target)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot block your own account.");
        UUID id = db.sql("""
                select id from app_user where payflow_id = ? for update
                """).param(target).query(UUID.class).optional().orElseThrow(PlatformAdministration::notFound);
        if (blocked) {
            int changed = db.sql("""
                    update app_user set blocked_at = clock_timestamp(), credential_version = credential_version + 1,
                      password_reset_hash = null, password_reset_expires_at = null,
                      email_verification_hash = null, email_verification_expires_at = null
                    where id = ? and blocked_at is null
                    """).param(id).update();
            if (changed > 0) db.sql("delete from refresh_session where user_id = ?").param(id).update();
        } else {
            db.sql("update app_user set blocked_at = null where id = ?").param(id).update();
        }
        audit(admin, "USER_BLOCK", target.toString(), "{\"blocked\":" + blocked + "}");
    }

    @Transactional
    public void blockMerchant(UUID actor, UUID target, boolean blocked) {
        UUID admin = requireAdmin(actor);
        int changed = db.sql("""
                update merchant set blocked_at = case when ? then coalesce(blocked_at, clock_timestamp()) end
                where id = ?
                """).param(blocked).param(target).update();
        if (changed == 0) throw notFound();
        audit(admin, "MERCHANT_BLOCK", target.toString(), "{\"blocked\":" + blocked + "}");
    }

    @Transactional
    public Map<Kind, Limits> limits(UUID actor) {
        requireAdmin(actor);
        return Map.of(Kind.P2P, limits.effective(Kind.P2P), Kind.MERCHANT, limits.effective(Kind.MERCHANT));
    }

    @Transactional
    public void changeLimits(UUID actor, Kind kind, Limits settings) {
        UUID admin = requireAdmin(actor);
        if (settings.daily().compareTo(settings.single()) < 0 || settings.monthly().compareTo(settings.daily()) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Limits must increase from single to daily to monthly.");
        }
        db.sql("""
                insert into payment_limit(kind, single_limit, daily_limit, monthly_limit) values (?, ?, ?, ?)
                on conflict (kind) do update set single_limit=excluded.single_limit,
                    daily_limit=excluded.daily_limit, monthly_limit=excluded.monthly_limit
                """).param(kind.name()).param(settings.single()).param(settings.daily()).param(settings.monthly()).update();
        audit(admin, "PAYMENT_LIMIT", kind.name(), """
                {"single":%s,"daily":%s,"monthly":%s}
                """.formatted(settings.single().toPlainString(), settings.daily().toPlainString(),
                settings.monthly().toPlainString()));
    }

    private void audit(UUID admin, String action, String target, String details) {
        db.sql("insert into administration_event(actor_id, action, target, details) values (?, ?, ?, cast(? as jsonb))")
                .param(admin).param(action).param(target).param(details).update();
    }

    UUID requireAdmin(UUID actor) {
        return db.sql("select id from app_user where payflow_id = ? and role = 'ADMIN' and blocked_at is null for share")
                .param(actor).query(UUID.class).optional().orElseThrow(() ->
                new AccessDeniedException("Administrator access required."));
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Record was not found.");
    }
}
