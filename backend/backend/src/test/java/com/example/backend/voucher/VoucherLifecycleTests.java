package com.example.backend.voucher;

import com.example.backend.support.WalletIntegrationTest;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.math.BigDecimal;
import java.util.UUID;

import static com.example.backend.voucher.VoucherService.Kind.MERCHANT;
import static com.example.backend.voucher.VoucherService.Kind.TOP_UP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VoucherLifecycleTests extends WalletIntegrationTest {
    @Autowired VoucherController controller;
    @Autowired VoucherService vouchers;
    @Autowired Validator validator;

    private Jwt principal(Account actor) {
        return Jwt.withTokenValue("fixture").header("alg", "none").subject(actor.id().toString()).build();
    }

    @Test
    void topUpIssueDefaultsToPersonalCreditAndBlockingIsFinal() {
        var admin = principal(account("ADMIN"));
        var buyer = account("USER");
        var response = controller.issue(admin, new VoucherController.Issue(25, 2, 30, null, null));
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        var batch = response.getBody();
        assertThat(batch).hasSize(2).extracting(VoucherService.Issued::kind).containsOnly(TOP_UP);
        var blocked = batch.getFirst();
        controller.block(admin, blocked.id());
        reject(409, () -> controller.block(admin, blocked.id()));
        reject(409, () -> vouchers.redeem(buyer.id(), blocked.code()));
        assertBalance(buyer.wallet(), "0");
        var valid = batch.getLast();
        var input = new VoucherController.Redeem("  " + valid.code() + " ");
        assertThat(validator.validate(input)).isEmpty();
        assertThat(input.toString()).doesNotContain(valid.code());
        assertThat(valid.toString()).doesNotContain(valid.code());
        assertThat(controller.redeem(principal(buyer), input).postingId()).isEqualTo(valid.id());
        reject(409, () -> controller.block(admin, valid.id()));
        assertBalance(buyer.wallet(), "25");
    }

    @Test
    void simulatedPurchaseOnlyCreditsTheRecipientOnRedemption() {
        var buyer = account("USER");
        var recipient = account("USER");
        var merchant = shop(account("USER"));
        var response = controller.simulatePurchase(principal(buyer),
                new VoucherController.SimulatedPurchase(BigDecimal.TEN, MERCHANT, merchant.id()));
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        var voucher = response.getBody();
        assertThat(voucher.merchantId()).isEqualTo(merchant.id());
        assertThat(controller.balances(principal(recipient)).getBody()).isEmpty();
        var receipt = controller.redeem(principal(recipient), new VoucherController.Redeem(voucher.code()));
        var balances = controller.balances(principal(recipient));
        assertThat(balances.getHeaders().getCacheControl()).contains("no-store");
        assertThat(balances.getBody()).containsExactly(new VoucherService.MerchantBalance(
                merchant.id(), receipt.merchantName(), "10.00", "EUR"));
        assertThat(vouchers.merchantBalances(buyer.id())).isEmpty();
        assertBalance(buyer.wallet(), "0");
        assertBalance(recipient.wallet(), "0");
    }

    @Test
    void rejectsUnsupportedAmountsAndInconsistentDestinations() {
        var buyer = account("USER");
        var merchant = shop(account("USER"));
        reject(400, () -> vouchers.simulatePurchase(buyer.id(), 11, TOP_UP, null));
        reject(400, () -> vouchers.simulatePurchase(buyer.id(), 10, null, null));
        reject(400, () -> vouchers.simulatePurchase(buyer.id(), 10, MERCHANT, null));
        reject(400, () -> vouchers.simulatePurchase(buyer.id(), 10, TOP_UP, merchant.id()));
        reject(409, () -> vouchers.simulatePurchase(buyer.id(), 10, MERCHANT, UUID.randomUUID()));
        assertThat(db.sql("""
                select count(*) from voucher v join app_user u on u.id = v.issued_by where u.payflow_id = ?
                """).param(buyer.id()).query(Integer.class).single()).isZero();
    }

    @Test
    void enforcesBatchAndExpiryBoundaries() {
        var admin = account("ADMIN").id();
        reject(400, () -> vouchers.issue(admin, 10, 0, 30));
        reject(400, () -> vouchers.issue(admin, 10, 51, 30));
        reject(400, () -> vouchers.issue(admin, 10, 1, 0));
        reject(400, () -> vouchers.issue(admin, 10, 1, 366));
        assertThat(vouchers.issue(admin, 100, 50, 365)).hasSize(50)
                .extracting(VoucherService.Issued::code).doesNotHaveDuplicates();
        assertThat(vouchers.issue(admin, 50, 1, 1)).hasSize(1);
    }

    @Test
    void blockedCustomerCannotPurchaseOrConsumeAnExistingCode() {
        var buyer = account("USER");
        var voucher = vouchers.simulatePurchase(buyer.id(), 10, TOP_UP, null);
        db.sql("update app_user set blocked_at = now() where payflow_id = ?").param(buyer.id()).update();
        assertThatThrownBy(() -> vouchers.simulatePurchase(buyer.id(), 10, TOP_UP, null))
                .isInstanceOf(AccessDeniedException.class);
        reject(409, () -> vouchers.redeem(buyer.id(), voucher.code()));
        var recipient = account("USER");
        vouchers.redeem(recipient.id(), voucher.code());
        assertBalance(recipient.wallet(), "10");
        assertBalance(buyer.wallet(), "0");
    }

    @Test
    void blockedMerchantCannotReceiveVoucherCredit() {
        var buyer = account("USER");
        var merchant = shop(account("USER"));
        var voucher = controller.issue(principal(account("ADMIN")),
                new VoucherController.Issue(25, 1, 30, MERCHANT, merchant.id())).getBody().getFirst();
        assertThat(voucher.kind()).isEqualTo(MERCHANT);
        assertThat(voucher.merchantId()).isEqualTo(merchant.id());
        db.sql("update merchant set blocked_at = now() where id = ?").param(merchant.id()).update();
        reject(409, () -> vouchers.redeem(buyer.id(), voucher.code()));
        reject(409, () -> vouchers.simulatePurchase(buyer.id(), 25, MERCHANT, merchant.id()));
        assertThat(vouchers.merchantBalances(buyer.id())).isEmpty();
        assertBalance(buyer.wallet(), "0");
    }

    @Test
    void rejectsEmptyMalformedAndFractionalPurchaseInputs() {
        assertThat(validator.validate(new VoucherController.Redeem(null))).isNotEmpty();
        assertThat(validator.validate(new VoucherController.Redeem("   "))).isNotEmpty();
        assertThat(validator.validate(new VoucherController.Redeem("!".repeat(32)))).isNotEmpty();
        assertThat(validator.validate(new VoucherController.SimulatedPurchase(
                new BigDecimal("10.50"), TOP_UP, null))).isNotEmpty();
    }
}
