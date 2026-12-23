package com.example.backend.payment;

import com.example.backend.administration.service.LedgerReconciliation;
import com.example.backend.ledger.LedgerPostingService;
import com.example.backend.voucher.VoucherService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext
class FinancialIntegrityTests {
    // Committed transactions must be visible across threads. Never share fixtures with other suites.
    private static final String SCHEMA = "integrity_" + UUID.randomUUID().toString().replace("-", "");

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry properties) {
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.datasource.hikari.connection-init-sql",
                () -> "set search_path to " + SCHEMA + "; set lock_timeout to '10s'");
    }

    @AfterAll
    static void removeFixtures(@Autowired JdbcClient db) {
        assertThat(db.sql("select current_schema()").query(String.class).single()).isEqualTo(SCHEMA);
        db.sql("drop schema " + SCHEMA + " cascade").update();
    }

    @Autowired JdbcClient db;
    @Autowired LedgerPostingService ledger;
    @Autowired PeerTransferService transfers;
    @Autowired MerchantPaymentService payments;
    @Autowired MerchantPaymentRequestService requests;
    @Autowired VoucherService vouchers;
    @Autowired LedgerReconciliation reconciliation;
    @Autowired TransactionTemplate transaction;

    private record Account(UUID id, UUID wallet) {}
    private record Shop(UUID id, UUID wallet) {}
    private Account admin, buyer, other;

    @BeforeEach
    void prepare() {
        assertThat(db.sql("select current_schema()").query(String.class).single()).isEqualTo(SCHEMA);
        admin = account("ADMIN");
        buyer = account("USER");
        other = account("USER");
    }

    @AfterEach
    void verifyCommittedBooks() {
        var report = reconciliation.report(admin.id(), 0, true);
        assertThat(report.checked()).isPositive();
        assertThat(report.discrepancies()).isZero();
        assertThat(count("select count(*) from wallet where balance < 0")).isZero();
        assertThat(count("select count(*) from merchant_credit where balance < 0")).isZero();
        assertThat(count("""
                select count(*) from (
                  select t.id from ledger_transaction t left join ledger_entry e on e.transaction_id = t.id
                  group by t.id having count(e.side) <> 2
                    or sum(case when side = 'CREDIT' then amount else -amount end) <> 0
                ) unbalanced
                """)).isZero();
    }

    @Test
    void competingTransfersCannotOverdraw() throws Exception {
        fund(100);
        var outcomes = race(2, () -> attempt(80));
        assertThat(outcomes).containsExactlyInAnyOrder(true, false);
        checkTransfer(20, 80, 1);
    }

    @Test
    void doubleClickBooksOnce() throws Exception {
        fund(100);
        var key = UUID.randomUUID();
        var receipts = race(2, () -> send(key, 40));
        assertThat(receipts.getFirst()).isEqualTo(receipts.getLast());
        checkTransfer(60, 40, 1);
    }

    @Test
    void lostResponseReplaysOriginalPosting() {
        fund(100);
        var key = UUID.randomUUID();
        // Discard the first response after commit, as a client with a lost reply would.
        send(key, 30);
        var firstPosting = transfers.history(buyer.id()).getFirst().postingId();
        assertThat(send(key, 30).postingId()).isEqualTo(firstPosting);
        assertThatThrownBy(() -> send(key, 31)).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("409");
        checkTransfer(70, 30, 1);
    }

    @Test
    void failureAfterPostingRollsBackEverything() {
        fund(100);
        var key = UUID.randomUUID();
        int postings = count("select count(*) from ledger_transaction");
        int entries = count("select count(*) from ledger_entry");
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            send(key, 30);
            checkTransfer(70, 30, 1);
            throw new IllegalStateException("Injected failure after posting");
        })).isInstanceOf(IllegalStateException.class).hasMessage("Injected failure after posting");
        checkTransfer(100, 0, 0);
        assertThat(count("select count(*) from ledger_transaction")).isEqualTo(postings);
        assertThat(count("select count(*) from ledger_entry")).isEqualTo(entries);
        send(key, 30);
        checkTransfer(70, 30, 1);
    }

    @Test
    void hundredConcurrentAttemptsConserveFunds() throws Exception {
        fund(50);
        var outcomes = race(100, () -> attempt(1));
        assertThat(outcomes).filteredOn(Boolean::booleanValue).hasSize(50);
        checkTransfer(0, 50, 50);
    }

    @Test
    void concurrentVoucherRedemptionCreditsOnce() throws Exception {
        var voucher = vouchers.issue(admin.id(), 25, 1, 30).getFirst();
        int before = count("select count(*) from ledger_transaction");
        var outcomes = race(2, () -> {
            try {
                vouchers.redeem(buyer.id(), voucher.code());
                return 200;
            } catch (ResponseStatusException ex) {
                return ex.getStatusCode().value();
            }
        });
        assertThat(outcomes).containsExactlyInAnyOrder(200, 409);
        balance(buyer.wallet(), 25);
        assertThat(count("select count(*) from ledger_transaction")).isEqualTo(before + 1);
    }

    @Test
    void paymentAndCancellationAreExclusive() throws Exception {
        fund(10);
        var shop = shop(other);
        var request = requests.create(other.id(), buyer.id(), BigDecimal.TEN, "Concurrent decision");
        var outcomes = together(List.<Callable<String>>of(
                () -> {
                    try {
                        requests.confirm(buyer.id(), request);
                        return "paid";
                    } catch (MerchantPaymentRequestService.RequestConflict conflict) {
                        return conflict.code();
                    }
                },
                () -> {
                    try {
                        requests.cancel(other.id(), request);
                        return "cancelled";
                    } catch (MerchantPaymentRequestService.RequestConflict conflict) {
                        return conflict.code();
                    }
                }));
        boolean paid = outcomes.contains("paid");
        assertThat(outcomes).containsExactlyElementsOf(paid
                ? List.of("paid", "REQUEST_COMPLETED") : List.of("REQUEST_CANCELLED", "cancelled"));
        var result = requests.inbox(buyer.id()).getFirst();
        assertThat(result.paid()).isEqualTo(paid);
        assertThat(result.cancelledAt() != null).isEqualTo(!paid);
        assertThat(payments.history(buyer.id())).hasSize(paid ? 1 : 0);
        balance(shop.wallet(), paid ? 10 : 0);
        balance(buyer.wallet(), paid ? 0 : 10);
    }

    @Test
    void outsiderCannotPayAnotherCustomersRequest() {
        fund(10);
        var shop = shop(other);
        var request = requests.create(other.id(), buyer.id(), BigDecimal.TEN, "Private request");
        var outsider = account("USER");
        ledger.creditFromSimulatedFunding(UUID.randomUUID(), outsider.wallet(), BigDecimal.TEN);
        assertThatThrownBy(() -> requests.confirm(outsider.id(), request))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        assertThat(requests.inbox(buyer.id()).getFirst().status())
                .isEqualTo(MerchantPaymentRequestService.Status.PENDING);
        balance(outsider.wallet(), 10);
        balance(buyer.wallet(), 10);
        balance(shop.wallet(), 0);
    }

    @Test
    void restrictedCreditCannotFundAnotherShop() {
        var issuer = shop(other);
        var wrongShop = shop(account("USER"));
        var voucher = vouchers.issue(admin.id(), 25, 1, 30, VoucherService.Kind.MERCHANT, issuer.id()).getFirst();
        vouchers.redeem(buyer.id(), voucher.code());
        assertThatThrownBy(() -> payments.pay(buyer.id(), UUID.randomUUID(), wrongShop.id(), BigDecimal.TEN))
                .isInstanceOf(LedgerPostingService.InsufficientFunds.class);
        assertThat(vouchers.merchantBalances(buyer.id()).getFirst().balance()).isEqualTo("25.00");
        assertThat(payments.history(buyer.id())).isEmpty();
        balance(wrongShop.wallet(), 0);
        balance(buyer.wallet(), 0);
    }

    @Test
    void reconciliationDetectsAndIsolatesDrift() {
        fund(10);
        transaction.executeWithoutResult(status -> {
            db.sql("update wallet set balance = balance + 1 where id = ?").param(buyer.wallet()).update();
            var report = reconciliation.report(admin.id(), 0, true);
            assertThat(report.discrepancies()).isOne();
            assertThat(report.balances()).extracting(LedgerReconciliation.Balance::id).containsExactly(buyer.wallet());
            status.setRollbackOnly();
        });
        balance(buyer.wallet(), 10);
    }

    private Account account(String role) {
        String name = "FI-" + UUID.randomUUID();
        UUID id = db.sql("""
                insert into app_user(username,email,password_hash,role)
                values (?, ?, '$argon2id$fixture', ?) returning payflow_id
                """).param(name).param(name + "@example.test").param(role).query(UUID.class).single();
        UUID wallet = db.sql("insert into wallet(user_id) select id from app_user where payflow_id = ? returning id")
                .param(id).query(UUID.class).single();
        return new Account(id, wallet);
    }

    private Shop shop(Account owner) {
        var id = db.sql("insert into merchant(name, status) values (?, 'APPROVED') returning id")
                .param("Shop " + UUID.randomUUID()).query(UUID.class).single();
        var wallet = db.sql("insert into wallet(merchant_id) values (?) returning id")
                .param(id).query(UUID.class).single();
        db.sql("""
                insert into merchant_membership(user_id, merchant_id, role)
                select id, ?, 'OWNER' from app_user where payflow_id = ?
                """).param(id).param(owner.id()).update();
        return new Shop(id, wallet);
    }

    private void fund(int amount) {
        ledger.creditFromSimulatedFunding(UUID.randomUUID(), buyer.wallet(), BigDecimal.valueOf(amount));
    }

    private PeerTransferService.Receipt send(UUID key, int amount) {
        return transfers.send(buyer.id(), key, other.id(), BigDecimal.valueOf(amount));
    }

    private boolean attempt(int amount) {
        try {
            send(UUID.randomUUID(), amount);
            return true;
        } catch (LedgerPostingService.InsufficientFunds expected) {
            return false;
        }
    }

    private int count(String sql) {
        return db.sql(sql).query(Integer.class).single();
    }

    private void balance(UUID wallet, int expected) {
        assertThat(db.sql("select balance from wallet where id = ?").param(wallet).query(BigDecimal.class).single())
                .isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    private void checkTransfer(int remaining, int received, int bookings) {
        balance(buyer.wallet(), remaining);
        balance(other.wallet(), received);
        assertThat(db.sql("""
                select count(*) from peer_transfer t join app_user u on t.sender_id = u.id where u.payflow_id = ?
                """).param(buyer.id()).query(Integer.class).single()).isEqualTo(bookings);
    }

    private static <T> List<T> race(int attempts, Callable<T> operation) throws Exception {
        return together(IntStream.range(0, attempts).mapToObj(i -> operation).toList());
    }

    private static <T> List<T> together(List<Callable<T>> operations) throws Exception {
        var ready = new CountDownLatch(operations.size());
        var start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = operations.stream().map(operation -> pool.submit(() -> {
                ready.countDown();
                if (!start.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("Start timed out");
                return operation.call();
            })).toList();
            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var results = new java.util.ArrayList<T>();
            for (var task : tasks) results.add(task.get(60, TimeUnit.SECONDS));
            return results;
        }
    }
}
