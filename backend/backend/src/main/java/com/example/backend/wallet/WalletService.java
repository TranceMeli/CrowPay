package com.example.backend.wallet;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.Optional;

@Service
public class WalletService {
    private final JdbcClient db;

    public WalletService(JdbcClient db) {
        this.db = db;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void createPersonalWallet(UUID userId) {
        db.sql("insert into wallet(user_id) values (?)").param(userId).update();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void createMerchantWallet(UUID merchantId) {
        db.sql("insert into wallet(merchant_id) values (?)").param(merchantId).update();
    }

    public Optional<Balance> personalBalance(UUID payflowId) {
        return db.sql("""
                select w.currency, w.balance from wallet w join app_user u on u.id = w.user_id
                where u.payflow_id = ? and u.blocked_at is null
                """).param(payflowId).query((row, index) ->
                new Balance(row.getString("currency"), row.getBigDecimal("balance").toPlainString())).optional();
    }

    public record Balance(String currency, String balance) {}
}
