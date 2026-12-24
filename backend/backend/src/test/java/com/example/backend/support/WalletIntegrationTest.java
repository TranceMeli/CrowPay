package com.example.backend.support;

import com.example.backend.ledger.LedgerPostingService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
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

@SpringBootTest
@ActiveProfiles("test")
@Transactional
public abstract class WalletIntegrationTest {
    @Autowired protected JdbcClient db;
    @Autowired protected LedgerPostingService ledger;

    protected record Account(UUID id, String name, UUID wallet) {}
    protected record Shop(UUID id, UUID wallet) {}

    protected Account account(String role) {
        String name = "Test-" + UUID.randomUUID();
        UUID id = db.sql("""
                insert into app_user(username,email,password_hash,role)
                values (?, ?, '$argon2id$fixture', ?) returning payflow_id
                """).param(name).param(name + "@example.test").param(role).query(UUID.class).single();
        UUID wallet = db.sql("insert into wallet(user_id) select id from app_user where payflow_id = ? returning id")
                .param(id).query(UUID.class).single();
        return new Account(id, name, wallet);
    }

    protected Shop shop(Account owner) {
        UUID id = db.sql("insert into merchant(name, status) values (?, 'APPROVED') returning id")
                .param("Store " + UUID.randomUUID()).query(UUID.class).single();
        UUID wallet = db.sql("insert into wallet(merchant_id) values (?) returning id")
                .param(id).query(UUID.class).single();
        db.sql("""
                insert into merchant_membership(user_id, merchant_id, role)
                select id, ?, 'OWNER' from app_user where payflow_id = ?
                """).param(id).param(owner.id()).update();
        return new Shop(id, wallet);
    }

    protected void assertBalance(UUID wallet, String expected) {
        assertThat(db.sql("select balance from wallet where id = ?").param(wallet).query(BigDecimal.class).single())
                .isEqualByComparingTo(expected);
    }

    protected void reject(int status, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode().value()).isEqualTo(status));
    }
}
