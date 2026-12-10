package com.example.backend.ledger;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;

@Service
public class LedgerPostingService {
    private final JdbcClient db;

    public LedgerPostingService(JdbcClient db) {
        this.db = db;
    }

    @Transactional
    public UUID creditFromSimulatedFunding(UUID postingId, UUID walletId, BigDecimal amount) {
        return post(postingId, fundingAccount(), walletAccount(walletId), amount);
    }

    @Transactional
    public UUID creditMerchantBalance(UUID postingId, UUID creditId, BigDecimal amount) {
        return post(postingId, fundingAccount(), merchantCreditAccount(creditId), amount);
    }

    @Transactional
    public UUID spendMerchantCredit(UUID postingId, UUID creditId, UUID merchantWallet, BigDecimal amount) {
        db.sql("""
                select c.id from merchant_credit c join wallet w on w.merchant_id = c.merchant_id
                where c.id = ? and w.id = ?
                """).param(creditId).param(merchantWallet).query(UUID.class).single();
        return post(postingId, merchantCreditAccount(creditId), walletAccount(merchantWallet), amount);
    }

    private UUID merchantCreditAccount(UUID creditId) {
        return db.sql("select id from ledger_account where merchant_credit_id = ?")
                .param(creditId).query(UUID.class).single();
    }

    private UUID fundingAccount() {
        return db.sql("select id from ledger_account where system_code = 'SIMULATED_FUNDING'")
                .query(UUID.class).single();
    }

    @Transactional
    public UUID transfer(UUID postingId, UUID sourceWallet, UUID destinationWallet, BigDecimal amount) {
        return post(postingId, walletAccount(sourceWallet), walletAccount(destinationWallet), amount);
    }

    @Transactional
    public UUID payOutFromWallet(UUID postingId, UUID walletId, BigDecimal amount) {
        UUID settlement = db.sql("select id from ledger_account where system_code = 'SIMULATED_PAYOUT'")
                .query(UUID.class).single();
        return post(postingId, walletAccount(walletId), settlement, amount);
    }

    private UUID walletAccount(UUID walletId) {
        return db.sql("select id from ledger_account where wallet_id = ?").param(walletId)
                .query(UUID.class).optional().orElseThrow(() -> new IllegalArgumentException("Unknown wallet."));
    }

    private UUID post(UUID postingId, UUID debit, UUID credit, BigDecimal amount) {
        Objects.requireNonNull(postingId, "A posting ID is required.");
        if (amount == null || amount.signum() <= 0 || debit.equals(credit)) {
            throw new IllegalArgumentException("A posting requires distinct accounts and a positive amount.");
        }
        BigDecimal value;
        try {
            value = amount.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException error) {
            throw new IllegalArgumentException("The amount must be expressible in whole cents.", error);
        }
        if (value.precision() > 19) throw new IllegalArgumentException("The amount exceeds the supported range.");

        int created = db.sql("insert into ledger_transaction(id) values (?) on conflict (id) do nothing")
                .param(postingId).update();
        if (created == 0) {
            int matches = db.sql("""
                    select count(*) from ledger_entry where transaction_id = :posting and amount = :amount
                      and ((side = 'DEBIT' and account_id = :debit) or (side = 'CREDIT' and account_id = :credit))
                    """).param("posting", postingId).param("amount", value).param("debit", debit).param("credit", credit)
                    .query(Integer.class).single();
            if (matches != 2) throw new IllegalArgumentException("The posting ID is already in use.");
            return postingId;
        }

        // Opposite transfers must acquire wallet locks in the same order.
        db.sql("""
                select w.id from wallet w join ledger_account a on a.wallet_id = w.id
                where a.id in (?, ?) order by w.id for update of w
                """).param(debit).param(credit).query(UUID.class).list();
        int debited = applyBalance(debit, value.negate()) + applyMerchantBalance(debit, value.negate());
        if (debited == 0 && db.sql("select system_code is null from ledger_account where id = ?")
                .param(debit).query(Boolean.class).single()) {
            throw new InsufficientFunds();
        }
        applyBalance(credit, value);
        applyMerchantBalance(credit, value);
        db.sql("""
                insert into ledger_entry(transaction_id, account_id, side, amount)
                values (:posting, :debit, 'DEBIT', :amount), (:posting, :credit, 'CREDIT', :amount)
                """).param("posting", postingId).param("debit", debit).param("credit", credit).param("amount", value).update();
        return postingId;
    }

    private int applyBalance(UUID account, BigDecimal delta) {
        return db.sql("""
                update wallet w set balance = w.balance + :delta
                from ledger_account a where a.id = :account and w.id = a.wallet_id
                  and w.balance + :delta >= 0
                """).param("account", account).param("delta", delta).update();
    }

    private int applyMerchantBalance(UUID account, BigDecimal delta) {
        return db.sql("""
                update merchant_credit c set balance = c.balance + :delta
                from ledger_account a where a.id = :account and c.id = a.merchant_credit_id
                  and c.balance + :delta >= 0
                """).param("account", account).param("delta", delta).update();
    }

    public static class InsufficientFunds extends IllegalStateException {
        public InsufficientFunds() {
            super("Insufficient wallet funds.");
        }
    }
}
