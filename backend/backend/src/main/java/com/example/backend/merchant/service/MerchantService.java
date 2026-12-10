package com.example.backend.merchant.service;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class MerchantService {
    private final JdbcClient db;

    public MerchantService(JdbcClient db) {
        this.db = db;
    }

    @Transactional
    public MerchantView register(UUID payflowId, String name) {
        UUID merchantId = db.sql("insert into merchant(name) values (?) returning id")
                .param(name).query(UUID.class).single();
        int linked = db.sql("""
                insert into merchant_membership(user_id, merchant_id, role)
                select id, ?, 'OWNER' from app_user where payflow_id = ? and blocked_at is null
                on conflict (user_id) do nothing
                """).param(merchantId).param(payflowId).update();
        if (linked == 0) throw new MembershipUnavailable();
        return current(payflowId).orElseThrow();
    }

    public Optional<MerchantView> current(UUID payflowId) {
        return db.sql("""
                select m.id, m.name, m.status, mm.role from merchant m
                join merchant_membership mm on mm.merchant_id = m.id
                join app_user u on u.id = mm.user_id
                where u.payflow_id = ? and u.blocked_at is null
                """).param(payflowId).query((row, index) -> new MerchantView(
                row.getObject("id", UUID.class), row.getString("name"),
                row.getString("status"), row.getString("role"))).optional();
    }

    public Optional<MerchantOverview> overview(UUID payflowId) {
        return db.sql("""
                select w.balance, coalesce((
                    select sum(p.amount) from merchant_payment p where p.merchant_id = m.id
                ), 0.00) as turnover, w.currency
                from app_user u
                join merchant_membership mm on mm.user_id = u.id
                join merchant m on m.id = mm.merchant_id
                join wallet w on w.merchant_id = m.id
                where u.payflow_id = ? and u.blocked_at is null
                  and mm.role in ('OWNER', 'MANAGER')
                  and m.status = 'APPROVED' and m.blocked_at is null
                """).param(payflowId).query((row, index) -> new MerchantOverview(
                row.getBigDecimal("balance").toPlainString(), row.getBigDecimal("turnover").toPlainString(),
                row.getString("currency"))).optional();
    }

    public record MerchantView(UUID id, String name, String status, String role) {}
    public record MerchantOverview(String balance, String turnover, String currency) {}
    public static class MembershipUnavailable extends RuntimeException {}
}
