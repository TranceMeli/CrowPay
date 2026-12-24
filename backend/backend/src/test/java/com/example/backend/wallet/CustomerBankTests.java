package com.example.backend.wallet;

import com.example.backend.support.WalletIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.UUID;

import static com.example.backend.wallet.CustomerBankService.Kind.DEPOSIT;
import static com.example.backend.wallet.CustomerBankService.Kind.WITHDRAWAL;
import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.TEN;
import static org.assertj.core.api.Assertions.assertThat;

class CustomerBankTests extends WalletIntegrationTest {
    @Autowired CustomerBankService bank;

    @Test
    void requiresAnActiveCustomerAndVerificationBeforeMovingFunds() {
        var user = account("USER");
        assertThat(bank.account(user.id()).verified()).isFalse();
        reject(409, () -> bank.move(user.id(), UUID.randomUUID(), DEPOSIT, TEN));
        reject(403, () -> bank.account(account("ADMIN").id()));
        db.sql("update app_user set blocked_at = now() where payflow_id = ?").param(user.id()).update();
        reject(403, () -> bank.startVerification(user.id()));
        assertBalance(user.wallet(), "0");
    }

    @Test
    void rejectsExpiredSupersededAndReusedCodes() {
        UUID user = account("USER").id();
        var expired = bank.startVerification(user);
        assertThat(expired.toString()).doesNotContain(expired.code());
        db.sql("""
                update customer_bank_account set challenge_expires_at = now() - interval '1 minute'
                where user_id = (select id from app_user where payflow_id = ?)
                """).param(user).update();
        reject(409, () -> bank.confirm(user, expired.code()));
        var current = bank.startVerification(user);
        reject(409, () -> bank.confirm(user, expired.code()));
        assertThat(bank.account(user).verified()).isFalse();
        bank.confirm(user, current.code());
        assertThat(bank.account(user).verified()).isTrue();
        reject(409, () -> bank.confirm(user, current.code()));
        reject(409, () -> bank.startVerification(user));
    }

    @Test
    void booksDepositsAndWithdrawalsOnceAndRejectsChangedRetries() {
        var user = account("USER");
        UUID actor = user.id();
        bank.confirm(actor, bank.startVerification(actor).code());
        UUID depositKey = UUID.randomUUID();
        UUID withdrawalKey = UUID.randomUUID();
        var deposit = bank.move(actor, depositKey, DEPOSIT, TEN);
        assertThat(bank.move(actor, depositKey, DEPOSIT, new BigDecimal("10.00"))).isEqualTo(deposit);
        var withdrawal = bank.move(actor, withdrawalKey, WITHDRAWAL, ONE);
        assertThat(bank.move(actor, withdrawalKey, WITHDRAWAL, ONE)).isEqualTo(withdrawal);
        reject(409, () -> bank.move(actor, depositKey, WITHDRAWAL, TEN));
        reject(409, () -> bank.move(actor, depositKey, DEPOSIT, ONE));
        assertThat(bank.account(actor).transactions()).containsExactlyInAnyOrder(deposit, withdrawal);
        assertBalance(user.wallet(), "9");
    }

    @Test
    void refusesAnOverdraftWithoutIssuingAReceipt() {
        var user = account("USER");
        bank.confirm(user.id(), bank.startVerification(user.id()).code());
        reject(409, () -> bank.move(user.id(), UUID.randomUUID(), WITHDRAWAL, ONE));
        assertThat(bank.account(user.id()).transactions()).isEmpty();
        assertBalance(user.wallet(), "0");
    }
}
