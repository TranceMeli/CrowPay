package com.example.backend.payment;

import com.example.backend.ledger.LedgerPostingService;
import com.example.backend.administration.service.PlatformAdministration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"crowpay.p2p.single-limit=10", "crowpay.p2p.daily-limit=12", "crowpay.p2p.monthly-limit=15"})
@ActiveProfiles("test")
@Transactional
class PeerTransferTests {
    @Autowired JdbcClient db;
    @Autowired LedgerPostingService ledger;
    @Autowired PeerTransferService transfers;
    @Autowired PlatformAdministration admin;

    @Test
    void searchesExactRecipientsAndAppliesAnAdministrativeLimit() {
        var sender = account();
        var recipient = account();
        var operator = account();
        db.sql("update app_user set role='ADMIN' where payflow_id=?").param(operator.id()).update();
        String name = db.sql("select username from app_user where payflow_id=?").param(recipient.id())
                .query(String.class).single();
        assertThat(transfers.recipient(sender.id(), name.toUpperCase(java.util.Locale.ROOT)).id()).isEqualTo(recipient.id());
        assertThat(transfers.recipient(sender.id(), recipient.id().toString()).username()).isEqualTo(name);
        assertThatThrownBy(() -> transfers.recipient(sender.id(), sender.id().toString()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        assertThatThrownBy(() -> admin.list(sender.id(), PlatformAdministration.Section.USERS, 0))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        admin.changeLimits(operator.id(), PaymentLimits.Kind.P2P,
                new PaymentLimits.Limits(BigDecimal.ONE, BigDecimal.TEN, new BigDecimal("50")));
        reject(sender, recipient, "2.00", "422");
        admin.blockUser(operator.id(), recipient.id(), true);
        assertThatThrownBy(() -> transfers.recipient(sender.id(), name))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        admin.blockUser(operator.id(), recipient.id(), false);
        assertThat(transfers.recipient(sender.id(), name).id()).isEqualTo(recipient.id());
        for (var section : PlatformAdministration.Section.values()) {
            assertThat(admin.list(operator.id(), section, 0)).isNotNull();
        }
        assertThat(admin.list(operator.id(), PlatformAdministration.Section.AUDIT, 0)).hasSize(3);
    }

    @Test
    void sendsFiveEurosAndReplaysTheSameReceipt() {
        var sender = account();
        var recipient = account();
        ledger.creditFromSimulatedFunding(UUID.randomUUID(), sender.wallet(), new BigDecimal("10.00"));
        UUID request = UUID.randomUUID();
        var receipt = transfers.send(sender.id(), request, recipient.id(), new BigDecimal("5.00"));
        assertThat(transfers.send(sender.id(), request, recipient.id(), new BigDecimal("5"))).isEqualTo(receipt);
        assertThat(balance(sender)).isEqualByComparingTo("5.00");
        assertThat(balance(recipient)).isEqualByComparingTo("5.00");
        var outgoing = transfers.history(sender.id()).getFirst();
        var incoming = transfers.history(recipient.id()).getFirst();
        assertThat(outgoing.postingId()).isEqualTo(receipt.postingId());
        assertThat(outgoing.direction()).isEqualTo("OUTGOING");
        assertThat(outgoing.counterpartyId()).isEqualTo(recipient.id());
        assertThat(incoming.postingId()).isEqualTo(receipt.postingId());
        assertThat(incoming.direction()).isEqualTo("INCOMING");
        assertThat(incoming.counterpartyId()).isEqualTo(sender.id());
        assertThat(incoming.amount()).isEqualTo("5.00");
        assertThat(transfers.history(account().id())).isEmpty();
        db.sql("set constraints ledger_transaction_balanced immediate").update();
        assertThatThrownBy(() -> transfers.send(sender.id(), request, recipient.id(), new BigDecimal("4.00")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
    }

    @Test
    void enforcesSingleRollingDailyAndMonthlyLimits() {
        var sender = account();
        var recipient = account();
        ledger.creditFromSimulatedFunding(UUID.randomUUID(), sender.wallet(), new BigDecimal("50.00"));
        var receipt = transfers.send(sender.id(), UUID.randomUUID(), recipient.id(), new BigDecimal("10.00"));
        reject(sender, recipient, "11.00", "422");
        reject(sender, recipient, "3.00", "422");
        db.sql("update peer_transfer set created_at = created_at - interval '25 hours' where posting_id = ?")
                .param(receipt.postingId()).update();
        reject(sender, recipient, "6.00", "422");
        assertThat(balance(sender)).isEqualByComparingTo("40.00");
    }

    @Test
    void rejectsBlockedRecipientsAndInsufficientFunds() {
        var sender = account();
        var recipient = account();
        assertThatThrownBy(() -> transfers.send(sender.id(), UUID.randomUUID(), recipient.id(), BigDecimal.ONE))
                .isInstanceOf(LedgerPostingService.InsufficientFunds.class);
        db.sql("update app_user set blocked_at = clock_timestamp() where payflow_id = ?").param(recipient.id()).update();
        reject(sender, recipient, "1.00", "404");
        assertThat(balance(recipient)).isEqualByComparingTo("0.00");
    }

    private void reject(Account sender, Account recipient, String amount, String status) {
        assertThatThrownBy(() -> transfers.send(sender.id(), UUID.randomUUID(), recipient.id(), new BigDecimal(amount)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining(status);
    }

    private Account account() {
        String name = "Peer-" + UUID.randomUUID();
        UUID id = db.sql("""
                insert into app_user(username,email,password_hash) values (?, ?, '$argon2id$fixture') returning payflow_id
                """).param(name).param(name + "@example.test").query(UUID.class).single();
        UUID wallet = db.sql("insert into wallet(user_id) select id from app_user where payflow_id = ? returning id")
                .param(id).query(UUID.class).single();
        return new Account(id, wallet);
    }

    private BigDecimal balance(Account account) {
        return db.sql("select balance from wallet where id = ?").param(account.wallet()).query(BigDecimal.class).single();
    }

    private record Account(UUID id, UUID wallet) {}
}
