package com.example.backend.voucher;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class VoucherTests {
    @Autowired com.example.backend.payment.MerchantPaymentService payments;
    @Autowired com.example.backend.payment.MerchantPaymentRequestService requests;
    @Autowired com.example.backend.administration.service.PlatformAdministration platformAdmin;
    @Autowired JdbcClient db;
    @Autowired VoucherService vouchers;

    @Test
    void onlyTheNamedCustomerCanConfirmAMerchantRequestOnce() {
        UUID owner = account("USER");
        UUID customer = account("USER");
        UUID outsider = account("USER");
        UUID admin = account("ADMIN");
        UUID shop = db.sql("insert into merchant(name, status) values ('Request shop', 'APPROVED') returning id")
                .query(UUID.class).single();
        db.sql("insert into wallet(merchant_id) values (?)").param(shop).update();
        db.sql("insert into wallet(user_id) select id from app_user where payflow_id = ?").param(customer).update();
        db.sql("""
                insert into merchant_membership(user_id, merchant_id, role)
                select id, ?, 'MANAGER' from app_user where payflow_id = ?
                """).param(shop).param(owner).update();
        vouchers.redeem(customer, vouchers.issue(admin, 10, 1, 30).getFirst().code());
        UUID request = requests.create(owner, customer, new BigDecimal("5.00"), "Demo purchase");
        assertThat(requests.sent(owner)).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(request);
            assertThat(item.paidAt()).isNull();
        });
        assertThatThrownBy(() -> requests.sent(outsider)).isInstanceOf(AccessDeniedException.class);
        assertThat(requests.inbox(customer)).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(request);
            assertThat(item.paid()).isFalse();
        });
        assertThat(requests.inbox(outsider)).isEmpty();
        assertThatThrownBy(() -> requests.confirm(outsider, request))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        assertThatThrownBy(() -> requests.create(outsider, customer, BigDecimal.ONE, "Unauthorized"))
                .isInstanceOf(AccessDeniedException.class);
        var receipt = requests.confirm(customer, request);
        assertThat(requests.confirm(customer, request)).isEqualTo(receipt);
        assertThat(requests.inbox(customer).getFirst().paid()).isTrue();
        assertThat(requests.sent(owner).getFirst().paidAt()).isNotNull();
        assertThat(payments.history(owner)).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(receipt.paymentId());
            assertThat(item.direction()).isEqualTo("SALE");
            assertThat(item.description()).isEqualTo("Demo purchase");
        });
        assertThat(payments.history(customer).getFirst().direction()).isEqualTo("PURCHASE");
        UUID otherShop = db.sql("insert into merchant(name, status) values ('Other request shop', 'APPROVED') returning id")
                .query(UUID.class).single();
        db.sql("insert into wallet(merchant_id) values (?)").param(otherShop).update();
        db.sql("""
                insert into merchant_membership(user_id, merchant_id, role)
                select id, ?, 'OWNER' from app_user where payflow_id = ?
                """).param(otherShop).param(outsider).update();
        assertThat(requests.sent(outsider)).isEmpty();
        assertThat(payments.history(outsider)).isEmpty();
        assertThat(db.sql("select balance from wallet where merchant_id = ?").param(shop)
                .query(BigDecimal.class).single()).isEqualByComparingTo("5.00");
        db.sql("set constraints ledger_transaction_balanced immediate").update();
    }

    @Test
    void paysOnlyWithMatchingMerchantCreditAndUsesTheWalletForTheRest() {
        UUID admin = account("ADMIN");
        UUID buyer = account("USER");
        UUID personal = db.sql("insert into wallet(user_id) select id from app_user where payflow_id = ? returning id")
                .param(buyer).query(UUID.class).single();
        UUID shop = db.sql("insert into merchant(name, status) values ('Loop Meadow', 'APPROVED') returning id")
                .query(UUID.class).single();
        UUID other = db.sql("insert into merchant(name, status) values ('Other shop', 'APPROVED') returning id")
                .query(UUID.class).single();
        UUID merchantWallet = db.sql("insert into wallet(merchant_id) values (?) returning id")
                .param(shop).query(UUID.class).single();
        db.sql("insert into wallet(merchant_id) values (?)").param(other).update();
        var topUp = vouchers.issue(admin, 10, 1, 30).getFirst();
        var restricted = vouchers.issue(admin, 25, 1, 30, VoucherService.Kind.MERCHANT, shop).getFirst();
        vouchers.redeem(buyer, topUp.code());
        vouchers.redeem(buyer, restricted.code());
        var unrelated = payments.pay(buyer, UUID.randomUUID(), other, new BigDecimal("1.00"));
        assertThat(unrelated.merchantCredit()).isEqualTo("0.00");
        assertThat(vouchers.merchantBalances(buyer).getFirst().balance()).isEqualTo("25.00");
        UUID request = UUID.randomUUID();
        var receipt = payments.pay(buyer, request, shop, new BigDecimal("30.00"));
        assertThat(receipt.merchantCredit()).isEqualTo("25.00");
        assertThat(receipt.walletAmount()).isEqualTo("5.00");
        assertThat(payments.pay(buyer, request, shop, new BigDecimal("30.00"))).isEqualTo(receipt);
        assertThat(vouchers.merchantBalances(buyer).getFirst().balance()).isEqualTo("0.00");
        assertThat(db.sql("select balance from wallet where id = ?").param(personal)
                .query(BigDecimal.class).single()).isEqualByComparingTo("4.00");
        assertThat(db.sql("select balance from wallet where id = ?").param(merchantWallet)
                .query(BigDecimal.class).single()).isEqualByComparingTo("30.00");
        platformAdmin.blockMerchant(admin, shop, true);
        assertThat(payments.shops()).noneMatch(item -> item.id().equals(shop));
        assertThatThrownBy(() -> payments.pay(buyer, UUID.randomUUID(), shop, BigDecimal.ONE))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        platformAdmin.blockMerchant(admin, shop, false);
        assertThat(payments.shops()).anyMatch(item -> item.id().equals(shop));
        db.sql("set constraints ledger_transaction_balanced immediate").update();
    }

    @Test
    void issuesAndRedeemsOneVoucherIntoTheWalletAndLedger() {
        UUID admin = account("ADMIN");
        UUID user = account("USER");
        db.sql("insert into wallet(user_id) select id from app_user where payflow_id = ?").param(user).update();
        var issued = vouchers.issue(admin, 25, 2, 30);
        assertThat(issued).extracting(VoucherService.Issued::code).doesNotHaveDuplicates();
        var voucher = issued.getFirst();
        var result = vouchers.redeem(user, voucher.code());
        db.sql("set constraints ledger_transaction_balanced immediate").update();
        assertThat(result.amount()).isEqualTo("25.00");
        assertThat(result.currency()).isEqualTo("EUR");
        assertThat(db.sql("select count(*) from ledger_entry where transaction_id = ?")
                .param(result.postingId()).query(Integer.class).single()).isEqualTo(2);
        assertThatThrownBy(() -> vouchers.redeem(user, voucher.code()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        assertThat(db.sql("select balance from wallet join app_user on user_id = app_user.id where payflow_id = ?")
                .param(user).query(BigDecimal.class).single()).isEqualByComparingTo("25.00");
    }

    @Test
    void rejectsNonAdminIssuanceAndUnavailableCodes() {
        UUID admin = account("ADMIN");
        UUID user = account("USER");
        db.sql("insert into wallet(user_id) select id from app_user where payflow_id = ?").param(user).update();
        assertThatThrownBy(() -> vouchers.issue(user, 25, 1, 30)).isInstanceOf(AccessDeniedException.class);
        var issued = vouchers.issue(admin, 25, 2, 30);
        vouchers.block(admin, issued.get(0).id());
        db.sql("update voucher set expires_at = clock_timestamp() where id = ?").param(issued.get(1).id()).update();
        for (var voucher : issued) {
            assertThatThrownBy(() -> vouchers.redeem(user, voucher.code()))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        }
    }

    private UUID account(String role) {
        String name = "Voucher-" + UUID.randomUUID();
        return db.sql("""
                insert into app_user(username, email, password_hash, role)
                values (?, ?, '$argon2id$fixture', ?) returning payflow_id
                """).param(name).param(name + "@example.test").param(role).query(UUID.class).single();
    }

    @Test
    void keepsMerchantCreditsSeparateFromTheGeneralWallet() {
        UUID admin = account("ADMIN");
        UUID user = account("USER");
        UUID other = account("USER");
        UUID wallet = db.sql("insert into wallet(user_id) select id from app_user where payflow_id = ? returning id")
                .param(user).query(UUID.class).single();
        UUID merchant = db.sql("insert into merchant(name, status) values ('Loop Meadow', 'APPROVED') returning id")
                .query(UUID.class).single();
        var topUp = vouchers.issue(admin, 10, 1, 30).getFirst();
        var restricted = vouchers.issue(admin, 25, 2, 30, VoucherService.Kind.MERCHANT, merchant);
        vouchers.redeem(user, topUp.code());
        var result = vouchers.redeem(user, restricted.get(0).code());
        vouchers.redeem(user, restricted.get(1).code());
        db.sql("set constraints ledger_transaction_balanced immediate").update();
        assertThat(result.merchantName()).isEqualTo("Loop Meadow");
        assertThat(db.sql("select balance from wallet where id = ?").param(wallet)
                .query(BigDecimal.class).single()).isEqualByComparingTo("10.00");
        assertThat(vouchers.merchantBalances(user))
                .containsExactly(new VoucherService.MerchantBalance(merchant, "Loop Meadow", "50.00", "EUR"));
        assertThat(vouchers.merchantBalances(other)).isEmpty();
        assertThat(db.sql("""
                select count(*) from ledger_entry e join ledger_account a on a.id = e.account_id
                where e.transaction_id = ? and e.side = 'CREDIT' and a.merchant_credit_id is not null
                """).param(result.postingId()).query(Integer.class).single()).isOne();
        assertThatThrownBy(() -> vouchers.redeem(user, restricted.getFirst().code()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
    }
}
