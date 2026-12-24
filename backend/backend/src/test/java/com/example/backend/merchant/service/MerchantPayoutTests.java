package com.example.backend.merchant.service;

import com.example.backend.support.WalletIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.TEN;
import static org.assertj.core.api.Assertions.assertThat;

class MerchantPayoutTests extends WalletIntegrationTest {
    @Autowired MerchantPayoutService payouts;
    @Autowired MerchantHistoryService history;

    @Test
    void managerCanReadHistoryButCannotAccessPayouts() {
        var manager = account("USER");
        var shop = shop(manager);
        db.sql("update merchant_membership set role = 'MANAGER' where merchant_id = ?").param(shop.id()).update();
        assertThat(history.history(manager.id(), null, null, null, 0).entries()).isEmpty();
        reject(403, () -> payouts.account(manager.id()));
        reject(403, () -> payouts.payOut(manager.id(), UUID.randomUUID(), ONE));
    }

    @Test
    void verifiesOnlyTheDisplayedCardAndConsumesTheCodeOnce() {
        var owner = account("USER");
        var shop = shop(owner);
        UUID id = owner.id();
        var card = payouts.account(id);
        assertThat(card.verified()).isFalse();
        reject(409, () -> payouts.payOut(id, UUID.randomUUID(), TEN));
        reject(400, () -> payouts.startVerification(id, "Wrong holder", card.iban()));
        reject(400, () -> payouts.startVerification(id, card.accountHolder(), "invalid"));
        var expired = payouts.startVerification(id, card.accountHolder(), card.iban());
        db.sql("update merchant_payout_account set challenge_expires_at = now() - interval '1 minute' where merchant_id = ?")
                .param(shop.id()).update();
        reject(409, () -> payouts.confirm(id, expired.code()));
        var current = payouts.startVerification(id, " " + card.accountHolder() + " ", card.iban().replace(" ", ""));
        assertThat(current.toString()).doesNotContain(current.code());
        assertThat(payouts.confirm(id, current.code()).verified()).isTrue();
        reject(409, () -> payouts.confirm(id, current.code()));
        reject(409, () -> payouts.startVerification(id, card.accountHolder(), card.iban()));
    }

    @Test
    void verifiedPayoutDebitsOnlyTheCompanyAndReplaysOneReceipt() {
        var owner = account("USER");
        var shop = shop(owner);
        ledger.creditFromSimulatedFunding(UUID.randomUUID(), shop.wallet(), TEN);
        var card = payouts.account(owner.id());
        payouts.confirm(owner.id(), payouts.startVerification(owner.id(), card.accountHolder(), card.iban()).code());
        UUID key = UUID.randomUUID();
        var receipt = payouts.payOut(owner.id(), key, ONE);
        assertThat(payouts.payOut(owner.id(), key, ONE)).isEqualTo(receipt);
        reject(409, () -> payouts.payOut(owner.id(), key, TEN));
        reject(409, () -> payouts.payOut(owner.id(), UUID.randomUUID(), TEN));
        var page = history.history(owner.id(), MerchantHistoryService.Kind.PAYOUT, null, null, 0);
        assertThat(page.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.reference()).isEqualTo(receipt.postingId());
            assertThat(entry.amount()).isEqualTo("1.00");
            assertThat(entry.counterparty()).isEqualTo(card.name());
        });
        assertBalance(shop.wallet(), "9");
        assertBalance(owner.wallet(), "0");
    }
}
