package com.example.backend.administration.service;

import com.example.backend.support.WalletIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;

import java.util.Locale;
import java.util.UUID;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.TEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManualCreditTests extends WalletIntegrationTest {
    @Autowired ManualCredit credits;
    @Autowired LedgerReconciliation reconciliation;

    @Test
    void reconcilesTheCreditedWalletWithTheExactReceipt() {
        UUID admin = account("ADMIN").id();
        var customer = account("USER");
        var receipt = credits.credit(admin, UUID.randomUUID(), customer.id(), TEN, "Balance correction");
        var detail = reconciliation.detail(admin, LedgerReconciliation.Kind.PERSONAL, customer.wallet(), 0);
        assertThat(detail.balance().mismatch()).isFalse();
        assertThat(detail.balance().stored()).isEqualTo("10.00");
        assertThat(detail.balance().calculated()).isEqualTo(detail.balance().stored());
        assertThat(detail.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.reference()).isEqualTo(receipt.postingId());
            assertThat(entry.side()).isEqualTo("CREDIT");
            assertThat(entry.amount()).isEqualTo(receipt.amount());
        });
        reject(404, () -> reconciliation.detail(admin, LedgerReconciliation.Kind.COMPANY, customer.wallet(), 0));
    }

    @Test
    void matchesExactRecipientsAndAuditsOnePostingAcrossRetries() {
        var admin = account("ADMIN");
        var customer = account("USER");
        var byName = credits.find(admin.id(), customer.name().toUpperCase(Locale.ROOT));
        assertThat(byName.recipientId()).isEqualTo(customer.id());
        assertThat(credits.find(admin.id(), customer.id().toString())).isEqualTo(byName);
        UUID key = UUID.randomUUID();
        var receipt = credits.credit(admin.id(), key, customer.id(), TEN, "Support adjustment");
        assertThat(credits.credit(admin.id(), key, customer.id(), TEN, "Support adjustment")).isEqualTo(receipt);
        assertBalance(customer.wallet(), "10");
        assertThat(db.sql("""
                select count(*) from administration_event e join app_user u on u.id = e.actor_id
                where u.payflow_id = ? and e.action = 'MANUAL_CREDIT' and e.target = ?
                and e.details->>'reason' = 'Support adjustment' and e.details->>'amount' = '10.00'
                and e.details->>'postingId' = ?
                """).param(admin.id()).param(customer.id().toString()).param(receipt.postingId().toString())
                .query(Integer.class).single()).isOne();
    }

    @Test
    void rejectsChangesToRecipientAmountOrReasonOnReplay() {
        UUID admin = account("ADMIN").id();
        var first = account("USER");
        var second = account("USER");
        UUID key = UUID.randomUUID();
        credits.credit(admin, key, first.id(), TEN, "Correction");
        reject(409, () -> credits.credit(admin, key, second.id(), TEN, "Correction"));
        reject(409, () -> credits.credit(admin, key, first.id(), ONE, "Correction"));
        reject(409, () -> credits.credit(admin, key, first.id(), TEN, "Other"));
        assertBalance(first.wallet(), "10");
        assertBalance(second.wallet(), "0");
    }

    @Test
    void rejectsNonAdminsAndIneligibleWallets() {
        var admin = account("ADMIN");
        var user = account("USER");
        assertThatThrownBy(() -> credits.find(user.id(), user.name())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> credits.credit(user.id(), UUID.randomUUID(), user.id(), TEN, "Self credit"))
                .isInstanceOf(AccessDeniedException.class);
        reject(404, () -> credits.find(admin.id(), admin.name()));
        db.sql("update app_user set blocked_at = now() where payflow_id = ?").param(user.id()).update();
        reject(404, () -> credits.find(admin.id(), user.name()));
        reject(404, () -> credits.credit(admin.id(), UUID.randomUUID(), user.id(), TEN, "Blocked recipient"));
        assertBalance(user.wallet(), "0");
    }
}
